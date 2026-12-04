package app.coverrelay.core

import java.io.File
import java.io.IOException

data class Failure(val file: File, val reason: String)
data class CopyResult(val copied: Int, val failures: List<Failure>, val cancelled: Boolean, val run: File?, val skipped: Int = 0)
data class UndoResult(val undone: Int, val kept: Int)
/** How many copies can be undone, and the space their backups take. */
data class Backups(val copies: Int = 0, val bytes: Long = 0)

/**
 * Copies artwork so that every run can be undone. Each run gets a folder under [backups] with the files it
 * replaced and a journal. A journal line is written before the step it describes, so a run cut short by a crash
 * or a flat battery can still be undone.
 */
class Copier(
    private val backups: File,
    private val twins: Twins = Twins(),
    /** Saves the first file to the second as another type of image. */
    private val convert: (File, File, String) -> Unit = { source, target, _ -> source.copyTo(target, overwrite = true) },
) {

    /** Skips art that's [already] there. Checking as it goes means nobody waits for it beforehand. */
    fun run(items: List<CopyItem>, label: String, cancelled: () -> Boolean = { false }, already: (CopyItem) -> Boolean = { false }, progress: (Int) -> Unit = {}): CopyResult {
        val run = newRun()
        File(run, LABEL).writeText(label)
        val failures = mutableListOf<Failure>()
        var copied = 0
        var skipped = 0
        var stopped = false
        File(run, JOURNAL).bufferedWriter().use { out ->
            fun log(vararg parts: String) { out.write(parts.joinToString("\t")); out.newLine(); out.flush() }
            for ((i, item) in items.withIndex()) {
                if (cancelled()) { stopped = true; break }
                try {
                    if (item.replaces.isNotEmpty() && already(item)) skipped++ else {
                        copy(item, i, run, ::log)
                        copied++
                    }
                } catch (e: Exception) {
                    failures += Failure(item.target, e.message ?: e.javaClass.simpleName)
                }
                progress(i + 1)
            }
        }
        if (copied == 0) { undo(run); return CopyResult(0, failures, stopped, null, skipped) }
        return CopyResult(copied, failures, stopped, run, skipped)
    }

    private fun copy(planned: CopyItem, index: Int, run: File, log: (Array<String>) -> Unit) {
        val item = planned.named()
        val folder = item.target.parentFile!!
        generateSequence(folder) { it.parentFile }.takeWhile { !it.exists() }.toList().asReversed()
            .forEach { log(arrayOf("DIR", it.path)) }
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Couldn't create folder ${folder.name}")

        val new = item.targets.mapIndexed { n, target -> target to File(folder, ".coverrelay-$index-$n.tmp") }
        val placed = mutableListOf<File>()
        val moved = mutableListOf<Pair<File, File>>()
        try {
            new.forEach { (target, temp) -> write(item.source, temp, target.copyExtension()) }
            item.replaces.forEachIndexed { n, old ->
                // Copying the same image again shouldn't leave two of it.
                val keep = item.keepAs.getOrNull(n)?.takeUnless { twins.same(item.source, old) }
                if (keep?.exists() == true) throw IOException("There's already a file called ${keep.name}")
                val backup = keep ?: File(run, "$index-$n.${old.extension}")
                log(if (keep != null) arrayOf("KEEP", old.path, keep.path) else arrayOf("OLD", old.path, backup.name))
                move(old, backup)
                moved += old to backup
            }
            new.forEach { (target, temp) ->
                if (target.exists()) throw IOException("A file appeared there during the copy")
                log(arrayOf("NEW", target.path, temp.length().toString(), temp.lastModified().toString()))
                if (!temp.renameTo(target)) throw IOException("Couldn't save ${target.name}")
                placed += target
            }
        } catch (e: Exception) {
            new.forEach { it.second.delete() }
            placed.forEach { it.delete() }
            moved.forEach { (old, backup) -> if (!old.exists()) move(backup, old) }
            throw e
        }
    }

    private fun write(source: File, temp: File, type: String) {
        if (type == source.copyExtension() || type == source.imageType()) {
            source.copyTo(temp, overwrite = true)
            if (temp.length() != source.length()) throw IOException("The copy was incomplete")
        } else {
            convert(source, temp, type)
            if (temp.length() == 0L) throw IOException("The converted image was empty")
            twins.remember(source, temp)
        }
    }

    /** Past runs that can be undone, newest first. */
    fun runs(): List<File> = backups.listFiles()?.filter { File(it, JOURNAL).isFile }?.sortedByDescending { it.name }.orEmpty()

    fun label(run: File): String = runCatching { File(run, LABEL).readText() }.getOrDefault(run.name)

    /** Puts everything back. Artwork changed since the run is left alone, and its backup is kept. */
    fun undo(run: File): UndoResult {
        // An image saved as both a .jpg and a .png counts once.
        val undone = mutableSetOf<String>()
        val kept = mutableSetOf<String>()
        File(run, JOURNAL).readLines().asReversed().map { it.split('\t') }.forEach { line ->
            when (line[0]) {
                "NEW" -> if (line.size == 4) File(line[1]).let { f ->
                    if (!f.exists()) return@let
                    if (f.length() == line[2].toLong() && f.lastModified() == line[3].toLong() && f.delete()) undone += f.path.substringBeforeLast('.') else kept += f.path.substringBeforeLast('.')
                }
                "OLD" -> if (line.size == 3) {
                    val backup = File(run, line[2])
                    val original = File(line[1])
                    if (backup.exists() && !original.exists()) move(backup, original)
                }
                "KEEP" -> if (line.size == 3) {
                    val original = File(line[1])
                    val kept = File(line[2])
                    if (kept.exists() && !original.exists()) move(kept, original)
                }
                "DIR" -> File(line[1]).let { if (it.isDirectory && it.list()?.isEmpty() == true) it.delete() }
            }
        }
        // Never delete a backup that couldn't be put back.
        val leftover = run.listFiles()?.any { it.name != JOURNAL && it.name != LABEL } ?: true
        if (leftover) File(run, JOURNAL).renameTo(File(run, UNDONE)) else run.deleteRecursively()
        return UndoResult((undone - kept).size, kept.size)
    }

    fun backups() = Backups(runs().size, kept().sumOf { run -> run.walk().filter { it.isFile }.sumOf { it.length() } })

    /**
     * Deletes the oldest copies' backups, so only the newest [keep] copies can still be undone. False if some wouldn't go.
     * [latest] always stays, even if the clock was wrong and others look newer.
     */
    fun trim(keep: Int, latest: File? = null): Boolean = runs().sortedByDescending { it == latest }.drop(keep).map(::delete).all { it }

    /** Deletes every backup, including art an undo couldn't put back. */
    fun clear(): Boolean = kept().map(::delete).all { it }

    /** Only folders made here, in case anything else has been put among them. */
    private fun kept() = backups.listFiles()?.filter { File(it, JOURNAL).isFile || File(it, UNDONE).isFile }.orEmpty()

    private fun delete(run: File): Boolean {
        // The journal goes first. Undoing with only some of the backups left would lose art.
        val journal = File(run, JOURNAL)
        if (journal.exists() && !journal.renameTo(File(run, UNDONE))) return false
        return run.deleteRecursively()
    }

    private fun newRun(): File {
        backups.mkdirs()
        File(backups, ".nomedia").createNewFile()
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd-HHmmss-SSS", java.util.Locale.ROOT).format(java.util.Date())
        return File(backups, stamp).also { if (!it.mkdirs()) throw IOException("Couldn't create the backup folder $it") }
    }

    private fun move(from: File, to: File) {
        if (from.renameTo(to)) return
        // Internal storage and SD card are separate volumes, where a rename can't work.
        val modified = from.lastModified()
        from.copyTo(to)
        if (to.length() != from.length()) { to.delete(); throw IOException("Couldn't back up ${from.name}") }
        to.setLastModified(modified)
        if (!from.delete()) { to.delete(); throw IOException("Couldn't replace ${from.name}") }
    }

    private companion object { const val JOURNAL = "journal.txt"; const val UNDONE = "journal-undone.txt"; const val LABEL = "label.txt" }
}
