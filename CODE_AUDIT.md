# smartCamera code audit

Reviewed the source introduced by `e0910da` against its parent, then applied the dead-code cleanup in the working tree. CodeGraph supplied symbol ranges and callers. Gradle, manifests, scripts, HTML IDs, and test entry points supplied references that a symbol search alone can miss. Locations below refer to the reviewed revision where cleanup shifted or removed lines.

## Findings

| Priority and location | What breaks | Evidence |
| --- | --- | --- |
| **P1 — Recover completed RAW files after an interrupted rename** · [Library.java](app/src/main/java/in/smartcamera/photo/Library.java#L109) | Pro syncs its DNG to `writing.part` before renaming it to `photo.dng`. If the process dies between those operations and no companion JPEG exists, Gallery tests the DNG for JPEG markers and leaves it pending on every retry. | Static trace from [the DNG writer](app/src/main/java/in/smartcamera/photo/ProActivity.java#L481) to recovery. The crash window needs a device test. |
| **P2 — Serialize Studio camera startup** · [capture.js](studio/capture.js#L86) | Camera and Switch can issue overlapping permission requests. A late stream can overwrite the one already playing. Stop then stops only the stream still referenced by the app. | Reproduced against the function in a Node VM with two deferred media requests resolving in reverse order. |
| **P2 — Close the canvas stream when recording fails to start** · [capture.js](studio/capture.js#L158) | The canvas track is created before MIME validation, recorder construction, and journal initialization. If startup throws, the catch releases the microphone but leaves the canvas track and recording canvas live. | Static trace through the startup catch and the cleanup registered only on `onstop`. |
| **P2 — Restore the 2.6 snapshot’s verifier inputs** · [baseline26/verify.py](baseline26/verify.py#L6) | The script resolves paths relative to `baseline26/`, which has no `studio/build.py`. Later checks also expect Studio sources, Colour Lab, and legacy Java sources beneath that directory. | Reproduced with `python3 baseline26/verify.py`. The first missing file stops verification. |
| **P2 — Fix source selection for the archived Camera2 build** · [native/build.py](native/build.py#L35) | The framework-only compiler includes current classes such as `LookPreview` and `SceneVision`, while its classpath contains only `android.jar`. It also excludes `PhotoLooks` even though compiled sources reference it. | Static comparison of the source glob, imports, and compiler classpath. |
| **P2 — Correct the documented Windows release entry point** · [Verify-and-release-2.6.ps1](Verify-and-release-2.6.ps1#L10) | The README leads to the 2.6 script, which uses the repository root and rejects its 2.7 app. Earlier versioned scripts also target specific older releases. | The root [Gradle version](app/build.gradle#L11) is 2.7. The 2.6 project resides under `baseline26/`. |

## Removed code

| Original location | What it did and why it existed | Effect of removal |
| --- | --- | --- |
| `legacy/android/Coach.java:1–40` | Scene composition advice for legacy Vision | Vision was its only caller. The current photo coach uses `Advisor`. |
| `legacy/android/Codes.java:1–20` | Encoded and decoded look recipes as QR codes | No manifest, caller, build, or test used it. |
| `legacy/android/SlowActivity.java:1–209` | Legacy slow-motion Camera2 activity | No registered activity or supported build included it. |
| `legacy/android/VideoActivity.java:1–358` | Legacy CameraX video activity | No registered activity or supported build included it. Studio’s browser recorder has its own implementation. |
| `legacy/android/Vision.java:1–175` | Legacy still analysis and portrait editing | No build included it. Current Android uses `SceneVision`. Archived Camera2 selects `People`. |
| `native/build.py:35` | Exclusions for an older source layout | Five exclusions could never match files in the selected directory. The three exclusions that can match still apply. |
| `.github/workflows/debug.yml:20–28` | Inline compilation and subset of offline checks | CI now runs the shared `verify.py`, which includes those checks and additional LUT and image-quality checks. Gradle assembly still runs. |
| `ProActivity.java:35,153` | Stored a reference to the Reset control after creating and attaching it | The button and callback still exist. The stored reference had no reads. |
| `baseline26/MainActivity.java:248` | Unused preferences field | No code read or assigned the field. |
| Both `RetroUi.java:5` | Unused `Color` imports | Existing colors come from integer literals and other APIs. |
| `build_windows.py:2,52` and `baseline26/build_windows.py:2` | Obsolete download and random-value imports and an unread SDK Manager path | Current setup still detects the SDK. The baseline keeps its used downloader import. |

## Why the remaining code exists

### Android capture and storage

| Files | What they do | Why they are needed and what removal would break |
| --- | --- | --- |
| `MainActivity.java`, manifest, and resources | Camera UI, permissions, Photo modes, camera extensions, heat handling, and capture lifecycle | Launcher, modes, and Android callbacks depend on them. Removing generation guards can let stale camera callbacks act after a switch or pause. |
| `ProActivity.java`, `Hardware.java` | Manual capture, RAW/JPEG, exposure and focus control, camera capability checks | Pro depends on capability gating and synchronized image/result handling. |
| `Library.java`, `Photos.java`, `GalleryActivity.java` | Stage, publish, recover, list, display, and delete photographs | Removing storage checks can expose incomplete rows or lose originals. The matrix branch in `Photos.publish` still has an archived Camera2 caller. |
| `Burst.java`, `Detail.java`, `Enhancer.java`, `HighResPhoto.java`, `RawFusion.java`, `Stack.java`, `SceneVision.java` | Frame ranking and alignment, enhancement, RAW merge, scene analysis, and portrait masking | Camera modes and quality tests use these paths. `Stack.merge` also has a Camera2 caller. |
| `Advisor.java`, `Dial.java`, `RetroUi.java`, `ScopeOverlay.java` | Scene advice, icons, controls, and preview scopes | Removing them would remove visible features or controls. Android override methods can have callers that do not appear as direct source references. |
| `PhotoLooks.java`, `LookPreview.java`, `GpuLook.java`, `LookRenderer.java`, LUTs | Grades, preview rendering, Android 12 fallback, and saved-image effects | Preview and export run at different resolutions and on different APIs. The shared LUTs are runtime assets. |

### Studio, builds, and history

| Files | What they do | Why they are needed and what removal would break |
| --- | --- | --- |
| `studio/index.html`, `style.css`, `app.js`, `tools.js`, `hindi.js` | Editor view, state, controls, and localization | Source for the browser editor and its UI tests. Many bindings enter through HTML IDs. |
| `studio/engine.js`, `enhance.js`, `fusion.js`, `imaging.js`, `stack.js`, `resolution.js` | Pixel transformations, image fusion, stacking, and resolution helpers | Referenced by editor controls and image-processing tests. |
| `studio/capture.js`, `director.js`, `motion.js`, `local.js`, `export.js` | Import, capture, recording, motion tools, local edits, and export | Removing any module drops browser features. The Gradle still-photo APK excludes Studio, but other consumers remain. |
| `studio/build.py`, `studio/preview.py`, `app/src/main/assets/Studio.html` | Build, serve, and carry the standalone editor | Tests, preview and old packagers read the generated HTML. Dropping the tracked copy requires changing those entry points to generate it before use. |
| `native/`, `standalone/`, remaining `legacy/android/`, `ColourLab.html`, `smartCamera.html` | Older Camera2, WebView, standalone build, recipe parity, and browser utilities | Some are separate products, others are build or test inputs. Whole-directory removal would retire those workflows. |
| `baseline26/`, old release scripts, logs, and documentation | Release snapshot, reproducibility inputs, and historical evidence | Removing them would retire historical release and comparison workflows. The snapshot verifier has the missing-input defect above. |
| `verify.py`, `verify_photos.py`, `tests/`, `app/src/androidTest/`, `tools/`, Gradle and packaging configuration | Host and device checks, generator, package verification, and current build entry points | The host suites overlap, but the photo suite also runs matrix checks and the benchmark. Removing either entry point would change coverage or the supported workflow. |

## Verification and scope

The initial cleanup passed `python3 verify.py`, `python3 verify_photos.py`, and `git diff --check`. Follow-up build and emulator results are listed below.

Coverage is a repository inventory with targeted source-range and caller analysis for findings and removals. A manual annotation of every source line remains open. Binary LUTs and historical logs were assessed by their roles and consumers.

## Follow-up fixes

- Gallery now checks the staged DNG's raw strip bounds before committing it. An incomplete DNG can still fall back to its companion JPEG. The API 37 emulator recovered a synthetic staged DNG byte-for-byte, retained a truncated file, and avoided duplicates on retry. [Android DngCreator source](https://android.googlesource.com/platform/frameworks/base/+/HEAD/core/jni/android_hardware_camera2_DngCreator.cpp)
- Studio releases superseded camera requests and recording tracks when setup fails.
- The 2.6 host verifier runs snapshot checks in the snapshot and shared Studio source checks from the repository root. The 2.6 release script now builds from the 2.6 snapshot.
- The archived Camera2 builder uses Gradle for shared Pro dependencies. The default Gradle build still targets the 2.7 photo app. The README gives the current Windows command and labels the archived release command.
- The current app and instrumentation APKs built and installed on the read-only API 37 emulator. The smoke suite returned success and reported 33 results, including Photo, Night, HDR fallback, Looks, Pro JPEG, Gallery, and interrupted JPEG recovery. Pro RAW exercised the same-shot JPEG fallback. Physical RAW capture and Windows signing remain unverified.
- The archived Camera2 APK built with `--online`, passed package and signature checks with a temporary development key, installed, and launched its CameraActivity on the same emulator.
- The follow-up review found two edge cases. Studio now keeps a single camera permission request in flight, and the 2.6 release script checks for a newer installed app before either emulator APK install.
