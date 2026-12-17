package app.coverrelay

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.coverrelay.ui.Controls
import app.coverrelay.ui.Opening
import app.coverrelay.ui.RelayTheme
import app.coverrelay.ui.Showcase
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        /** This screen, while it exists: [SecondActivity] shows the same state. Main thread only. */
        @SuppressLint("StaticFieldLeak") var now: MainActivity? = null
            private set
    }

    internal val vm: RelayViewModel by viewModels()
    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private var second: SecondActivity? = null
    /** Android put the second screen on this one's display, so it isn't tried again until something changes. */
    private var notAllowed = false
    private val openSecond = Runnable { openSecond() }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { notAllowed = false; openSoon() }
        // Android would move the second screen over this one.
        override fun onDisplayRemoved(id: Int) { if (second?.on == id) closeSecond(); showDual() }
        override fun onDisplayChanged(id: Int) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        now = this
        displays.registerDisplayListener(displayListener, null)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            val s by vm.state.collectAsStateWithLifecycle()
            RelayTheme(s) {
                if (s.dual && s.controlsOnSecond) Showcase(s) else Controls(s, vm, ::openAccessSetting)
                Opening()
            }
        }
        lifecycleScope.launch {
            // Posted, because the tap that changes this may come from the screen about to close.
            vm.state.map { it.useSecond }.distinctUntilChanged().collect { use -> window.decorView.post { if (use) openSoon() else useOne() } }
        }
        lifecycleScope.launch {
            vm.state.map { it.overlay is Overlay.Copying }.distinctUntilChanged().collect { keepAwake() }
        }
    }

    override fun onStart() { super.onStart(); showDual() }

    override fun onResume() { super.onResume(); vm.refresh(); Updates.opened(this); openSoon() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); notAllowed = false; openSoon() }

    override fun onDestroy() {
        displays.unregisterDisplayListener(displayListener)
        window.decorView.removeCallbacks(openSecond)
        closeSecond()
        if (now === this) now = null
        super.onDestroy()
    }

    /** Lets the new version open itself after an update. */
    internal fun openRestartSetting() {
        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
    }

    /** Opened from here, not the second screen, where our own window would cover it. */
    internal fun openAccessSetting() {
        val app = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        runCatching { startActivity(app) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
    }

    // The second screen is an ordinary activity on the other display, started once this one is up.

    private val here get() = display?.displayId ?: Display.DEFAULT_DISPLAY

    private fun openSoon() {
        window.decorView.removeCallbacks(openSecond)
        window.decorView.postDelayed(openSecond, 500)
    }

    private fun openSecond() {
        showDual()
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || notAllowed || !vm.state.value.useSecond) return
        val other = OtherScreen.other(this, here) ?: return say("No other screen found.")
        if (second?.shown == true && second?.display?.displayId == other.displayId) return
        say("Asked Android to open on screen ${other.displayId}, but it hasn't yet.")
        val intent = Intent(this, SecondActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        runCatching { startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(other.displayId).toBundle()) }
            .onFailure { Log.w("CoverRelay", "second screen", it); say("Android refused screen ${other.displayId} (${it.javaClass.simpleName}).") }
    }

    /** What happened with the other screen, shown in Options. */
    private fun say(what: String) = vm.setScreenNote("This is screen $here. $what")

    private fun closeSecond() {
        val old = second ?: return
        second = null
        old.finishAndRemoveTask()
        showDual()
    }

    private fun useOne() {
        val open = second != null
        closeSecond()
        say("Using one screen.")
        // The other screen still has the gamepad, if that's where one screen was chosen. This takes it back.
        if (open && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            startActivity(Intent(this, javaClass), ActivityOptions.makeBasic().setLaunchDisplayId(here).toBundle())
        }
    }

    /** From [SecondActivity], as it's made. False if Android put it on this screen instead of the other. */
    internal fun secondOpened(opened: SecondActivity): Boolean {
        if (opened.on == here) { notAllowed = true; say("Android put the second window on this screen instead."); return false }
        // One screen was chosen while it was opening.
        if (!vm.state.value.useSecond) return false
        val old = second
        second = opened
        old?.finishAndRemoveTask()
        return true
    }

    /** From [SecondActivity]: it came into view, went out of it, or closed. */
    internal fun secondChanged(changed: SecondActivity, closed: Boolean = false) {
        if (second !== changed) return
        if (closed) second = null
        say(if (closed) "The window on screen ${changed.on} was closed." else if (changed.shown) "The second window is open on screen ${changed.on}." else "The window on screen ${changed.on} is open but not in view.")
        showDual()
    }

    private fun showDual() {
        vm.setDual(second?.shown == true)
        keepAwake()
    }

    /** Neither screen turns off during a copy. */
    private fun keepAwake() = listOfNotNull(window, second?.window).forEach {
        if (vm.state.value.overlay is Overlay.Copying) it.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else it.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** The gamepad talks to whichever screen has focus, but should always drive the controls. */
    @SuppressLint("RestrictedApi") // A public Activity method that androidx marks as restricted by mistake.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = route(event)

    /** A key from either screen, to the one with the controls. */
    @SuppressLint("RestrictedApi")
    internal fun route(event: KeyEvent): Boolean {
        val screen = second?.takeIf { it.shown && vm.state.value.controlsOnSecond }
        return drive(event) { key ->
            endTouchMode(screen ?: this, key)
            if (screen != null) screen.press(key) else super.dispatchKeyEvent(key)
        }
    }

    /** Keys forwarded from the other screen don't end touch mode by themselves. */
    private fun endTouchMode(screen: Activity, event: KeyEvent) {
        if (event.keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER) return
        val content = (screen.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) as? ViewGroup)?.getChildAt(0)
        if (content?.isInTouchMode == true) content.requestFocusFromTouch()
    }

    private fun drive(event: KeyEvent, pass: (KeyEvent) -> Boolean): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val idle = vm.state.value.overlay == null
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> return pass(KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount))
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (down && !vm.back()) { closeSecond(); moveTaskToBack(true) }
            KeyEvent.KEYCODE_BUTTON_X -> if (down && idle) secondary(vm)
            KeyEvent.KEYCODE_BUTTON_Y -> if (down && idle) vm.askToCopy()
            KeyEvent.KEYCODE_BUTTON_THUMBL -> if (down && idle) vm.toggleAll()
            KeyEvent.KEYCODE_BUTTON_L1 -> if (down && idle) vm.cycleSystem(-1)
            KeyEvent.KEYCODE_BUTTON_R1 -> if (down && idle) vm.cycleSystem(1)
            else -> return pass(event)
        }
        return true
    }
}

/** X: with one screen it opens the comparison; with two, that is already showing, so it swaps the screens. */
fun secondary(vm: RelayViewModel) {
    if (vm.state.value.dual) vm.swapScreens() else if (vm.state.value.game != null) vm.show(Overlay.Compare)
}
