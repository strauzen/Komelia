# Step 1 — Linux touch module and package Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Real touch reaches Compose across the whole app on the owner's Surface (GNOME Wayland), from a properly built module with tests, installed through an Arch PKGBUILD. This is checkpoint 2.

**Architecture:** The throwaway spike (`spike/wayland-touch`, last commit 8ccf5370) is rebuilt as a desktop-only module `:komelia-infra:linux-touch`. It holds Amethyst's Wayland touch code plus the spike's four fixes, with tests. The desktop app calls it at startup. In Wayland mode the app opens a plain `JFrame` hosting a Swing-painted `ComposePanel`, because Compose's own window can't draw under WLToolkit. It draws with OpenGL through XWayland when available. Without Wayland, a touchscreen or JBR, the app behaves exactly as today.

**Tech Stack:** Kotlin 2 (JVM 17 bytecode), Compose Multiplatform 1.12.1, JetBrains Runtime 25 (WLToolkit), JNA 5.19.1, libwayland-client, kotlin.test (JUnit 4), Gradle, makepkg.

**Spec:** `docs/superpowers/specs/2026-12-31-linux-touch-reader-design.md` (step 1 goals, Constraints, Delivery). Evidence for every design choice below: `docs/superpowers/notes/2026-12-31-touch-spike-findings.md`. Reference code: branch `spike/wayland-touch` (read it, don't merge it).

## Global Constraints

- Runtime is JetBrains Runtime 25 from the Gradle toolchain (`languageVersion 25`, `vendor JETBRAINS`); bytecode stays `JvmTarget.JVM_17`. The system OpenJDK 27 must not matter.
- Linux touch code lives in its own desktop-only module. Outside it, changes are small and limited to `komelia-app/desktopApp`, plus the window-type widening in `komelia-ui` and `komelia-domain/core`. The shared reader (`ReaderContent.kt`, `ScalableContainer.kt`, etc.) is not touched in step 1.
- Amethyst code: MIT. Keep the licence header and note the source commit `cf7f1aa59d3d75e735e49aac0876fe77cd76334e` (vitorpamplona/amethyst PR #5161) in each adapted file.
- JNA `net.java.dev.jna:jna:5.19.1`, added to `gradle/libs.versions.toml` as `jna`.
- Fallback: no Wayland socket, no JBR WLToolkit, `KOMELIA_X11=1`, or no touchscreen means today's X11 behaviour (normal `ComposeWindow`, no touch thread). The touch thread starts only when `/sys/class/input` shows a touchscreen.
- No X11 touch translation: Amethyst's `TouchEventQueue` and `TouchEventTranslatorTest` are not ported.
- Reflection into Compose or JBR internals must fail loudly in tests when a version moves it.
- Mouse, wheel, keyboard and trackpad behaviour on desktop stays unchanged. The Windows, X11 and wasm builds keep compiling.
- Git: work on branch `touch-step1`, cut from `touch`. Push it, then open a PR into `touch` on `strauzen/Komelia` at checkpoint 2. Never push `main`, never force-push. Stage files by name.
- Gradle in this sandbox: `GRADLE_USER_HOME=/tmp/claude-1000/gradle`, `-Dorg.gradle.jvmargs="-Xmx4g -Djava.io.tmpdir=$TMPDIR" -Pkotlin.compiler.execution.strategy=in-process`. Display tests: prefix the command with `.superpowers/tools/xvfb.sh` (Xvfb over TCP with a shim for the read-only `/tmp`; git-ignored, sandbox-only).

## Review Focus

1. **Under X11, with `KOMELIA_X11=1`, or without a touchscreen,** the app must start with the normal Compose window and no touch thread. Pinned by the `WaylandDisplay` decision tests (Task 3) and the Xvfb run in Task 4.
2. **Wayland with no `DISPLAY` (no XWayland)** must pick software drawing, not OpenGL, and must not crash. Pinned by `renderApiFor` tests (Task 3).
3. **A finger lift with no `wl_touch.frame` after it** must reach the app at once, not with the next touch. Pinned by `TouchFramesTest` (Task 2).
4. **A Compose or JBR upgrade that renames the reflected internals** must fail a test, not the owner's touchscreen. Pinned by `ComposeReflectionTest` and `WaylandRuntimeReflectionTest` (Task 3).
5. **Closing the window, or the error-window restart, while a finger is down** must not throw. Pinned by `ComposeScenesTest.aTouchAfterThePanelIsGoneIsDropped` (Task 3).

---

### Task 1: Module skeleton, finger routing and touchscreen detection

**Files:**
- Modify: `settings.gradle.kts` (`include(":komelia-infra:linux-touch")`), `gradle/libs.versions.toml` (`jna = "5.19.1"`, library `jna = { module = "net.java.dev.jna:jna", version.ref = "jna" }`)
- Create: `komelia-infra/linux-touch/build.gradle.kts`
- Create: `komelia-infra/linux-touch/src/main/kotlin/snd/komelia/touch/TouchRouter.kt` (`TouchEvent`, `Finger`, `TouchTarget`, `TouchRouter`)
- Create: `komelia-infra/linux-touch/src/main/kotlin/snd/komelia/touch/InputDevices.kt`
- Test: `komelia-infra/linux-touch/src/test/kotlin/snd/komelia/touch/TouchRouterTest.kt`, `InputDevicesTest.kt`

**Interfaces:**
- Produces: `internal sealed interface TouchEvent { Down(serial: Long, time: Long, surface: Long, finger: Int, x: Double, y: Double); Motion(time, finger, x, y); Up(time, finger); object Cancel }`, `internal class Finger(id: Long, x: Double, y: Double, time: Long)`, `internal interface TouchTarget { press; move; release; cancel }`, `internal class TouchRouter(pressed: (TouchEvent.Down) -> TouchTarget?) { fun dispatch(event: TouchEvent) }`, `internal object InputDevices { fun hasTouchscreen(root: File = File("/sys/class/input")): Boolean }`. Bodies as on the spike branch, without the spike's diagnostic `Touch up` log.

- [ ] **Step 1:** Write `build.gradle.kts`. Plugins `kotlinJvm`, `jetbrainsCompose`, `compose.compiler`; `jvmTarget` JVM_17. Dependencies: `compose.desktop.common`, `libs.jna`, `libs.kotlin.logging`. Tests: `libs.kotlin.test`, `compose.desktop.currentOs`. `tasks.test`: `useJUnit()`, the JBR 25 launcher from `javaToolchains`, and `jvmArgs` `--add-opens=java.desktop/sun.awt.wl=ALL-UNNAMED`, `--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED`, `--add-exports=java.desktop/sun.awt=ALL-UNNAMED`, `--enable-native-access=ALL-UNNAMED`.
- [ ] **Step 2:** Port Amethyst's `TouchRouterTest` and `InputDevicesTest` (names as in Amethyst: `aFingerStaysWithWhatItWentDownOn`, `twoFingersGoToTheirOwnTargets`, `theSameFingerNumberIsANewFingerEachTime`, `aCancelReachesEachTargetOnceAndEndsItsFingers`, `aTouchOnNothingIsIgnored`; `aPhoneHasOne`, `aTouchscreenWhoseDriverSetsNoPropertyCounts`, `aMouseIsNotOne`, `aTouchpadIsNotOneEvenWhenItsDriverSetsNoProperty`, `noInputFolderHasNone`). `aTapClicksEvenWhenTheFingerTrembles` and `aDragDoesNotClick` need Compose, so they go to Task 3. Run `./gradlew :komelia-infra:linux-touch:test`. Expected: FAIL to compile (no types yet).
- [ ] **Step 3:** Port `TouchRouter.kt` and `InputDevices.kt` from the spike. Add the MIT header and the source-commit line.
- [ ] **Step 4:** Run the same command. Expected: PASS, 10 tests.
- [ ] **Step 5:** Commit `Add linux-touch module with finger routing and touchscreen detection`.

### Task 2: Wayland touchscreen reader, with lifts that don't wait for a frame

**Files:**
- Create: `komelia-infra/linux-touch/src/main/kotlin/snd/komelia/touch/TouchFrames.kt`
- Create: `komelia-infra/linux-touch/src/main/kotlin/snd/komelia/touch/WaylandTouchscreen.kt`
- Test: `komelia-infra/linux-touch/src/test/kotlin/snd/komelia/touch/TouchFramesTest.kt`

**Interfaces:**
- Consumes: `TouchEvent` (Task 1).
- Produces: `internal class TouchFrames(onFrame: (List<TouchEvent>) -> Unit) { fun add(event: TouchEvent); fun frame() }`. `add(Up)` and `add(Cancel)` deliver right away, together with anything already batched. `add(Down)` and `add(Motion)` batch until `frame()`. Also produces `internal class WaylandTouchscreen` with `companion fun listen(display: Long, listener: TouchFrameListener)` and `internal fun interface TouchFrameListener { fun onTouchFrame(touchscreen: Long, events: List<TouchEvent>) }`.

- [ ] **Step 1:** Write `TouchFramesTest`:
  - `aDownWaitsForItsFrame`: after `add(Down)`, nothing is delivered; after `frame()`, one batch `[Down]`.
  - `aLiftIsDeliveredWithoutAFrame`: `add(Down); frame(); add(Up)` delivers `[Down]`, then `[Up]`, with no second `frame()` call. This is the GNOME behaviour from the findings note.
  - `aLiftCarriesPendingMotion`: `add(Motion); add(Up)` delivers one batch `[Motion, Up]`.
  - `aCancelIsDeliveredAtOnce`.
  - `anEmptyFrameDeliversNothing`.
- [ ] **Step 2:** Run `./gradlew :komelia-infra:linux-touch:test --tests '*TouchFramesTest*'`. Expected: FAIL to compile.
- [ ] **Step 3:** Implement `TouchFrames`. Port `WaylandTouchscreen.kt` from the spike so its seat feeds a `TouchFrames` instead of its own `frame` list. Use the plain `wl_display_dispatch_queue` loop from Amethyst: no prepare-read/poll loop, no `Libc`, no `wl_touch ... receivedAfter` log.
- [ ] **Step 4:** Run the same command, then the whole module's tests. Expected: PASS.
- [ ] **Step 5:** Commit `Deliver touch lifts without waiting for a frame event`.

### Task 3: Compose and JBR bridge, with reflection guards

**Files:**
- Create: `komelia-infra/linux-touch/src/main/kotlin/snd/komelia/touch/ComposeTouch.kt` (`ComposeScenes`, `FoundScene`, `ComposeTouchTarget`, `MouseTouchTarget`)
- Create: `komelia-infra/linux-touch/src/main/kotlin/snd/komelia/touch/WaylandTouch.kt` (`WaylandRuntime`, `WaylandTouch`)
- Create: `komelia-infra/linux-touch/src/main/kotlin/snd/komelia/touch/WaylandDisplay.kt`
- Test: `ComposeScenesTest.kt`, `ComposeReflectionTest.kt`, `WaylandRuntimeReflectionTest.kt`, `WaylandDisplayTest.kt` under `src/test/kotlin/snd/komelia/touch/`

**Interfaces:**
- Consumes: Tasks 1–2.
- Produces (public, used by the app):
  - `object WaylandDisplay { fun configure(); val isActive: Boolean }`.
  - `object WaylandTouch { fun installIfNeeded(window: java.awt.Window) }`.
  - Pure, internal and tested: `fun waylandSkipReason(os: String, env: Map<String, String>, hasSocket: Boolean, hasToolkit: Boolean): String?`, which returns null when Wayland mode should start, and `fun renderApiFor(property: String?, env: Map<String, String>): String?`. The latter returns null when `skiko.renderApi` or `SKIKO_RENDER_API` is already set, `"OPENGL"` when `DISPLAY` is non-blank, and `"SOFTWARE"` otherwise.
  - `ComposeScenes.find` falls back to the first `ComposePanel` in the window's component tree (the spike's `firstComposePanel`).

- [ ] **Step 1:** Write the tests.
  - `WaylandDisplayTest`:
    - `notLinux`, `x11Forced` (`KOMELIA_X11=1`), `noSocket` and `noToolkit` each give a reason.
    - `allPresentStartsWayland` gives null.
    - `openGlWithXwayland`, `softwareWithoutDisplay`, `blankDisplayIsSoftware`, `userChoiceWins`.
  - `ComposeReflectionTest` (headless-safe):
    - `ComposePanel` declares `_composeContainer`.
    - `androidx.compose.ui.scene.ComposeContainer` declares `mediator`.
    - `ComposeSceneMediator` declares `scene$delegate`.
    - `ComposeWindow` declares `composePanel`.
    - Each assertion message names the field, so an upgrade failure says what moved.
  - `WaylandRuntimeReflectionTest`:
    - Skip with `assumeTrue` when `sun.awt.wl.WLToolkit` isn't loadable, so the test only runs on JBR.
    - Otherwise, constructing the runtime's member lookups throws nothing: `WLToolkit.peerFromSurface/getInputState/setInputState`, the `WLInputState` record, `WLInputSerial(long)`, `WLWindowPeer.getTarget/postMouseEvent`, `WLDisplay.getInstance/getDisplayPtr`.
  - `ComposeScenesTest`:
    - Port Amethyst's five tests: `aListFollowsTheFingerAndGlidesOnAfterIt`, `aTapClicksAndALongPressIsToldApart`, `aButtonTakesATap`, `twoFingersZoom`, `aCancelledTouchDoesNotClick`.
    - Add Task 1's `aTapClicksEvenWhenTheFingerTrembles` and `aDragDoesNotClick`.
    - Add `aTouchAfterThePanelIsGoneIsDropped`: dispose the panel, then send a press and a release through the target. Expect no exception.
    - Add `aPlainFrameWithAComposePanelIsFound`: `ComposeScenes.find(frame, null)` is not null for a `JFrame` holding a `ComposePanel`.
    - These tests need a display; Amethyst's `assumeFalse(headless)` stays.
- [ ] **Step 2:** Run the module's tests on Xvfb. Expected: FAIL to compile.
- [ ] **Step 3:** Port from the spike, splitting `WaylandTouch.kt` into the files above. Drop the spike-only logs: `Main window renderApi`, the `Touch up … arrivedLate` line, and the KOMELIA_SWING_WINDOW mention. `WaylandDisplay.configure()` uses `waylandSkipReason` and `renderApiFor`.
- [ ] **Step 4:** Run the module's tests on Xvfb with the JBR launcher. Expected: PASS. Reflection tests run, not skipped. Then run once headless (`DISPLAY` unset). Expected: `ComposeScenesTest` is skipped, everything else passes.
- [ ] **Step 5:** Commit `Bridge Wayland touch into Compose with reflection guards`.

### Task 4: App integration and the Wayland window

**Files:**
- Modify: `komelia-app/desktopApp/build.gradle.kts`. Add `implementation(projects.komeliaInfra.linuxTouch)`. Keep the four `--add-opens`/`--add-exports`/`--enable-native-access` jvmArgs with a comment naming the module.
- Create: `komelia-app/desktopApp/src/main/kotlin/snd/komelia/WaylandWindow.kt`
- Modify: `komelia-app/desktopApp/src/main/kotlin/snd/komelia/main.kt`
- Modify (widen `ComposeWindow` to `JFrame`, exactly as on the spike branch): `komelia-ui/src/jvmMain/kotlin/snd/komelia/ui/JvmCompositionLocals.kt`, `komelia-ui/src/jvmMain/kotlin/snd/komelia/ui/platform/TitleBar.Linux.kt`, `TitleBar.Windows.kt`, `komelia-domain/core/src/jvmMain/kotlin/snd/komelia/AwtWindowState.kt`

**Interfaces:**
- Consumes: `WaylandDisplay.configure()`, `WaylandDisplay.isActive`, `WaylandTouch.installIfNeeded(window)` (Task 3).
- Produces: `main.kt` calls `WaylandDisplay.configure()` before anything touches AWT. Its restart loop branches to `waylandMainWindow(...)` and `waylandErrorWindow(error)` when `WaylandDisplay.isActive`, and otherwise runs today's `application {}` path. `MainWindowBody(window: JFrame, windowState, undecorated, dependencies, onToggleLog)` is shared by both paths, as on the spike.

- [ ] **Step 1:** Port the spike's widening and `main.kt` restructuring. Move `runSwingWindow`, `waylandMainWindow` and `waylandErrorWindow` into `WaylandWindow.kt`, so `main.kt`'s diff against upstream stays small. Leave out `KOMELIA_SWING_WINDOW`. The `TitleBar.Linux` maximise check reads `window.extendedState and Frame.MAXIMIZED_BOTH`.
- [ ] **Step 2:** F12 log window in Wayland mode. `onToggleLog` opens or closes a second `runSwingWindow`-style frame showing `LogView(logFlowAppender.logEventsFlow)`, non-blocking, with the same appender wiring as the X11 path.
- [ ] **Step 3:** Run `./gradlew :komelia-app:desktopApp:compileKotlin :komelia-app:desktopApp:test`. Expected: BUILD SUCCESSFUL. Also compile the other JVM consumers of the widened types, for example `./gradlew :komelia-ui:compileKotlinJvm`.
- [ ] **Step 4:** Check both paths on Xvfb.
  - Without `WAYLAND_DISPLAY`: the log shows `Wayland: not used`, and the touch probe's scene path starts `ComposeWindowPanel`.
  - Forcing the Wayland window isn't possible without Wayland, so the `ComposeScenesTest` frame test from Task 3 stands in for it.
  - Report both log lines.
- [ ] **Step 5:** Commit `Use the linux-touch module and a Swing-painted window under Wayland`.

### Task 5: Arch package

**Files:**
- Create: `packaging/arch/PKGBUILD`, `packaging/arch/komelia.desktop`, `packaging/arch/komelia.sh`

**Interfaces:**
- Consumes: the desktop app's `createDistributable` output `komelia-app/desktopApp/build/compose/binaries/main/app/Komelia/`, which bundles the JBR 25 runtime and the jvmArgs. Also consumes the native-library build from step 0 Task 2 (`komeliaBuildNonJvmDependencies` with `KOMELIA_SUPERBUILD=OFF`).

- [ ] **Step 1:** Write the PKGBUILD:
  - Identity: `pkgname=komelia-touch-git`, `provides=(komelia)`, `conflicts=(komelia)`.
  - Source: `source=("git+https://github.com/strauzen/Komelia.git#branch=touch")`, `sha256sums=('SKIP')`.
  - Dependencies: `depends=(libvips onnxruntime-cpu webkit2gtk-4.1 wayland)`, `makedepends=(git cmake jdk-openjdk)`.
  - `pkgver()`: `r<count>.<short hash>`.
  - `prepare()`: `git submodule update --init -- third_party/secret-service third_party/compose-sonner third_party/ChipTextField`.
  - `build()`: `export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$srcdir/.gradle}"`, then `KOMELIA_SUPERBUILD=OFF ./gradlew komeliaBuildNonJvmDependencies`, then `./gradlew :komelia-app:desktopApp:createDistributable`.
  - `package()`: copy the app folder to `/opt/komelia`; install `komelia.sh` as `/usr/bin/komelia` (it `exec`s `/opt/komelia/bin/Komelia "$@"`); install the `.desktop` file to `/usr/share/applications` and `ic_launcher.png` as `/usr/share/pixmaps/komelia.png`; install `LICENSE` to `/usr/share/licenses/$pkgname`.
- [ ] **Step 2:** Verify with `bash -n packaging/arch/PKGBUILD`, then `cd packaging/arch && makepkg --printsrcinfo` (expected: prints `.SRCINFO`), and `namcap PKGBUILD` if installed. Then run `./gradlew :komelia-app:desktopApp:createDistributable` and check that `bin/Komelia` and `lib/runtime/release` exist, and that `release` names JetBrains 25.
- [ ] **Step 3:** Commit `Add Arch PKGBUILD for the touch build`.

### Task 6: Checkpoint 2 on the Surface (owner)

**Files:**
- Create on `touch-step1`: `docs/superpowers/notes/2027-01-01-checkpoint-2.md`

- [ ] **Step 1:** Push `touch-step1`, then open a PR into `touch` with the checklist below in its body.
- [ ] **Step 2 (owner):** In `packaging/arch/`, run `makepkg -si`, then start Komelia from the app menu. Checks:
  - C1: `toolkit=sun.awt.wl.WLToolkit` and `skiko.renderApi=OPENGL` in `~/.local/share/komelia/komelia.log`.
  - C2: finger scroll with glide in the library.
  - C3: single tap opens a series, a book, a library and the close-book button.
  - C4: long press selects; a card's ⋮ menu is reachable by touch (the spec's hover check).
  - C5: pinch zooms in the reader.
  - C6: F12 opens the log window.
  - C7: F11 toggles full screen; maximising and resizing work.
  - C8: the title bar drags.
  - C9: `KOMELIA_X11=1 komelia` behaves like the baseline.
  - C10: mouse and keyboard work as before.
- [ ] **Step 3:** Record the results in the note, then commit and push. The owner signs off or lists fixes. Step 2 (reader gestures) starts only after sign-off.
- [ ] **Step 4:** Whole-branch review on the most capable model, covering step 0's commits on `touch` too (its deferred final review), then `superpowers:finishing-a-development-branch`.
