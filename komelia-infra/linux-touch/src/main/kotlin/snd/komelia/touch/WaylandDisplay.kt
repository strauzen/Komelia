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
import java.awt.Toolkit
import java.io.File
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.SocketChannel

private val logger = KotlinLogging.logger("WaylandDisplay")

/**
 * Picks native Wayland (JBR's WLToolkit) when the session has a live compositor socket and the
 * runtime ships WLToolkit. Must run in `main()` before anything touches AWT.
 */
object WaylandDisplay {
    /** True when AWT runs on the Wayland toolkit. Reading it starts AWT, so only ask once [configure] has run. */
    val isActive: Boolean by lazy {
        val active = Toolkit.getDefaultToolkit().javaClass.name == WAYLAND_TOOLKIT
        if (active) preferServerSideDecorations()
        active
    }

    private fun preferServerSideDecorations() {
        if (System.getProperty(DECORATION_STYLE) != null) return
        val available =
            try {
                Class.forName(WAYLAND_TOOLKIT).getMethod("isSSDAvailable").invoke(null) == true
            } catch (e: ReflectiveOperationException) {
                logger.warn(e) { "Could not ask the compositor for its window decorations" }
                false
            }
        logger.info { "WLToolkit.isSSDAvailable=$available" }
        if (available) System.setProperty(DECORATION_STYLE, "server")
    }

    fun configure() {
        val skip =
            waylandSkipReason(
                os = System.getProperty("os.name"),
                env = System.getenv(),
                hasSocket = hasWaylandSocket(),
                hasToolkit = runtimeHasWaylandToolkit(),
                hasTouchscreen = InputDevices.hasTouchscreen(),
            )
        if (skip != null) {
            logger.info { "Wayland: not used ($skip); AWT keeps its default toolkit, no touch thread" }
            return
        }

        System.setProperty("awt.toolkit.name", "WLToolkit")
        System.setProperty("awt.app.id", "Komelia")
        if (System.getProperty("sun.awt.wl.Shadow") == null) System.setProperty("sun.awt.wl.Shadow", "false")
        // JBR's Vulkan Java2D pipeline puts the per-frame window copy on the GPU; smoother on the Surface (checkpoint 2).
        if (System.getProperty("sun.java2d.vulkan") == null) System.setProperty("sun.java2d.vulkan", "true")
        // Skiko's Swing OpenGL path renders offscreen through GLX, so it needs XWayland's X11 display;
        // software drawing at full resolution was too slow on the Surface (spike finding).
        renderApiFor(System.getProperty("skiko.renderApi"), System.getenv())?.let { System.setProperty("skiko.renderApi", it) }
        logger.info {
            "Wayland: set awt.toolkit.name=WLToolkit awt.app.id=Komelia sun.awt.wl.Shadow=${System.getProperty("sun.awt.wl.Shadow")} " +
                "sun.java2d.vulkan=${System.getProperty("sun.java2d.vulkan")} " +
                "skiko.renderApi=${System.getProperty("skiko.renderApi")} SKIKO_RENDER_API=${System.getenv("SKIKO_RENDER_API")}"
        }
    }

    private fun hasWaylandSocket(): Boolean {
        val display = System.getenv("WAYLAND_DISPLAY")?.takeIf { it.isNotBlank() } ?: return false
        val socket =
            if (display.startsWith("/")) {
                File(display)
            } else {
                val runtimeDir = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() } ?: return false
                File(runtimeDir, display)
            }
        if (!socket.exists()) {
            logger.info { "Wayland socket ${socket.path} does not exist" }
            return false
        }
        return try {
            SocketChannel.open(StandardProtocolFamily.UNIX).use { it.connect(UnixDomainSocketAddress.of(socket.toPath())) }
            true
        } catch (e: IOException) {
            logger.warn(e) { "No compositor answers on ${socket.path}; using X11" }
            false
        }
    }

    private fun runtimeHasWaylandToolkit(): Boolean =
        try {
            Class.forName(WAYLAND_TOOLKIT, false, ClassLoader.getSystemClassLoader())
            true
        } catch (_: ClassNotFoundException) {
            false
        } catch (_: LinkageError) {
            false
        }
}

private const val WAYLAND_TOOLKIT = "sun.awt.wl.WLToolkit"
private const val DECORATION_STYLE = "sun.awt.wl.WindowDecorationStyle"

/** Why Wayland mode must not start, or null when it should. */
internal fun waylandSkipReason(
    os: String,
    env: Map<String, String>,
    hasSocket: Boolean,
    hasToolkit: Boolean,
    hasTouchscreen: Boolean,
): String? =
    when {
        os != "Linux" -> "not Linux"
        env["KOMELIA_X11"] == "1" -> "KOMELIA_X11=1"
        !hasSocket -> "no live Wayland socket (WAYLAND_DISPLAY=${env["WAYLAND_DISPLAY"]})"
        !hasToolkit -> "runtime has no $WAYLAND_TOOLKIT"
        !hasTouchscreen -> "no touchscreen"
        else -> null
    }

/**
 * The `skiko.renderApi` to set, or null to leave the user's choice ([property] or `SKIKO_RENDER_API`).
 * Skiko's Swing OpenGL path renders offscreen through GLX, so it needs XWayland's X11 display;
 * software drawing at full resolution was too slow on the Surface (spike finding).
 */
internal fun renderApiFor(
    property: String?,
    env: Map<String, String>,
): String? =
    when {
        property != null || env["SKIKO_RENDER_API"] != null -> null
        env["DISPLAY"].isNullOrBlank() -> "SOFTWARE"
        else -> "OPENGL"
    }
