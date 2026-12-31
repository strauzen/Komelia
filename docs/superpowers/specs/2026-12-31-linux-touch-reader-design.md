# Linux touch input and touch-friendly reader — design

Date: 2026-12-31 · Status: draft, awaiting approval

## Intent

The owner reads comics on a Microsoft Surface running Linux (Arch, GNOME on Wayland) and gets no usable touch in Komelia: not in the library, not in the reader. They want Komelia to feel like the Komic iOS app under their fingers, offline, for their own use, in a fork that keeps pulling upstream (Snd-R/Komelia) releases.

How they read today:
- **Portrait:** scroll and tap through libraries to pick a comic; read page by page, turning pages by tapping or swiping from the sides (one side forward, the other back).
- **Landscape:** read as a continuous vertical scroll by dragging; tapping a side still jumps forward/back a page.
- **Zoom:** wants pinch zoom.

## Why it doesn't work today

- Komelia desktop runs on Compose Desktop over AWT. AWT has no touch API on Linux; under XWayland a finger arrives as an emulated mouse or not at all, and multitouch is lost. Symptoms match upstream issue Snd-R/Komelia#208 (presses scroll instead of open, double presses needed, wrong-direction page turns, no zoom).
- Compose Desktop treats all pointer input as mouse and has no multitouch (JetBrains platform-specifics docs).
- JetBrains Runtime's native Wayland toolkit (WLToolkit) does not bind `wl_touch` (tracked as open work under JBR-3206).
- The reader's own input layer is thin: three fixed tap zones (`ReaderContent.kt:203-249`), pan/pinch/fling in `ScalableContainer.kt`, with event consumption commented out in `TransformGestureDetector.kt:98-102` so pan, tap and drag all see the same events. Paged mode has no swipe; there is no double-tap or long-press.

## Goals

**Step 1 — touch reaches the app on Linux (whole app).**
- On the Surface under GNOME Wayland, each finger reaches Compose as a real touch pointer (`PointerType.Touch`), multitouch included.
- Library and other screens: finger scrolling works, a tap opens/presses on the first try.

**Step 2 — touch-friendly reader (shared reader code).**
- Paged mode: swipe from/along the sides turns pages, following reading direction (LTR/RTL); tapping the sides keeps working; centre tap toggles the menu.
- Continuous (vertical) mode: finger drag scrolls with fling; side taps jump a page.
- Pinch zoom with two-finger pan, in both modes. Zooming must never move reading progress (upstream #178).
- Gestures don't fight: a swipe doesn't also pan, a pinch doesn't also turn a page, a tap isn't eaten by a drag.

**Done when:** on the Surface, portrait and landscape, the owner can browse libraries and read a comic using only touch — tap/swipe sides, drag-scroll, pinch — with no double presses or wrong-direction jumps; mouse and keyboard still behave as before.

## Non-goals (this round)

- EPUB/ebooks entirely (owner doesn't use them in Komelia).
- Surface Pen (owner doesn't use it).
- Switching reader mode automatically on rotation: the owner switches by hand.
- Android-specific work (Android benefits from the shared reader gestures, but isn't tested or tuned here).
- Komic extras: tap-zone presets, hold-to-zoom, panel-by-panel gestures, volume keys, swipe-down-to-close.
- Using downloaded books while online (upstream #205).
- Upstream pull requests; Rust migration.

## Anti-goals

- Breaking mouse, wheel, keyboard or trackpad behaviour on desktop.
- Breaking the X11, Windows or web (wasm) builds.
- Spreading changes across the shared reader in ways that make upstream merges painful.

## Constraints

- **Fork that syncs upstream:** Linux touch code lives in its own desktop-only module; shared-reader changes stay inside the existing input files (`ReaderContent.kt`, `ScalableContainer.kt`, `TransformGestureDetector.kt`, `ScreenScaleState.kt`, `PagedReaderContent.kt`, `ContinuousReaderContent.kt`) and stay small.
- **Runtime:** native Wayland mode exists only in JetBrains Runtime (JBR). The desktop app must be built and packaged with JBR and launched with `-Dawt.toolkit.name=WLToolkit`; the system Java (OpenJDK 27) must not matter.
- **EPUB reader breaks under WLToolkit:** its Linux webview attaches via the AWT X11 window (`komelia-infra/webview/native/src/webkit2gtk/komelia_webview_webkit2gtk.c:104`). The owner doesn't read ebooks in Komelia: this is accepted, no fallback is built.
- **How the owner runs it:** today the upstream AppImage. They are fine building from source (an Arch PKGBUILD); a from-source build currently gives Java runtime errors, which must be fixed as part of step 1. The build the owner runs must carry JBR and the Wayland launch flags.
- **Reflection into Compose/JBR internals** (as Amethyst does, needing `--add-opens=java.desktop/sun.awt.wl=ALL-UNNAMED`) can break on Compose or JBR upgrades. Tests must fail loudly when it does.
- Licence: Amethyst is MIT; keep attribution in the adapted files.

## Approaches

- **A. Real touch into Compose, gestures in the shared reader — chosen.** Adapt Amethyst's Wayland touch code (vitorpamplona/amethyst PR #5161, merged 2026-12-20: `platform/WaylandTouchscreen.kt`, `WaylandTouch.kt`, `InputDevices.kt`, tests `ComposeScenesTest`, `TouchRouterTest`, `TouchEventTranslatorTest`, `InputDevicesTest`) into its own module, feeding fingers to Compose as real touch. Reader gestures then use Compose's standard detectors; the existing two-finger zoom in `ScalableContainer.kt:102-110` may mostly work once real fingers arrive. Fixes library and reader together; Android gets the gestures. Trade-off: reflection fragility, covered by tests.
- **B. Linux-only gesture layer calling the reader directly.** Fewer shared-reader changes, but library touch stays broken, Android gets nothing, gesture logic is Linux-only. Rejected.
- **C. Own Wayland touch or libinput reader.** Rejected: Amethyst already did the Wayland part with tests; libinput needs extra permissions and manual coordinate mapping.

## Decided by the owner

- Target: Surface on Linux first; Linux touch input before gestures.
- Pinch zoom is required → native Wayland route; ebooks out of scope.
- Reader mode is switched by hand, not by rotation.
- Page turn: an instant flip is fine for the first version, to prove touch works; slide-with-finger comes after as a follow-up step.
- Runs a from-source build (PKGBUILD) instead of the AppImage.
- Keep syncing upstream; isolate touch code.
- Approach A.

## Calls made in design (owner may correct)

- Build/package with JBR so the app carries its runtime.
- Double-tap zoom is not in scope unless the owner adds it.
- Panels mode: must not break from shared input changes, but isn't tuned or tested beyond a smoke check.
- Side taps in continuous vertical mode: right/bottom goes forward for LTR books, mirrored for RTL, same as paged mode, so a side always means the same thing across modes.
- Early risk to check first: Komelia's undecorated window with custom Linux title bar (`main.kt`) under WLToolkit, and Amethyst code vs this repo's Compose/JBR versions.

## Interaction and visual design

From a UX designer and a visual designer who proposed and then cross-reviewed each other's work. Where they still disagreed, the final call is marked *(design call)*.

### Gestures

| Mode / state | Tap side | Tap centre | Swipe sideways | One-finger drag | Pinch / 2-finger |
|---|---|---|---|---|---|
| Paged, fit | prev / next (mirrored RTL) | menu | turns page instantly | nothing | zoom 1x–5x at focal point, pan |
| Paged, zoomed | turns page, resets to fit | menu | pans; see edge rule | pans with fling | zoom/pan; pinch out to min = fit |
| Continuous | scroll back/forward ~90% of a screen, so the last panel stays visible (owner decided) | menu | nothing | vertical scroll + fling; sideways pan when zoomed, 2:1 direction lock | zoom/pan, never moves progress |

- Not in v1: double-tap (it would delay every single tap ~300 ms; a later step can add double-tap-centre to toggle 2.5x/fit), long-press, swipe up/down.
- **Edge rule on a zoomed page** *(design call)*: a drag stops hard at the page edge and never turns the page in the same motion. A new swipe that starts with the page already at that edge, in that direction, turns the page. Overscroll/resistance is left to the later slide-with-finger step.
- **Zoom back to fit:** side tap (paged) and pinching out to minimum. No zoom pill or toast *(design call: two touch paths exist; less UI to merge)*.

### Conflict rules

- Re-enable event consumption in `TransformGestureDetector.kt`, so a gesture past touch slop cancels the tap.
- A second finger turns the touch into pinch/pan until every finger lifts; no swipe or turn can fire meanwhile.
- Swipe = ≥48dp travel, or ≥800dp/s with ≥24dp, and horizontal > 1.5× vertical. Below that: ignored.
- Zoom never moves progress (#178): pause progress updates during a pinch, anchor zoom on the focal point, keep the current progress calculation so mouse behaviour doesn't change *(design call)*. Root cause found during implementation.

### Tap zones

- 30 / 40 / 30 columns instead of equal thirds (bigger centre for the menu, sides still ≥270dp in portrait); mirrored for RTL.
- Taps in the top and bottom 48dp are ignored (stays clear of GNOME edge gestures and the slider).

### Menu and touch targets

- Portrait + touch seen this session → the existing bottom-sheet menu (`BottomSheetSettingsOverlay`) instead of the side menu. "Touch seen" lives only in memory. Mouse users and landscape keep today's side menu. (`SettingsContent.kt:84` decides today.)
- Every touch target ≥48dp: raise the bottom sheet's 46dp buttons and 40dp tabs.
- Add a help `?` button to the bottom-sheet top bar; slider label shows "12 / 48".

### Feedback and help

- An instant flip; the new page appearing is the feedback. At the first and last page, reuse the existing `AppNotification` toast.
- Help dialog (`ReaderNavigationHelpDialog.kt`): a "Touch" column first, reusing `ShortcutKey` chips, worded "forward side / back side"; must fit or scroll in both orientations.
- No first-run hint and no tap-zone overlay in v1 *(design call: avoids a saved flag and extra UI; the help button covers discovery)*.

### Settings

- One switch, "Swipe to turn pages" (paged), default on, in the existing paged settings section.

### Outside the reader (step 1 library pass)

- Check on the Surface whether touch fires hover: card Read / ⋮ / select buttons only show on hover (`BookItemCard.kt:278-287`, `SeriesItemCard.kt:121-129`). Tapping a card must open the book.
- Follow-ups, not this round: 25dp number-field arrows (`TextFields.kt:399-416`), filter reorder handle that works only on mobile (`FilterEditContent.kt:280`).

## Delivery and process (from the grilling rounds)

- **Repo:** public fork `strauzen/Komelia` (`origin`), upstream `Snd-R/Komelia` (`upstream`). `main` stays a clean copy of upstream; work happens on a long-lived `touch` branch, with upstream merged in (no rebase). Claude pushes feature branches and opens PRs into the fork with a repo-only token; never pushes `main`, never force-pushes.
- **Step 0 — baseline build:** today's Komelia, unchanged, built from source and running on the Surface via `./gradlew desktopRun` with a Gradle-downloaded, pinned JetBrains Runtime and system libraries (the lighter `komeliaBuildNonJvmDependencies` route: Arch `libvips`, and Arch's prebuilt `onnxruntime-cpu` for upscaling and panel detection, which the owner uses). Fix the existing from-source Java runtime errors here.
- **ONNX assessment (in step 0):** a repeatable timing test for panel detection and upscaling on the CPU build (fixed sample pages, reported per page). The numbers decide whether to keep `onnxruntime-cpu` or do a GPU build (ONNX Runtime + Dawn with WebGPU over Vulkan on the Surface's Iris Xe, as upstream's build scripts already support). Touch work takes priority and does not wait on this.
- **Spike — throwaway:** prove real touch reaches Komelia on the Surface under WLToolkit, and that the window and custom title bar still work. Its code is thrown away.
- **Amethyst code:** copied nearly as-is into its own module, with attribution and the source commit noted.
- **Fallback:** no Wayland session, no touchscreen, or WLToolkit failing to start → today's X11 behaviour; the touch reader starts only when a touchscreen is detected.
- **Checkpoints on the Surface:** after the spike (does touch arrive?), after step 1 (browse the library by touch; PKGBUILD written here so the app is installed), after step 2 (a full reading session in both orientations against the "done when" checklist). The next stage starts only after the owner signs off. Slide-as-you-swipe gets its own design round after step 2.
- **Also in the project, after touch:** a GPU ONNX build if the assessment calls for it, and slide-as-you-swipe page turns. Both are part of the project, not optional extras; touch comes first.
- **Review:** the owner reviews each checkpoint's combined diff and tests on the device; Claude runs unit tests for gesture logic and a code review before each checkpoint.
- **Meanwhile:** the owner keeps the AppImage as the reliable reader until step 2 passes.

## Left to the builder

- Module name and placement; how JBR is obtained (Gradle toolchain, bundled JDK path).
- How the Wayland reader is started/stopped with the window, and touchscreen detection details.
- Exact swipe thresholds, direction lock and fling tuning, within the "gestures don't fight" goal.
- Test strategy beyond keeping Amethyst's tests: unit tests for gesture decisions, manual checklist on the Surface.
