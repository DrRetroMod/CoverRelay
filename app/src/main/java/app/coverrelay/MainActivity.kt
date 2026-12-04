package app.coverrelay

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Presentation
import android.content.Intent
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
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
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.coverrelay.ui.Controls
import app.coverrelay.ui.Opening
import app.coverrelay.ui.RelayTheme
import app.coverrelay.ui.Showcase
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: RelayViewModel by viewModels()
    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private var second: SecondScreen? = null
    private var started = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = updateSecondScreen()
        override fun onDisplayRemoved(id: Int) = updateSecondScreen()
        override fun onDisplayChanged(id: Int) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            vm.state.map { it.useSecond }.distinctUntilChanged().collect { window.decorView.post { updateSecondScreen() } }
        }
        lifecycleScope.launch {
            vm.state.map { it.overlay is Overlay.Copying }.distinctUntilChanged().collect { copying ->
                if (copying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        displays.registerDisplayListener(displayListener, null)
        updateSecondScreen()
    }

    override fun onResume() { super.onResume(); vm.refresh() }

    override fun onStop() {
        started = false
        displays.unregisterDisplayListener(displayListener)
        second?.dismiss()
        second = null
        super.onStop()
    }

    /** Opened from here, not the second screen, where our own window would cover it. */
    private fun openAccessSetting() {
        val app = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        runCatching { startActivity(app) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
    }

    private fun updateSecondScreen() {
        if (!started) return
        val here = display?.displayId ?: Display.DEFAULT_DISPLAY
        val available = displays.displays.firstOrNull { it.displayId != here && it.state != Display.STATE_OFF }
        val other = available.takeIf { vm.state.value.useSecond }
        if (second?.display?.displayId != other?.displayId) {
            second?.dismiss()
            // The other screen still has the gamepad, if that's where one screen was chosen. This takes it back.
            if (second != null && other == null && available != null) {
                startActivity(Intent(this, javaClass), ActivityOptions.makeBasic().setLaunchDisplayId(here).toBundle())
            }
            second = other?.let { runCatching { SecondScreen(it).apply { show() } }.getOrNull() }
        }
        vm.setDual(second != null, available != null)
    }

    /** The gamepad talks to whichever screen has focus, but should always drive the controls. */
    @SuppressLint("RestrictedApi") // A public Activity method that androidx marks as restricted by mistake.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val s = vm.state.value
        val screen = second
        return if (screen != null && s.dual && s.controlsOnSecond) screen.drive(event) else drive(event) { super.dispatchKeyEvent(it) }
    }

    private fun drive(event: KeyEvent, pass: (KeyEvent) -> Boolean): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val idle = vm.state.value.overlay == null
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> return pass(KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount))
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (down && !vm.back()) moveTaskToBack(true)
            KeyEvent.KEYCODE_BUTTON_X -> if (down && idle) secondary(vm)
            KeyEvent.KEYCODE_BUTTON_Y -> if (down && idle) vm.askToCopy()
            KeyEvent.KEYCODE_BUTTON_THUMBL -> if (down && idle) vm.toggleAll()
            KeyEvent.KEYCODE_BUTTON_L1 -> if (down && idle) vm.cycleSystem(-1)
            KeyEvent.KEYCODE_BUTTON_R1 -> if (down && idle) vm.cycleSystem(1)
            else -> return pass(event)
        }
        return true
    }

    private inner class SecondScreen(display: Display) : Presentation(this, display) {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setCancelable(false)
            val view = ComposeView(context).apply {
                setContent {
                    val s by vm.state.collectAsStateWithLifecycle()
                    RelayTheme(s) { if (s.controlsOnSecond) Controls(s, vm, ::openAccessSetting) else Showcase(s) }
                }
            }
            window!!.decorView.let {
                it.setViewTreeLifecycleOwner(this@MainActivity)
                it.setViewTreeViewModelStoreOwner(this@MainActivity)
                it.setViewTreeSavedStateRegistryOwner(this@MainActivity)
            }
            setContentView(view)
            window!!.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean =
            if (vm.state.value.controlsOnSecond) drive(event) else this@MainActivity.dispatchKeyEvent(event)

        fun drive(event: KeyEvent): Boolean {
            // Keys forwarded from the other screen don't end touch mode here by themselves.
            val content = (window!!.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup).getChildAt(0)
            if (content?.isInTouchMode == true && event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER) content.requestFocusFromTouch()
            return this@MainActivity.drive(event) { super.dispatchKeyEvent(it) }
        }
    }
}

/** X: with one screen it opens the comparison; with two, that is already showing, so it swaps the screens. */
fun secondary(vm: RelayViewModel) {
    if (vm.state.value.dual) vm.swapScreens() else if (vm.state.value.game != null) vm.show(Overlay.Compare)
}
