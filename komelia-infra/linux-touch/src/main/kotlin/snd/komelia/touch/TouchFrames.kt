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

/**
 * Groups one seat's events until `wl_touch.frame`. A lift or a cancel goes out at once: GNOME (mutter)
 * sends no frame after an up, so a tap waited for the next touch and became a long press.
 */
internal class TouchFrames(
    private val onFrame: (List<TouchEvent>) -> Unit,
) {
    private val batch = ArrayList<TouchEvent>()

    fun add(event: TouchEvent) {
        batch += event
        if (event is TouchEvent.Up || event is TouchEvent.Cancel) frame()
    }

    fun frame() {
        if (batch.isEmpty()) return
        // cleared first: a listener that throws must not get these again
        val out = batch.toList()
        batch.clear()
        onFrame(out)
    }
}
