package app.coverrelay.ui

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import app.coverrelay.*
import app.coverrelay.core.ArtKind
import app.coverrelay.core.FrontEnd
import app.coverrelay.core.GamePlan
import java.io.File
import kotlinx.coroutines.delay

@Composable
fun Controls(s: UiState, vm: RelayViewModel, openAccessSetting: () -> Unit) {
    if (!s.access) { Access(s.dual, openAccessSetting); return }
    val narrow = LocalConfiguration.current.screenWidthDp < 440
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        CompositionLocalProvider(LocalReachable provides (s.overlay == null)) { if (!s.ready) Folders(s, vm) else Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).padding(12.dp, 12.dp, 12.dp, 0.dp), Arrangement.spacedBy(10.dp)) {
                TopBar(s, vm)
                Games(s, vm, Modifier.weight(1f))
            }
            Legend(
                listOfNotNull(
                    Triple("L3", if (s.allTicked) "Deselect all" else "Select all", vm::toggleAll).takeIf { s.columns.isNotEmpty() },
                    Triple("X", if (s.dual) "Swap screens" else "Compare", { secondary(vm) }.takeIf { s.dual || s.game != null }),
                    Triple("Y", if (s.items.isEmpty()) "Copy" else if (narrow) "Copy ${s.items.size}" else "Copy ${images(s.items.size)}", vm::askToCopy.takeIf { s.items.isNotEmpty() && !s.scanning }),
                ),
            )
        } }
        s.overlay?.let { Overlays(it, s, vm) }
    }
}

/** Everything that isn't a game. Each part opens its own choices. */
@Composable
private fun TopBar(s: UiState, vm: RelayViewModel) {
    val narrow = LocalConfiguration.current.screenWidthDp < 440
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Bar(if (narrow) Modifier else Modifier.weight(1.4f), { vm.show(Overlay.Route) }) {
            Label(s.from.label, color = s.from.color, bold = true)
            Label("→", color = Muted)
            Label(s.to.label, color = s.to.color, bold = true)
            // Emulators have changed, and they're copied from in here.
            if (s.newEmulators > 0 && s.to != FrontEnd.IISU) Box(Modifier.size(8.dp).background(s.from.color, CircleShape))
        }
        Bar(Modifier.weight(1.1f), { vm.show(Overlay.Systems) }) {
            Label(s.system ?: "All systems", Modifier.weight(1f, fill = false), bold = true)
            Label("▾", color = Muted)
        }
        val update by Updates.state.collectAsState()
        Bar(Modifier, { vm.show(Overlay.Options) }) {
            Label("Options", bold = true)
            if (update.phase is Updates.Phase.Ready) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        }
    }
}

@Composable
private fun Bar(modifier: Modifier, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) = Row(
    modifier.height(44.dp).press(onClick = onClick).background(Raised).padding(horizontal = 10.dp),
    Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically, content,
)

@Composable
private fun RouteRow(label: String, selected: FrontEnd, first: FocusRequester? = null, onPick: (FrontEnd) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Label(label, Modifier.width(42.dp), Muted)
        FrontEnds { f, modifier -> Choice(f.label, f == selected, modifier.focusOn(first.takeIf { f == selected }), f.color) { onPick(f) } }
    }
}

/** One for each front end, in two rows where one would cut their names off. */
@Composable
private fun RowScope.FrontEnds(choice: @Composable (FrontEnd, Modifier) -> Unit) = BoxWithConstraints(Modifier.weight(1f)) {
    val across = if (maxWidth < 350.dp) 2 else if (maxWidth < 560.dp) 3 else 5
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FrontEnd.entries.chunked(across).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { choice(it, Modifier.weight(1f)) } }
        }
    }
}

private fun Modifier.focusOn(first: FocusRequester?) = if (first == null) this else focusRequester(first)

@Composable
private fun Options(s: UiState, vm: RelayViewModel, first: FocusRequester) {
    Option("Show") {
        Choice("All games", s.showAll, Modifier.weight(1f).focusRequester(first)) { vm.setShowAll(true) }
        Choice("Missing art", !s.showAll, Modifier.weight(1f)) { vm.setShowAll(false) }
    }
    Option("Screens") {
        Choice("One", !s.useSecond, Modifier.weight(1f)) { vm.setUseSecond(false) }
        Choice("Two", s.useSecond, Modifier.weight(1f)) { vm.setUseSecond(true) }
    }
    // So a second screen that stays dark can be explained.
    val context = LocalContext.current
    val screens = remember(s.screenNote) { OtherScreen.describe(context) }
    Option("") { Label("${s.screenNote}\n$screens".trim(), Modifier.weight(1f), Muted, size = 12, lines = 10) }
    val updates by Updates.state.collectAsState()
    Option("Updates") {
        Choice("Automatic", updates.automatic, Modifier.weight(1f)) { Updates.setAutomatic(true) }
        Choice("Off", !updates.automatic, Modifier.weight(1f)) { Updates.setAutomatic(false) }
    }
    Option("") {
        val phase = updates.phase
        val text = when (phase) {
            Updates.Phase.Idle -> "Check for updates"
            Updates.Phase.Checking -> "Checking…"
            Updates.Phase.UpToDate -> "Up to date (${Updates.version})"
            is Updates.Phase.Downloading -> "Downloading ${phase.version}…"
            is Updates.Phase.Ready -> "Install ${phase.version} and restart"
            is Updates.Phase.Installing -> "Installing ${phase.version}…"
            is Updates.Phase.Failed -> phase.reason
        }
        Choice(text, phase is Updates.Phase.Ready, Modifier.weight(1f)) { if (phase is Updates.Phase.Ready) vm.show(Overlay.Update) else Updates.checkNow() }
    }
    Option("Folders") {
        FrontEnds { f, modifier -> Choice(f.label, false, modifier) { vm.show(Overlay.Browse(f, null)) } }
    }
    if (FrontEnd.COCOON in s.roots) Option("Cocoon") {
        Choice("Art not showing?", false, Modifier.weight(1f)) { vm.showCocoonArt() }
    }
    Option("Keep backups") {
        listOf(5 to "Last 5", 20 to "Last 20", 0 to "All").forEach { (n, text) -> Choice(text, s.keepCopies == n, Modifier.weight(1f)) { vm.keepCopies(n) } }
    }
    Option(if (s.backups.bytes > 0) "${size(s.backups.bytes)} used" else "") {
        Choice("Undo a copy", false, Modifier.weight(1f)) { vm.show(Overlay.History) }
        if (s.backups.bytes > 0) Choice("Delete", false, Modifier.weight(1f)) { vm.show(Overlay.DeleteBackups(0)) }
    }
}

@Composable
private fun Update(s: UiState, vm: RelayViewModel, first: FocusRequester) {
    val phase = Updates.state.collectAsState().value.phase
    val context = LocalContext.current
    // Watched, as the setting opens on the main screen while this may be on the other.
    var restarts by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LaunchedEffect(Unit) { while (true) { delay(1000); restarts = Settings.canDrawOverlays(context) } }
    val version = (phase as? Updates.Phase.Ready)?.version ?: (phase as? Updates.Phase.Installing)?.version
    Label(
        when (phase) {
            is Updates.Phase.Installing -> "Installing CoverRelay $version"
            is Updates.Phase.Failed -> phase.reason
            else -> if (version == null) "No update waiting" else "CoverRelay $version is ready"
        }, size = 20, bold = true, lines = 2,
    )
    if (version != null) Label(
        (if (restarts) "It closes to install, then opens again by itself." else "It closes to install. Android won't let it open itself again unless you allow it to display over other apps.") +
            if (s.items.isEmpty()) "" else " What you've selected will be cleared.", color = Muted, lines = 5,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val ready = phase is Updates.Phase.Ready
        if (ready) Action(if (restarts) "Install and restart" else "Install", Modifier.focusRequester(first)) { vm.installUpdate() }
        if (ready && !restarts) Action("Allow restart", primary = false) { MainActivity.now?.openRestartSetting() }
        Action(if (ready) "Later" else if (version != null) "Cancel" else "Close", Modifier.focusOn(first.takeIf { !ready }), primary = false) { vm.back() }
    }
}

@Composable
private fun Option(name: String, choices: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Label(name, Modifier.width(96.dp), Muted)
    choices()
}

@Composable
private fun Games(s: UiState, vm: RelayViewModel, modifier: Modifier) {
    Column(modifier.fillMaxSize(), Arrangement.spacedBy(8.dp)) {
        val missing = listOf(s.from, s.to).firstOrNull { it !in s.roots }
        when {
            s.scanning && s.games.isEmpty() -> Reading(s)
            missing != null -> Empty(
                when (missing) {
                    FrontEnd.RETROHRAI -> "Where is the RetroHrai! folder?"
                    FrontEnd.NEOSTATION -> "Where is NeoStation's art?"
                    else -> "${missing.label} wasn't found"
                },
                when (missing) {
                    FrontEnd.RETROHRAI -> "It's the one you chose when you first opened RetroHrai! and set it up."
                    FrontEnd.NEOSTATION -> "Its own folder is closed to other apps, so choose the one you set in NeoStation for its art."
                    else -> "You can choose its folder yourself."
                },
            ) { Action("Choose folder") { vm.show(Overlay.Browse(missing, null)) } }
            s.plan.isEmpty() -> Empty(
                "Nothing to copy",
                if (s.games.isEmpty()) "There's no art in ${s.from.label} or ${s.to.label} yet." else "${s.to.label} has no gaps ${s.from.label} can fill. To replace its art, choose All games in Options.",
            )
            else -> {
                // Always takes up its space, so the games don't move under your finger.
                Box(Modifier.fillMaxWidth().height(4.dp)) {
                    if (s.scanning) LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primary, Raised)
                }
                BoxWithConstraints {
                    val narrow = maxWidth < 440.dp
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Headings(s, vm, narrow)
                        val list = rememberLazyListState()
                        // After changing From or To, the game that was selected still is. It may be far down the list.
                        LaunchedEffect(s.from, s.to) { list.scrollToItem(maxOf(0, s.visible.indexOf(s.game))) }
                        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(s.visible, key = { it.id }) { GameRow(it, s, vm, narrow) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Empty(title: String, body: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Label(title, size = 20, bold = true, lines = 2)
        Label(body, color = Muted, lines = 4)
        action()
    }
}

private val Thumb = 48.dp
private val ArtKind.short get() = when (this) { ArtKind.SCREENSHOT -> "Shot"; ArtKind.TITLE_SCREEN -> "Title"; else -> label }

/** Names the columns of images below it. Each one ticks its whole column. */
@Composable
private fun Headings(s: UiState, vm: RelayViewModel, narrow: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        val focus = LocalFocusManager.current
        // Covers every system, as what's ticked in the others isn't on screen.
        val clear: @Composable (Modifier) -> Unit = { modifier ->
            Box(
                // It goes once it's pressed, so the gamepad moves off it first.
                modifier.height(34.dp).press { focus.moveFocus(if (narrow) FocusDirection.Left else FocusDirection.Right); vm.clear() }
                    .background(Raised).padding(horizontal = 12.dp),
                Alignment.Center,
            ) { Label(if (narrow) "Clear" else "Clear selection", bold = true) }
        }
        if (!narrow && s.items.isNotEmpty()) Box(Modifier.weight(1f)) { clear(Modifier) }
        else if (!narrow) Label(if (s.reading) "Checking for changes" else if (s.visible.size == 1) "1 game" else "%,d games".format(s.visible.size), Modifier.weight(1f), Muted, 12)
        s.availableKinds.forEach { kind ->
            val all = s.columns[kind]
            Box(
                Modifier.size(Thumb, 34.dp).press(enabled = all != null, role = Role.Checkbox) { vm.toggle(setOf(kind)) }
                    .background(if (all == true) s.to.color else Raised).alpha(if (all == null) 0.4f else 1f),
                Alignment.Center,
            ) { Label(kind.short, color = if (all == true) Ground else Ink, size = 12, bold = true) }
        }
        if (narrow && s.items.isNotEmpty()) clear(Modifier)
    }
}

/** A game and its images. */
@Composable
private fun GameRow(game: GamePlan, s: UiState, vm: RelayViewModel, narrow: Boolean) {
    val shown = game.id == s.game?.id
    val ticked = s.ticked(game).map { it.kind }
    val name: @Composable (Modifier) -> Unit = { modifier ->
        // A first tap shows the game's art. The gamepad has already done that by moving here, so A ticks it.
        Box(modifier.heightIn(min = 48.dp).press(role = Role.Checkbox) { if (shown) vm.toggleGame(game) else vm.focus(game.id) }.padding(horizontal = 8.dp), Alignment.CenterStart) {
            Label(game.target.name, bold = true, lines = 2)
        }
    }
    val thumbs: @Composable () -> Unit = { s.availableKinds.forEach { ImageTick(game, it, it in ticked, s, vm) } }
    Column(Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) vm.focus(game.id) }.clip(Soft).background(if (shown) Raised else Panel).padding(start = 4.dp, end = 10.dp, top = 5.dp, bottom = 5.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            name(Modifier.weight(1f))
            if (!narrow) thumbs()
        }
        if (narrow) Row(Modifier.padding(start = 6.dp), Arrangement.spacedBy(6.dp)) { thumbs() }
    }
}

@Composable
private fun ImageTick(game: GamePlan, kind: ArtKind, on: Boolean, s: UiState, vm: RelayViewModel) {
    val item = game.options.firstOrNull { it.kind == kind }
    val series = game.source.series[kind].orEmpty()
    val file = s.source(game, kind) ?: game.existing?.file(kind)
    Thumbnail(
        file, kind, on, s.to.color, Modifier.size(Thumb),
        // Art that's already there is dimmed, so what's missing stands out.
        dim = !on && item?.replaces?.isEmpty() != true,
        badge = if (series.size > 1) "${series.indexOf(file) + 1}/${series.size}" else null,
        onClick = when {
            item == null -> null
            series.size > 1 -> ({ vm.focus(game.id); vm.show(Overlay.Choose(game, kind)) })
            else -> ({ vm.toggleImage(game, kind) })
        },
    )
}

/** Every hero or screenshot a game has, big enough to tell apart. */
@Composable
private fun Pictures(game: GamePlan, kind: ArtKind, s: UiState, vm: RelayViewModel, first: FocusRequester) {
    val on = kind in s.picks[game.id].orEmpty()
    val current = s.source(game, kind)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        game.source.series[kind].orEmpty().chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { file ->
                    Thumbnail(file, kind, on && file == current, s.to.color, Modifier.weight(1f).height(110.dp).focusOn(first.takeIf { file == current }), dim = false) {
                        vm.choose(game, kind, file)
                        vm.show(null)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Thumbnail(file: File?, kind: ArtKind, on: Boolean, color: Color, modifier: Modifier, dim: Boolean, badge: String? = null, onClick: (() -> Unit)?) {
    Box(
        modifier.then(if (onClick != null) Modifier.press(role = Role.Checkbox, onClick = onClick) else Modifier.clip(Soft))
            .background(Ground).then(if (on) Modifier.border(2.dp, color, Soft) else Modifier),
        Alignment.Center,
    ) {
        if (file == null) Label("–", color = Muted)
        else Art(
            file, kind.label, Modifier.fillMaxSize().alpha(if (dim) 0.35f else 1f),
            if (kind == ArtKind.LOGO) ContentScale.Fit else ContentScale.Crop,
        )
        badge?.let {
            Box(Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(bottomEnd = 6.dp)).background(Color(0xD912171A)).padding(horizontal = 5.dp)) {
                Label(it, size = 10, bold = true)
            }
        }
        if (on) Box(Modifier.align(Alignment.BottomEnd).size(17.dp).clip(RoundedCornerShape(topStart = 6.dp)).background(color), Alignment.Center) {
            Label("✓", color = Ground, size = 10, bold = true)
        }
    }
}

@Composable
private fun Select(overlay: Overlay.Select, s: UiState, vm: RelayViewModel, first: FocusRequester) {
    val kinds = overlay.kinds
    val name = kinds.singleOrNull()?.let { if (it == ArtKind.HERO) "heroes" else it.label.lowercase() + "s" } ?: "images"
    val missing = s.copyable(kinds, false)
    val all = s.copyable(kinds, true)
    fun Map<String, Set<ArtKind>>.count() = "%,d".format(values.sumOf { it.size })
    val replaces = all != missing
    // iiSU can hold several heroes and screenshots, so there they're added to.
    val replacing = s.visible.any { game -> game.options.any { it.kind in all[game.id].orEmpty() && it.replaces.isNotEmpty() && it.keepAs.isEmpty() } }
    Label("Select ${if (kinds.size == 1) name else "everything"} in ${s.system ?: "all systems"}", size = 20, bold = true, lines = 2)
    if (missing.isNotEmpty()) Action("Add missing $name (${missing.count()})", Modifier.fillMaxWidth().focusRequester(first)) { vm.select(kinds, missing) }
    if (replaces) {
        Action((if (replacing) "Replace all $name" else "Add to every game") + " (${all.count()})", Modifier.fillMaxWidth().focusOn(first.takeIf { missing.isEmpty() }), primary = missing.isEmpty()) { vm.select(kinds, all) }
    }
    if (s.visible.any { game -> s.picks[game.id].orEmpty().any { it in kinds } }) Action("Select none", Modifier.fillMaxWidth(), primary = false) { vm.select(kinds, emptyMap()) }
    Label(
        if (replacing) "Art that's already the same is skipped. Anything replaced is backed up, so you can undo it." else "The ones already there stay.",
        color = Muted, lines = 3,
    )
    Action("Cancel", primary = false) { vm.back() }
}

@Composable
private fun Step(n: Int, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) { Label("$n", color = Ground, size = 16, bold = true) }
    Label(text, Modifier.weight(1f), size = 18, lines = 4)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Overlays(overlay: Overlay, s: UiState, vm: RelayViewModel) {
    if (overlay is Overlay.Compare) {
        Box(Modifier.fillMaxSize().background(Ground).clickable { vm.back() }) { Showcase(s) }
        return
    }
    val first = firstFocus(overlay::class)
    // Choosing one by hand comes back to the same place in the list.
    val emulators = rememberLazyListState()
    Box(Modifier.fillMaxSize().background(Color(0xE612171A)).clickable(enabled = false) {}.padding(16.dp), Alignment.Center) {
        // Keeps the D-pad inside the dialog.
        Column(Modifier.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().widthIn(max = 520.dp).clip(Soft).background(Panel).padding(20.dp), Arrangement.spacedBy(14.dp)) {
            when (overlay) {
                Overlay.Route -> {
                    Label("Copy between", size = 20, bold = true)
                    RouteRow("From", s.from, first, vm::setFrom)
                    RouteRow("To", s.to, onPick = vm::setTo)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Done") { vm.back() }
                        if (s.to != FrontEnd.IISU && FrontEnd.NEOSTATION !in listOf(s.from, s.to)) Action("Copy emulators" + if (s.newEmulators > 0) " (${s.newEmulators} changed)" else "", primary = false) { vm.showEmulators() }
                    }
                    if (FrontEnd.NEOSTATION in listOf(s.from, s.to)) Label("Emulators can't be copied from or to NeoStation yet.", color = Muted, lines = 2)
                    else if (s.to == FrontEnd.IISU) Label("Emulators can't be copied to iiSU yet, only from it.", color = Muted, lines = 2)
                }
                is Overlay.Emulators -> Emulators(overlay, s, vm, first, emulators)
                is Overlay.ChooseEmulator -> ChooseEmulator(overlay, s, vm, first)
                Overlay.Systems -> {
                    Label("Choose a system", size = 20, bold = true)
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                        val ticked = s.chosen.groupBy { it.target.system }
                        (listOf(null) + s.systems.keys).forEach { system ->
                            val n = if (system == null) s.items.size else ticked[system].orEmpty().sumOf { s.ticked(it).size }
                            val current = system == s.system
                            Row(
                                Modifier.fillMaxWidth().focusOn(first.takeIf { current }).press { vm.setSystem(system); vm.back() }
                                    .background(if (current) s.to.color else Raised).padding(14.dp, 12.dp), Arrangement.spacedBy(14.dp),
                            ) {
                                val color = if (current) Ground else Ink
                                Label(system ?: "All systems", Modifier.weight(1f), color, bold = true)
                                if (n > 0) Label("$n selected", color = color, bold = true)
                                Label("%,d".format(if (system == null) s.plan.size else s.systems.getValue(system)), color = if (current) Ground else Muted)
                            }
                        }
                    }
                }
                Overlay.Options -> {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Options(s, vm, first) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Done") { vm.back() }
                        Action("Check for changes", primary = false) { vm.refresh(); vm.back() }
                    }
                }
                Overlay.Update -> Update(s, vm, first)
                is Overlay.Select -> Select(overlay, s, vm, first)
                is Overlay.Choose -> {
                    Label(if (overlay.kind == ArtKind.HERO) "Choose a hero" else "Choose a screenshot", size = 20, bold = true)
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { Pictures(overlay.game, overlay.kind, s, vm, first) }
                    Action("Don't copy", primary = false) {
                        if (overlay.kind in s.picks[overlay.game.id].orEmpty()) vm.toggleImage(overlay.game, overlay.kind)
                        vm.back()
                    }
                }
                Overlay.Confirm -> {
                    val kept = s.items.count { it.keepAs.isNotEmpty() }
                    val replacing = s.items.count { it.replaces.isNotEmpty() } - kept
                    Label("Copy ${images(s.items.size)} to ${s.to.label}?", size = 20, bold = true, lines = 2)
                    val systems = s.chosen.map { it.target.system }.distinct()
                    Label((if (s.chosen.size == 1) "For ${s.chosen[0].target.name}." else "For ${s.chosen.size} games in ${if (systems.size > 4) "${systems.size} systems" else systems.joinToString(", ")}.") +
                        if (replacing + kept == 0) " Nothing already in ${s.to.label} will change." else "", color = Muted, lines = 4)
                    if (kept > 0) Label("$kept will go in front of images ${s.to.label} already has, which stay.", color = Muted, lines = 3)
                    val pngs = if (s.to == FrontEnd.COCOON) s.items.count { it.hidesPng } else 0
                    if (pngs > 0) {
                        Label("${if (pngs == 1) "1 PNG replaces a JPG" else "$pngs PNGs replace JPGs"} in Cocoon, which looks for the .jpg name.", lines = 3)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Choice("Use .jpg names", !s.keepPng, Modifier.weight(1f)) { vm.setKeepPng(false) }
                            Choice("Save as .png", s.keepPng, Modifier.weight(1f)) { vm.setKeepPng(true) }
                        }
                        Label(
                            if (s.keepPng) "Best quality, but Cocoon won't show them until you restore a backup. You'll get the steps after copying."
                            else "Shows in Cocoon right away. PNGs with transparency stay PNGs inside. PNGs without any become real JPGs.", color = Muted, lines = 4,
                        )
                    }
                    if (replacing > 0) Warning("$replacing will replace art ${s.to.label} already has, unless it's the same. The old files are backed up, so you can undo this.")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Copy", Modifier.focusRequester(first)) { vm.startCopy() }
                        Action("Cancel", primary = false) { vm.back() }
                    }
                }
                is Overlay.Copying -> {
                    Label("Copying to ${s.to.label}", size = 20, bold = true)
                    LinearProgressIndicator({ overlay.done / overlay.total.toFloat() }, Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primary, Raised)
                    Label("${overlay.done} of ${overlay.total}", color = Muted)
                    Action("Stop", Modifier.focusRequester(first), primary = false) { vm.stopCopy() }
                }
                is Overlay.Message -> {
                    Label(overlay.title, size = 20, bold = true, lines = 3)
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { Label(overlay.body, size = 18, lines = 20) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (overlay.unfinished) Action("Show me how", Modifier.focusRequester(first)) { vm.showCocoonArt() }
                        Action("Done", Modifier.focusOn(first.takeIf { !overlay.unfinished }), primary = !overlay.unfinished) { vm.back() }
                        overlay.undo?.let { Action("Undo", primary = false) { vm.undo(it) } }
                        if (overlay.cocoon && !overlay.unfinished) Action("Art not showing?", primary = false) { vm.showCocoonArt() }
                    }
                }
                is Overlay.CocoonArt -> {
                    Label("Show new art in Cocoon", size = 22, bold = true, lines = 2)
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                        Label("Cocoon shows it once you restore a backup:", color = Muted, size = 16, lines = 3)
                        Step(1, "In Cocoon, open Settings, Library & Data, Backup. Back up Game data.")
                        Step(2, "Come back here and choose Add art.")
                        Step(3, "In Cocoon, restore the newest backup.")
                        Label(overlay.made?.let { "Last backup: $it" } ?: "No backup yet. Start with step 1.", color = Muted, size = 16, lines = 2)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (overlay.made != null) Action("Add art", Modifier.focusRequester(first)) { vm.addCocoonArt() }
                        Action("Close", Modifier.focusOn(first.takeIf { overlay.made == null }), primary = overlay.made == null) { vm.back() }
                    }
                }
                Overlay.History -> {
                    val runs = remember { vm.runs() }
                    Label("Undo a past copy", size = 20, bold = true)
                    if (runs.isEmpty()) Label("You haven't copied anything yet.", color = Muted)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(runs) { (run, label) ->
                            Row(Modifier.fillMaxWidth().press { vm.show(Overlay.Undo(run, label)) }.background(Raised).padding(14.dp)) { Label(label) }
                        }
                    }
                    Action("Close", Modifier.focusRequester(first), primary = false) { vm.back() }
                }
                is Overlay.Undo -> {
                    Label("Undo this copy?", size = 20, bold = true)
                    Label(overlay.label, color = Muted, lines = 2)
                    Warning("This removes what it copied and puts back anything it replaced. It can't be redone.")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Undo it") { vm.undo(overlay.run) }
                        Action("Cancel", Modifier.focusRequester(first), primary = false) { vm.show(Overlay.History) }
                    }
                }
                is Overlay.DeleteBackups -> {
                    val old = s.backups.copies - overlay.keep
                    Label(if (overlay.keep == 0) "Delete all backups?" else "Keep only the last ${overlay.keep}?", size = 20, bold = true)
                    Label(if (overlay.keep == 0) "This frees ${size(s.backups.bytes)}. The art in your front ends stays as it is." else "Older backups are deleted now, and after each new copy.", color = Muted, lines = 3)
                    Warning(
                        if (overlay.keep == 0) "You won't be able to undo past copies or get back any art they replaced."
                        else "You won't be able to undo ${if (old == 1) "the oldest copy" else "the $old oldest copies"} or get back any art ${if (old == 1) "it" else "they"} replaced.",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action(if (overlay.keep == 0) "Delete" else "Keep last ${overlay.keep}") { vm.deleteBackups(overlay.keep) }
                        Action("Cancel", Modifier.focusRequester(first), primary = false) { vm.back() }
                    }
                }
                is Overlay.Browse -> {
                    val folders = remember(overlay.dir) { vm.folders(overlay.dir) }
                    Label(if (overlay.backups) "Where does iiSU save its backups?" else "Choose the ${overlay.frontEnd.label} folder", size = 20, bold = true, lines = 2)
                    Label(overlay.dir?.path ?: if (overlay.backups) "CoverRelay reads iiSU's emulators from its newest backup. Choose the folder you picked for backups in iiSU." else s.roots[overlay.frontEnd]?.let { "Now using ${it.path}" } ?: when (overlay.frontEnd) {
                        FrontEnd.RETROHRAI -> "The one you chose during its own setup"
                        FrontEnd.NEOSTATION -> "The one you set in NeoStation for its art. Its own folder is closed to other apps."
                        else -> "Not found yet"
                    }, color = Muted, lines = 3)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(folders, key = { it.path }) { f ->
                            Row(Modifier.fillMaxWidth().press { vm.show(overlay.copy(dir = f)) }.background(Raised).padding(12.dp)) {
                                Label(if (overlay.dir == null && f.path == "/storage/emulated/0") "Internal storage" else f.name)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (overlay.dir == null && !overlay.backups && overlay.frontEnd in s.picked && overlay.frontEnd != FrontEnd.RETROHRAI) Action("Find it for me") { vm.useRoot(overlay.frontEnd, null) }
                        overlay.dir?.let { Action("Use this folder") { vm.pick(overlay.frontEnd, it) } }
                        Action("Back", Modifier.focusRequester(first), primary = false) { vm.back() }
                    }
                }
                is Overlay.StartHere -> {
                    Label("No ${overlay.frontEnd.label} art here yet", size = 20, bold = true, lines = 2)
                    Label("If ${overlay.dir.name} is the folder ${overlay.frontEnd.label} uses, CoverRelay can put its art here${if (overlay.frontEnd == FrontEnd.NEOSTATION) ", in a folder called media" else ""}.", color = Muted, lines = 4)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Use it") { vm.useRoot(overlay.frontEnd, overlay.root) }
                        Action("Choose another", Modifier.focusRequester(first), primary = false) { vm.show(Overlay.Browse(overlay.frontEnd, overlay.dir)) }
                    }
                }
                Overlay.Compare -> Unit
            }
        }
    }
}
