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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TouchRouterTest {
    private class Recorder(
        val name: String,
        val log: MutableList<String>,
    ) : TouchTarget {
        val ids = mutableListOf<Long>()

        override fun press(finger: Finger) {
            ids += finger.id
            log += "$name press ${finger.x},${finger.y}"
        }

        override fun move(finger: Finger) {
            log += "$name move ${finger.x},${finger.y}"
        }

        override fun release(finger: Finger) {
            log += "$name release ${finger.x},${finger.y}"
        }

        override fun cancel() {
            log += "$name cancel"
        }
    }

    private val log = mutableListOf<String>()
    private val left = Recorder("left", log)
    private val right = Recorder("right", log)
    private val router =
        TouchRouter {
            when (it.surface) {
                1L -> left
                2L -> right
                else -> null
            }
        }

    private fun down(
        finger: Int,
        surface: Long,
        x: Double = 1.0,
        y: Double = 2.0,
    ) = router.dispatch(TouchEvent.Down(finger, surface, x, y, time = 100, serial = 7))

    @Test
    fun aFingerStaysWithWhatItWentDownOn() {
        down(0, surface = 1)
        router.dispatch(TouchEvent.Motion(0, 900.5, -3.0, 110))
        router.dispatch(TouchEvent.Up(0, 120))
        assertEquals(listOf("left press 1.0,2.0", "left move 900.5,-3.0", "left release 900.5,-3.0"), log)
    }

    @Test
    fun twoFingersGoToTheirOwnTargets() {
        down(0, surface = 1)
        down(1, surface = 2)
        router.dispatch(TouchEvent.Up(0, 120))
        router.dispatch(TouchEvent.Motion(1, 5.0, 5.0, 130))
        assertEquals(listOf("left press 1.0,2.0", "right press 1.0,2.0", "left release 1.0,2.0", "right move 5.0,5.0"), log)
    }

    @Test
    fun theSameFingerNumberIsANewFingerEachTime() {
        repeat(2) {
            down(0, surface = 1)
            router.dispatch(TouchEvent.Up(0, 120))
        }
        assertNotEquals(left.ids[0], left.ids[1])
        assertTrue(left.ids.none { it == 0L }, "0 is the mouse")
    }

    @Test
    fun aCancelReachesEachTargetOnceAndEndsItsFingers() {
        down(0, surface = 1)
        down(1, surface = 1)
        log.clear()
        router.dispatch(TouchEvent.Cancel)
        router.dispatch(TouchEvent.Motion(0, 5.0, 5.0, 130))
        router.dispatch(TouchEvent.Up(1, 140))
        assertEquals(listOf("left cancel"), log)
    }

    @Test
    fun aGhostTapIsCancelledNotReleased() {
        // The Surface's screen reports 10 ms unmoved touches right after real swipes (checkpoint 2 log).
        down(0, surface = 1)
        router.dispatch(TouchEvent.Up(0, 110))
        assertEquals(listOf("left press 1.0,2.0", "left cancel"), log)
    }

    @Test
    fun aQuickRealTapIsReleased() {
        down(0, surface = 1)
        router.dispatch(TouchEvent.Up(0, 140))
        assertEquals(listOf("left press 1.0,2.0", "left release 1.0,2.0"), log)
    }

    @Test
    fun aShortTouchBesideAnotherFingerIsReleasedSoThePinchSurvives() {
        down(0, surface = 1)
        down(1, surface = 1)
        log.clear()
        router.dispatch(TouchEvent.Up(1, 110))
        assertEquals(listOf("left release 1.0,2.0"), log)
    }

    @Test
    fun aTouchOnNothingIsIgnored() {
        down(0, surface = 9)
        router.dispatch(TouchEvent.Motion(0, 5.0, 5.0, 130))
        router.dispatch(TouchEvent.Up(0, 140))
        assertEquals(emptyList(), log)
    }
}
