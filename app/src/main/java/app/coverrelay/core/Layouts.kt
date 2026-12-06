package app.coverrelay.core

import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.Collectors

private val imageExtensions = setOf("png", "jpg", "jpeg", "webp")
private val syncConflict = Regex("\\.sync-conflict-\\d{8}-\\d{6}-[A-Z0-9]+")

private fun File.children(): List<File> = listFiles()?.filter { !it.name.startsWith(".") }.orEmpty()

/** Cocoon's unfinished downloads, and extra heroes from older conversion scripts, which Cocoon doesn't read. */
private val leftover = Regex("__(tmp|hero)_\\d+$")

private fun File.isImage() = extension.lowercase() in imageExtensions

/** Asking Android about a file is slow, so [quick] goes by names alone and may include an empty file. */
private fun File.isArtwork(quick: Boolean) = isImage() &&
    !syncConflict.containsMatchIn(name) && !leftover.containsMatchIn(nameWithoutExtension) && (quick || length() > 0)

/** Reads several folders at once. Most of the time goes on waiting for storage. */
internal fun <T, R> List<T>.parallel(progress: Progress = Progress(), read: (T) -> R): List<R> {
    progress.total = size
    return parallelStream().map { item -> read(item).also { progress.finishedOne() } }.collect(Collectors.toList())
}

private fun List<File>.newestFirst() = sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it.name })

sealed interface Pick {
    data class Found(val root: File) : Pick
    data class Empty(val root: File) : Pick
    data class Belongs(val frontEnd: FrontEnd) : Pick
    data object Wrong : Pick
}

/** How one front end arranges artwork on disk. */
sealed class Layout(val frontEnd: FrontEnd) {
    abstract val kinds: Set<ArtKind>

    /** Whether art is found by the game's name alone, so a .png can take the place of a .jpg. */
    open val anyType = false

    /** Turns a folder the user (or auto-detect) picked into the folder holding the system folders. */
    abstract fun resolveRoot(picked: File): File?
    protected abstract fun systems(root: File): List<File>
    protected abstract fun scanSystem(folder: File, quick: Boolean, progress: Progress): List<GameArt>

    fun scan(root: File, progress: Progress = Progress()) =
        Library(frontEnd, root, systems(root).parallel(progress) { scanSystem(it, quick = false, progress) }.flatten())

    /** How many games have art. [soFar] hears the running total, from several threads. */
    fun count(root: File, soFar: (Int) -> Unit): Int {
        val total = AtomicInteger()
        systems(root).parallel { folder -> soFar(total.addAndGet(scanSystem(folder, quick = true, Progress()).count { !it.isFolder })) }
        return total.get()
    }

    /** New names for [old] art, so it stays in use behind a new image. Empty if this front end has one image of this kind. */
    open fun keepAs(kind: ArtKind, old: List<File>, series: List<File>): List<File> = emptyList()

    /** [extension] is lower case. */
    abstract fun target(root: File, location: Location, kind: ArtKind, extension: String): File

    /** What picking [picked] by hand means. */
    open fun check(picked: File): Pick {
        val root = resolveRoot(picked)
        val media = root ?: File(picked, "downloaded_media").takeIf { it.isDirectory } ?: picked
        val other = listOf(CocoonLayout, EsdeLayout, NeoStationLayout).firstOrNull { it != this && it.owns(media) }
        return when {
            // Before ES-DE, which has most of the same folder names.
            this != IisuLayout && RetroHraiLayout.owns(picked) -> Pick.Belongs(FrontEnd.RETROHRAI)
            other != null && (this as? TypedLayout)?.owns(media) != true -> Pick.Belongs(other.frontEnd)
            root != null -> Pick.Found(root)
            // Cocoon and ES-DE let people name this folder, and it stays empty until there's art.
            this is TypedLayout -> Pick.Empty(File(picked, "downloaded_media"))
            else -> Pick.Wrong
        }
    }

    companion object {
        fun of(frontEnd: FrontEnd): Layout = when (frontEnd) {
            FrontEnd.IISU -> IisuLayout
            FrontEnd.COCOON -> CocoonLayout
            FrontEnd.ESDE -> EsdeLayout
            FrontEnd.RETROHRAI -> RetroHraiLayout
            FrontEnd.NEOSTATION -> NeoStationLayout
        }
    }
}

/** <root>/<system>/<subfolder>/<rom>/icon.png, title.png, hero_1.png, slide_1.png */
object IisuLayout : Layout(FrontEnd.IISU) {
    override val anyType = true

    private val names = mapOf(
        ArtKind.ICON to Regex("icon"),
        ArtKind.LOGO to Regex("title"),
        ArtKind.HERO to Regex("hero_(\\d+)"),
        ArtKind.SCREENSHOT to Regex("slide_(\\d+)"),
    )
    override val kinds = names.keys

    override fun resolveRoot(picked: File): File? {
        val tail = listOf("iiSULauncher", "assets", "media", "roms", "consoles")
        if (picked.name == "consoles") return picked
        // The picked folder may sit anywhere along .../iiSULauncher/assets/media/roms/consoles.
        val options = tail.indices.map { i -> File(picked, tail.drop(i).joinToString("/")) }
        options.firstOrNull { it.isDirectory }?.let { return it }
        return if (picked.name == "iiSULauncher") options[1] else null
    }

    override fun systems(root: File) = root.children().filter { it.isDirectory }

    override fun scanSystem(folder: File, quick: Boolean, progress: Progress): List<GameArt> {
        val games = mutableListOf<GameArt>()
        fun visit(dir: File, system: String, subfolder: String, depth: Int) {
            val children = dir.children()
            progress.read(children.size)
            val before = games.size
            if (depth < 4) {
                val inner = if (depth == 0) "" else if (subfolder.isEmpty()) dir.name else "$subfolder/${dir.name}"
                children.filter { !it.isImage() }.forEach { visit(it, system, inner, depth + 1) }
            }
            if (depth == 0) return
            val numbered = artIn(children, quick)
            if (numbered.isEmpty()) return
            // The first in the sequence maps to the other front ends' single slot.
            val art = numbered.mapValues { it.value.first() }
            val series = numbered.filterValues { it.size > 1 }.mapValues { it.value.map { files -> files.first() } }
            // A multi-disc game has its discs inside, named after it. Anything else with games inside is a grouping folder.
            val inside = games.drop(before)
            val isFolder = inside.isNotEmpty() && inside.none { it.location.name.startsWith(dir.name) }
            games += GameArt(Location(system, subfolder, dir.name), art, isFolder, series)
        }
        visit(folder, folder.name, "", 0)
        return games
    }

    private fun artIn(files: List<File>, quick: Boolean): Map<ArtKind, List<List<File>>> {
        val images = files.filter { it.isArtwork(quick) }
        return names.mapNotNull { (kind, pattern) ->
            images.mapNotNull { f -> pattern.matchEntire(f.nameWithoutExtension)?.let { f to (it.groupValues.getOrNull(1)?.toIntOrNull() ?: 0) } }
                .groupBy({ it.second }, { it.first })
                .toSortedMap().values.map { it.newestFirst() }.takeIf { it.isNotEmpty() }?.let { kind to it }
        }.toMap()
    }

    override fun keepAs(kind: ArtKind, old: List<File>, series: List<File>): List<File> {
        val pattern = names.getValue(kind)
        val last = (old + series).mapNotNull { pattern.matchEntire(it.nameWithoutExtension)?.groupValues?.getOrNull(1)?.toIntOrNull() }.maxOrNull() ?: return emptyList()
        return old.map { File(it.parentFile, "${it.name.substringBefore('_')}_${last + 1}.${it.extension}") }
    }

    override fun target(root: File, location: Location, kind: ArtKind, extension: String): File {
        val name = when (kind) {
            ArtKind.ICON -> "icon"
            ArtKind.LOGO -> "title"
            ArtKind.HERO -> "hero_1"
            ArtKind.SCREENSHOT -> "slide_1"
            ArtKind.TITLE_SCREEN -> error("iiSU has no title screen slot")
        }
        return File(root, location.path(location.system) + "/$name.$extension")
    }
}

private fun Location.path(prefix: String) = listOf(prefix, subfolder, name).filter { it.isNotEmpty() }.joinToString("/")

/** <root>/<system>/<type>/<subfolder>/<rom>.png, the shape Cocoon and ES-DE share. */
sealed class TypedLayout(frontEnd: FrontEnd, private val folders: Map<ArtKind, String>) : Layout(frontEnd) {
    override val kinds = folders.keys
    protected abstract val subfolders: Boolean
    protected abstract fun isSystem(folder: String): Boolean

    override fun resolveRoot(picked: File): File? {
        if (picked.name == "downloaded_media") return picked
        val inner = File(picked, "downloaded_media")
        if (inner.isDirectory) return inner
        // A media folder under another name, which ES-DE allows.
        return if (owns(picked)) picked else inner.takeIf { picked.name.equals(defaultFolder, ignoreCase = true) }
    }

    abstract val defaultFolder: String

    /** Whether this media folder has this front end's own type folders in it. */
    open fun owns(media: File) = media.children().any { system -> folders.values.any { File(system, it).isDirectory } }

    override fun systems(root: File) = root.children().filter { isSystem(it.name) && it.isDirectory }

    override fun scanSystem(folder: File, quick: Boolean, progress: Progress): List<GameArt> {
        val games = LinkedHashMap<Location, MutableMap<ArtKind, MutableList<File>>>()
        folders.forEach { (kind, type) ->
            fun visit(dir: File, subfolder: String) {
                val children = dir.children()
                progress.read(children.size)
                children.forEach { f ->
                    if (f.isArtwork(quick)) {
                        games.getOrPut(Location(folder.name, subfolder, f.nameWithoutExtension)) { mutableMapOf() }
                            .getOrPut(kind) { mutableListOf() } += f
                    } else if (subfolders && !f.isImage()) {
                        visit(f, if (subfolder.isEmpty()) f.name else "$subfolder/${f.name}")
                    }
                }
            }
            visit(File(folder, type), "")
        }
        return games.map { (at, art) -> GameArt(at, art.mapValues { it.value.newestFirst() }) }
    }

    override fun target(root: File, location: Location, kind: ArtKind, extension: String) =
        File(root, location.path("${location.system}/${folders.getValue(kind)}") + ".$extension")
}

object CocoonLayout : TypedLayout(
    FrontEnd.COCOON,
    mapOf(
        ArtKind.ICON to "icon", ArtKind.LOGO to "logo", ArtKind.HERO to "hero",
        ArtKind.SCREENSHOT to "screenshot_gameplay", ArtKind.TITLE_SCREEN to "screenshot_title",
    ),
) {
    override val defaultFolder = "Cocoon"
    override val subfolders = false

    // Cocoon only reads its own platform ids; "folders" holds art for Home folders, not games.
    override fun isSystem(folder: String) = folder != "folders" && Systems.canonical(folder) == folder
}

object EsdeLayout : TypedLayout(
    FrontEnd.ESDE,
    mapOf(
        ArtKind.ICON to "covers", ArtKind.LOGO to "marquees", ArtKind.HERO to "fanart",
        ArtKind.SCREENSHOT to "screenshots", ArtKind.TITLE_SCREEN to "titlescreens",
    ),
) {
    override val defaultFolder = "ES-DE"

    // Its gamelists don't mention images. It looks for <game>.png, then .jpg, then .webp.
    override val anyType = true
    override val subfolders = true
    override fun isSystem(folder: String) = folder != "CLEANUP"

    // NeoStation also has a screenshots folder, but ES-DE has none of its box2d, wheels or fanarts.
    override fun owns(media: File) = super.owns(media) && !NeoStationLayout.owns(media)
}

/**
 * <root>/<system>/<type>/<rom>.png, like Cocoon and ES-DE but with NeoStation's own names. It keeps videos there too, which
 * aren't art. Its own folder is inside Android/data, which Android closes to other apps, so people usually choose another.
 */
object NeoStationLayout : TypedLayout(
    FrontEnd.NEOSTATION,
    mapOf(ArtKind.ICON to "box2d", ArtKind.LOGO to "wheels", ArtKind.HERO to "fanarts", ArtKind.SCREENSHOT to "screenshots"),
) {
    override val defaultFolder = "NeoStation"
    override val subfolders = false
    override fun isSystem(folder: String) = true

    /** Where its art is on a phone where apps can open it. */
    const val DEFAULT = "Android/data/com.neogamelab.neostation/files/user-data/media"

    /** Only NeoStation has these. ES-DE has screenshots too. */
    private val own = listOf("box2d", "wheels", "fanarts")
    override fun owns(media: File) = media.children().any { system -> own.any { File(system, it).isDirectory } }

    /** The media folder inside what was picked: the folder itself, its data folder, or the app's folder. */
    override fun resolveRoot(picked: File): File? =
        listOf("", "media", "user-data/media", "files/user-data/media").map { if (it.isEmpty()) picked else File(picked, it) }.firstOrNull { it.isDirectory && owns(it) }

    override fun check(picked: File): Pick {
        resolveRoot(picked)?.let { return Pick.Found(it) }
        if (RetroHraiLayout.owns(picked)) return Pick.Belongs(FrontEnd.RETROHRAI)
        val media = File(picked, "downloaded_media").takeIf { it.isDirectory } ?: picked
        listOf(CocoonLayout, EsdeLayout).firstOrNull { it.owns(media) }?.let { return Pick.Belongs(it.frontEnd) }
        // Its data folder holds media, systems and themes, so art goes in media.
        return Pick.Empty(if (picked.name == "media") picked else File(picked, "media"))
    }

    /** What it calls a console. */
    fun system(id: String) = when (id) {
        "genesis" -> "md"
        "mastersystem" -> "sms"
        "atari2600" -> "2600"
        "atari7800" -> "7800"
        "colecovision" -> "cv"
        "dreamcast" -> "dc"
        "nds" -> "ds"
        "gamegear" -> "gg"
        "intellivision" -> "intv"
        "segacd" -> "mcd"
        "pokemini" -> "mini"
        "saturn" -> "sat"
        "psx" -> "ps1"
        "virtualboy" -> "vb"
        "psvita" -> "vita"
        "supervision" -> "wsv"
        "sega32x" -> "32x"
        "n3ds" -> "3ds"
        else -> id
    }

    /** Where it keeps art in a folder that can be read, if it's there and has any. */
    fun find(volumes: List<File>): File? {
        volumes.map { File(it, DEFAULT) }.firstOrNull { it.isDirectory && owns(it) }?.let { return it }
        // Otherwise a folder people chose for it, one level in or two, as with Cocoon.
        val folders = volumes.flatMap { it.listFiles()?.filter { f -> f.isDirectory && f.name != "Android" }.orEmpty() }
        return (folders + folders.flatMap { it.listFiles()?.filter(File::isDirectory).orEmpty() })
            .mapNotNull { f -> listOf(f, File(f, "media")).firstOrNull { it.isDirectory && owns(it) } }
            .maxByOrNull { it.listFiles()?.maxOfOrNull { c -> c.lastModified() } ?: 0 }
    }
}

/**
 * <root>/<system>/<type>/<rom>_logo_0.png, with ROM subfolders left out. Its database remembers exact filenames, and
 * Refresh ROMs adds new files that are numbered like its own.
 */
object RetroHraiLayout : Layout(FrontEnd.RETROHRAI) {
    /** The folder for each kind, and how its files end. */
    private val folders = mapOf(
        ArtKind.ICON to ("covers" to "cover"), ArtKind.LOGO to ("logos" to "logo"),
        ArtKind.HERO to ("fanart" to "fanart"), ArtKind.SCREENSHOT to ("screenshots" to "ss"),
    )
    /** Art people add themselves has "usr" in its name. */
    private val endings = folders.mapValues { (_, names) -> Regex("(.+?)_(usr_[a-z]+|${names.second})_(\\d+)") }
    override val kinds = folders.keys

    override fun resolveRoot(picked: File) = if (picked.name == "media") picked else File(picked, "media").takeIf { it.isDirectory }

    private fun holdsArt(media: File) = media.children().any { system -> folders.values.any { File(system, it.first).isDirectory } }

    /** Whether this is certainly RetroHrai!'s folder and not ES-DE's. */
    fun owns(picked: File) = resolveRoot(picked)?.children().orEmpty().any { File(it, "logos").isDirectory }

    override fun check(picked: File): Pick {
        val root = resolveRoot(picked)
        if (root != null && holdsArt(root)) return Pick.Found(root)
        val media = File(picked, "downloaded_media").takeIf { it.isDirectory } ?: picked
        val other = listOf(CocoonLayout, EsdeLayout, NeoStationLayout).firstOrNull { it.owns(media) }
        return if (other != null) Pick.Belongs(other.frontEnd) else Pick.Empty(root ?: File(picked, "media"))
    }

    /** What it calls a ROM folder's system. */
    fun system(folder: String): String {
        if (folder.lowercase() in setOf("pcengine", "pce")) return "pcengine"
        return when (val id = Systems.canonical(folder)) {
            "n3ds" -> "3ds"
            "mastersystem" -> "master"
            "psvita" -> "vita"
            "atarilynx" -> "lynx"
            "atarijaguar" -> "jaguar"
            "atarijaguarcd" -> "jaguarcd"
            "sg-1000" -> "sg1000"
            "tg-cd" -> "tgcd"
            "colecovision" -> "coleco"
            "wonderswan" -> "ws"
            "wonderswancolor" -> "wsc"
            "gameandwatch" -> "gw"
            "amstradcpc" -> "cpc"
            "apple2" -> "appleii"
            "adobeflash" -> "flash"
            "cdimono1" -> "cdi"
            else -> id
        }
    }

    override fun systems(root: File) = root.children().filter { it.isDirectory }

    override fun scanSystem(folder: File, quick: Boolean, progress: Progress): List<GameArt> {
        val games = LinkedHashMap<String, MutableMap<ArtKind, List<List<File>>>>()
        folders.forEach { (kind, names) ->
            val images = File(folder, names.first).children().also { progress.read(it.size) }.filter { it.isArtwork(quick) }
            images.groupBy { endings.getValue(kind).matchEntire(it.nameWithoutExtension)?.groupValues?.get(1) ?: it.nameWithoutExtension }.forEach { (game, files) ->
                // People's own art first, then in order.
                val sorted = files.sortedWith(compareBy({ "_usr_" !in it.name.removePrefix(game) }, { it.nameWithoutExtension.length }, { it.name }))
                // A game shows one cover, and which is only in its database, so a new one replaces them all.
                games.getOrPut(game) { mutableMapOf() }[kind] = if (kind == ArtKind.ICON) listOf(sorted) else sorted.groupBy { it.nameWithoutExtension }.values.toList()
            }
        }
        return games.map { (name, art) ->
            GameArt(
                Location(folder.name, "", name), art.mapValues { it.value.first() },
                series = art.filterValues { it.size > 1 }.mapValues { it.value.map { files -> files.first() } },
            )
        }
    }

    override fun target(root: File, location: Location, kind: ArtKind, extension: String): File {
        val (folder, ending) = folders.getValue(kind)
        // It only adds a new cover to a game it already knows if the cover is named like one of people's own.
        return File(root, "${location.system}/$folder/${location.name}_${if (kind == ArtKind.ICON) "usr_cover" else ending}_0.$extension")
    }
}
