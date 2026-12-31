# Touch spike findings (step 0, Task 6) — checkpoint 1

Branch `spike/wayland-touch` (throwaway, pushed for reference; last commit 8ccf5370). Device: Surface, Arch, GNOME on Wayland, JBR 25.0.5.1, Compose 1.12.1.

## Result

Real touch works in Komelia under JBR's native Wayland toolkit. On the owner's last run, single taps open series and books, long press selects, drags scroll, pinch zooms in the reader, and the app is "super responsive".

| Check | Result | Notes |
|---|---|---|
| M1 starts in Wayland mode and draws | Pass, after two changes | Log: `toolkit=sun.awt.wl.WLToolkit`. Needs the Swing window and OpenGL drawing (below). |
| M2 title bar shows and drags | Pass | JBR `WindowMove` works under WLToolkit. |
| M3 one tap opens a series or book | Pass, after the touch-up fix | Before it, taps acted as long presses (selected), and buttons needed a double tap. |
| M4 finger drag scrolls with fling | Pass | |
| M5 pinch zooms in the reader | Pass | Existing `ScalableContainer` code, no change. |
| M6 `KOMELIA_X11=1` behaves like the baseline | Pass | Touch acts as a mouse, as before this work. |

## What had to change from Amethyst's code

1. **Compose's window type can't draw under WLToolkit.** It hard-codes `RenderSettings.SkiaSurface`, which locks a JAWT drawing surface, and that only exists on X11 (`IllegalStateException: Can't lock DrawingSurface`). `SKIKO_RENDER_API=SOFTWARE_COMPAT` doesn't help, because the lock comes first. Fix, as in Amethyst: in Wayland mode, host the app in a `JFrame` with `ComposePanel(renderSettings = RenderSettings.SwingGraphics())`. The code typed to `ComposeWindow` widens to `JFrame`: `LocalWindow`, `AwtWindowState`, `TitleBarOnLinux`, `TitleBarOnWindows` and `main.kt`. On Windows, `windowHandle` casts back to `ComposeWindow`. Size and placement are mirrored into `AwtWindowState` by hand. On X11 the app keeps the normal window.
2. **Software drawing is too slow on the Surface.** Amethyst forces `skiko.renderApi=SOFTWARE`. At the Surface's resolution, drawing and touch lagged badly. Skiko's `LinuxOpenGLSwingRedrawer` draws offscreen through GLX, so it works under WLToolkit as long as XWayland's display (`DISPLAY`) is there. The spike now defaults to OpenGL when `DISPLAY` is set, otherwise software.
3. **GNOME sends no `wl_touch.frame` after `wl_touch.up`.** Amethyst batches touch events until each frame. Finger lifts arrived within 1 ms (logged against mutter's clock), but waited for the next touch's frame, so the app saw a held finger. Fix: flush the batch on `up` as well.
4. **Finding the Compose scene in a plain window:** `ComposeScenes.find` falls back to the first `ComposePanel` in the window's component tree. The reflection path `ComposePanel._composeContainer → mediator → scene$delegate` resolves on Compose 1.12.1.

## Ruled out along the way

- The finger-lift problem was not the reader thread missing socket data. Replacing `wl_display_dispatch_queue` with prepare-read, an 8 ms poll and dispatch made no difference. Revert to `wl_display_dispatch_queue` in the real version: the poll wakes the thread 125 times a second for nothing.
- Under Xvfb (no GL), Skiko's fallback from failed GL to software crashed in `SoftwareSwingPainter` (`SkBitmap::peekPixels`). Forcing software from the start avoided it. This doesn't matter on the Surface, but keep the "no `DISPLAY` → software" rule.

## Known gaps for the step 1 plan

- **Wayland mode depends on XWayland for drawing.** If a future GNOME runs without XWayland, the app falls back to software drawing, which is slow. Native EGL/Wayland GL in Skiko's Swing path would remove the dependency (upstream work).
- **Not built for Wayland mode yet:** the log window (F12), and a log line saying it's unavailable. Full screen (F11), resize and maximise mirroring are wired up but untested. Arrow-key shortcuts may need a click to focus first: `onPreviewKeyEvent` sits on a root `Box`.
- **The error window** in Wayland mode uses the same Swing window (checked under Xvfb). The restart flow is untested on the device.
- **Not tested:** EPUB (out of scope, its webview needs X11), and multi-monitor or scale changes while running.
- **Spike-only code to drop:** the `KOMELIA_SWING_WINDOW=1` test switch, the diagnostic timing logs and the 8 ms poll loop.

## Decision for the owner

Go or rethink. The spike shows approach A (real touch into Compose through JBR Wayland) works on the Surface once the four changes above are in. If go, the step 1 plan ports the touch code properly into its own module: the Swing window path in Wayland mode, OpenGL through XWayland, flush on up, tests for the touch router, and the X11 fallback per the spec.
