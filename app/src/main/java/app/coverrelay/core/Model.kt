package app.coverrelay.core

import java.io.File
import java.io.Serializable

enum class FrontEnd(val label: String) { IISU("iiSU"), COCOON("Cocoon"), ESDE("ES-DE") }

enum class ArtKind(val label: String) {
    ICON("Icon"), LOGO("Logo"), HERO("Hero"), SCREENSHOT("Screenshot"), TITLE_SCREEN("Title screen")
}

/** Where a game's artwork lives: the system folder, any ROM subfolder, and the ROM name without extension. */
data class Location(val system: String, val subfolder: String, val name: String) : Serializable

/**
 * One game's artwork in one front end.
 * [art] lists every file filling a slot (say icon.png and icon.jpg), most recently changed first.
 */
data class GameArt(
    val location: Location,
    val art: Map<ArtKind, List<File>>,
    /** True for a folder that groups games rather than being one. */
    val isFolder: Boolean = false,
) : Serializable {
    fun file(kind: ArtKind): File? = art[kind]?.firstOrNull()
}

data class Library(val frontEnd: FrontEnd, val root: File, val games: List<GameArt>) : Serializable {
    private val byLocation = games.associateBy { it.location }
    private val byName = games.groupBy { Systems.canonical(it.location.system) to it.location.name }
    val systems: List<String> = games.map { it.location.system }.distinct().sorted()

    operator fun get(location: Location) = byLocation[location]
    fun named(system: String, name: String) = byName[Systems.canonical(system) to name].orEmpty()
}

/** One image to copy. [replaces] holds the files it takes the place of, empty when filling a gap. */
data class CopyItem(val kind: ArtKind, val source: File, val target: File, val replaces: List<File>)

data class GamePlan(
    val source: GameArt,
    val target: Location,
    val existing: GameArt?,
    val items: List<CopyItem>,
) {
    val id: String get() = "${target.system}/${target.subfolder}/${target.name}"
}
