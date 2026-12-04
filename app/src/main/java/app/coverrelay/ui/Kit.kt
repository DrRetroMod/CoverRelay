package app.coverrelay.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.coverrelay.UiState
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.io.File
import app.coverrelay.core.FrontEnd

val Ground = Color(0xFF12171A)
val Panel = Color(0xFF1C2327)
val Raised = Color(0xFF2A3338)
val Ink = Color(0xFFF1F3EE)
/** The logo's red, used until there's a destination to take a colour from. */
val Brand = Color(0xFFE5432D)
val Muted = Color(0xFFA3AFB3)
val Caution = Color(0xFFFFD166)
val Soft = RoundedCornerShape(10.dp)

/** Each front end has a colour, and the app takes on the colour of wherever the art is going. */
val FrontEnd.color: Color
    get() = when (this) {
        FrontEnd.IISU -> Color(0xFF5CC8E8)
        FrontEnd.COCOON -> Color(0xFFF4A259)
        FrontEnd.ESDE -> Color(0xFF9AD06B)
    }

@Composable
fun RelayTheme(s: UiState, content: @Composable () -> Unit) {
    MaterialTheme(darkColorScheme(primary = if (s.access && s.ready) s.to.color else Brand, onPrimary = Ground, background = Ground, surface = Panel, onSurface = Ink)) {
        CompositionLocalProvider(LocalReads provides s.reads) { Surface(Modifier.fillMaxSize(), color = Ground, contentColor = Ink, content = content) }
    }
}

private val LocalReads = compositionLocalOf { 0 }

/** A picture straight from its file. Each time storage is read, it checks whether the file has been replaced. */
@Composable
fun Art(file: File, name: String?, modifier: Modifier, scale: ContentScale) {
    val (context, reads) = LocalContext.current to LocalReads.current
    val request = remember(file, reads) { ImageRequest.Builder(context).data(file).setParameter("reads", reads, memoryCacheKey = null).build() }
    AsyncImage(request, name, modifier, contentScale = scale)
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Ink, size: Int = 14, bold: Boolean = false, lines: Int = 1) =
    Text(text, modifier, color, size.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        lineHeight = (size * 1.35f).sp, maxLines = lines, overflow = TextOverflow.Ellipsis)

/** For things worth a pause before going on. */
@Composable
fun Warning(text: String) = Row(
    Modifier.fillMaxWidth().clip(Soft).background(Caution.copy(alpha = 0.12f)).padding(12.dp, 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(22.dp).background(Caution, CircleShape), Alignment.Center) { Label("!", color = Ground, bold = true) }
    Label(text, Modifier.weight(1f), Caution, lines = 4)
}

/** False for everything behind a dialog, so neither touch nor gamepad can reach it. */
val LocalReachable = compositionLocalOf { true }

/** Clickable with a focus ring that reads at arm's length on a handheld. */
fun Modifier.press(shape: Shape = Soft, enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit) = composed {
    val source = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    onFocusChanged { focused = it.isFocused }.clip(shape)
        .then(if (focused) Modifier.border(3.dp, Ink, shape) else Modifier)
        .clickable(source, LocalIndication.current, enabled && LocalReachable.current, role = role, onClick = onClick)
}

/** Puts the gamepad on one control as soon as a screen or dialog opens. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun firstFocus(key: Any): FocusRequester {
    val first = remember(key) { FocusRequester() }
    val input = LocalInputModeManager.current
    LaunchedEffect(key) {
        // After a touch nothing can hold focus until the input mode changes, and A would do nothing.
        input.requestInputMode(InputMode.Keyboard)
        runCatching { first.requestFocus() }
    }
    return first
}

@Composable
fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 40.dp).press(onClick = onClick).background(if (selected) color else Raised).padding(horizontal = 12.dp),
        Alignment.Center,
    ) { Label(text, color = if (selected) Ground else Ink, bold = selected) }
}

@Composable
fun Action(text: String, modifier: Modifier = Modifier, primary: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).press(onClick = onClick)
            .background(if (primary) MaterialTheme.colorScheme.primary else Raised).padding(horizontal = 20.dp),
        Alignment.Center,
    ) { Label(text, color = if (primary) Ground else Ink, size = 15, bold = true) }
}

/** The face buttons and what they do right now. Each entry can be tapped too. */
@Composable
fun Legend(entries: List<Triple<String, String, (() -> Unit)?>>) {
    Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp), Arrangement.End, Alignment.CenterVertically) {
        entries.forEach { (key, text, onClick) ->
            // Y is always the main action.
            val main = key == "Y" && onClick != null
            Row(
                // Reached by its own button, so it stays out of D-pad order.
                Modifier.height(48.dp).padding(vertical = 4.dp).clip(Soft)
                    .background(if (main) MaterialTheme.colorScheme.primary else Color.Transparent).alpha(if (onClick == null) 0.4f else 1f)
                    .then(if (onClick != null) Modifier.focusProperties { canFocus = false }.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = 10.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Box(Modifier.size(22.dp).background(if (main) Ground else Ink, CircleShape), Alignment.Center) {
                    Label(key, color = if (main) Ink else Ground, size = 12, bold = true)
                }
                Label(text, color = if (main) Ground else Ink, bold = true)
            }
        }
    }
}
