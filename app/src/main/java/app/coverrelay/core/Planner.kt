package app.coverrelay.core

import java.io.File
import java.io.Serializable

/** Where each ROM really is. iiSU and ES-DE artwork has to mirror this. */
class RomIndex(private val byName: Map<Pair<String, String>, List<Location>>, val systems: Set<String>) : Serializable {
    private val names = byName.keys.map { it.second }.toSet()
    private val covered = systems.map(Systems::canonical).toSet()

    /**
     * Whether a game is definitely gone: this system's ROMs are here, but nothing has that name. Checks every system,
     * since an iiSU tab can read another system's ROM folder.
     */
    fun lacks(system: String, name: String) = Systems.canonical(system) in covered && name !in names
    fun find(system: String, name: String) = byName[Systems.canonical(system) to name].orEmpty()

    companion object {
        /** Never folders, so there's no need to ask, which is slow. ES-DE does have folders ending in .m3u and .cue. */
        private val fileExtensions = (
            "zip 7z rar iso chd cso rvz wbfs wad gcm gcz nkit ciso nsp xci nes fds sfc smc gb gbc gba nds 3ds cci cxi cia n64 z64 v64 " +
                "md gen smd 32x sms gg sg pce ngp ngc ws wsc a26 a78 lnx vb min pbp gdi bin img sub ccd mds mdf wux wua rpx " +
                "sav srm state dat txt xml json png jpg jpeg webp mp4 pdf pak pck mp3 ogg wav dll exe ini cfg db"
            ).split(" ").toSet()
        val EMPTY = RomIndex(emptyMap(), emptySet())

        /** [known] holds system names already in use, to tell system folders from folders that hold them. */
        fun scan(roots: List<File>, known: Collection<String> = emptyList(), progress: Progress = Progress()): RomIndex {
            val knownIds = known.map(Systems::canonical).toSet()
            fun File.isSystem() = Systems.canonical(name.trim()) in knownIds
            val found = LinkedHashSet<Location>()
            val systems = sortedSetOf<String>()
            fun visit(dir: File, system: String, subfolder: String, depth: Int, found: MutableSet<Location>) {
                val children = dir.listFiles()?.filter { !it.name.startsWith(".") }.orEmpty()
                progress.read(children.size)
                children.forEach { f ->
                    if (f.extension.lowercase() !in fileExtensions && f.isDirectory) {
                        found += Location(system, subfolder, f.name)
                        if (depth < 3) visit(f, system, if (subfolder.isEmpty()) f.name else "$subfolder/${f.name}", depth + 1, found)
                    } else {
                        found += Location(system, subfolder, f.nameWithoutExtension)
                    }
                }
            }
            fun folders(dir: File) = dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }.orEmpty()
            val folders = mutableListOf<File>()
            fun visitRoot(dir: File, depth: Int) {
                folders(dir).forEach {
                    if (depth < 2 && !it.isSystem() && folders(it).any { inner -> inner.isSystem() }) return@forEach visitRoot(it, depth + 1)
                    folders += it
                }
            }
            roots.forEach { visitRoot(it, 0) }
            folders.parallel(progress) { dir -> LinkedHashSet<Location>().also { visit(dir, dir.name.trim(), "", 0, it) } }.forEach { games ->
                games.firstOrNull()?.let { systems += it.system }
                found += games
            }
            return RomIndex(found.groupBy { Systems.canonical(it.system) to it.name }, systems)
        }
    }
}

object Planner {
    /** Every game in either front end. Most have nothing to copy, so their items are empty. */
    fun plan(from: Library, to: Library, roms: RomIndex, progress: Progress = Progress()): List<GamePlan> {
        val layout = Layout.of(to.frontEnd)
        val claimed = HashSet<String>()
        progress.total = from.games.size
        val plans = from.games.mapNotNull { game ->
            progress.read(1)
            progress.finishedOne()
            val at = locate(game, from, to, roms) ?: return@mapNotNull null
            val existing = to[at]
            val options = ArtKind.entries.filter { it in layout.kinds }.mapNotNull { kind ->
                val source = game.file(kind) ?: return@mapNotNull null
                val current = existing?.art?.get(kind).orEmpty()
                val keepAs = layout.keepAs(kind, current, existing?.series?.get(kind).orEmpty())
                // Cocoon remembers the exact filename, so new art takes the name of the art it replaces. Elsewhere only the type changes.
                val known = current.firstOrNull()?.let { if (layout.anyType) File(it.parentFile, "${it.nameWithoutExtension}.${source.copyExtension()}") else it }
                CopyItem(kind, source, known ?: layout.target(to.root, at, kind, source.copyExtension()), current, keepAs, layout.anyType)
            }
            val items = options.filter { (kind, _, _, current) ->
                current.isEmpty() &&
                    // Two source games can land on one slot (the same title under sfc and snes). First one wins.
                    claimed.add("$kind/${at.system}/${at.subfolder}/${at.name}".lowercase())
            }
            if (game.isFolder && items.isEmpty()) null else GamePlan(game, at, existing, items, options)
        }.groupBy { it.id }.values.map { same ->
            // Two source games can share one target. They make one entry.
            val items = same.flatMap { it.items }
            (same.firstOrNull { it.items.isNotEmpty() } ?: same[0])
                .copy(items = items, options = (items + same.flatMap { it.options }).distinctBy { it.kind }.sortedBy { it.kind })
        }
        val covered = plans.map { Systems.canonical(it.target.system) to it.target.name }.toSet()
        val others = to.games.filter { game ->
            val at = game.location
            !game.isFolder && (Systems.canonical(at.system) to at.name) !in covered && !roms.lacks(at.system, at.name)
        }.map { GamePlan(GameArt(it.location, emptyMap()), it.location, it, emptyList()) }
        return (plans + others).sortedWith(compareBy({ it.target.system }, { it.target.name.lowercase() }))
    }

    private fun locate(game: GameArt, from: Library, to: Library, roms: RomIndex): Location? {
        val at = game.location
        // Art for a game that isn't here any more would only clutter the other front end.
        if (roms.lacks(at.system, at.name)) return null
        if (to.frontEnd == FrontEnd.COCOON) {
            return if (game.isFolder) null else Location(Systems.canonical(at.system), "", at.name)
        }
        fun List<Location>.best() = firstOrNull { it == at } ?: firstOrNull { it.system == at.system } ?: firstOrNull()
        val rom = roms.find(at.system, at.name).best()
        val existing = to.named(at.system, at.name).map { it.location }.best()
        if (to.frontEnd == FrontEnd.RETROHRAI) {
            return if (game.isFolder) null else Location(RetroHraiLayout.system((rom ?: existing ?: at).system), "", at.name)
        }
        if (to.frontEnd == FrontEnd.NEOSTATION) {
            if (game.isFolder) return null
            val id = Systems.canonical((rom ?: at).system)
            val own = NeoStationLayout.system(id)
            // It can have two folders for one console, such as fc and nes. Use the one it has, and its usual name if it has neither.
            val system = to.systems.firstOrNull { it == own } ?: to.systems.firstOrNull { Systems.canonical(it) == id } ?: own
            return existing ?: Location(system, "", at.name)
        }
        // iiSU keeps using a game's existing art folder, even after its ROM moves. ES-DE always follows the ROM.
        (if (to.frontEnd == FrontEnd.IISU) existing ?: rom else rom ?: existing)?.let { return it }
        if (from.frontEnd != FrontEnd.COCOON && from.frontEnd != FrontEnd.RETROHRAI && from.frontEnd != FrontEnd.NEOSTATION) return at
        // They have their own names for systems, such as "genesis". Use whatever this device calls that folder.
        val id = Systems.canonical(at.system)
        val sameConsole = (roms.systems + to.systems).filter { Systems.canonical(it) == id }
        return at.copy(system = sameConsole.firstOrNull { it == at.system } ?: sameConsole.firstOrNull() ?: id)
    }
}
