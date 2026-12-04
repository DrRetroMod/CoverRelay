package app.coverrelay.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Makes backups for Cocoon to restore, as its database is private. Cocoon's own backups are never changed.
 *
 * Cocoon only shows art its private database lists, so it ignores new files for games it hasn't scraped. Its Game data
 * backups hold that list, so [addArt] makes one with the missing art added, and only the games that gain art.
 * They also hold which emulator opens each game, which [setEmulators] changes.
 */
class CocoonBackup(private val media: File) {
    data class Added(val games: Int, val images: Int, val folder: File?)

    private val cocoon = media.parentFile ?: media
    private val backups = File(cocoon, "backups")

    /** When Cocoon last made a Game data backup. */
    fun made(): Date? = newest()?.let { Date(it.second.getLong("created_at")) }

    /** Cocoon's own newest backup, or CoverRelay's for this [purpose]. */
    private fun newest(purpose: String? = null): Pair<File, JSONObject>? = backups.listFiles().orEmpty()
        .filter { File(it, MANIFEST).isFile && File(it, MARK).let { mark -> if (mark.exists()) mark.readText() == purpose else purpose == null } }
        .mapNotNull { folder -> runCatching { folder to JSONObject(File(folder, MANIFEST).readText()) }.getOrNull() }
        .filter { (_, manifest) -> manifest.optString("format") == "cocoon_unified_backup" && manifest.has("created_at") && manifest.gameData() != null }
        .maxByOrNull { it.second.getLong("created_at") }

    private fun JSONObject.gameData() = optJSONArray("payloads")?.objects()?.firstOrNull { it.optString("category") == GAME_DATA }
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    fun addArt(now: Date = Date()): Added {
        val backup = open()
        var images = 0
        val games = backup.games.map { JSONObject(it) }.filter { game -> link(game).also { images += it } > 0 }
        if (games.isEmpty()) return Added(0, 0, null)
        return Added(games.size, images, save(backup, games.map { it.toString() }, "art", now))
    }

    private class Backup(val folder: File, val manifest: JSONObject, val header: JSONObject, val games: List<String>)

    private fun open(from: Pair<File, JSONObject>? = newest()): Backup {
        val (folder, manifest) = from ?: throw IOException("Cocoon has no Game data backup yet")
        val lines = File(folder, manifest.gameData()!!.getString("file_name")).readLines().filter { it.isNotBlank() }
        val header = JSONObject(lines.first())
        if (manifest.optInt("version") != 1 || header.optString("format") != "cocoon_metadata" || header.optInt("version") != 3) {
            throw IOException("This version of Cocoon makes a kind of backup CoverRelay doesn't know yet")
        }
        return Backup(folder, manifest, header, lines.drop(1))
    }

    /** Saves a backup of these games. [purpose] tells CoverRelay's backups apart, and only the newest of each is kept. */
    private fun save(backup: Backup, games: List<String>, purpose: String, now: Date, extras: (File) -> Unit = {}): File {
        val (manifest, header) = backup.manifest to backup.header
        val payload = manifest.gameData()!!
        header.put("recordCount", games.size).put("createdAt", now.time)
        val data = (listOf(header.toString()) + games).joinToString("") { "$it\n" }.toByteArray()
        fun JSONObject.count() = put("processed_count", games.size).put("restored_count", games.size)
            .put("skipped_count", 0).put("warning_count", 0).put("deferred_count", 0).put("incompatible_count", 0)
        payload.put("byte_count", data.size).put("sha256", MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) })
        payload.optJSONObject("summary")?.count()
        manifest.put("created_at", now.time).put("payloads", JSONArray(listOf(payload))).put("selected_categories", JSONArray(listOf(GAME_DATA))).put("warnings", JSONArray())
        manifest.optJSONObject("summary")?.let { all ->
            all.count()
            all.optJSONArray("categories")?.objects()?.filter { it.optString("category") == GAME_DATA }?.let { all.put("categories", JSONArray(it.onEach { one -> one.count() })) }
        }

        // Built under a hidden name, so Cocoon never sees half a backup.
        val draft = File(backups, ".coverrelay-draft")
        draft.deleteRecursively()
        extras(draft)
        File(draft, payload.getString("file_name")).apply { parentFile!!.mkdirs() }.writeBytes(data)
        File(draft, MANIFEST).writeText(manifest.toString(2))
        File(draft, MARK).writeText(purpose)
        backups.listFiles().orEmpty().filter { it != draft && File(it, MARK).let { mark -> mark.exists() && mark.readText().ifEmpty { "art" } == purpose } }.forEach { it.deleteRecursively() }
        val done = File(backups, "cocoon_backup_" + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(now))
        if (!draft.renameTo(done)) throw IOException("The backup couldn't be saved")
        return done
    }

    private class Game(line: String) {
        val json = JSONObject(line)
        private val identity = json.optJSONObject("identity")?.takeIf { !it.isNull("file_name") }
        val system = identity?.getString("platform_id")
        val file = identity?.getString("file_name")
        val player = json.optJSONObject("fields")?.takeIf { !it.isNull("playerId") }?.getString("playerId")?.takeIf { it.chosen }
    }

    /** Cocoon doesn't restore a system's emulator, so it's set on every game instead. This is the one most of them have. */
    private fun List<Game>.shared() = mapNotNull { it.player }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value * 2 > size }?.key

    /** The emulator chosen for each system, and for games that have their own. */
    fun emulators(names: EmulatorNames): Choices? {
        val made = made() ?: return null
        val backup = open()
        // It's near the top, and the rest can be long.
        val systems = gamelists(backup.folder).associate { it.parentFile!!.name to it.useLines { lines -> lines.take(20).firstNotNullOfOrNull(player::find) }?.groupValues?.get(1)?.takeIf { id -> id.chosen } }
        val games = backup.games.map(::Game).filter { it.file != null }
        val shared = games.groupBy { it.system!! }.mapValues { it.value.shared() }
        fun chosen(system: String, file: String?, id: String?) =
            id?.let { Chosen(system, file, names.find(FrontEnd.COCOON, system, it) ?: emulatorOf(it)) }
        return Choices(
            made, systems.keys,
            systems.mapNotNull { (system, id) -> chosen(system, null, shared[system] ?: id) } +
                games.filter { it.player != shared[it.system] }.mapNotNull { chosen(it.system!!, it.file, it.player) },
            (systems.toList() + games.map { it.system!! to it.player }).mapNotNull { (system, id) -> id?.let { system to it } }.unlisted(FrontEnd.COCOON, names),
            // Games added since then don't have it yet.
            games.filter { it.player == null && shared[it.system] != null && shared[it.system] != systems[it.system] }.map { it.system!! }.toSet(),
            locator(games.map { it.system!! to it.file!! }),
        )
    }

    /**
     * Everything else in the backup stays as it was. Emulators copied since Cocoon's last backup aren't in it, and
     * restoring it would undo them, so this adds to those.
     */
    fun setEmulators(changes: List<EmulatorPlan>, now: Date = Date()): File {
        val backup = open(listOfNotNull(newest(), newest("emulators")).maxByOrNull { it.second.getLong("created_at") })
        val ids = changes.associate { (it.system to it.file) to it.to!!.id }
        val all = backup.games.map { it to Game(it) }
        val shared = all.map { it.second }.filter { it.file != null }.groupBy { it.system!! }.mapValues { it.value.shared() }
        val games = all.map { (line, game) ->
            val id = if (game.file == null) null else ids[game.system!! to game.file]
                ?: ids[game.system to null]?.takeIf { game.player == null || game.player == shared[game.system] }
            if (id == null) line else game.json.apply { getJSONObject("fields").put("playerId", id) }.toString()
        }
        return save(backup, games, "emulators", now) { draft ->
            gamelists(backup.folder).forEach { file ->
                val text = file.readText()
                val id = ids[file.parentFile!!.name to null]
                val tag = "<cocoon:defaultplayerid>$id</cocoon:defaultplayerid>"
                File(draft, file.relativeTo(backup.folder).path).apply { parentFile!!.mkdirs() }.writeText(
                    if (id == null) text else player.find(text)?.let { text.replaceRange(it.range, tag) } ?: text.replaceFirst("<gameList>", "<gameList>\n\t$tag"),
                )
            }
        }
    }

    private fun gamelists(backup: File) =
        File(backup, "categories/metadata").listFiles().orEmpty().map { File(it, "gamelist.xml") }.filter { it.isFile }.sortedBy { it.path }

    /** Points a game at the art in Cocoon's folder it doesn't have yet, and says how many images that was. */
    private fun link(game: JSONObject): Int {
        val fields = game.optJSONObject("fields") ?: return 0
        val identity = game.optJSONObject("identity") ?: return 0
        val platform = identity.optString("platform_id")
        if (identity.isNull("file_name") || platform.isEmpty()) return 0
        val rom = File(identity.getString("file_name")).nameWithoutExtension
        return slots.count { (kind, field) ->
            val slot = fields.optJSONObject(field) ?: return@count false
            val local = slot.optJSONObject("local") ?: slot
            val missing = when (local.optString("kind")) {
                "NONE" -> true
                "MANAGED" -> !File(cocoon, local.optString("relativePath")).exists()
                else -> false
            }
            val art = if (missing) find(platform, kind, rom) else null
            if (art == null) return@count false
            local.put("kind", "MANAGED").put("relativePath", art.relativeTo(cocoon).invariantSeparatorsPath)
            // What Cocoon calls art it didn't download itself.
            if (local !== slot) slot.put("source", "legacy").put("remoteUrl", JSONObject.NULL)
            true
        }
    }

    private val folders = HashMap<File, Map<String, List<File>>>()

    private fun find(platform: String, kind: ArtKind, rom: String): File? {
        val folder = CocoonLayout.target(media, Location(platform, "", rom), kind, "png").parentFile!!
        return folders.getOrPut(folder) { folder.listFiles().orEmpty().groupBy { it.nameWithoutExtension } }[rom]
            ?.filter { it.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp") && it.length() > 0 }?.maxByOrNull { it.lastModified() }
    }

    private companion object {
        const val MANIFEST = "manifest.json"
        const val MARK = ".coverrelay"
        const val GAME_DATA = "metadata"
        val String.chosen get() = isNotEmpty() && this != "__none__"
        val player = Regex("<cocoon:defaultplayerid>([^<]*)</cocoon:defaultplayerid>")
        val slots = mapOf(
            ArtKind.ICON to "boxArt", ArtKind.LOGO to "logo", ArtKind.HERO to "hero",
            ArtKind.SCREENSHOT to "screenshotGameplay", ArtKind.TITLE_SCREEN to "screenshotTitle",
        )
    }
}
