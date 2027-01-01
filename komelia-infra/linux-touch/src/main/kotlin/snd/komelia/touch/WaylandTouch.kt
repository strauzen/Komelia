/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
// Adapted from vitorpamplona/amethyst PR #5161, commit cf7f1aa59d3d75e735e49aac0876fe77cd76334e.
package snd.komelia.touch

import androidx.compose.ui.InternalComposeUiApi
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.Dialog
import java.awt.EventQueue
import java.awt.Window
import java.awt.event.MouseEvent
import java.lang.reflect.Method
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

private val logger = KotlinLogging.logger("WaylandTouch")

/**
 * Makes a touchscreen work when the app draws natively on Wayland ([WaylandDisplay]).
 *
 * The runtime reports no touch there, so [WaylandTouchscreen] reads it and this hands every finger to
 * the Compose scene under it as a touch, which is what makes lists follow the finger and glide, and
 * long presses and pinches work. A title bar the runtime draws, and anything else that is not Compose,
 * gets a click of the mouse instead.
 */
object WaylandTouch {
    /**
     * Once [WaylandDisplay.configure] has run. Without a touchscreen nothing starts: the reader wakes
     * with every event of the connection, not only its own. One plugged in later needs a restart.
     */
    private var installed = false

    /** Call once the main [window] exists. Logs every check so the owner's log shows where it stopped. */
    fun installIfNeeded(window: Window) {
        val linux = System.getProperty("os.name") == "Linux"
        val touchscreen = linux && InputDevices.hasTouchscreen()
        val active = linux && WaylandDisplay.isActive
        logger.info { "WaylandTouch: linux=$linux touchscreen found=$touchscreen waylandActive=$active toolkit=${java.awt.Toolkit.getDefaultToolkit().javaClass.name}" }
        if (!linux || !touchscreen || !active) {
            logger.info { "WaylandTouch: not installed" }
            return
        }
        if (installed) return
        installed = true
        try {
            val runtime = WaylandRuntime()
            val routers = HashMap<Long, TouchRouter>()
            WaylandTouchscreen.listen(runtime.display()) { touchscreen, events ->
                EventQueue.invokeLater {
                    val router = routers.getOrPut(touchscreen) { TouchRouter(runtime::pressed) }
                    events.forEach(router::dispatch)
                }
            }
            logger.info { "WaylandTouch: installed" }
        } catch (e: ReflectiveOperationException) {
            logger.warn(e) { "The touchscreen won't work: this runtime is not the one expected" }
        } catch (e: RuntimeException) {
            logger.warn(e) { "The touchscreen won't work: the runtime's Wayland package is closed" }
        } catch (e: LinkageError) {
            logger.warn(e) { "The touchscreen won't work: libwayland-client is missing or too old" }
        }
    }
}

/** What this needs of the runtime's own Wayland toolkit. None of it is public: see `--add-opens` in the build. */
internal class WaylandRuntime {
    private val toolkit = load("sun.awt.wl.WLToolkit")
    private val peerFromSurface = toolkit.method("peerFromSurface", Long::class.java)
    private val getInputState = toolkit.method("getInputState")
    private val inputState = load("sun.awt.wl.WLInputState")
    private val setInputState = toolkit.method("setInputState", inputState)
    private val inputStateFields = inputState.recordComponents.onEach { it.accessor.isAccessible = true }
    private val newInputState = inputState.getDeclaredConstructor(*inputStateFields.map { it.type }.toTypedArray()).apply { isAccessible = true }
    private val newSerial = load("sun.awt.wl.WLInputSerial").getDeclaredConstructor(Long::class.java).apply { isAccessible = true }
    private val windowPeer = load("sun.awt.wl.WLWindowPeer")
    private val getWindow = windowPeer.method("getTarget")
    private val postMouseEvent = windowPeer.method("postMouseEvent", MouseEvent::class.java)
    private val wlDisplay = load("sun.awt.wl.WLDisplay")
    private val getInstance = wlDisplay.method("getInstance")
    private val getDisplayPtr = wlDisplay.method("getDisplayPtr")

    init {
        logger.info { "Resolved WLToolkit.peerFromSurface/getInputState/setInputState, WLInputState(${inputStateFields.joinToString { it.name }}), WLInputSerial(long), WLWindowPeer.getTarget/postMouseEvent, WLDisplay.getInstance/getDisplayPtr" }
    }

    fun display(): Long {
        val ptr = getDisplayPtr.invoke(getInstance.invoke(null)) as Long
        logger.info { "WLDisplay.getInstance().getDisplayPtr()=0x${ptr.toString(16)}" }
        return ptr
    }

    @OptIn(InternalComposeUiApi::class)
    fun pressed(event: TouchEvent.Down): TouchTarget? {
        val peer = peerFromSurface.invoke(null, event.surface)
        val window = peer?.let { getWindow.invoke(it) } as? Window
        logger.info { "Touch down finger=${event.finger} at ${event.x},${event.y} surface=0x${event.surface.toString(16)} peer=${peer?.javaClass?.name} window=${window?.javaClass?.name}" }
        if (peer == null || window == null) return null
        if (isBlocked(window)) {
            logger.info { "Touch dropped: a modal dialog blocks ${window.javaClass.name}" }
            return null
        }
        remember(event.serial)
        val under = SwingUtilities.getDeepestComponentAt(window, event.x.roundToInt(), event.y.roundToInt())
        val found = ComposeScenes.find(window, under)
        val target = if (found != null) ComposeTouchTarget(window, found.panel, found.scene, found.onError) else MouseTouchTarget(window) { postMouseEvent.invoke(peer, it) }
        logger.info { "Touch target: ${target.javaClass.simpleName} (under=${under?.javaClass?.name})" }
        return target
    }

    /**
     * The compositor lets an app set the clipboard, move its window or open a menu only in answer to
     * the user, and the proof is the serial of the event: the runtime looks for a button's.
     */
    private fun remember(serial: Long) {
        val now = getInputState.invoke(null)
        val stamp = newSerial.newInstance(serial)
        val values =
            inputStateFields.map {
                if (it.name == "pointerButtonSerial" || it.name == "latestInputSerial") stamp else it.accessor.invoke(now)
            }
        setInputState.invoke(null, newInputState.newInstance(*values.toTypedArray()))
    }

    /** A modal dialog is open above [window]. AWT holds back the mouse and the keyboard by itself. */
    private fun isBlocked(window: Window) = Window.getWindows().any { it !== window && it is Dialog && it.isModal && it.isVisible && window.owner !== it }

    // Not initialised: WLToolkit's static set-up only works on a Wayland session, and looking members up needs none.
    private fun load(name: String) = Class.forName(name, false, ClassLoader.getSystemClassLoader())

    private fun Class<*>.method(
        name: String,
        vararg parameters: Class<*>,
    ): Method = getDeclaredMethod(name, *parameters).apply { isAccessible = true }
}
