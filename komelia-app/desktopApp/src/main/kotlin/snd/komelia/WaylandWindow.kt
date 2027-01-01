package snd.komelia

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.awt.RenderSettings
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.useResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowPlacement.Floating
import androidx.compose.ui.window.WindowPlacement.Fullscreen
import androidx.compose.ui.window.WindowPlacement.Maximized
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import snd.komelia.ui.DependencyContainer
import snd.komelia.ui.error.ErrorView
import snd.komelia.ui.log.LogView
import snd.komelia.ui.platform.canIntegrateWithSystemBar
import java.awt.Dimension
import java.awt.Frame
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.util.concurrent.CountDownLatch
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.SwingUtilities
import javax.swing.WindowConstants

// Under WLToolkit a ComposeWindow can't draw (its surface needs JAWT, which is X11-only), so the Wayland
// path hosts Compose in a plain JFrame through a ComposePanel that paints with Swing graphics, as Amethyst does.

private val logger = KotlinLogging.logger {}

/** Shows the app and blocks until its window closes. */
internal fun waylandMainWindow(
    windowState: AwtWindowState,
    keyEvents: MutableSharedFlow<KeyEvent>,
    dependencies: MutableStateFlow<DependencyContainer?>,
    initError: MutableStateFlow<Throwable?>,
    lastError: MutableStateFlow<Throwable?>,
    onCloseRequest: () -> Unit,
) {
    val undecorated = canIntegrateWithSystemBar()
    runSwingWindow(
        title = "Komelia",
        undecorated = undecorated,
        windowState = windowState,
        onClosing = onCloseRequest,
        onError = { lastError.value = it },
    ) { frame, close ->
        LaunchedEffect(Unit) {
            initError.filterNotNull().collect {
                lastError.value = it
                initError.value = null
                close()
            }
        }
        // F11 and the title bar change placement through windowState; apply it to the frame.
        LaunchedEffect(Unit) {
            snapshotFlow { windowState.placement }.collect {
                val device = frame.graphicsConfiguration.device
                when (it) {
                    Fullscreen -> device.fullScreenWindow = frame
                    Maximized -> frame.extendedState = Frame.MAXIMIZED_BOTH
                    Floating -> {
                        if (device.fullScreenWindow == frame) device.fullScreenWindow = null
                        frame.extendedState = Frame.NORMAL
                    }
                }
            }
        }

        val logWindow = remember { LogWindow() }
        DisposableEffect(Unit) { onDispose { logWindow.close() } }

        Box(Modifier.onPreviewKeyEvent { keyEvents.tryEmit(it); false }) {
            MainWindowBody(
                window = frame,
                windowState = windowState,
                undecorated = undecorated,
                dependencies = dependencies.collectAsState().value,
                onToggleLog = logWindow::toggle,
            )
        }
    }
}

/** Shows [error] and blocks until the window closes. True when the user asked for a restart. */
internal fun waylandErrorWindow(error: Throwable): Boolean {
    var restart = false
    runSwingWindow(title = "Komelia Error") { _, close ->
        ErrorView(
            exception = error,
            onRestart = { restart = true; close() },
            onExit = { close() }
        )
    }
    return restart
}

/** The F12 log window. Only used on the event dispatch thread. */
private class LogWindow {
    private var frame: JFrame? = null

    fun toggle() {
        if (frame?.isDisplayable == true) {
            close()
        } else {
            frame = openSwingWindow(title = "Komelia Logs") { _, _ ->
                LogView(logsFlow = rememberLogFlowAppender().logEventsFlow)
            }.apply { minimumSize = Dimension(540, 540) }
        }
    }

    fun close() {
        frame?.dispose()
        frame = null
    }
}

private fun runSwingWindow(
    title: String,
    undecorated: Boolean = false,
    windowState: AwtWindowState? = null,
    onClosing: () -> Unit = {},
    onError: (Throwable) -> Unit = {},
    content: @Composable (frame: JFrame, close: () -> Unit) -> Unit,
) {
    val closed = CountDownLatch(1)
    SwingUtilities.invokeAndWait {
        openSwingWindow(title, undecorated, windowState, onClosing, onError, closed::countDown, content)
    }
    closed.await()
}

/**
 * Opens a window and returns at once; call on the event dispatch thread. Nothing syncs [windowState]
 * for us here, so size and placement are mirrored by hand.
 */
@OptIn(ExperimentalComposeUiApi::class)
private fun openSwingWindow(
    title: String,
    undecorated: Boolean = false,
    windowState: AwtWindowState? = null,
    onClosing: () -> Unit = {},
    onError: (Throwable) -> Unit = {},
    onClosed: () -> Unit = {},
    content: @Composable (frame: JFrame, close: () -> Unit) -> Unit,
): JFrame {
    val frame = JFrame(title)
    val close = {
        frame.dispose()
        onClosed()
    }
    frame.isUndecorated = undecorated
    frame.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
    frame.iconImage = useResource("ic_launcher.png") { ImageIO.read(it) }
    frame.addWindowListener(object : WindowAdapter() {
        override fun windowClosing(e: WindowEvent) {
            onClosing()
            close()
        }
    })

    val panel = ComposePanel(renderSettings = RenderSettings.SwingGraphics())
    panel.exceptionHandler = WindowExceptionHandler {
        logger.error(it) { it.message }
        onError(it)
        close()
    }
    panel.setContent { content(frame, close) }
    frame.contentPane.add(panel)

    val size = windowState?.size ?: DpSize(1280.dp, 720.dp)
    frame.setSize(size.width.value.toInt(), size.height.value.toInt())
    frame.setLocationRelativeTo(null)
    if (windowState != null) {
        frame.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) {
                windowState.size = DpSize(frame.width.dp, frame.height.dp)
            }
        })
        frame.addWindowStateListener {
            if (windowState.placement != Fullscreen) {
                windowState.placement =
                    if (frame.extendedState and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH) Maximized
                    else Floating
            }
        }
        if (windowState.placement == Maximized) frame.extendedState = Frame.MAXIMIZED_BOTH
    }
    frame.isVisible = true
    return frame
}
