package app.coverrelay.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.coverrelay.Overlay
import app.coverrelay.R
import app.coverrelay.RelayViewModel
import app.coverrelay.UiState
import app.coverrelay.core.FrontEnd
import kotlinx.coroutines.delay

/**
 * The app icon with the name beside it. CoverRelay, SaveSwap, DropRelay and FolderTree all use these proportions, so
 * change them together: the gap is 0.18 of the icon, and the name is 0.605 of it, in the system's bold.
 */
@Composable
fun Logo(icon: Dp, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(icon * 0.18f), Alignment.CenterVertically) {
    AppIcon(icon)
    val size = with(LocalDensity.current) { (icon * 0.605f).toSp() }
    Text("CoverRelay", color = Ink, fontSize = size, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em, maxLines = 1, softWrap = false)
}

/** The mark on its tile, as on the home screen. The thin edge shows the tile on a dark background. */
@Composable
private fun AppIcon(size: Dp) {
    val tile = RoundedCornerShape(size * 0.219f)
    Image(
        painterResource(R.drawable.mark), null,
        Modifier.size(size).background(colorResource(R.color.icon), tile).border(1.dp, Raised, tile),
    )
}

/** The icon's size when the logo has the screen to itself: it goes by the width, so it fills a small screen as well as a big one. */
@Composable
fun bigIcon() = (LocalConfiguration.current.screenWidthDp.dp * 0.19f).coerceIn(60.dp, 180.dp)

/** The logo, for a moment, when the app opens. Artwork is already being read behind it. */
@Composable
fun Opening() {
    var showing by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(1500); showing = false }
    AnimatedVisibility(showing, enter = EnterTransition.None, exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Ground).clickable(enabled = false) {}, Alignment.Center) { Logo(bigIcon()) }
    }
}

/** First run, step one. Also shown if access is turned off later. */
@Composable
fun Access(dual: Boolean, openSetting: () -> Unit) {
    val first = firstFocus(Unit)
    Page({ Action("Open the setting", Modifier.focusRequester(first), onClick = openSetting) }) {
        if (!dual) Logo(48.dp, Modifier.padding(bottom = 12.dp))
        Label("Let CoverRelay reach your artwork", size = 24, bold = true, lines = 2)
        Label("Your front ends keep artwork in their own folders. Turn on All files access, then come back here. CoverRelay only goes online to check for its own updates.", color = Muted, size = 15, lines = 6)
    }
}

/** First run, step two: what was found, with the chance to correct it. */
@Composable
fun Folders(s: UiState, vm: RelayViewModel) {
    val first = firstFocus(Unit)
    val enough = s.roots.size >= 2
    Page({ Action(if (enough || s.scanning) "Continue" else "Continue anyway", Modifier.focusRequester(first)) { vm.finishSetup() } }) {
        Label(if (s.scanning && s.roots.isEmpty()) "Finding your artwork" else if (s.roots.isEmpty()) "No artwork found" else "Is this your artwork?", size = 22, bold = true, lines = 2)
        Label(if (enough || s.scanning) "Nothing is copied until you choose to. Select one to change it." else "Copying needs two front ends. Select one to choose its folder yourself.", color = Muted, lines = 3)
        FrontEnd.entries.forEach { f ->
            val root = s.roots[f]
            val count = s.counts[f]
            Row(
                Modifier.fillMaxWidth().press { vm.show(Overlay.Browse(f, null)) }.background(Panel).padding(14.dp, 10.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Label(f.label, Modifier.width(84.dp), if (root == null) Muted else f.color, 15, bold = true)
                Column(Modifier.weight(1f)) {
                    Label(
                        when {
                            root == null -> if (f in s.looking) "Looking" else if (f == FrontEnd.RETROHRAI || f == FrontEnd.NEOSTATION) "Choose its folder if you use it" else "Not found"
                            f in s.looking -> if (count == null) "Counting games" else "%,d games so far".format(count)
                            count == null || count == 0 -> "No art yet"
                            else -> "%,d %s with art".format(count, if (count == 1) "game" else "games")
                        },
                    )
                    root?.let { Label(it.path.removePrefix("/storage/emulated/0/").removeSuffix("/iiSULauncher/assets/media/roms/consoles").removeSuffix("/downloaded_media"), color = Muted, size = 12, lines = 2) }
                }
                Label(if (root == null) "Choose" else "Change", color = Muted, bold = true)
            }
        }
        Warning("This early beta is still being tested and could have bugs. Back up your artwork first, and start with one game.")
    }
}

/** Content that scrolls if it must, above a button that always shows. */
@Composable
private fun Page(button: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp, 12.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), content = content)
            button()
        }
    }
}
