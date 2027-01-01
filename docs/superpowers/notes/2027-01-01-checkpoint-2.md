# Checkpoint 2: the touch build on the Surface

Branch `touch-step1`. Installed with `KOMELIA_BRANCH=touch-step1 makepkg -si` from `packaging/arch`. Tested on the Surface (Arch, GNOME on Wayland, Iris Xe).

## Results

| Check | Result |
|---|---|
| C1 Wayland mode and drawing | Pass. Log: `toolkit=sun.awt.wl.WLToolkit`, touch listener installed. But see "Drawing was on the CPU" below. |
| C2 finger scroll with glide | Pass, laggy until the GPU fix |
| C3 single taps (series, book, library, close book) | Pass, laggy until the GPU fix |
| C4 long press, ⋮ menu | Pass |
| C5 pinch zoom in the reader | Pass after fix: zooming out from far in didn't start (see below) |
| C6 F12 log window | Opens empty. Expected: it only shows lines logged after it opens, as upstream does. |
| C7 F11, maximise, edge resize | Pass. Edge resize was very laggy until the GPU fix. |
| C8 title bar drag | Mouse pass. Finger failed, fixed (see below). |
| C9 `KOMELIA_X11=1` fallback | Pass: the old window, touch acts as a mouse |
| C10 mouse and keyboard | Pass |

## Fixes made at this checkpoint

- **Vulkan window drawing** (`6b670381`). JBR's Vulkan Java2D pipeline is on by default in Wayland mode. It was noticeably smoother.
- **Lift and cancel logging** (`b150bbcb`). Each finger lift logs travel, move count and duration. This is how the next three problems were found.
- **Pinch-out from far in** (`1ad01efa`). The reader's gesture detector sits under the zoom's `graphicsLayer`, so finger travel arrives divided by the zoom, but the touch slop stayed fixed. At 5× a fresh pinch-out never started. Panning first worked, because the gesture had already begun. The slop is now divided by the zoom. This is shared code, so upstream Android probably has the same bug, just milder.
- **Finger on the title bar** (`a8588806`). `TitleBar.Linux` only reacted to a primary mouse button. Touch presses have none. JBR's Wayland window move uses the last button serial, which the touch module already sets to the finger's, so accepting touch was enough.
- **Ghost taps** (`2f69a150`). The Surface's screen reports 10 ms, motionless touches right after real swipes, sometimes about 280 px away. One opened a series mid-scroll. A lone, motionless touch under 25 ms now ends as a cancel. Real taps in the logs take 40 ms or more.
- **GPU drawing** (`ef6f6cef`). See below.

## Drawing was on the CPU

The step 0 spike concluded that skiko's Swing OpenGL path worked through XWayland. It never did. With `-Dskiko.hardwareInfo.enabled=true`, skiko logs `Cannot create OpenGL context` and then `GraphicsApi: SOFTWARE_FAST`.

Cause, confirmed with `.superpowers/tools/glxtest.c`:
- Skiko 0.150.1's `LinuxOpenGLSwingRedrawer` takes the first config from `glXChooseFBConfig`, asking for pbuffer, RGBA, 8/8/8. It then needs that config's X visual, for `glXCreateContext`.
- XWayland returns 420 configs. The first 80 have no visual, so skiko gives up.
- Config 80 works end to end: direct rendering on the Iris Xe.

Fix: `packaging/arch/glxfix.c`, loaded by `komelia.sh` with `LD_PRELOAD`. It moves configs that have a visual to the front, keeping their order, and removes `LD_PRELOAD` from the environment so child processes don't inherit it. The owner reports it "works much better".

Measured before the fix, in percent of one core: while scrolling, the event thread used 68%, thumbnail decoding 45% and the JIT compiler 25%. Memory went from 450 MB idle to 1.8 GB while zooming. The crash while zooming was a SIGABRT in `SkBitmapDevice::drawImageRect` under `SoftwareSwingRedrawer`, which is the software path. The spike had already seen that fallback crash under Xvfb.

## Still open

- Measure again with the GPU fix: CPU and memory with `.superpowers/tools/measure.sh`, and whether zooming still crashes.
- Memory growth while zooming (1.8 GB) is the reader's, not the renderer's. It belongs to step 2.
- The proper fix for the GLX config is upstream in skiko: use `glXCreateNewContext` (no visual needed), or pick a config that has a visual.
- The heaviness question behind the Rust idea: look again once the GPU numbers are in.
