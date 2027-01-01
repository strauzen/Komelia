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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WaylandDisplayTest {
    private fun skip(
        os: String = "Linux",
        env: Map<String, String> = emptyMap(),
        hasSocket: Boolean = true,
        hasToolkit: Boolean = true,
        hasTouchscreen: Boolean = true,
    ) = waylandSkipReason(os, env, hasSocket, hasToolkit, hasTouchscreen)

    @Test
    fun notLinux() {
        assertNotNull(skip(os = "Windows 11"))
    }

    @Test
    fun x11Forced() {
        assertNotNull(skip(env = mapOf("KOMELIA_X11" to "1")))
    }

    @Test
    fun noSocket() {
        assertNotNull(skip(hasSocket = false))
    }

    @Test
    fun noToolkit() {
        assertNotNull(skip(hasToolkit = false))
    }

    @Test
    fun noTouchscreen() {
        assertNotNull(skip(hasTouchscreen = false))
    }

    @Test
    fun allPresentStartsWayland() {
        assertNull(skip())
    }

    @Test
    fun openGlWithXwayland() {
        assertEquals("OPENGL", renderApiFor(null, mapOf("DISPLAY" to ":0")))
    }

    @Test
    fun softwareWithoutDisplay() {
        assertEquals("SOFTWARE", renderApiFor(null, emptyMap()))
    }

    @Test
    fun blankDisplayIsSoftware() {
        assertEquals("SOFTWARE", renderApiFor(null, mapOf("DISPLAY" to " ")))
    }

    @Test
    fun userChoiceWins() {
        assertNull(renderApiFor("SOFTWARE", mapOf("DISPLAY" to ":0")))
        assertNull(renderApiFor(null, mapOf("DISPLAY" to ":0", "SKIKO_RENDER_API" to "SOFTWARE")))
    }
}
