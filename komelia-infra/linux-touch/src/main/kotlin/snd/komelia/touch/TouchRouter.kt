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

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.math.hypot

private val logger = KotlinLogging.logger("TouchRouter")

/** What a touchscreen reports, in the order it happened. Positions are in the surface's own units. */
internal sealed interface TouchEvent {
    /** [surface] is the `wl_surface*` touched; [serial] proves to the compositor that the user acted. */
    data class Down(
        val finger: Int,
        val surface: Long,
        val x: Double,
        val y: Double,
        val time: Long,
        val serial: Long,
    ) : TouchEvent

    data class Motion(
        val finger: Int,
        val x: Double,
        val y: Double,
        val time: Long,
    ) : TouchEvent

    data class Up(
        val finger: Int,
        val time: Long,
    ) : TouchEvent

    /** The compositor took every finger over for a gesture of its own. */
    data object Cancel : TouchEvent
}

/** One finger on the screen, in its window's coordinates. [id] is never reused, [time] is the wall clock's. */
internal class Finger(
    val id: Long,
    var x: Double,
    var y: Double,
    var time: Long,
)

/** What a finger went down on; it keeps getting that finger until it lifts, wherever it moves. */
internal interface TouchTarget {
    fun press(finger: Finger)

    fun move(finger: Finger)

    fun release(finger: Finger)

    fun cancel()
}

/**
 * Follows the fingers of one touchscreen and gives each to the target it went down on. [pressed] finds
 * that target, or null where nothing takes it; two fingers on one panel share its target. Event thread.
 */
internal class TouchRouter(
    private val pressed: (TouchEvent.Down) -> TouchTarget?,
) {
    private class Held(
        val finger: Finger,
        val target: TouchTarget,
    ) {
        // For the lift log line, to see why a gesture became a tap or got stuck (checkpoint 2).
        val startX = finger.x
        val startY = finger.y
        val startTime = finger.time
        var moves = 0
    }

    private val held = HashMap<Int, Held>()
    private var clockOffset = 0L

    fun dispatch(event: TouchEvent) {
        when (event) {
            is TouchEvent.Down -> {
                // The compositor's clock starts anywhere: set against this one's at each gesture.
                if (held.isEmpty()) clockOffset = System.currentTimeMillis() - event.time
                val found = pressed(event) ?: return
                val target = held.values.firstOrNull { it.target == found }?.target ?: found
                val finger = Finger(++lastId, event.x, event.y, event.time + clockOffset)
                held[event.finger] = Held(finger, target)
                target.press(finger)
            }

            is TouchEvent.Motion -> {
                val moved = held[event.finger] ?: return
                moved.finger.x = event.x
                moved.finger.y = event.y
                moved.finger.time = event.time + clockOffset
                moved.moves++
                moved.target.move(moved.finger)
            }

            is TouchEvent.Up -> {
                val lifted = held.remove(event.finger) ?: return
                lifted.finger.time = event.time + clockOffset
                logger.info {
                    "Touch up finger=${event.finger} travel=${hypot(lifted.finger.x - lifted.startX, lifted.finger.y - lifted.startY).toInt()} " +
                        "moves=${lifted.moves} after=${lifted.finger.time - lifted.startTime}ms still held=${held.size}"
                }
                // The Surface's screen reports ghost touches: a lone, unmoved lift this fast is no finger
                // (real taps take 40 ms or more), so end it as a cancel and nothing reads it as a tap.
                val ghost = held.isEmpty() && lifted.moves == 0 && lifted.finger.time - lifted.startTime < GHOST_MS
                if (ghost) lifted.target.cancel() else lifted.target.release(lifted.finger)
            }

            TouchEvent.Cancel -> {
                logger.info { "Touch cancel: compositor took ${held.size} finger(s)" }
                val targets = held.values.mapTo(HashSet()) { it.target }
                held.clear()
                targets.forEach(TouchTarget::cancel)
            }
        }
    }

    private companion object {
        const val GHOST_MS = 25
        // Compose numbers the mouse 0.
        var lastId = 0L
    }
}
