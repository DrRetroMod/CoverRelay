package app.coverrelay.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile

/** An app, or a RetroArch core. ES-DE's cores open in any RetroArch, so they have no [packages]. */
data class Emulator(val core: String?, val packages: List<String>, val name: String) {
    /** Some have the same name as an app and as a core. */
    val label get() = if (core == null) name else "$name core"

    /** ES-DE can list several apps under one name, and opens the first that's installed. */
    fun same(other: Emulator) = core == other.core &&
        (if (packages.isEmpty() || other.packages.isEmpty()) core != null else packages.first() == other.packages.first())
}

/** [id] is what a front end calls this emulator. */
data class Known(val system: String, val id: String, val emulator: Emulator)

/**
 * Every emulator each front end supports, from a list made by tools/emulators.py. [installed] holds the apps on this device,
 * and [fresh] the lists that could be read from the front ends themselves.
 */
class EmulatorNames(lines: Sequence<String>, private val installed: Set<String> = emptySet(), fresh: Map<FrontEnd, List<Known>> = emptyMap()) {
    private val retroArch = builds.values.let { all -> all.firstOrNull { it in installed } ?: all.first() }
    private val listed = lines.filter { it.isNotBlank() }.map { it.split('\t') }.groupBy({ FrontEnd.valueOf(it[0]) }) { (_, system, id, core, packages, name) ->
        Known(system, id, Emulator(core.ifEmpty { null }, packages.split(',').filter { it.isNotEmpty() }, name))
    }
    private val cores = listed.values.flatten().associate { it.emulator.core to it.emulator.name }
    private val all = (listed + fresh.filterValues { it.isNotEmpty() }).mapValues { (_, list) ->
        list.map { known ->
            val (core, packages, name) = known.emulator
            known.copy(emulator = Emulator(core, packages.sortedBy { it !in installed }, if (core == name) cores[core] ?: name else name))
        }
    }
    private operator fun List<String>.component6() = this[5]

    private fun of(frontEnd: FrontEnd, system: String, extra: List<Known> = emptyList()) =
        // ES-DE only takes names it lists under that exact system.
        (all[frontEnd].orEmpty() + extra).filter { it.system == system || frontEnd != FrontEnd.ESDE && Systems.canonical(it.system) == Systems.canonical(system) }

    /** Whether it can be opened here, as far as anyone can tell. RetroArch's cores can't be seen. */
    fun here(emulator: Emulator) = (if (emulator.packages.isEmpty()) builds.values else emulator.packages).any { it in installed }

    /** Everything a system could use, with what's installed first. RetroArch versions that aren't installed are left out. */
    fun options(frontEnd: FrontEnd, system: String, extra: List<Known>): List<Known> =
        of(frontEnd, system, extra).distinctBy { it.id }.filter { it.emulator.core == null || here(it.emulator) || retroArch in it.emulator.packages }
            .sortedWith(compareBy({ !here(it.emulator) }, { it.emulator.name.lowercase() }))

    fun systems(frontEnd: FrontEnd) = all[frontEnd].orEmpty().map { it.system }.toSet()
    fun default(frontEnd: FrontEnd, system: String) = all[frontEnd].orEmpty().firstOrNull { it.system == system }?.emulator

    fun find(frontEnd: FrontEnd, system: String, id: String): Emulator? =
        all[frontEnd].orEmpty().filter { it.id == id }.let { same -> same.firstOrNull { it.system == system } ?: same.firstOrNull() }?.emulator

    /** Whether this is the app that would open. Another one first in the list, if it's installed, would open instead. */
    private fun List<String>.opens(app: String) = app in this && (first() == app || first() !in installed)

    /** The same emulator in another front end. [extra] holds any it's known to use that aren't on its list. */
    fun match(frontEnd: FrontEnd, system: String, emulator: Emulator, extra: List<Known> = emptyList()): Known? {
        // A RetroArch that isn't installed gives way to one that is.
        val wanted = emulator.packages.firstOrNull()?.takeIf { emulator.core == null || it in installed || retroArch !in installed } ?: retroArch
        return of(frontEnd, system, extra)
            .filter { it.emulator.core == emulator.core && (emulator.core != null || it.emulator.packages.opens(wanted)) }
            // An app can be listed several times, for different kinds of game. The plain one is named after just the app.
            .minWithOrNull(compareBy({ it.emulator.packages.indexOf(wanted).let { n -> if (n < 0) Int.MAX_VALUE else n } }, { !it.emulator.name.equals(emulator.name, ignoreCase = true) }, { it.emulator.packages.size }, { !it.id.endsWith(emulator.core ?: wanted) }, { it.system != system }))
    }
}

/** The closest to an emulator that has no match: the same one as an app, core or other edition, or else one of [others] that plays this system. */
fun EmulatorNames.suggest(frontEnd: FrontEnd, system: String, emulator: Emulator, others: List<Emulator>, extra: List<Known>): Known? {
    fun String.plain() = lowercase().replace(edition, "").filter { it.isLetterOrDigit() }
    val name = emulator.name.plain()
    val here = options(frontEnd, system, extra).filter { here(it.emulator) }
    return here.firstOrNull { name.length > 2 && it.emulator.name.plain() == name }
        ?: others.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.firstNotNullOfOrNull { (other, _) -> match(frontEnd, system, other, extra)?.takeIf { here(it.emulator) } }
}
private val edition = Regex("\\(.*?\\)|\\b(pro|plus|free|basic|lite|gold|premium|nightly|legacy|debug|dev|new|core|hw)\\b")

/** An emulator chosen for a system, or for one game if it has a [file]. */
data class Chosen(val system: String, val file: String?, val emulator: Emulator)

/**
 * What's chosen in one front end. [made] is when its backup was made, and [locate] gives its own name for a game's system.
 * Some games in a [partial] system don't use its emulator yet.
 * [unlisted] holds emulators it uses that aren't on the list, perhaps because it's been updated.
 */
class Choices(
    val made: Date?, val systems: Set<String>, val chosen: List<Chosen>, val unlisted: List<Known> = emptyList(),
    val partial: Set<String> = emptySet(), val locate: (system: String, file: String) -> String?,
)

/**
 * One emulator that could be copied, from [source]. [now] is what the other front end uses, and [to] is null if it doesn't support this one.
 * With [byHand], someone chose [to] themselves, and with [guess] it's only the closest there is.
 */
data class EmulatorPlan(
    val system: String, val file: String?, val source: Chosen, val now: Emulator?, val to: Known?, val byHand: Boolean = false, val guess: Boolean = false,
) {
    val from get() = source.emulator
    /** An ES-DE name that covers several apps may open another one later, so it only counts if there's none better. */
    val same get() = now != null && (now == to?.emulator || !byHand && now.packages.size < 2 && now.same(from) && (to == null || now.same(to.emulator)) || guess)
    val copyable get() = to != null && !same

    companion object {
        /** [remembered] gives what someone chose by hand for an emulator before. */
        fun make(from: Choices, to: Choices, frontEnd: FrontEnd, names: EmulatorNames, remembered: (String, Emulator) -> String? = { _, _ -> null }): List<EmulatorPlan> {
            fun plan(system: String, file: String?, chosen: Chosen): EmulatorPlan {
                val id = remembered(system, chosen.emulator)
                val byHand = id?.let { names.options(frontEnd, system, to.unlisted).firstOrNull { it.id == id } }
                val now = to.chosen.firstOrNull { it.system == system && it.file == file }?.emulator?.takeUnless { file == null && system in to.partial }
                val match = byHand ?: names.match(frontEnd, system, chosen.emulator, to.unlisted)
                // A guess never takes the place of something already chosen.
                val guess = if (match == null && now == null) names.suggest(frontEnd, system, chosen.emulator, from.chosen.filter { it.file == null }.map { it.emulator }, to.unlisted) else null
                return EmulatorPlan(system, file, chosen, now, match ?: guess, byHand != null, guess != null)
            }
            val (systems, games) = from.chosen.partition { it.file == null }
            val bySystem = to.systems.mapNotNull { system ->
                val chosen = systems.firstOrNull { it.system == system } ?: systems.firstOrNull { Systems.canonical(it.system) == Systems.canonical(system) }
                chosen?.let { plan(system, null, it) }
            }
            val byGame = games.mapNotNull { game -> to.locate(game.system, game.file!!)?.let { plan(it, game.file, game) } }
            return (bySystem + byGame.distinctBy { it.system to it.file }).sortedWith(compareBy({ it.system }, { it.file != null }, { it.file?.lowercase() }))
        }
    }
}

private val retroArchId = Regex("[^.]+\\.(ra64|ra32|ra)\\.(.+)")
private val builds = mapOf("ra64" to "com.retroarch.aarch64", "ra32" to "com.retroarch.ra32", "ra" to "com.retroarch")

/** For an emulator that isn't in the list, say from a newer version. Most names hold what it is. */
internal fun emulatorOf(id: String) = retroArchId.matchEntire(id)?.groupValues?.let { (_, build, core) -> Emulator(core, listOf(builds.getValue(build)), core) }
    ?: id.substringAfter('.').let { Emulator(null, listOf(it), it) }

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONObject.text(key: String) = if (isNull(key)) null else optString(key).ifEmpty { null }

/** The emulators that aren't on the list, from each system and what the front end calls its emulator. */
internal fun List<Pair<String, String>>.unlisted(frontEnd: FrontEnd, names: EmulatorNames) =
    distinct().filter { (system, id) -> names.find(frontEnd, system, id) == null }.map { (system, id) -> Known(system, id, emulatorOf(id)) }

/** Finds a game by its system, whatever either front end calls that. */
internal fun locator(games: List<Pair<String, String>>): (String, String) -> String? {
    val found = games.groupBy({ Systems.canonical(it.first) to it.second }, { it.first })
    return { system, file -> found[Systems.canonical(system) to file]?.let { if (system in it) system else it.first() } }
}

/** iiSU's backups, in a folder people choose in iiSU. */
class IisuEmulators(private val folder: File) {
    private fun newest() = folder.listFiles { f: File -> f.name.endsWith(".iisu-backup") }.orEmpty()
        .mapNotNull { f -> runCatching { f to f.json("manifest.json").getLong("createdAtEpochMs") }.getOrNull() }.maxByOrNull { it.second }

    private fun File.json(name: String) = ZipFile(this).use { zip ->
        JSONObject((zip.getEntry(name) ?: throw IOException("$name is missing")).let { zip.getInputStream(it) }.use { it.readBytes() }.decodeToString())
    }

    fun read(): Choices? {
        val (file, made) = newest() ?: return null
        val preferences = file.json("settings/preferences.json").getJSONObject("preferences")
        val tabs = JSONArray(preferences.getJSONObject("tab_configs_json").getString("value")).objects()
            .mapNotNull { it.optJSONObject("filter") }.filter { it.optString("type") == "platform" && it.text("platformId") != null }
        val systems = tabs.mapNotNull { tab ->
            val packages = tab.optJSONArray("packages")?.let { p -> (0 until p.length()).map { p.getString(it) } }.orEmpty()
            emulator(tab, packages)?.let { Chosen(tab.getString("platformId"), null, it) }
        }
        val folders = tabs.flatMap { tab ->
            val uris = tab.optJSONArray("directoryUris")?.let { u -> (0 until u.length()).map { u.getString(it) } } ?: listOfNotNull(tab.text("directoryUri"))
            uris.map { path(it) to tab.getString("platformId") }
        }
        val games = preferences.keys().asSequence().filter { it.startsWith("rom_preference_v2_") }.flatMap { key ->
            val roms = JSONObject(preferences.getJSONObject(key).getString("value"))
            roms.keys().asSequence().mapNotNull { uri ->
                val rom = roms.optJSONObject(uri) ?: return@mapNotNull null
                val emulator = emulator(rom, listOfNotNull(rom.text("emulatorPackage"))) ?: return@mapNotNull null
                val path = path(uri)
                folders.firstOrNull { path.startsWith(it.first + "/") }?.let { Chosen(it.second, path.substringAfterLast('/'), emulator) }
            }
        }.toList()
        return Choices(Date(made), systems.map { it.system }.toSet(), systems + games) { _, _ -> null }
    }

    private fun emulator(from: JSONObject, packages: List<String>): Emulator? {
        val command = from.text("command") ?: return null
        val core = libretro.find(command)?.groupValues?.get(1)
        val apps = packages.ifEmpty { listOf(command.substringBefore('/')).filter { '%' !in it } }
        // For apps, its command can be named after another app they're based on.
        val app = from.text("emulatorName")?.removeSuffix(" (Standalone)").takeIf { core == null }
        return Emulator(core, apps, app ?: from.text("commandLabel")?.removeSuffix(" core") ?: core ?: apps.firstOrNull() ?: return null)
    }

    /** Where a content:// address points, such as primary:ROMs/nes. */
    private fun path(uri: String) = URLDecoder.decode(uri.substringAfterLast("/document/").replace("+", "%2B"), "UTF-8")

    private companion object { val libretro = Regex("LIBRETRO\\s+(?:\\S*/)?(\\S+?)_libretro") }
}

/** RetroHrai!'s backups. Restoring one with Overwrite only changes the systems and games listed in it. */
class RetroHraiEmulators(private val backups: File, private val names: EmulatorNames) {
    private fun newest() = backups.listFiles { f: File -> f.name.endsWith(".retrobackup") && !f.name.startsWith(OURS) }.orEmpty()
        .mapNotNull { f -> runCatching { JSONObject(f.readText()) }.getOrNull()?.takeIf { it.optJSONObject("meta")?.has("createdAt") == true } }
        .maxByOrNull { it.getJSONObject("meta").getLong("createdAt") }

    fun read(): Choices? {
        val backup = newest() ?: return null
        val systems = backup.getJSONArray("platformEmulators").objects().filter { it.optBoolean("isPrimary") }.map {
            val (core, app, id) = Triple(it.text("coreName"), it.getString("emulatorPackage"), it.text("playerUniqueId"))
            Chosen(it.getString("platformKey"), null, Emulator(core, listOf(app), id?.let { i -> names.find(FrontEnd.RETROHRAI, it.getString("platformKey"), i) }?.name ?: core ?: app))
        }
        val games = backup.optJSONArray("romMetadata")?.objects().orEmpty()
        val own = games.mapNotNull { game ->
            val id = game.text("customPlayerUniqueId") ?: return@mapNotNull null
            val system = game.getString("platformKey")
            Chosen(system, game.getString("fileName"), names.find(FrontEnd.RETROHRAI, system, id) ?: emulatorOf(id))
        }
        val platforms = backup.optJSONArray("platforms")?.objects().orEmpty().map { it.getString("internalName") }
        return Choices(
            Date(backup.getJSONObject("meta").getLong("createdAt")),
            platforms.filter { it in names.systems(FrontEnd.RETROHRAI) }.toSet() + systems.map { it.system }, systems + own,
            (backup.getJSONArray("platformEmulators").objects().mapNotNull { e -> e.text("playerUniqueId")?.let { e.getString("platformKey") to it } } +
                games.mapNotNull { g -> g.text("customPlayerUniqueId")?.let { g.getString("platformKey") to it } }).unlisted(FrontEnd.RETROHRAI, names),
            locate = locator(games.map { it.getString("platformKey") to it.getString("fileName") }),
        )
    }

    fun write(changes: List<EmulatorPlan>, now: Date = Date()): File {
        val backup = newest() ?: throw IOException("RetroHrai! has no backup yet")
        if (backup.getJSONObject("meta").optInt("schemaVersion") != 1) throw IOException("This version of RetroHrai! makes a kind of backup CoverRelay doesn't know yet")
        val (games, systems) = changes.partition { it.file != null }
        val before = backup.getJSONArray("platformEmulators").objects()
        val emulators = systems.flatMap { plan ->
            val to = plan.to!!
            val new = JSONObject().put("platformKey", plan.system).put("emulatorPackage", to.emulator.packages.first())
                .put("playerUniqueId", to.id).put("isPrimary", true).also { if (to.emulator.core != null) it.put("coreName", to.emulator.core) }
            // It can list several for one system. The others stay, but aren't the one it uses.
            val others = before.filter { it.getString("platformKey") == plan.system && !(it.getString("emulatorPackage") == to.emulator.packages.first() && it.text("coreName") == to.emulator.core) }
            others.map { JSONObject(it.toString()).put("isPrimary", false) } + new
        }
        val ids = games.associate { (it.system to it.file) to it.to!!.id }
        val roms = backup.getJSONArray("romMetadata").objects().mapNotNull { game ->
            ids[game.getString("platformKey") to game.getString("fileName")]?.let { game.put("customPlayerUniqueId", it) }
        }
        backup.getJSONObject("meta").put("createdAt", now.time).put("includeScrapedMetadata", false)
        backup.put("platformEmulators", JSONArray(emulators)).put("romMetadata", JSONArray(roms)).put("settings", JSONObject().put("preferences", JSONArray()))
        listOf("platforms", "userPlayers", "collections", "collectionMemberships", "androidAppOverrides").forEach { backup.put(it, JSONArray()) }

        val draft = File(backups, ".coverrelay-draft").apply { writeText(backup.toString(2)) }
        backups.listFiles { f: File -> f.name.startsWith(OURS) }.orEmpty().forEach { it.delete() }
        val done = File(backups, OURS + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(now) + ".retrobackup")
        if (!draft.renameTo(done)) throw IOException("The backup couldn't be saved")
        return done
    }

    private companion object { const val OURS = "CoverRelay_emulators_" }
}

/** ES-DE's gamelists. [home] is the ES-DE folder, and ROMs decide which systems it has. */
class EsdeEmulators(private val home: File, private val roms: RomIndex, private val names: EmulatorNames) {
    private fun gamelist(system: String) = File(home, "gamelists/$system/gamelist.xml")
    private fun label(text: String) = chosen.find(text)?.groupValues?.get(1)?.let(::plain)
    private fun tag(game: String, tag: String) = Regex("<$tag>([^<]*)</$tag>").find(game)?.groupValues?.get(1)?.let(::plain)

    fun read(): Choices {
        val systems = roms.systems.filter { it in names.systems(FrontEnd.ESDE) }.toSet()
        val chosen = systems.flatMap { system ->
            val text = gamelist(system).takeIf { it.isFile }?.readText().orEmpty()
            // With none chosen, it uses the first on its list.
            val emulator = label(text)?.let { names.find(FrontEnd.ESDE, system, it) ?: Emulator(null, emptyList(), it) } ?: names.default(FrontEnd.ESDE, system)
            listOfNotNull(emulator?.let { Chosen(system, null, it) }) + games.findAll(text).mapNotNull { game ->
                val own = tag(game.value, "altemulator")?.let { names.find(FrontEnd.ESDE, system, it) } ?: return@mapNotNull null
                tag(game.value, "path")?.let { Chosen(system, it.substringAfterLast('/'), own) }
            }
        }
        return Choices(null, systems, chosen) { system, file -> place(system, file)?.system }
    }

    private fun place(system: String, file: String) =
        roms.find(system, file.substringBeforeLast('.')).filter { it.system in names.systems(FrontEnd.ESDE) }.let { found -> found.firstOrNull { it.system == system } ?: found.firstOrNull() }

    /** New gamelists, saved in [drafts] for copying into place. */
    fun write(changes: List<EmulatorPlan>, drafts: File): List<CopyItem> = changes.groupBy { it.system }.map { (system, plans) ->
        val target = gamelist(system)
        var text = if (target.isFile) target.readText() else "<?xml version=\"1.0\"?>\n<gameList>\n</gameList>\n"
        plans.forEach { text = if (it.file == null) setSystem(text, it.to!!.id) else setGame(text, system, it.file, it.to!!.id) }
        val draft = File(drafts, "$system/gamelist.xml").apply { parentFile!!.mkdirs(); writeText(text) }
        CopyItem(ArtKind.ICON, draft, target, listOfNotNull(target.takeIf { it.exists() }))
    }

    private fun setSystem(text: String, id: String): String {
        val tag = "<alternativeEmulator>\n\t<label>${escape(id)}</label>\n</alternativeEmulator>"
        chosen.find(text)?.let { return text.replaceRange(it.range, tag) }
        val start = declaration.find(text)?.range?.last?.plus(1) ?: 0
        return text.substring(0, start) + "\n$tag" + text.substring(start).let { if (it.startsWith("\n") || it.startsWith("\r")) it else "\n$it" }
    }

    private fun setGame(text: String, system: String, file: String, id: String): String {
        val tag = "<altemulator>${escape(id)}</altemulator>"
        games.findAll(text).firstOrNull { tag(it.value, "path")?.substringAfterLast('/') == file }?.let { game ->
            val old = Regex("<altemulator>[^<]*</altemulator>|<altemulator ?/>").find(game.value)
            val new = if (old != null) game.value.replaceRange(old.range, tag) else game.value.removeSuffix("</game>").trimEnd() + "\n\t\t$tag\n\t</game>"
            return text.replaceRange(game.range, new)
        }
        val subfolder = place(system, file)?.subfolder.orEmpty().let { if (it.isEmpty()) "" else "$it/" }
        val entry = "\t<game>\n\t\t<path>${escape("./$subfolder$file")}</path>\n\t\t<name>${escape(file.substringBeforeLast('.'))}</name>\n\t\t$tag\n\t</game>\n</gameList>"
        val end = end.findAll(text).lastOrNull() ?: throw IOException("ES-DE's gamelist for $system couldn't be read")
        return text.replaceRange(end.range, if (end.value == "</gameList>") entry else "<gameList>\n$entry")
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun plain(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")

    private companion object {
        val chosen = Regex("<alternativeEmulator>\\s*<label>([^<]*)</label>\\s*</alternativeEmulator>")
        val games = Regex("<game>.*?</game>", RegexOption.DOT_MATCHES_ALL)
        val declaration = Regex("<\\?xml[^>]*\\?>")
        val end = Regex("</gameList>|<gameList ?/>")
    }
}
