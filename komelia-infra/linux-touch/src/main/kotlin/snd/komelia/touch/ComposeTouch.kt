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

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeScenePointer
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.Component
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import javax.swing.JComponent
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.roundToInt

private val logger = KotlinLogging.logger("ComposeTouch")

/** A Compose scene and the Swing component that hosts it (a [ComposePanel], or a [ComposeWindow]'s ComposeWindowPanel). */
@OptIn(InternalComposeUiApi::class)
internal class FoundScene(
    val panel: JComponent,
    val scene: ComposeScene,
    val onError: (Throwable) -> Boolean,
)

/**
 * The scene under a touch. Compose has no public way to hand a touch to a scene on the desktop.
 * Compose 1.12.1: ComposePanel._composeContainer, or ComposeWindow.composePanel (a ComposeWindowPanel)
 * ._composeContainer; then ComposeContainer.mediator -> ComposeSceneMediator.scene$delegate (Lazy).
 */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
internal object ComposeScenes {
    private const val WINDOW_PANEL = "androidx.compose.ui.awt.ComposeWindowPanel"
    private val logged = HashSet<String>()

    fun find(window: Window, under: Component?): FoundScene? {
        var c: Component? = under
        while (c != null && c !is ComposePanel && c.javaClass.name != WINDOW_PANEL) c = c.parent
        val panel: JComponent? =
            (c as? JComponent) ?: (window as? ComposeWindow)?.let { step(it, "composePanel") as? JComponent }
                ?: firstComposePanel(window)
        if (panel == null) {
            once("no Compose host under the touch (under=${under?.javaClass?.name}, window=${window.javaClass.name})")
            return null
        }
        val scene = of(panel) ?: return null
        val onError: (Throwable) -> Boolean = { e ->
            val handler = (panel as? ComposePanel)?.exceptionHandler ?: (window as? ComposeWindow)?.exceptionHandler
            handler?.onException(e)
            handler != null
        }
        return FoundScene(panel, scene, onError)
    }

    /** The Wayland main window is a plain JFrame holding a [ComposePanel]. */
    private fun firstComposePanel(c: Component): ComposePanel? =
        c as? ComposePanel ?: (c as? java.awt.Container)?.components?.firstNotNullOfOrNull { firstComposePanel(it) }

    fun of(panel: JComponent): ComposeScene? {
        val container = step(panel, "_composeContainer") ?: return null
        val mediator = step(container, "mediator") ?: return null
        val lazy = step(mediator, "scene\$delegate") ?: return null
        val scene = (lazy as? Lazy<*>)?.value as? ComposeScene
        once("scene path ${panel.javaClass.simpleName}._composeContainer(${container.javaClass.name}).mediator(${mediator.javaClass.name}).scene\$delegate(${lazy.javaClass.name}) -> ${scene?.javaClass?.name ?: "NOT a ComposeScene"}")
        return scene
    }

    /** Reads a private field, logging which one is missing when this Compose version moved it. */
    private fun step(owner: Any, field: String): Any? =
        try {
            owner.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(owner)
                .also { if (it == null) once("${owner.javaClass.name}.$field is null") }
        } catch (e: ReflectiveOperationException) {
            once("${owner.javaClass.name}.$field: $e")
            null
        } catch (e: RuntimeException) {
            once("${owner.javaClass.name}.$field: $e")
            null
        }

    private fun once(message: String) {
        if (logged.add(message)) logger.info { "ComposeScenes: $message" }
    }
}

/** The fingers on one [panel], as touches in its [scene]. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
internal class ComposeTouchTarget(
    private val window: Window,
    private val panel: JComponent,
    private val scene: ComposeScene,
    private val onError: (Throwable) -> Boolean,
) : TouchTarget {
    private val down = LinkedHashMap<Long, Finger>()

    override fun press(finger: Finger) {
        down[finger.id] = finger
        send(PointerEventType.Press, finger)
    }

    override fun move(finger: Finger) = send(PointerEventType.Move, finger)

    override fun release(finger: Finger) {
        // Still part of its own release, as a finger no longer down.
        send(PointerEventType.Release, finger)
        down.remove(finger.id)
    }

    override fun cancel() {
        down.clear()
        guarded { scene.cancelPointerInput() }
    }

    private fun send(
        type: PointerEventType,
        changed: Finger,
    ) = guarded {
        val origin = SwingUtilities.convertPoint(window, 0, 0, panel)
        val scale = panel.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        scene.sendPointerEvent(
            eventType = type,
            pointers =
                down.values.map {
                    ComposeScenePointer(
                        id = PointerId(it.id),
                        position = Offset(((it.x + origin.x) * scale).toFloat(), ((it.y + origin.y) * scale).toFloat()),
                        pressed = type != PointerEventType.Release || it !== changed,
                        type = PointerType.Touch,
                    )
                },
            timeMillis = changed.time,
        )
    }

    /** As the panel treats its mouse events: nothing once it is off its window, and its handler gets what the app throws. */
    private inline fun guarded(block: () -> Unit) {
        if (!panel.isDisplayable) return
        try {
            block()
        } catch (e: Throwable) {
            if (!onError(e)) throw e
        }
    }

    // The same panel is the same target, so a second finger on it joins the first.
    override fun equals(other: Any?) = other is ComposeTouchTarget && other.panel === panel

    override fun hashCode() = System.identityHashCode(panel)
}

/** A finger as the mouse's main button, for a [window]'s title bar or Swing content. Only its first finger counts. */
internal class MouseTouchTarget(
    private val window: Window,
    private val post: (MouseEvent) -> Unit,
) : TouchTarget {
    private var first: Finger? = null
    private var pressedX = 0.0
    private var pressedY = 0.0
    private var dragged = false

    override fun press(finger: Finger) {
        if (first != null) return
        first = finger
        pressedX = finger.x
        pressedY = finger.y
        send(MouseEvent.MOUSE_ENTERED, finger)
        send(MouseEvent.MOUSE_PRESSED, finger)
    }

    override fun move(finger: Finger) {
        if (finger !== first) return
        // A finger is never still: within this it is a tap.
        if (!dragged && maxOf(abs(finger.x - pressedX), abs(finger.y - pressedY)) < TAP_SLOP) return
        dragged = true
        send(MouseEvent.MOUSE_DRAGGED, finger)
    }

    override fun release(finger: Finger) {
        if (finger !== first) return
        send(MouseEvent.MOUSE_RELEASED, finger)
        if (!dragged) send(MouseEvent.MOUSE_CLICKED, finger)
        send(MouseEvent.MOUSE_EXITED, finger)
        first = null
        dragged = false
    }

    override fun cancel() {
        first?.let { send(MouseEvent.MOUSE_EXITED, it) }
        first = null
        dragged = false
    }

    private fun send(
        id: Int,
        finger: Finger,
    ) {
        if (!window.isShowing) return
        val held = id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_DRAGGED
        val isButton = id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED || id == MouseEvent.MOUSE_CLICKED
        val x = finger.x.roundToInt()
        val y = finger.y.roundToInt()
        val origin = window.locationOnScreen
        post(
            MouseEvent(
                window,
                id,
                finger.time,
                if (held) InputEvent.BUTTON1_DOWN_MASK else 0,
                x,
                y,
                origin.x + x,
                origin.y + y,
                if (isButton) 1 else 0,
                false,
                if (isButton) MouseEvent.BUTTON1 else MouseEvent.NOBUTTON,
            ),
        )
    }

    override fun equals(other: Any?) = other is MouseTouchTarget && other.window === window

    override fun hashCode() = System.identityHashCode(window)

    private companion object {
        const val TAP_SLOP = 10.0
    }
}
