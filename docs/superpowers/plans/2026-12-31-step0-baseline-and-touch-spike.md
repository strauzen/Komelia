# Step 0 (baseline build) and touch spike — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Komelia, unchanged in behaviour, builds from source on the owner's Arch Surface with the JetBrains Runtime and system libraries; ONNX upscaling and panel detection run on CPU and are timed; a throwaway spike proves whether real Wayland touch reaches Komelia. Ends at checkpoint 1.

**Architecture:** Use the repo's existing "system dependencies" build route (`komeliaBuildNonJvmDependencies`, `KOMELIA_SUPERBUILD=OFF`) against Arch `libvips` and `onnxruntime-cpu`. Run the desktop app on a Gradle-provisioned JBR 25 via `compose.desktop.application.javaHome`. Add a fork-only CPU override to ONNX provider selection. The spike copies Amethyst's Wayland touch code onto a separate branch that is never merged.

**Tech Stack:** Kotlin 2.4.20, Compose Multiplatform 1.12.1, Gradle 9.7.1, CMake/Ninja, JBR 25, JNA 5.19.1 (spike only), kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-31-linux-touch-reader-design.md`

**Out of this plan (own plans after their checkpoints):** step 1 (touch across the app + PKGBUILD), step 2 (reader gestures), GPU ONNX build, slide-as-you-swipe.

## Global Constraints

- Work on branch `touch` (spike: `spike/wayland-touch`, branched from `touch`, never merged). Never push `main`, never force-push, never push `upstream`.
- Stage files by name. Never stage sandbox placeholders (`.bashrc`, `.mcp.json`, `.vscode`, `.claude/`, etc.) or `.claude/settings.local.json`.
- Keep upstream-merge friction low: no reformatting, no unrelated changes; fork-only behaviour goes behind a system property or the desktop app's `jvmArgs`.
- `jvmTarget = JVM_17` stays; JBR is only the runtime for `run`, not the compile toolchain.
- System packages are installed by the owner (no sudo from the agent): `onnxruntime-cpu`, `vulkan-headers` only if a task says so.
- Amethyst code (spike): copied from `vitorpamplona/amethyst` commit `cf7f1aa59d3d75e735e49aac0876fe77cd76334e`, MIT header "Copyright (c) 2025 Vitor Pamplona" kept in every copied file.
- The repo has no tests today; new tests use `kotlin.test` (declared as `libs.kotlin.test` in `gradle/libs.versions.toml:90`) in a `jvmTest` source set.

## Review Focus

1. **No ONNX Runtime installed at all** → app still starts, upscaler/panel detection disabled with the existing log line (`DesktopAppModule.kt:143-145`), no crash. Owned by Task 3 (test `noOverrideNoGpuLibsKeepsWebGpu` + manual check).
2. **Owner's ONNX models not downloaded yet** → timing test is skipped with a clear message, not failed. Owned by Task 4 (`skipsWhenModelsMissing`).
3. **A machine with CUDA/ROCm libs and no override** → provider choice identical to upstream. Owned by Task 3 (`cudaLibsChooseCuda`, `trtAndCudaChooseTensorRt`).
4. **Spike on a non-touch or X11 session** → app behaves exactly like today (no WLToolkit, no touch thread). Owned by Task 6 (manual check M6).
5. **Upstream `main` merges** → fork changes stay confined to the files listed per task. Owned by the final review (diff limited to listed files).

---

### Task 1: Run the desktop app on JBR 25

**Files:**
- Modify: `settings.gradle.kts` (add `plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }` at top; use the latest 1.x if 1.0.0 is unavailable)
- Modify: `komelia-app/desktopApp/build.gradle.kts` (inside `compose.desktop.application`, after `mainClass`)
- Modify: `komelia-app/desktopApp/src/main/kotlin/snd/komelia/main.kt` (one startup log line)

**Interfaces:**
- Produces: `./gradlew desktopRun` launches on JBR 25; startup log line `Runtime: <java.vendor> <java.runtime.version> toolkit=<AWT toolkit class>` used by Task 5 and Task 6 to confirm runtime and toolkit.

- [ ] **Step 1:** In `compose.desktop.application`, set `javaHome` from `javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)); vendor.set(JvmVendorSpec.JETBRAINS) }.get().metadata.installationPath.asFile.absolutePath`.
- [ ] **Step 2:** In `main()` after logging is set up, log the line above; toolkit via `java.awt.Toolkit.getDefaultToolkit().javaClass.name`, logged after the existing early setup (it initialises AWT, so place it after `System.setProperty("sun.awt.xembedserver", "true")`, main.kt:98).
- [ ] **Step 3:** Run `./gradlew :komelia-app:desktopApp:run` (native libs may still be missing; a later failure is fine here). Expected: log shows `JetBrains` and runtime `25.`, toolkit `sun.awt.X11.XToolkit`.
- [ ] **Step 4:** Commit `settings.gradle.kts komelia-app/desktopApp/build.gradle.kts komelia-app/desktopApp/src/main/kotlin/snd/komelia/main.kt` — "Run desktop app on JBR 25 via Gradle toolchain".

### Task 2: Build native libraries against system packages

**Files:**
- Modify only if a build error requires it; record each fix in the commit message.
- Output (not committed, check it is ignored): `cmake-build/`, `komelia-infra/jni/src/jvmMain/resources/*.so`

**Interfaces:**
- Consumes: Task 1.
- Produces: `libkomelia_vips.so`, `libkomelia_onnxruntime.so`, `libkomelia_webview.so`, `libkomelia_webkit_extension.so` in `komelia-infra/jni/src/jvmMain/resources/`.

- [ ] **Step 1 (owner):** `sudo pacman -S onnxruntime-cpu`. Then report `pacman -Ql onnxruntime-cpu | grep -E '\.so|\.pc'` to the agent (needed by Task 3: whether `libonnxruntime_providers_shared.so` and `libonnxruntime.pc` exist).
- [ ] **Step 2:** Run `./gradlew komeliaBuildNonJvmDependencies` (needs network to github.com for the webview `FetchContent` and npm for epub readers). Expected: BUILD SUCCESSFUL and the four `.so` files present.
- [ ] **Step 3:** If cmake skips `komelia_onnxruntime` silently because `pkg_check_modules(... libonnxruntime)` fails (`komelia-infra/onnxruntime/native/CMakeLists.txt:34-47`), pass `-DONNXRUNTIME_CUSTOM_PATH=/usr` via `cmakeSystemDepsConfigure` (`build.gradle.kts:322-334`) or fix the include path; if ORT 1.32 headers no longer declare `OrtROCMProviderOptions` (used in `komelia_onnxruntime.c:56-129`), guard that block with `#ifdef` on the header's version macro. Use superpowers:systematic-debugging for any other error, including the owner's earlier "Java runtime errors".
- [ ] **Step 4:** `git status --short` shows no build output; if `.so` files or `cmake-build/` appear, add them to `.gitignore`.
- [ ] **Step 5:** Commit only the files changed by fixes — "Build native libs against Arch system packages".

### Task 3: ONNX Runtime on a CPU-only package

**Files:**
- Modify: `komelia-infra/onnxruntime/jvm/src/jvmMain/kotlin/snd/komelia/onnxruntime/OnnxRuntimeSharedLibraries.kt`
- Modify: `komelia-infra/onnxruntime/jvm/build.gradle.kts` (add `jvmTest` dependency on `libs.kotlin.test`)
- Modify: `komelia-app/desktopApp/build.gradle.kts` (`jvmArgs += "-Dort.search.path=/usr/lib"`, `"-Dort.execution.provider=CPU"`)
- Test: `komelia-infra/onnxruntime/jvm/src/jvmTest/kotlin/snd/komelia/onnxruntime/ExecutionProviderSelectionTest.kt`

**Interfaces:**
- Produces: `internal fun selectExecutionProvider(libs: OrtLibraries, override: String?): OnnxRuntimeExecutionProvider` and `internal fun requiresSharedEp(libs: OrtLibraries): Boolean` in `OnnxRuntimeSharedLibraries.kt`; `OrtLibraries.sharedEp` becomes `Path?`. System property `ort.execution.provider` (value = enum name, case-insensitive).

- [ ] **Step 1: Write the failing tests** in `ExecutionProviderSelectionTest`:
  - `overrideCpuWinsOverEverything`: libs with cudaEp present, override `"CPU"` → `CPU`
  - `overrideIsCaseInsensitive`: override `"cpu"` → `CPU`
  - `trtAndCudaChooseTensorRt`: trtEp + cudaEp, override null → `TENSOR_RT`
  - `cudaLibsChooseCuda`: cudaEp only → `CUDA`
  - `noOverrideNoGpuLibsKeepsWebGpu`: nothing but onnxruntime → `WEBGPU` (upstream behaviour)
  - `sharedEpNotRequiredWithoutGpuEps`: `requiresSharedEp(libs with no GPU EPs)` is false; with cudaEp it is true
- [ ] **Step 2:** Run `./gradlew :komelia-infra:onnxruntime:jvm:jvmTest --tests '*ExecutionProviderSelectionTest*'`. Expected: FAIL (unresolved references).
- [ ] **Step 3:** Extract the `when` at `OnnxRuntimeSharedLibraries.kt:78-84` into `selectExecutionProvider`, read `System.getProperty("ort.execution.provider")` in `loadOrtLibraries`, and replace `check(sharedEp != null)` (line 124) with `check(sharedEp != null || !requiresSharedEp(...))`. An unknown override value throws with the list of valid names.
- [ ] **Step 4:** Run the tests again. Expected: PASS (6 tests).
- [ ] **Step 5:** Add the two `jvmArgs` in `komelia-app/desktopApp/build.gradle.kts`; run `./gradlew desktopRun`. Expected log: `searching for ONNX Runtime libraries in /usr/lib`, no ORT load error.
- [ ] **Step 6:** Commit the four files — "Allow CPU-only ONNX Runtime via ort.execution.provider".

### Task 4: ONNX timing test for upscaling and panel detection

**Files:**
- Test: `komelia-infra/onnxruntime/jvm/src/jvmTest/kotlin/snd/komelia/onnxruntime/OnnxTimingTest.kt`
- Modify: `komelia-infra/onnxruntime/jvm/build.gradle.kts` (the jvmTest task sets system property `komelia.bench.pages` from Gradle property `-Pkomelia.bench.pages`, and `ort.search.path=/usr/lib`, `ort.execution.provider=CPU`; `jvmTest` also needs the vips module to decode images)

**Interfaces:**
- Consumes: Task 3 (CPU provider), `JvmOnnxRuntime.create(dataDir)`, `JvmOnnxRuntimeUpscaler.create(ort)`, `JvmOnnxRuntimeRfDetr.create(ort)`, `setExecutionProvider(CPU, 0)`, `setModelPath`, `upscale(KomeliaImage)`, `detect(KomeliaImage)`; images decoded with the vips decoder the desktop app uses (`komelia-infra/image-decoder/vips`).
- Produces: report file `komelia-infra/onnxruntime/jvm/build/reports/onnx-timing.txt`, one line per page: `<file> <width>x<height> upscale=<ms> detect=<ms>` plus a median line per model.

- [ ] **Step 1: Write the tests:**
  - `skipsWhenModelsMissing`: when `~/.local/share/komelia/onnx/mangajanai/` or `.../onnx/panels/rf-detr-med.onnx` is missing, the timing test is skipped (JUnit assumption) with a message naming the missing path and "download the models from Komelia's settings".
  - `timesUpscaleAndDetectOnCpu`: for every image in `komelia.bench.pages` (skip if unset), run one warm-up, then time `upscale` with the model the app would pick for that height (`DesktopOnnxRuntimeUpscaler.kt:177-188` rule) and `detect`; assert each result is non-empty (upscaled image larger than input; detect returns a list) and write the report.
- [ ] **Step 2 (owner):** In the running app, download the upscaler and panel models from settings; put 5–10 typical pages (mixed sizes, one double-page spread) into `~/komelia-bench/` (not in the repo — copyrighted).
- [ ] **Step 3:** Run `./gradlew :komelia-infra:onnxruntime:jvm:jvmTest --tests '*OnnxTimingTest*' -Pkomelia.bench.pages=$HOME/komelia-bench`. Expected: PASS and the report file written.
- [ ] **Step 4:** Copy the report's median lines into `docs/superpowers/notes/2026-12-31-onnx-cpu-timing.md` with the date and ORT version.
- [ ] **Step 5:** Commit the test, build file and note — "Add ONNX CPU timing test and first results".

### Task 5: Baseline checkpoint (owner, on the Surface)

**Files:**
- Create: `docs/superpowers/notes/2026-12-31-baseline-checklist.md` (results of the checks below)

- [ ] **Step 1:** Owner runs `./gradlew desktopRun`. Checks: B1 runtime log line shows JetBrains 25 and `XToolkit`; B2 library opens and lists series; B3 a comic opens and pages turn with mouse/keyboard; B4 upscaling can be enabled and changes the image; B5 Panels reading mode works; B6 custom title bar shows and the window can be moved.
- [ ] **Step 2:** Record pass/fail per check, and the timing medians' verdict (keep CPU or plan a GPU build) as the owner decides.
- [ ] **Step 3:** Commit the checklist note; push `touch`; open PR `touch → main` on `strauzen/Komelia` only if the owner asks (otherwise the branch is the review unit).

### Task 6: Throwaway spike — does Wayland touch reach Komelia?

**Files (branch `spike/wayland-touch` only):**
- Create under `komelia-app/desktopApp/src/main/kotlin/snd/komelia/touch/`: `WaylandDisplay.kt`, `WaylandTouchscreen.kt`, `WaylandTouch.kt`, `InputDevices.kt` (copied from Amethyst `desktopApp/src/jvmMain/kotlin/com/vitorpamplona/amethyst/desktop/platform/`, package renamed)
- Modify: `komelia-app/desktopApp/build.gradle.kts` (dependency `net.java.dev.jna:jna:5.19.1`; jvmArgs `--add-opens=java.desktop/sun.awt.wl=ALL-UNNAMED`, `--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED`, `--add-exports=java.desktop/sun.awt=ALL-UNNAMED`, `--enable-native-access=ALL-UNNAMED`)
- Modify: `main.kt` (call `WaylandDisplay.configure(...)` before anything touches AWT, i.e. before line 87; `WaylandTouch.installIfNeeded()` after the window exists)
- Create on `touch`: `docs/superpowers/notes/2026-12-31-touch-spike-findings.md`

**Interfaces:**
- Consumes: Task 1 log line; Amethyst's `WaylandDisplay.configure`, `WaylandTouch.installIfNeeded()`, `InputDevices.hasTouchscreen()`, `ComposeScenes.of(...)`.
- Produces (for the step 1 plan): the findings note — which reflected names worked on Compose 1.12.1 / JBR 25, what had to change, results M1–M6.

- [ ] **Step 1:** `git switch -c spike/wayland-touch` from `touch`; copy the four files and wire them as above. Keep `TouchEventQueue.kt` out (X11 path is not under test).
- [ ] **Step 2:** Adapt `ComposeScenes.of` to Komelia's `Window` (a `ComposeWindow`, not a `ComposePanel`): find the scene through the window's Compose container by reflection on Compose 1.12.1; log every reflected step so failures name the missing field.
- [ ] **Step 3:** `./gradlew desktopRun`. Expected: log line toolkit `sun.awt.wl.WLToolkit` and a "touchscreen found" line.
- [ ] **Step 4 (owner, on the Surface):** M1 app starts in Wayland mode; M2 title bar shows and window moves; M3 tapping a series/book opens it on the first try; M4 finger drag scrolls the library with fling; M5 in the reader, two-finger pinch zooms (existing `ScalableContainer` code); M6 with `WAYLAND_DISPLAY` unset (X11 session or `env -u WAYLAND_DISPLAY ./gradlew desktopRun`) the app runs exactly as at baseline. EPUB not tested (out of scope).
- [ ] **Step 5:** Write the findings note on `touch` (switch back, commit the note only). Push the spike branch for reference: `git push -u origin spike/wayland-touch`. Checkpoint 1: owner decides go / rethink before the step 1 plan is written.
