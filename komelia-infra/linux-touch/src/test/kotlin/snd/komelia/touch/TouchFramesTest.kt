package snd.komelia.touch

import kotlin.test.Test
import kotlin.test.assertEquals

class TouchFramesTest {
    private val batches = ArrayList<List<TouchEvent>>()
    private val frames = TouchFrames { batches += it }

    private val down = TouchEvent.Down(finger = 0, surface = 1, x = 2.0, y = 3.0, time = 4, serial = 5)
    private val motion = TouchEvent.Motion(finger = 0, x = 6.0, y = 7.0, time = 8)
    private val up = TouchEvent.Up(finger = 0, time = 9)

    @Test
    fun aDownWaitsForItsFrame() {
        frames.add(down)
        assertEquals(emptyList<List<TouchEvent>>(), batches)

        frames.frame()
        assertEquals(listOf(listOf<TouchEvent>(down)), batches)
    }

    @Test
    fun aLiftIsDeliveredWithoutAFrame() {
        frames.add(down)
        frames.frame()
        frames.add(up)

        assertEquals(listOf(listOf(down), listOf<TouchEvent>(up)), batches)
    }

    @Test
    fun aLiftCarriesPendingMotion() {
        frames.add(motion)
        frames.add(up)

        assertEquals(listOf(listOf(motion, up)), batches)
    }

    @Test
    fun aCancelIsDeliveredAtOnce() {
        frames.add(TouchEvent.Cancel)

        assertEquals(listOf(listOf<TouchEvent>(TouchEvent.Cancel)), batches)
    }

    @Test
    fun anEmptyFrameDeliversNothing() {
        frames.frame()

        assertEquals(emptyList<List<TouchEvent>>(), batches)
    }
}
