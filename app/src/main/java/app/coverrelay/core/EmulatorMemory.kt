package app.coverrelay.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Date

/**
 * CoverRelay's own copy of the emulators chosen in each front end. It's used if the front end's backups are gone, and
 * shows what's changed since they were last copied.
 */
class EmulatorMemory(private val dir: File) {
    /** What was chosen when last read. */
    private fun latest(frontEnd: FrontEnd) = File(dir, "$frontEnd.json")
    /** What was chosen when last copied. */
    private fun copied(frontEnd: FrontEnd) = File(dir, "$frontEnd-copied.json")

    fun save(frontEnd: FrontEnd, choices: Choices) {
        write(latest(frontEnd), choices.made, choices.chosen)
        // The first time, there's nothing to compare with.
        if (!copied(frontEnd).exists()) write(copied(frontEnd), choices.made, choices.chosen)
    }

    fun load(frontEnd: FrontEnd): Choices? =
        read(latest(frontEnd))?.let { (made, chosen) -> Choices(made, chosen.filter { it.file == null }.map { it.system }.toSet(), chosen) { _, _ -> null } }

    /** What's been chosen or changed since it was last copied. */
    fun changed(frontEnd: FrontEnd, choices: Choices): Set<Chosen> {
        val before = read(copied(frontEnd))?.second ?: return emptySet()
        return choices.chosen.filter { now -> before.none { it.system == now.system && it.file == now.file && it.emulator.same(now.emulator) } }.toSet()
    }

    /** These are up to date in the other front end now. */
    fun copied(frontEnd: FrontEnd, chosen: List<Chosen>) {
        val (made, before) = read(copied(frontEnd)) ?: return
        write(copied(frontEnd), made, before.filter { old -> chosen.none { it.system == old.system && it.file == old.file } } + chosen)
    }

    private fun write(file: File, made: Date?, chosen: List<Chosen>) {
        val list = chosen.map {
            JSONObject().put("system", it.system).put("file", it.file).put("core", it.emulator.core).put("packages", JSONArray(it.emulator.packages)).put("name", it.emulator.name)
        }
        dir.mkdirs()
        // Written aside first, so a crash can't leave half of it.
        val draft = File(dir, "${file.name}.tmp")
        draft.writeText(JSONObject().put("made", made?.time).put("chosen", JSONArray(list)).toString())
        draft.renameTo(file)
    }

    private fun read(file: File): Pair<Date?, List<Chosen>>? = runCatching {
        val json = JSONObject(file.readText())
        fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)
        val list = json.getJSONArray("chosen")
        (if (json.isNull("made")) null else Date(json.getLong("made"))) to (0 until list.length()).map { list.getJSONObject(it) }.map { one ->
            val packages = one.getJSONArray("packages")
            Chosen(one.getString("system"), one.text("file"), Emulator(one.text("core"), (0 until packages.length()).map { packages.getString(it) }, one.getString("name")))
        }
    }.getOrNull()
}
