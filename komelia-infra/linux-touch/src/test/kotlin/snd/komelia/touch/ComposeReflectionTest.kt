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
import kotlin.test.fail

/** The private Compose fields [ComposeScenes] reads: a version that moves one fails here. */
class ComposeReflectionTest {
    private fun declares(
        className: String,
        field: String,
    ) {
        val type = Class.forName(className, false, javaClass.classLoader)
        try {
            type.getDeclaredField(field)
        } catch (e: NoSuchFieldException) {
            fail("Compose moved the field $field of $className: see ComposeScenes")
        }
    }

    @Test
    fun composePanelHasItsContainer() = declares("androidx.compose.ui.awt.ComposePanel", "_composeContainer")

    @Test
    fun composeWindowPanelHasItsContainer() = declares("androidx.compose.ui.awt.ComposeWindowPanel", "_composeContainer")

    @Test
    fun containerHasItsMediator() = declares("androidx.compose.ui.scene.ComposeContainer", "mediator")

    @Test
    fun mediatorHasItsScene() = declares("androidx.compose.ui.scene.ComposeSceneMediator", "scene\$delegate")

    @Test
    fun composeWindowHasItsPanel() = declares("androidx.compose.ui.awt.ComposeWindow", "composePanel")
}
