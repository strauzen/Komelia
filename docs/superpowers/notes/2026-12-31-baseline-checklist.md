# Baseline checklist (step 0, Task 5)

Branch `touch` at c1857970, run with `./gradlew :komelia-app:desktopApp:run` on the Surface (Arch, GNOME Wayland, app under XWayland). Evidence: owner's checks plus `komelia.log` from the 21:54 run.

| Check | Result | Evidence |
|---|---|---|
| B1 runtime is JetBrains 25 on XToolkit | Pass | `Runtime: JetBrains s.r.o. 25.0.5.1+1-b635.102 toolkit=sun.awt.X11.XToolkit` |
| B2 library lists series | Pass | owner |
| B3 comic opens, pages turn with mouse and keyboard (Paged mode) | Pass | owner |
| B4 upscaling changes the image | Fail (too slow on CPU) | ORT loads `/usr/lib/libonnxruntime.so`, provider CPU. One 2504×3449 page started at 22:00:50 with `2x_IllustrationJaNai_V1_ESRGAN_120k.onnx` and had not finished by 22:06:21 (5½ min). The upscaler handles one image at a time behind a mutex, so every page waiting on it stays on "Processing…". |
| B5 Panels mode works | Works, but slow on CPU | Panel detection (rf-detr-med) succeeds: about 1–2 s per page alone, 7–35 s when three pages run at once. The page shows "Downloading…" until its detection finishes. |
| B6 title bar shows and window moves | Pass | owner |

Continuous mode stayed on "Processing…" in the same session. The most likely cause is the stuck upscale queue from B4 (zoom 460% asks for upscaled tiles). Not yet confirmed with upscaling off.

## Harmless log error

`UnsatisfiedLinkError: JvmOnnxRuntime.enumerateDevices()` appears each time the reader opens. The native library was built without a GPU backend, so this GPU device-listing function isn't compiled in. The settings screen catches the error and shows no devices. CPU inference is not affected.

## Verdict on CPU ONNX

Panel detection on CPU is usable but slow when pages are prefetched. MangaJaNai upscaling on CPU is not usable at full page size. The owner decides whether the GPU build (WebGPU over Vulkan on the Iris Xe) goes in the plan after touch. The timing test (`OnnxTimingTest`) will give exact medians once it runs with bench pages.
