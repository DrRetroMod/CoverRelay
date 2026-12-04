package app.coverrelay.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.coverrelay.*
import app.coverrelay.core.ArtKind
import app.coverrelay.core.FrontEnd
import app.coverrelay.core.GamePlan
import coil.compose.AsyncImage
import java.io.File

@Composable
fun Controls(s: UiState, vm: RelayViewModel, openAccessSetting: () -> Unit) {
    if (!s.access) { Access(s.dual, openAccessSetting); return }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        CompositionLocalProvider(LocalReachable provides (s.overlay == null)) { if (!s.ready) Folders(s, vm) else Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f)) {
                if (maxWidth >= 700.dp) {
                    Row(Modifier.fillMaxSize().padding(16.dp, 12.dp), Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
                            Route(s, vm)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ShowChoice(s, vm) }
                            Options(s, vm)
                        }
                        Games(s, vm, Modifier.weight(1f))
                    }
                } else {
                    var options by remember { mutableStateOf(false) }
                    Column(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(10.dp)) {
                        Route(s, vm)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShowChoice(s, vm, !options) { options = false }
                            Choice("Options", options, Modifier.weight(1f)) { options = !options }
                        }
                        if (options) Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) { Options(s, vm) }
                        else Games(s, vm, Modifier.weight(1f))
                    }
                }
            }
            Legend(
                listOfNotNull(
                    Triple("L3", if (s.allTicked) "Deselect all" else "Select all", vm::toggleAll).takeIf { s.tickable.isNotEmpty() },
                    Triple("X", if (s.dual) "Swap screens" else "Compare", { secondary(vm) }.takeIf { s.dual || s.game != null }),
                    Triple("Y", if (s.items.isEmpty()) "Copy" else "Copy ${images(s.items.size)}", vm::askToCopy.takeIf { s.items.isNotEmpty() && !s.scanning }),
                ),
            )
        } }
        s.overlay?.let { Overlays(it, s, vm) }
    }
}

@Composable
private fun Route(s: UiState, vm: RelayViewModel) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        RouteRow("From", s.from, vm::setFrom)
        RouteRow("To", s.to, vm::setTo)
    }
}

@Composable
private fun RouteRow(label: String, selected: FrontEnd, onPick: (FrontEnd) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Label(label, Modifier.width(42.dp), Muted)
        FrontEnd.entries.forEach { Choice(it.label, it == selected, Modifier.weight(1f), it.color) { onPick(it) } }
    }
}

/** Which games to list. [active] is false while the list is hidden. */
@Composable
private fun RowScope.ShowChoice(s: UiState, vm: RelayViewModel, active: Boolean = true, onPick: () -> Unit = {}) {
    Choice("All games", active && s.showAll, Modifier.weight(1f)) { vm.setShowAll(true); onPick() }
    Choice("To copy", active && !s.showAll, Modifier.weight(1f)) { vm.setShowAll(false); onPick() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(s: UiState, vm: RelayViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("How much", color = Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Scope.entries.forEach { Choice(it.label, it == s.scope) { vm.setScope(it) } }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Existing art", color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice("Keep it", !s.replace, Modifier.weight(1f)) { vm.setReplace(false) }
            Choice("Replace it", s.replace, Modifier.weight(1f)) { vm.setReplace(true) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Copy these", color = Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            s.availableKinds.forEach { Choice(it.label, it in s.kinds) { vm.toggleKind(it) } }
        }
    }
    if (s.hasSecond) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Screens", color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice("One screen", !s.useSecond, Modifier.weight(1f)) { vm.setUseSecond(false) }
            Choice("Two screens", s.useSecond, Modifier.weight(1f)) { vm.setUseSecond(true) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Folders", color = Muted)
        listOf(s.from, s.to).forEach { f ->
            Row(Modifier.fillMaxWidth().press { vm.show(Overlay.Browse(f, null)) }.background(Panel).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                Label(f.label, Modifier.width(56.dp), f.color, bold = true)
                Label(s.roots[f]?.path?.removePrefix("/storage/emulated/0/") ?: "Not found. Choose it", Modifier.weight(1f), Muted, 12, lines = 2)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Label("Keep backups of", Modifier.weight(1f), Muted)
            if (s.backups.bytes > 0) Label("${size(s.backups.bytes)} used", color = Muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(5 to "Last 5", 20 to "Last 20", 0 to "All copies").forEach { (n, text) -> Choice(text, s.keepCopies == n, Modifier.weight(1f)) { vm.keepCopies(n) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice("Undo a past copy", false, Modifier.weight(1f)) { vm.show(Overlay.History) }
            if (s.backups.bytes > 0) Choice("Delete backups", false, Modifier.weight(1f)) { vm.show(Overlay.DeleteBackups(0)) }
        }
    }
}

@Composable
private fun Games(s: UiState, vm: RelayViewModel, modifier: Modifier) {
    Column(modifier.fillMaxSize(), Arrangement.spacedBy(8.dp)) {
        val missing = listOf(s.from, s.to).firstOrNull { it !in s.roots }
        when {
            s.scanning && s.games.isEmpty() -> Reading(s)
            missing != null -> Empty("${missing.label} wasn't found", "Choose its folder under Folders.")
            s.plan.isEmpty() -> Empty(
                "Nothing to copy",
                if (s.games.isEmpty()) "There's no art in ${s.from.label} or ${s.to.label} yet." else if (s.replace) "${s.to.label} already has the same art." else "${s.to.label} has no gaps ${s.from.label} can fill. To overwrite its art, choose Replace it.",
            )
            else -> {
                val systems = rememberLazyListState()
                LaunchedEffect(s.system) { systems.animateScrollToItem(maxOf(0, s.systems.keys.indexOf(s.system))) }
                val chips: @Composable (Modifier) -> Unit = { modifier ->
                    LazyRow(modifier, systems, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (s.scope == Scope.ALL) item { Choice("All ${s.plan.size}", s.system == null) { vm.setSystem(null) } }
                        items(s.systems.entries.toList(), key = { it.key }) { (name, n) -> Choice("$name $n", s.system == name) { vm.setSystem(name) } }
                    }
                }
                if (s.scanning) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Label(if (s.reading) "Checking for changes" else "Matching games", color = Muted, size = 12)
                    LinearProgressIndicator({ s.progress }, Modifier.weight(1f), MaterialTheme.colorScheme.primary, Raised)
                }
                BoxWithConstraints {
                    val narrow = maxWidth < 440.dp
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (narrow) chips(Modifier) else ImageHeadings(s) { chips(Modifier.weight(1f)) }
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
private fun Empty(title: String, body: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Label(title, size = 20, bold = true, lines = 2)
        Label(body, color = Muted, lines = 4)
    }
}

private val Thumb = 46.dp
private val ArtKind.short get() = when (this) { ArtKind.SCREENSHOT -> "Shot"; ArtKind.TITLE_SCREEN -> "Title"; else -> label }

/** Names the columns of images below it. */
@Composable
private fun ImageHeadings(s: UiState, start: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.Bottom) {
        start()
        s.availableKinds.forEach { Box(Modifier.width(Thumb), Alignment.Center) { Label(it.short, color = Muted, size = 11) } }
        Box(Modifier.width(48.dp), Alignment.Center) { Label("All", color = Muted, size = 11) }
    }
}

/** A game and its images. Each image can be ticked, and so can the game. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameRow(game: GamePlan, s: UiState, vm: RelayViewModel, narrow: Boolean) {
    val shown = game.id == s.game?.id
    val ticked = s.ticked(game).map { it.kind }
    val name: @Composable (Modifier) -> Unit = { modifier ->
        // A first tap shows the game's art. The gamepad has already done that by moving here, so A ticks it.
        Column(modifier.press(role = Role.Checkbox) { if (shown) vm.toggleGame(game) else vm.focus(game.id) }.padding(10.dp, 8.dp)) {
            Label(game.target.name, bold = true)
            Label(describe(game, s), color = Muted, size = 12, lines = 2)
        }
    }
    val thumbs: @Composable () -> Unit = { s.availableKinds.forEach { ImageTick(game, it, it in ticked, s, vm) } }
    val row = remember { BringIntoViewRequester() }
    LaunchedEffect(shown) {
        if (!shown) return@LaunchedEffect
        // Once the choices below it have been laid out, so they're in view too.
        repeat(2) { withFrameNanos { } }
        row.bringIntoView()
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(row).onFocusChanged { if (it.hasFocus) vm.focus(game.id) }.clip(Soft).background(if (shown) Raised else Panel)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            name(Modifier.weight(1f))
            if (!narrow) thumbs()
            if (game.options.isEmpty()) Spacer(Modifier.width(48.dp)) else Box(
                Modifier.size(48.dp, 58.dp).clearAndSetSemantics { }.focusProperties { canFocus = false }
                    .clickable(enabled = LocalReachable.current) { vm.toggleGame(game) },
                Alignment.Center,
            ) {
                Box(Modifier.size(24.dp).clip(Soft).background(if (ticked.isNotEmpty()) s.to.color else Ground)
                    .then(if (ticked.isEmpty()) Modifier.border(1.5.dp, Muted, Soft) else Modifier), Alignment.Center) {
                    // A dash when only some of the game's images are ticked.
                    if (ticked.isNotEmpty()) Label(if (game.options.all { it.kind in ticked } || ticked.containsAll(game.items.map { it.kind }) && game.items.isNotEmpty()) "✓" else "–", color = Ground, bold = true)
                }
            }
        }
        if (narrow) Row(Modifier.padding(start = 10.dp, bottom = 8.dp), Arrangement.spacedBy(6.dp)) { thumbs() }
        if (shown && s.availableKinds.any { game.source.series[it].orEmpty().size > 1 }) Alternatives(game, s, vm)
    }
}

@Composable
private fun ImageTick(game: GamePlan, kind: ArtKind, on: Boolean, s: UiState, vm: RelayViewModel) {
    val canCopy = game.options.any { it.kind == kind }
    val series = game.source.series[kind].orEmpty()
    val file = s.source(game, kind) ?: game.existing?.file(kind)
    Thumbnail(file, kind, on, s.to.color, if (series.size > 1) "${series.indexOf(file) + 1}/${series.size}" else null, { vm.toggleImage(game, kind) }.takeIf { canCopy })
}

/** Every hero and screenshot, for games with several. */
@Composable
private fun Alternatives(game: GamePlan, s: UiState, vm: RelayViewModel) {
    val ticked = s.ticked(game).map { it.kind }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        s.availableKinds.filter { game.source.series[it].orEmpty().size > 1 }.forEach { kind ->
            Label(if (kind == ArtKind.HERO) "Heroes" else "Screenshots", Modifier.padding(start = 2.dp, end = 2.dp), Muted, 12)
            game.source.series.getValue(kind).forEach { file ->
                Thumbnail(file, kind, kind in ticked && file == s.source(game, kind), s.to.color, null) { vm.choose(game, kind, file) }
            }
        }
    }
}

@Composable
private fun Thumbnail(file: File?, kind: ArtKind, on: Boolean, color: Color, badge: String?, onClick: (() -> Unit)?) {
    Box(
        Modifier.size(Thumb).then(if (onClick != null) Modifier.press(role = Role.Checkbox, onClick = onClick) else Modifier.clip(Soft))
            .background(Ground).then(if (on) Modifier.border(2.dp, color, Soft) else Modifier),
        Alignment.Center,
    ) {
        if (file == null) Label("–", color = Muted)
        else AsyncImage(
            file, kind.label, Modifier.fillMaxSize().alpha(if (on) 1f else 0.5f),
            contentScale = if (kind == ArtKind.LOGO) ContentScale.Fit else ContentScale.Crop,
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

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Overlays(overlay: Overlay, s: UiState, vm: RelayViewModel) {
    if (overlay is Overlay.Compare) {
        Box(Modifier.fillMaxSize().background(Ground).clickable { vm.back() }) { Showcase(s) }
        return
    }
    val first = firstFocus(overlay::class)
    Box(Modifier.fillMaxSize().background(Color(0xE612171A)).clickable(enabled = false) {}.padding(16.dp), Alignment.Center) {
        // Keeps the D-pad inside the dialog.
        Column(Modifier.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().widthIn(max = 520.dp).clip(Soft).background(Panel).padding(20.dp), Arrangement.spacedBy(14.dp)) {
            when (overlay) {
                Overlay.Confirm -> {
                    val kept = s.items.count { it.keepAs.isNotEmpty() }
                    val replacing = s.items.count { it.replaces.isNotEmpty() } - kept
                    Label("Copy ${images(s.items.size)} to ${s.to.label}?", size = 20, bold = true, lines = 2)
                    Label((if (s.chosen.size == 1) "For ${s.chosen[0].target.name}." else "For ${s.chosen.size} games in ${s.system ?: "${s.systems.size} systems"}.") +
                        if (replacing + kept == 0) " Nothing already in ${s.to.label} will change." else "", color = Muted, lines = 4)
                    if (kept > 0) Label("$kept will go in front of images ${s.to.label} already has, which stay.", color = Muted, lines = 3)
                    if (replacing > 0) Warning("$replacing will replace art ${s.to.label} already has. The old files are backed up, so you can undo this.")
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
                    Label(overlay.body, color = Muted, lines = 8)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Done", Modifier.focusRequester(first)) { vm.back() }
                        overlay.undo?.let { Action("Undo", primary = false) { vm.undo(it) } }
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
                    Warning("This removes the images it copied and puts back any it replaced. It can't be redone.")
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
                    Label("Choose ${overlay.frontEnd.label}'s folder", size = 20, bold = true)
                    Label(overlay.dir?.path ?: "Storage", color = Muted, lines = 2)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(folders, key = { it.path }) { f ->
                            Row(Modifier.fillMaxWidth().press { vm.show(overlay.copy(dir = f)) }.background(Raised).padding(12.dp)) {
                                Label(if (overlay.dir == null && f.path == "/storage/emulated/0") "Internal storage" else f.name)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (overlay.dir == null && overlay.frontEnd in s.picked) Action("Find it for me") { vm.useRoot(overlay.frontEnd, null) }
                        overlay.dir?.let { Action("Use this folder") { vm.pick(overlay.frontEnd, it) } }
                        Action("Back", Modifier.focusRequester(first), primary = false) { vm.back() }
                    }
                }
                is Overlay.StartHere -> {
                    Label("No ${overlay.frontEnd.label} art here yet", size = 20, bold = true, lines = 2)
                    Label("If ${overlay.dir.name} is the folder ${overlay.frontEnd.label} uses, CoverRelay can put its art here.", color = Muted, lines = 4)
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
