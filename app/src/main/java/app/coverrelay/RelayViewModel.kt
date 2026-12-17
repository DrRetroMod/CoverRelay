package app.coverrelay

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.coverrelay.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat

sealed interface Overlay {
    data object Confirm : Overlay
    data class Copying(val done: Int, val total: Int) : Overlay
    /** [cocoon] offers the steps for art Cocoon doesn't show, and [unfinished] means they're needed. */
    data class Message(val title: String, val body: String, val undo: File? = null, val cocoon: Boolean = false, val unfinished: Boolean = false) : Overlay
    /** [made] is when Cocoon last made a backup. */
    data class CocoonArt(val made: String?) : Overlay
    data object Compare : Overlay
    data object Route : Overlay
    data object Systems : Overlay
    data object Options : Overlay
    /** Offers an update that has been downloaded. */
    data object Update : Overlay
    /** Asks whether to add missing art or replace it too. */
    data class Select(val kinds: Set<ArtKind>) : Overlay
    /** For a game with several images of one kind. */
    data class Choose(val game: GamePlan, val kind: ArtKind) : Overlay
    data object History : Overlay
    data class Undo(val run: File, val label: String) : Overlay
    /** [keep] newest copies stay. */
    data class DeleteBackups(val keep: Int) : Overlay
    /** Chooses where a front end's art is, or with [backups] where iiSU saves its backups. */
    data class Browse(val frontEnd: FrontEnd, val dir: File?, val backups: Boolean = false) : Overlay
    /** [plans] is null while they're being read. [made] says how recent the backups they came from are. */
    data class Emulators(val plans: List<EmulatorPlan>? = null, val picks: Set<EmulatorPlan> = emptySet(), val made: String = "", val unlisted: List<Known> = emptyList(), val changed: Set<Chosen> = emptySet()) : Overlay
    /** Chooses an emulator by hand, then goes back to [list]. */
    data class ChooseEmulator(val list: Emulators, val plan: EmulatorPlan, val options: List<Pair<Known, Boolean>>) : Overlay
    data class StartHere(val frontEnd: FrontEnd, val dir: File, val root: File) : Overlay
}

/** Null means no game, or every system. */
data class Place(val game: Location?, val system: String?)

data class UiState(
    val access: Boolean = false,
    /** False until the first-run setup is finished. */
    val ready: Boolean = false,
    val from: FrontEnd = FrontEnd.IISU,
    val to: FrontEnd = FrontEnd.COCOON,
    val roots: Map<FrontEnd, File> = emptyMap(),
    /** Front ends whose folder was chosen by hand. */
    val picked: Set<FrontEnd> = emptySet(),
    /** How many games have art in each front end. Only counted during setup. */
    val counts: Map<FrontEnd, Int> = emptyMap(),
    /** Front ends setup is still finding or counting. */
    val looking: Set<FrontEnd> = emptySet(),
    /** Reading storage, perhaps while showing what was there last time. */
    val reading: Boolean = false,
    /** How many times storage has been read, so pictures on screen know to look at their files again. */
    val reads: Int = 0,
    val steps: List<Step> = emptyList(),
    val matching: Step? = null,
    val games: List<GamePlan> = emptyList(),
    /** Off leaves only games with something to copy. */
    val showAll: Boolean = true,
    val everySystem: Boolean = false,
    val pickedSystem: String? = null,
    /** The images ticked for each game, by its id. They stay ticked while another system is on screen. */
    val picks: Map<String, Set<ArtKind>> = emptyMap(),
    /** Which hero or screenshot to use, for games with several. */
    val choices: Map<String, Map<ArtKind, File>> = emptyMap(),
    /** How many copies to keep backups of. 0 keeps them all. */
    val keepCopies: Int = 0,
    val backups: Backups = Backups(),
    /** How many emulators have changed in the front end they're copied from since they last were. */
    val newEmulators: Int = 0,
    val focused: String? = null,
    /** The game and system to go back to once a new From or To has been matched. */
    val place: Place? = null,
    /** Save PNGs as .png in Cocoon, even over a .jpg. It can't show them until a backup is restored. */
    val keepPng: Boolean = false,
    val overlay: Overlay? = null,
    val dual: Boolean = false,
    /** What happened when the second screen was opened. */
    val screenNote: String = "",
    val useSecond: Boolean = true,
    /** Controls on the second screen, artwork on the first. */
    val controlsOnSecond: Boolean = true,
) {
    val plan = if (showAll) games else games.filter { it.items.isNotEmpty() || it.id in picks }
    val systems = plan.groupingBy { it.target.system }.eachCount()
    /** Null means every system. */
    val system = if (everySystem) null else pickedSystem?.takeIf { it in systems } ?: systems.keys.firstOrNull()
    val visible = if (system == null) plan else plan.filter { it.target.system == system }
    val game = visible.firstOrNull { it.id == focused } ?: visible.firstOrNull()
    val chosen = games.filter { it.id in picks && ticked(it).isNotEmpty() }
    val items = chosen.flatMap { ticked(it) }
    val availableKinds = ArtKind.entries.filter { it in Layout.of(from).kinds && it in Layout.of(to).kinds }
    /** Whether a kind is ticked in the games on screen. A kind with nothing to copy is left out. */
    val columns: Map<ArtKind, Boolean> = availableKinds.filter { kind -> visible.any { game -> game.options.any { it.kind == kind } } }.associateWith { isOn(setOf(it)) }
    val allTicked = isFull(availableKinds.toSet())

    /** The images of these kinds that could be copied for the games on screen: only missing ones, or all of them. */
    fun copyable(kinds: Set<ArtKind>, replace: Boolean): Map<String, Set<ArtKind>> = visible.associate { game ->
        game.id to (if (replace) game.options else game.items).map { it.kind }.filter { it in kinds }.toSet()
    }.filterValues { it.isNotEmpty() }

    /** On when everything missing is ticked. With nothing missing, when everything there is would be replaced. */
    private fun isOn(kinds: Set<ArtKind>) = allPicked(copyable(kinds, false).ifEmpty { copyable(kinds, true) })
    private fun isFull(kinds: Set<ArtKind>) = allPicked(copyable(kinds, true))
    private fun allPicked(images: Map<String, Set<ArtKind>>) = images.isNotEmpty() && images.all { (id, kinds) -> picks[id].orEmpty().containsAll(kinds) }

    /** Ticks exactly these images, among these kinds, for the games on screen. */
    fun select(kinds: Set<ArtKind>, images: Map<String, Set<ArtKind>>): UiState =
        copy(picks = (picks + visible.associate { it.id to picks[it.id].orEmpty() - kinds + images[it.id].orEmpty() }).filterValues { it.isNotEmpty() })

    /** One press ticks these kinds, or unticks them once they all are. Null if there's art to replace, so it has to ask. */
    fun toggle(kinds: Set<ArtKind>): UiState? = when {
        isFull(kinds) -> select(kinds, emptyMap())
        visible.any { game -> game.options.any { it.kind in kinds && it.replaces.isNotEmpty() } } -> null
        else -> select(kinds, copyable(kinds, false))
    }

    fun route(from: FrontEnd, to: FrontEnd) = copy(
        // Changing both in a row leaves nothing on screen to go by the second time.
        place = place ?: Place(game?.target, system), from = from, to = to, newEmulators = if (from == this.from) newEmulators else 0,
        games = emptyList(), picks = emptyMap(), choices = emptyMap(), pickedSystem = null,
    )

    /** Front ends can have different names for one system, so this finds the same place under its new name. */
    fun matched(plan: List<GamePlan>): UiState = follow(plan).copy(picks = stillMissing(plan))

    /** An image ticked to fill a gap is unticked if the gap has been filled since, or it would replace what's there. */
    private fun stillMissing(plan: List<GamePlan>): Map<String, Set<ArtKind>> {
        if (picks.isEmpty()) return picks
        fun List<GamePlan>.gaps() = filter { it.id in picks }.associate { game -> game.id to game.options.filter { it.replaces.isEmpty() }.map { it.kind }.toSet() }
        val (before, now) = games.gaps() to plan.gaps()
        return picks.mapValues { (id, kinds) -> kinds - (before[id].orEmpty() - now[id].orEmpty()) }.filterValues { it.isNotEmpty() }
    }

    private fun follow(plan: List<GamePlan>): UiState {
        // With nothing to show, the place is kept for the next change.
        val place = place.takeIf { plan.isNotEmpty() } ?: return copy(games = plan)
        fun GamePlan.isIn(system: String) = Systems.canonical(target.system) == Systems.canonical(system)
        val game = place.game?.let { old -> plan.filter { it.target.name == old.name && it.isIn(old.system) }.let { same -> same.firstOrNull { it.target == old } ?: same.firstOrNull() } }
        val system = place.system?.let { old -> game?.target?.system ?: plan.firstOrNull { it.isIn(old) }?.target?.system }
        return copy(games = plan, place = null, focused = game?.id ?: focused, pickedSystem = system)
    }

    /** The images that will be copied for this game. */
    fun ticked(game: GamePlan): List<CopyItem> {
        val kinds = picks[game.id] ?: return emptyList()
        return game.options.filter { it.kind in kinds }.map { item -> choice(game, item.kind)?.let(item::from) ?: item }
    }

    /** What to copy for this game, once it's settled what happens to PNGs. */
    fun toCopy(game: GamePlan) = ticked(game).map { if (keepPng && it.hidesPng) it.copy(anyType = true) else it }

    private fun choice(game: GamePlan, kind: ArtKind) = choices[game.id]?.get(kind)?.takeIf { it in game.source.series[kind].orEmpty() }

    /** The image of this kind that would be copied. */
    fun source(game: GamePlan, kind: ArtKind): File? = choice(game, kind) ?: game.source.file(kind)

    private fun pick(game: GamePlan, kinds: Set<ArtKind>) =
        copy(focused = game.id, picks = if (kinds.isEmpty()) picks - game.id else picks + (game.id to kinds))

    /** Ticks one of several images. */
    fun choose(game: GamePlan, kind: ArtKind, file: File) =
        pick(game, picks[game.id].orEmpty() + kind).copy(choices = choices + (game.id to choices[game.id].orEmpty() + (kind to file)))

    fun toggleImage(game: GamePlan, kind: ArtKind): UiState =
        picks[game.id].orEmpty().let { now -> pick(game, if (kind in now) now - kind else now + kind) }

    /** Ticks or unticks a whole game. One with nothing missing gets all its art replaced. */
    fun toggleGame(game: GamePlan): UiState =
        pick(game, if (ticked(game).isNotEmpty()) emptySet() else game.items.ifEmpty { game.options }.map { it.kind }.toSet())

    /** Copying waits for this, so it never works from out-of-date information. */
    val scanning = reading || matching != null
    val progress = (steps + listOfNotNull(matching)).let { all -> if (all.isEmpty()) 0f else all.sumOf { it.fraction.toDouble() }.toFloat() / all.size }
}

class RelayViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = Storage(app)
    private val prefs = app.getSharedPreferences("relay", Context.MODE_PRIVATE)
    private val twins = Twins(File(app.filesDir, "converted"))
    private val copier = Copier(File(Environment.getExternalStorageDirectory(), "CoverRelay/backups"), twins, ::convertImage)
    private var scan: Job? = null
    private var readAgain = false
    private var matching: Job? = null
    private var snapshot: Snapshot? = null
    private val saved = File(app.cacheDir, "artwork")
    private var copy: Job? = null
    @Volatile private var stopRequested = false

    private val _state = MutableStateFlow(
        UiState(
            ready = prefs.getBoolean("ready", false),
            from = savedRoute("from", FrontEnd.IISU),
            to = savedRoute("to", FrontEnd.COCOON),
            useSecond = prefs.getBoolean("useSecond", true),
            showAll = prefs.getBoolean("showAll", true),
            keepCopies = prefs.getInt("keepCopies", 0),
            controlsOnSecond = prefs.getBoolean("controlsOnSecond", true),
        ),
    )
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // Offered once each time the app is opened, when nothing else is going on. After that it waits in Options.
            var offered: String? = null
            combine(_state, Updates.state) { s, u -> (u.phase as? Updates.Phase.Ready)?.version?.takeIf { s.access && s.ready && s.overlay == null } }.collect { version ->
                if (version == null || version == offered || copy?.isActive == true) return@collect
                offered = version
                _state.update { if (it.overlay == null) it.copy(overlay = Overlay.Update) else it }
            }
        }
    }

    /** Closes the app to install the update, so never during a copy. */
    fun installUpdate() { if (copy?.isActive != true) { show(Overlay.Update); Updates.install() } }

    private fun savedRoute(key: String, default: FrontEnd) =
        FrontEnd.entries.firstOrNull { it.name == prefs.getString(key, null) } ?: default

    /** Called whenever the app comes to the front, since the other front ends may have changed things. */
    fun refresh() {
        val access = Environment.isExternalStorageManager()
        _state.update { it.copy(access = access) }
        if (access) measureBackups()
        if (access && _state.value.ready) checkEmulators()
        // They may be back from making the backup it asked for.
        if (_state.value.overlay is Overlay.CocoonArt) showCocoonArt()
        if (!access || copy?.isActive == true) return
        // A read already under way carries on, or leaving and coming back would start it again. It may have
        // missed what changed in between, so another follows it.
        if (scan?.isActive == true) readAgain = true else rescan()
    }

    /** Reads storage again. Whatever was read last time stays on screen meanwhile. */
    private fun rescan(changed: Set<FrontEnd> = FrontEnd.entries.toSet(), roms: Boolean = true) {
        // Cutting a read short means it still has to be done in full.
        val everything = scan?.isActive == true
        scan?.cancel()
        readAgain = false
        _state.update { it.copy(reading = true, steps = emptyList()) }
        scan = viewModelScope.launch {
            if (!_state.value.ready) return@launch findArtwork(withContext(Dispatchers.IO) { pickedRoots() })
            if (snapshot == null) withContext(Dispatchers.IO) { Snapshot.load(saved) }?.let { snapshot = it; match() }
            val old = snapshot.takeIf { !everything }
            val scope = this
            val steps = FrontEnd.entries.associateWith { Progress(it.label) { scope.ensureActive() } }
            val romStep = Progress("Your ROMs") { scope.ensureActive() }
            val ticker = ticker { _state.update { it.copy(steps = (steps.values + romStep).map(Progress::now)) } }
            val new = withContext(Dispatchers.IO) {
                val picked = pickedRoots()
                val roots = FrontEnd.entries.mapNotNull { f -> (picked[f] ?: storage.detect(f))?.let { f to it } }.toMap()
                val libraries = FrontEnd.entries.map { f ->
                    async {
                        val kept = old?.libraries?.get(f)?.takeIf { f !in changed && it.root == roots[f] }
                        (kept ?: roots[f]?.let { Layout.of(f).scan(it, steps.getValue(f)) }).also { steps.getValue(f).done = true }
                    }
                }.awaitAll().filterNotNull().associateBy { it.frontEnd }
                val index = old?.roms?.takeIf { !roms } ?: RomIndex.scan(storage.romRoots(), libraries.values.flatMap { it.systems }.toSet(), romStep)
                Snapshot(roots, picked.keys.toSet(), libraries, index)
            }
            ticker.cancel()
            snapshot = new
            match()
            _state.update { it.copy(reading = false, reads = it.reads + 1) }
            withContext(Dispatchers.IO) { runCatching { new.save(saved) } }
            if (readAgain) rescan()
        }
    }

    /** Works out what to copy from what's already been read. Does nothing before the first read, which ends by calling this. */
    private fun match() {
        val read = snapshot ?: return
        matching?.cancel()
        _state.update { it.copy(matching = Step("Matching games", 0, 0f)) }
        matching = viewModelScope.launch {
            val s = _state.value
            val scope = this
            val progress = Progress("Matching games") { scope.ensureActive() }
            val ticker = ticker { _state.update { it.copy(matching = progress.now()) } }
            val plan = withContext(Dispatchers.IO) {
                val from = read.libraries[s.from]
                val to = read.libraries[s.to]
                if (from == null || to == null) emptyList() else Planner.plan(from, to, read.roms, progress)
            }
            ticker.cancel()
            _state.update { it.matched(plan).copy(roots = read.roots, picked = read.picked, matching = null) }
        }
    }

    private fun CoroutineScope.ticker(show: () -> Unit) = launch { while (true) { show(); delay(200) } }

    /** For setup: each front end shows up as soon as it's found, then its count climbs. */
    private suspend fun findArtwork(picked: Map<FrontEnd, File>) {
        _state.update { it.copy(picked = picked.keys, looking = FrontEnd.entries.toSet()) }
        coroutineScope {
            FrontEnd.entries.forEach { f ->
                launch(Dispatchers.IO) {
                    val root = picked[f] ?: storage.detect(f)
                    ensureActive()
                    _state.update {
                        it.copy(roots = if (root == null) it.roots - f else it.roots + (f to root), counts = if (it.roots[f] == root) it.counts else it.counts - f)
                    }
                    val total = root?.let {
                        Layout.of(f).count(it) { n ->
                            ensureActive()
                            _state.update { s -> s.copy(counts = s.counts + (f to maxOf(n, s.counts[f] ?: 0))) }
                        }
                    }
                    ensureActive()
                    _state.update { it.copy(looking = it.looking - f, counts = if (total == null) it.counts else it.counts + (f to total)) }
                }
            }
        }
        _state.update { it.copy(reading = false) }
    }

    /** A chosen folder may not exist until the first copy, but what it sits in must: the SD card could be out. */
    private fun pickedRoots(): Map<FrontEnd, File> = FrontEnd.entries.mapNotNull { f ->
        prefs.getString("root_$f", null)?.let(::File)?.takeIf { it.exists() || it.parentFile?.exists() == true }?.let { f to it }
    }.toMap()

    fun finishSetup() {
        prefs.edit().putBoolean("ready", true).apply()
        val s = _state.value
        _state.update { it.copy(ready = true) }
        // Start from a pair that's really here, going from the one with the most art.
        val found = s.roots.keys.sortedByDescending { s.counts[it] ?: 0 }
        if (found.size >= 2 && !found.containsAll(listOf(s.from, s.to))) setRoute(found[0], found[1])
        rescan()
    }

    private fun setRoute(from: FrontEnd, to: FrontEnd) {
        prefs.edit().putString("from", from.name).putString("to", to.name).apply()
        _state.update { it.route(from, to) }
        checkEmulators()
        match()
    }

    fun setFrom(f: FrontEnd) = _state.value.let { setRoute(f, if (f == it.to) it.from else it.to) }
    fun setTo(f: FrontEnd) = _state.value.let { setRoute(if (f == it.from) it.to else it.from, f) }

    fun setShowAll(all: Boolean) {
        prefs.edit().putBoolean("showAll", all).apply()
        _state.update { it.copy(showAll = all) }
    }
    fun setSystem(system: String?) = _state.update { it.copy(pickedSystem = system, everySystem = system == null) }
    /** Ignored while something covers the list, as the gamepad's highlight can slip to another game as it opens. */
    fun focus(id: String) = _state.update { if (it.overlay == null) it.copy(focused = id) else it }
    fun toggleGame(game: GamePlan) = _state.update { it.toggleGame(game) }
    fun choose(game: GamePlan, kind: ArtKind, file: File) = _state.update { it.choose(game, kind, file) }
    fun toggleImage(game: GamePlan, kind: ArtKind) = _state.update { it.toggleImage(game, kind) }
    /** Ticks or unticks these kinds for every game on screen, asking first if that could replace art. */
    fun toggle(kinds: Set<ArtKind>) = _state.update { s -> s.toggle(kinds) ?: s.copy(overlay = Overlay.Select(kinds)) }
    /** Unticks everything, in every system. */
    fun clear() = _state.update { it.copy(picks = emptyMap()) }
    fun toggleAll() = toggle(_state.value.availableKinds.toSet())

    fun select(kinds: Set<ArtKind>, images: Map<String, Set<ArtKind>>) = _state.update { it.select(kinds, images).copy(overlay = null) }

    fun cycleSystem(step: Int) {
        val s = _state.value
        val all = listOf(null) + s.systems.keys
        setSystem(all[Math.floorMod(all.indexOf(s.system) + step, all.size)])
    }

    fun setDual(dual: Boolean) = _state.update { it.copy(dual = dual) }
    fun setScreenNote(note: String) = _state.update { it.copy(screenNote = note) }
    fun setUseSecond(use: Boolean) {
        prefs.edit().putBoolean("useSecond", use).apply()
        _state.update { it.copy(useSecond = use) }
    }
    fun swapScreens() = _state.update {
        prefs.edit().putBoolean("controlsOnSecond", !it.controlsOnSecond).apply()
        it.copy(controlsOnSecond = !it.controlsOnSecond)
    }

    fun show(overlay: Overlay?) = _state.update { it.copy(overlay = overlay) }
    fun askToCopy() { if (_state.value.run { items.isNotEmpty() && overlay == null && !scanning }) _state.update { it.copy(overlay = Overlay.Confirm, keepPng = false) } }
    fun setKeepPng(keep: Boolean) = _state.update { it.copy(keepPng = keep) }

    /** Returns false when there was nothing to close. */
    fun back(): Boolean {
        val overlay = _state.value.overlay ?: return false
        if (overlay is Overlay.Copying) return true
        if (overlay is Overlay.Update) Updates.cancel()
        if (overlay is Overlay.Browse && overlay.dir != null) {
            show(overlay.copy(dir = if (overlay.dir in storage.volumes) null else overlay.dir.parentFile))
        } else {
            val fromOptions = overlay is Overlay.History || overlay is Overlay.Undo || overlay is Overlay.DeleteBackups || overlay is Overlay.Browse || overlay is Overlay.StartHere
            if (overlay is Overlay.ChooseEmulator) return true.also { show(overlay.list) }
            if (overlay is Overlay.Browse && overlay.backups) return true.also { show(Overlay.Route) }
            show(if (fromOptions && _state.value.ready) Overlay.Options else null)
        }
        return true
    }

    fun folders(dir: File?): List<File> =
        if (dir == null) storage.volumes
        else dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() }.orEmpty()

    fun pick(frontEnd: FrontEnd, dir: File) {
        if ((_state.value.overlay as? Overlay.Browse)?.backups == true) {
            prefs.edit().putString("iisuBackups", dir.path).apply()
            return showEmulators()
        }
        when (val pick = Layout.of(frontEnd).check(dir)) {
            is Pick.Found -> useRoot(frontEnd, pick.root)
            is Pick.Empty -> show(Overlay.StartHere(frontEnd, dir, pick.root))
            is Pick.Belongs -> show(Overlay.Message("That's ${pick.frontEnd.label}'s artwork", "${frontEnd.label} arranges its art differently. Choose ${frontEnd.label}'s own folder."))
            Pick.Wrong -> show(Overlay.Message("That isn't ${frontEnd.label}'s artwork", "${dir.name} has no ${frontEnd.label} artwork folders in it. Choose ${frontEnd.label}'s own folder."))
        }
    }

    /** Null goes back to finding it automatically. */
    fun useRoot(frontEnd: FrontEnd, root: File?) {
        prefs.edit().putString("root_$frontEnd", root?.path).apply()
        show(null)
        _state.update { it.copy(games = emptyList()) }
        rescan()
    }

    fun startCopy() {
        val s = _state.value
        val games = s.chosen.flatMap { game -> s.toCopy(game).map { it to game } }.toMap()
        val items = games.keys.toList()
        val pngs = if (s.keepPng) s.items.count { it.hidesPng } else 0
        if (copy?.isActive == true || items.isEmpty()) return
        stopRequested = false
        show(Overlay.Copying(0, items.size))
        copy = viewModelScope.launch {
            var finished = false
            val message = withContext(Dispatchers.IO) {
                val needed = items.sumOf { it.source.length() }
                val free = s.roots.getValue(s.to).let { r -> generateSequence(r) { it.parentFile }.first { it.exists() } }.usableSpace
                val already = { item: CopyItem -> games[item]?.has(item.kind, item.source, twins, item.anyType) == true }
                if (needed > free - 200_000_000 && items.filterNot { it.replaces.isNotEmpty() && already(it) }.sumOf { it.source.length() } > free - 200_000_000) {
                    return@withContext Overlay.Message("Not enough space", "This copy needs ${size(needed)} and only ${size(free)} is free. Choose fewer systems or images.")
                }
                val result = runCatching {
                    copier.run(items, "${s.from.label} to ${s.to.label}", { stopRequested }, already) { done ->
                        _state.update { if (it.overlay is Overlay.Copying) it.copy(overlay = Overlay.Copying(done, items.size)) else it }
                    }
                }.getOrElse { return@withContext Overlay.Message("The copy didn't start", it.message ?: "Unknown error") }
                if (result.run != null && s.keepCopies > 0) copier.trim(s.keepCopies, result.run)
                finished = !result.cancelled && result.failures.isEmpty()
                val failed = result.failures.takeIf { it.isNotEmpty() }?.let { f ->
                    "\n\n${f.size} failed. First: ${f[0].file.name}, ${f[0].reason}."
                }.orEmpty()
                val skipped = if (result.skipped > 0) "${images(result.skipped)} skipped, because ${s.to.label} already has the same art." else ""
                if (result.copied == 0 && result.skipped > 0) Overlay.Message("Nothing needed copying", skipped + failed)
                else Overlay.Message("${images(result.copied)} copied to ${s.to.label}", listOf(if (pngs > 0) "One more step: Cocoon can't show the new PNGs until you restore a backup." else nextStep(s.to), skipped).filter { it.isNotEmpty() }.joinToString("\n\n") + failed, result.run, cocoon = s.to == FrontEnd.COCOON && result.copied > 0, unfinished = pngs > 0)
            }
            show(message)
            measureBackups()
            // After a copy that stopped early, what it missed is still ticked.
            if (finished) _state.update { it.copy(picks = emptyMap()) }
            rescan(changed = setOf(s.to), roms = false)
        }
    }

    fun stopCopy() { stopRequested = true }

    private fun nextStep(to: FrontEnd) = when (to) {
        FrontEnd.COCOON -> "In Cocoon, open Settings, Library & Data, then Rescan Games. Games you haven't scraped in Cocoon need one more step, under Art not showing."
        FrontEnd.IISU -> "Restart iiSU. If art is missing, run its Asset Prep again."
        FrontEnd.ESDE -> "Restart ES-DE to see the new art."
        FrontEnd.NEOSTATION -> "Close NeoStation and open it again to see the new art."
        FrontEnd.RETROHRAI -> "In RetroHrai!, open Settings, Platforms, then choose Refresh ROMs for each system you copied to. If art you replaced still looks the same, restart RetroHrai!."
    }

    private fun cocoonBackup() = _state.value.roots[FrontEnd.COCOON]?.let(::CocoonBackup)

    fun showCocoonArt() {
        viewModelScope.launch {
            val made = withContext(Dispatchers.IO) { runCatching { cocoonBackup()?.made() }.getOrNull() }
            show(Overlay.CocoonArt(made?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(it) }))
        }
    }

    fun addCocoonArt() {
        if (copy?.isActive == true) return
        copy = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { cocoonBackup()!!.addArt() } }
            show(result.fold({
                if (it.games == 0) Overlay.Message("Nothing to add", "Cocoon already lists all the art in its folder. If you've just copied some, make a new backup in Cocoon and try again.")
                else Overlay.Message(
                    "Backup ready", "It adds ${images(it.images)} for ${if (it.games == 1) "1 game" else "${it.games} games"}.\n\n" +
                        "Last step: in Cocoon, open Settings, Library & Data, Backup. Restore the newest one, with only Game data chosen.",
                )
            }, { Overlay.Message("The backup wasn't made", it.message ?: "Unknown error") }))
        }
    }

    private var emulatorNames = EmulatorNames(emptySequence())
    private val memory = EmulatorMemory(File(app.filesDir, "emulators"))

    /** Looks for choices that have changed. Only once some have been read, as before that nobody has used this. */
    private fun checkEmulators() = viewModelScope.launch {
        val from = _state.value.from
        val changed = withContext(Dispatchers.IO) {
            runCatching {
                if (memory.load(from) == null) return@runCatching 0
                if (from != FrontEnd.IISU) emulatorNames = readEmulatorNames()
                choices(from)?.let { memory.save(from, it); memory.changed(from, it).size } ?: 0
            }.getOrDefault(0)
        }
        _state.update { if (it.from == from) it.copy(newEmulators = changed) else it }
    }

    private fun readEmulatorNames(): EmulatorNames = getApplication<Application>().run {
        val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }
        fun read(frontEnd: FrontEnd, name: String, list: (AssetManager) -> List<Known>) =
            apps.firstOrNull { it.startsWith(name) }?.let { app -> runCatching { frontEnd to list(packageManager.getResourcesForApplication(app).assets) }.getOrNull() }
        val fresh = listOfNotNull(
            read(FrontEnd.ESDE, "org.es_de.frontend") { files ->
                // People can add their own systems to ES-DE, which take over from its own.
                fun all(name: String) = listOfNotNull(esdeHome()?.let { File(it, "custom_systems/$name") }?.takeIf { it.isFile }?.inputStream(), files.open("systems/android/$name"))
                runCatching { EmulatorLists.esde(all("es_systems.xml"), all("es_find_rules.xml")) }
                    .getOrElse { EmulatorLists.esde(listOf(files.open("systems/android/es_systems.xml")), listOf(files.open("systems/android/es_find_rules.xml"))) }
            },
            read(FrontEnd.RETROHRAI, "com.retrohrai.launcher") { files ->
                files.list("platforms").orEmpty().filter { it.endsWith(".json") }.flatMap { name -> EmulatorLists.retroHrai(files.open("platforms/$name").use { it.readBytes() }.decodeToString()) }
            },
        ).toMap()
        assets.open("emulators.tsv").bufferedReader().use { EmulatorNames(it.readLines().asSequence(), apps.toSet(), fresh) }
    }

    private fun retroHraiBackups() = _state.value.roots[FrontEnd.RETROHRAI]?.parentFile?.let { RetroHraiEmulators(File(it, "Backups"), emulatorNames) }

    /** Its artwork can be kept somewhere else. */
    private fun esdeHome() =
        (listOfNotNull(_state.value.roots[FrontEnd.ESDE]?.parentFile) + storage.volumes.map { File(it, "ES-DE") }).firstOrNull { File(it, "gamelists").isDirectory }
    private fun esdeEmulators() = esdeHome()?.let { EsdeEmulators(it, snapshot?.roms ?: RomIndex.EMPTY, emulatorNames) }

    private fun choices(frontEnd: FrontEnd): Choices? = when (frontEnd) {
        FrontEnd.IISU -> prefs.getString("iisuBackups", null)?.let { IisuEmulators(File(it)).read() }
        FrontEnd.COCOON -> cocoonBackup()?.emulators(emulatorNames)
        FrontEnd.ESDE -> esdeEmulators()?.read()
        FrontEnd.RETROHRAI -> retroHraiBackups()?.read()
        // Its choices are probably in its database, which CoverRelay hasn't seen yet.
        FrontEnd.NEOSTATION -> null
    }

    fun showEmulators() {
        val (from, to) = _state.value.run { from to to }
        show(Overlay.Emulators())
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    emulatorNames = readEmulatorNames()
                    val a = choices(from)?.also { memory.save(from, it) } ?: memory.load(from) ?: return@runCatching missingEmulators(from)
                    val b = choices(to) ?: return@runCatching missingEmulators(to)
                    val made = listOf(from to a, to to b).mapNotNull { (f, read) ->
                        read.made?.let { "${f.label}, ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(it)}" }
                    }.joinToString("  ·  ")
                    val plans = EmulatorPlan.make(a, b, to, emulatorNames) { system, emulator -> prefs.getString(choiceKey(to, system, emulator), null) }
                    val (toCopy, done) = memory.changed(from, a).partition { new -> plans.any { it.copyable && it.source == new } }
                    // There's nothing left to do about the others.
                    memory.copied(from, done)
                    Overlay.Emulators(plans.sortedBy { it.source !in toCopy }, made = made, unlisted = b.unlisted, changed = toCopy.toSet())
                }.getOrElse { Overlay.Message("The emulators couldn't be read", it.message ?: "Unknown error") }
            }
            // It may have been closed meanwhile.
            _state.update { if (it.overlay == Overlay.Emulators()) it.copy(overlay = result) else it }
            if (result is Overlay.Emulators) _state.update { if (it.from == from) it.copy(newEmulators = result.changed.size) else it }
        }
    }

    private fun missingEmulators(frontEnd: FrontEnd): Overlay = when (frontEnd) {
        FrontEnd.IISU -> Overlay.Browse(FrontEnd.IISU, null, backups = true)
        FrontEnd.COCOON -> Overlay.Message("Cocoon needs a backup first", "CoverRelay reads Cocoon's emulators from its backups. In Cocoon, open Settings, Library & Data, Backup, and back up Game data. Then try again.")
        FrontEnd.ESDE -> Overlay.Message("ES-DE's gamelists weren't found", "Open ES-DE once, close it, then try again.")
        FrontEnd.NEOSTATION -> Overlay.Message("NeoStation's emulators can't be copied yet", "CoverRelay only copies NeoStation's artwork for now.")
        FrontEnd.RETROHRAI -> Overlay.Message("RetroHrai! needs a backup first", "CoverRelay reads RetroHrai!'s emulators from its backups. In RetroHrai!, open Settings, Backups, and export one. Then try again.")
    }

    fun pickEmulators(picks: Set<EmulatorPlan>) = _state.update { s -> (s.overlay as? Overlay.Emulators)?.let { s.copy(overlay = it.copy(picks = picks)) } ?: s }

    private fun choiceKey(to: FrontEnd, system: String, from: Emulator) = "emulator_${to}_${system}_${from.core ?: from.packages.firstOrNull() ?: from.name}"

    fun chooseEmulator(list: Overlay.Emulators, plan: EmulatorPlan) =
        show(Overlay.ChooseEmulator(list, plan, emulatorNames.options(_state.value.to, plan.system, list.unlisted).map { it to emulatorNames.here(it.emulator) }))

    /** Remembered for next time, and ticked unless it's already what's used. */
    fun useEmulator(overlay: Overlay.ChooseEmulator, to: Known) {
        val (list, old) = overlay
        prefs.edit().putString(choiceKey(_state.value.to, old.system, old.from), to.id).apply()
        val new = old.copy(to = to, byHand = true, guess = false)
        show(list.copy(plans = list.plans?.map { if (it == old) new else it }, picks = list.picks - old + setOf(new).filter { it.copyable }))
    }

    fun copyEmulators() {
        val s = _state.value
        val picks = (s.overlay as? Overlay.Emulators)?.picks?.toList().orEmpty()
        if (copy?.isActive == true || picks.isEmpty()) return
        val title = if (picks.size == 1) "1 emulator" else "${picks.size} emulators"
        show(Overlay.Emulators())
        copy = viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    when (s.to) {
                        FrontEnd.IISU -> error("iiSU's emulators can't be changed yet")
                        FrontEnd.NEOSTATION -> error("NeoStation's emulators can't be changed yet")
                        FrontEnd.COCOON -> {
                            cocoonBackup()!!.setEmulators(picks)
                            Overlay.Message("$title ready for Cocoon", "Last step: in Cocoon, open Settings, Library & Data, Backup. Restore the newest one, with only Game data chosen. It sets the emulator on each game, so copy again if you add games later.")
                        }
                        FrontEnd.RETROHRAI -> {
                            retroHraiBackups()!!.write(picks)
                            Overlay.Message(
                                "$title ready for RetroHrai!", "Last step: in RetroHrai!, open Settings, Backups. Restore CoverRelay_emulators and choose Overwrite.\n\n" +
                                    "That backup only holds the emulators you picked, so nothing else is overwritten. Merge would keep the old ones.",
                            )
                        }
                        FrontEnd.ESDE -> {
                            val drafts = File(getApplication<Application>().cacheDir, "gamelists").apply { deleteRecursively() }
                            val result = copier.run(esdeEmulators()!!.write(picks, drafts), "Emulators, ${s.from.label} to ES-DE")
                            drafts.deleteRecursively()
                            result.failures.firstOrNull()?.let { Overlay.Message("Some emulators weren't copied", "${it.file.parentFile?.name}: ${it.reason}", result.run) }
                                ?: Overlay.Message("$title copied to ES-DE", "Open ES-DE to use them.", result.run)
                        }
                    }
                }.getOrElse { Overlay.Message("The emulators weren't copied", it.message ?: "Unknown error") }
            }
            if (message.title.startsWith(title)) withContext(Dispatchers.IO) { memory.copied(s.from, picks.map { it.source }) }
            show(message)
            measureBackups()
            checkEmulators()
        }
    }

    fun runs(): List<Pair<File, String>> = copier.runs().map { it to "${copier.label(it)}, ${it.name.take(10)} ${it.name.substring(11, 13)}:${it.name.substring(13, 15)}" }

    fun undo(run: File) {
        if (copy?.isActive == true) return
        copy = viewModelScope.launch {
            val emulators = copier.label(run).startsWith("Emulators")
            val result = withContext(Dispatchers.IO) { runCatching { copier.undo(run) } }
            show(result.fold({
                if (emulators) Overlay.Message("Copy undone", if (it.kept > 0) "ES-DE has changed ${it.kept} of its gamelists since, so they were left alone." else "ES-DE's emulators are back to what they were.")
                else Overlay.Message("Copy undone", "${images(it.undone)} taken back." + if (it.kept > 0) " ${it.kept} had changed since, so they were left alone." else "")
            }, { Overlay.Message("Couldn't undo everything", it.message ?: "Unknown error") }))
            measureBackups()
            rescan(roms = false)
        }
    }

    private fun measureBackups() = viewModelScope.launch {
        val backups = withContext(Dispatchers.IO) { copier.backups() }
        _state.update { it.copy(backups = backups) }
    }

    /** Asks first if this would delete any. */
    fun keepCopies(keep: Int) {
        if (keep > 0 && _state.value.backups.copies > keep) return show(Overlay.DeleteBackups(keep))
        prefs.edit().putInt("keepCopies", keep).apply()
        _state.update { it.copy(keepCopies = keep) }
    }

    /** Keeps the newest [keep] copies from now on, or with 0 deletes every backup there is now. */
    fun deleteBackups(keep: Int) {
        if (copy?.isActive == true) return
        copy = viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { if (keep > 0) copier.trim(keep) else copier.clear() }
            val backups = withContext(Dispatchers.IO) { copier.backups() }
            _state.update { it.copy(backups = backups) }
            if (keep > 0) keepCopies(keep)
            show(if (deleted) Overlay.Options else Overlay.Message("Some backups weren't deleted", "You can delete them yourself in CoverRelay/backups."))
        }
    }
}

fun images(n: Int) = if (n == 1) "1 image" else "$n images"
fun size(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${(bytes + 999_999) / 1_000_000} MB"
