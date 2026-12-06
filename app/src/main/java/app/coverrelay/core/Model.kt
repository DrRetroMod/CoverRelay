package app.coverrelay.core

import java.io.File
import java.io.Serializable

enum class FrontEnd(val label: String) { IISU("iiSU"), COCOON("Cocoon"), ESDE("ES-DE"), RETROHRAI("RetroHrai!"), NEOSTATION("NeoStation") }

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
    /** iiSU can have several heroes and screenshots. Where it does, one file for each, in order. */
    val series: Map<ArtKind, List<File>> = emptyMap(),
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

/**
 * One image to copy. [replaces] holds the files it takes the place of, empty when filling a gap. They're backed up,
 * unless [keepAs] gives each a new name, which keeps it in use after the new image.
 * An image can be there as both a .jpg and a .png, with no telling which the front end uses, so both are replaced.
 * With [anyType], the front end takes whichever type is there, so one image in its own type replaces them all.
 */
data class CopyItem(
    val kind: ArtKind, val source: File, val target: File, val replaces: List<File>,
    val keepAs: List<File> = emptyList(), val anyType: Boolean = false,
) {
    /** A PNG that has to take a JPG's name. */
    val hidesPng get() = !anyType && source.copyExtension() == "png" && replaces.any { it.copyExtension() != "png" }
    val targets get() = if (anyType) listOf(target) else replaces.ifEmpty { listOf(target) }
    fun from(other: File) =
        copy(source = other, target = if (anyType || replaces.isEmpty()) File(target.path.removeSuffix(target.extension) + other.copyExtension()) else target)
}

/** What the image really is. Cocoon keeps see-through art as a PNG even when it's called .jpg. */
fun File.trueExtension() = runCatching { imageType() }.getOrNull() ?: copyExtension()

/** Named after what the image really is, unless it has to keep the name of the art it replaces. Reads the image, so it waits until copying. */
fun CopyItem.named() = if (anyType || replaces.isEmpty()) copy(target = File(target.parentFile, "${target.nameWithoutExtension}.${source.trueExtension()}")) else this

fun File.copyExtension() = extension.lowercase().let { if (it == "jpeg") "jpg" else it }

data class GamePlan(
    val source: GameArt,
    val target: Location,
    val existing: GameArt?,
    /** What the other front end is missing. */
    val items: List<CopyItem>,
    /** Everything that could be copied, including over art that's already there. */
    val options: List<CopyItem> = items,
) {
    val id: String get() = "${target.system}/${target.subfolder}/${target.name}"

    /**
     * Whether this picture is already there, so copying it would change nothing. Where any type would do, a .jpg
     * never counts as the same as a .png, and a .jpeg never counts, because ES-DE doesn't read those.
     */
    fun has(kind: ArtKind, source: File, twins: Twins, anyType: Boolean = options.any { it.kind == kind && it.anyType }): Boolean {
        val type = if (anyType) source.trueExtension() else ""
        fun File.willDo() = !anyType || extension.lowercase().let { it == "png" || (it != "jpeg" && type != "png") }
        // Only the first of several is replaced, so one further along counts whatever its type.
        existing?.series?.get(kind)?.let { series -> return series.withIndex().any { (n, file) -> (n > 0 || file.willDo()) && twins.same(source, file) } }
        val now = existing?.art?.get(kind).orEmpty()
        return now.isNotEmpty() && now.all { it.willDo() && twins.same(source, it) }
    }
}
