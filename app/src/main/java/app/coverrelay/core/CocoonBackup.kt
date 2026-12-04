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
 * Cocoon only shows art its private database lists, so it ignores new files for games it hasn't scraped. Its Game data
 * backups hold that list. This makes a small backup with the missing art added, for Cocoon to restore.
 * It holds only the games that gain art. Cocoon's own backups are never changed.
 */
class CocoonBackup(private val media: File) {
    data class Added(val games: Int, val images: Int, val folder: File?)

    private val cocoon = media.parentFile ?: media
    private val backups = File(cocoon, "backups")

    /** When Cocoon last made a Game data backup. */
    fun made(): Date? = newest()?.let { Date(it.second.getLong("created_at")) }

    private fun newest(): Pair<File, JSONObject>? = backups.listFiles().orEmpty()
        .filter { File(it, MANIFEST).isFile && !File(it, MARK).exists() }
        .mapNotNull { folder -> runCatching { folder to JSONObject(File(folder, MANIFEST).readText()) }.getOrNull() }
        .filter { (_, manifest) -> manifest.optString("format") == "cocoon_unified_backup" && manifest.has("created_at") && manifest.gameData() != null }
        .maxByOrNull { it.second.getLong("created_at") }

    private fun JSONObject.gameData() = optJSONArray("payloads")?.objects()?.firstOrNull { it.optString("category") == GAME_DATA }
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    fun addArt(now: Date = Date()): Added {
        val (folder, manifest) = newest() ?: throw IOException("Cocoon has no Game data backup yet")
        val payload = manifest.gameData()!!
        val lines = File(folder, payload.getString("file_name")).readLines().filter { it.isNotBlank() }
        val header = JSONObject(lines.first())
        if (manifest.optInt("version") != 1 || header.optString("format") != "cocoon_metadata" || header.optInt("version") != 3) {
            throw IOException("This version of Cocoon makes a kind of backup CoverRelay doesn't know yet")
        }
        var images = 0
        val games = lines.drop(1).map { JSONObject(it) }.filter { game -> link(game).also { images += it } > 0 }
        if (games.isEmpty()) return Added(0, 0, null)

        header.put("recordCount", games.size).put("createdAt", now.time)
        val data = (listOf(header) + games).joinToString("") { "$it\n" }.toByteArray()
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
        File(draft, payload.getString("file_name")).apply { parentFile!!.mkdirs() }.writeBytes(data)
        File(draft, MANIFEST).writeText(manifest.toString(2))
        File(draft, MARK).createNewFile()
        backups.listFiles().orEmpty().filter { it != draft && File(it, MARK).exists() }.forEach { it.deleteRecursively() }
        val done = File(backups, "cocoon_backup_" + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(now))
        if (!draft.renameTo(done)) throw IOException("The backup couldn't be saved")
        return Added(games.size, images, done)
    }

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
        val slots = mapOf(
            ArtKind.ICON to "boxArt", ArtKind.LOGO to "logo", ArtKind.HERO to "hero",
            ArtKind.SCREENSHOT to "screenshotGameplay", ArtKind.TITLE_SCREEN to "screenshotTitle",
        )
    }
}
