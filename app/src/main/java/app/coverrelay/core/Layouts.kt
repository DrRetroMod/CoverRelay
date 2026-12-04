package app.coverrelay.core

import java.io.File

private val imageExtensions = setOf("png", "jpg", "jpeg", "webp")
private val syncConflict = Regex("\\.sync-conflict-\\d{8}-\\d{6}-[A-Z0-9]+")

private fun File.children(): List<File> = listFiles()?.filter { !it.name.startsWith(".") }.orEmpty()

/** Cocoon's unfinished downloads, and extra heroes from older conversion scripts, which Cocoon doesn't read. */
private val leftover = Regex("__(tmp|hero)_\\d+$")

private fun File.isArtwork() = extension.lowercase() in imageExtensions &&
    !syncConflict.containsMatchIn(name) && !leftover.containsMatchIn(nameWithoutExtension) && isFile && length() > 0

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

    /** Turns a folder the user (or auto-detect) picked into the folder holding the system folders. */
    abstract fun resolveRoot(picked: File): File?
    abstract fun scan(root: File): Library

    /** [extension] is lower case. */
    abstract fun target(root: File, location: Location, kind: ArtKind, extension: String): File

    /** What picking [picked] by hand means. */
    fun check(picked: File): Pick {
        val root = resolveRoot(picked)
        val media = root ?: File(picked, "downloaded_media").takeIf { it.isDirectory } ?: picked
        val other = listOf(CocoonLayout, EsdeLayout).firstOrNull { it != this && it.owns(media) }
        return when {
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
        }
    }
}

/** <root>/<system>/<subfolder>/<rom>/icon.png, title.png, hero_1.png, slide_1.png */
object IisuLayout : Layout(FrontEnd.IISU) {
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

    override fun scan(root: File): Library {
        val games = mutableListOf<GameArt>()
        fun visit(dir: File, system: String, subfolder: String, depth: Int) {
            val children = dir.children()
            val before = games.size
            if (depth < 4) {
                val inner = if (depth == 0) "" else if (subfolder.isEmpty()) dir.name else "$subfolder/${dir.name}"
                children.filter { it.isDirectory }.forEach { visit(it, system, inner, depth + 1) }
            }
            if (depth == 0) return
            val art = artIn(children)
            if (art.isEmpty()) return
            // A multi-disc game has its discs inside, named after it. Anything else with games inside is a grouping folder.
            val inside = games.drop(before)
            val isFolder = inside.isNotEmpty() && inside.none { it.location.name.startsWith(dir.name) }
            games += GameArt(Location(system, subfolder, dir.name), art, isFolder)
        }
        root.children().filter { it.isDirectory }.forEach { visit(it, it.name, "", 0) }
        return Library(frontEnd, root, games)
    }

    private fun artIn(files: List<File>): Map<ArtKind, List<File>> {
        val images = files.filter { it.isArtwork() }
        return names.mapNotNull { (kind, pattern) ->
            // Numbered art: only the first in the sequence maps to the other front ends' single slot.
            images.mapNotNull { f -> pattern.matchEntire(f.nameWithoutExtension)?.let { f to (it.groupValues.getOrNull(1)?.toIntOrNull() ?: 0) } }
                .groupBy({ it.second }, { it.first })
                .minByOrNull { it.key }
                ?.let { kind to it.value.newestFirst() }
        }.toMap()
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
    fun owns(media: File) = media.children().any { system -> folders.values.any { File(system, it).isDirectory } }

    override fun scan(root: File): Library {
        val games = LinkedHashMap<Location, MutableMap<ArtKind, MutableList<File>>>()
        root.children().filter { it.isDirectory && isSystem(it.name) }.forEach { system ->
            folders.forEach { (kind, folder) ->
                fun visit(dir: File, subfolder: String) {
                    dir.children().forEach { f ->
                        if (f.isArtwork()) {
                            games.getOrPut(Location(system.name, subfolder, f.nameWithoutExtension)) { mutableMapOf() }
                                .getOrPut(kind) { mutableListOf() } += f
                        } else if (subfolders && f.isDirectory) {
                            visit(f, if (subfolder.isEmpty()) f.name else "$subfolder/${f.name}")
                        }
                    }
                }
                visit(File(system, folder), "")
            }
        }
        return Library(frontEnd, root, games.map { (at, art) -> GameArt(at, art.mapValues { it.value.newestFirst() }) })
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
    override val subfolders = true
    override fun isSystem(folder: String) = folder != "CLEANUP"
}
