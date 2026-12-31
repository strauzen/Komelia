package snd.komelia.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import javax.swing.JFrame
import androidx.compose.ui.graphics.Color
import snd.komelia.AwtWindowState

val LocalAwtWindowState = compositionLocalOf<AwtWindowState> { error("window state composition local was not set") }
val LocalWindow = compositionLocalOf<JFrame> { error("window was not set") }
val windowBorder = mutableStateOf(Color.Unspecified)
