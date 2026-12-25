## Current Android build (2.7)

On Windows, run `Build-Windows.cmd` for a debug build. It expects Android SDK Platform 37, Build Tools 36.0.0, a compatible JDK, and cached Gradle 9.4.1. For a personal upgrade, run `python build_windows.py --personal` with the existing signing key and previous 2.6 APK.

## smartCamera 2.6 · offline preview

Photo → Looks still offers Original and the same 16 reference looks. The APK now includes the precomputed 33×33×33 RGB tables (1,726,890 bytes total with metadata). Choosing Original skips loading. Only two recent tables are cached, about 281 KiB of raw ARGB table data, excluding the active preview texture and any pending capture. The worker loads a table once per cache miss. Dragging Strength reuses the table and coalesces preview changes at the next display frame. Capture uses the look and strength selected at shutter time even when the preview is still loading.

- Android 13+ attempts one hardware shader pass for all looks, with a small sample kernel for diffusion, streaks and contours. The viewfinder no longer displays periodically captured stills for those effects.
- Android 12 and shader fallback use a precomputed approximate colour matrix in live preview. Grain, local effects and the Street Monitor overlay are rendered on the saved copy. Preview appearance may differ from the final JPEG, particularly on Android 12.
- Photo and Pro JPEG enhancement are unchanged. Plain colour looks run inside the existing high-resolution output pass. Spatial effects still use the bounded context image during export. Original JPEGs stay separate. Optional viewfinder scopes still use their own sampled analysis.
- There is no new model, network service or image upload. The offline compiler in tools/BakeLooks.java is excluded from the Android package. After editing profiles, compile it alongside PhotoLooks.java with JDK 17+, run in.smartcamera.photo.BakeLooks --write from the project root and run python verify.py. Verification compares each asset with a fresh bake and checks cache eviction, strength, original bypass and malformed input.
- Verification on the API 37 emulator passed all 15 checks, including the GPU shader, local tables, rapid switching, original and graded JPEG pair, Pro JPEG and gallery. HDR used the fallback, Night used stacking and the portrait mask was unavailable. Native extension quality, RAW and handset performance remain unverified. Debug lint reported 0 errors and 39 warnings.
- Archived 2.6 Windows release command (runs from `baseline26`): powershell -NoProfile -File .\Verify-and-release-2.6.ps1 -AutoStart. It runs offline tests, debug build and lint, virtual-device checks, release signing and payload verification. It uses a two-core headless test AVD when needed and requests shutdown only of the instance started by this run. Physical handset smoothness, heat and battery use require real-device measurements.

## smartCamera 2.5: reference collection

All 52 previous Android presets were replaced, leaving Original plus 16 new looks interpreted from the supplied reference images, organized into Film, Cinema and Art. No reference image, QR code, or third-party preset is bundled. The palette is an original visual interpretation from the finished images, not a trained model or an exact recovery of the source filter.

| Reference | New look | Description |
|---|---|---|
| 1 | Cold Cinema | Low-key teal and blue shadows |
| 2 | Grunge 150 | Dark green compact-camera flash, coarse film grain |
| 3 | Amber Afterdark | Sodium amber and green neon, peripheral directional smear |
| 4 | Street Monitor | Muted brown editorial grain, peripheral smear and decorative viewfinder framing; no tracking |
| 5 | Soft Flash | Peach skin, soft flash diffusion |
| 6 | Emerald Analog | Dark saturated green/cyan analog night |
| 7 | Sunlit Gold | Warm golden daylight and turquoise |
| 8 | Party Flash | Deep blacks, bright flash highlights, orange and teal |
| 9 | Retro Olive | Warm straw highlights and teal split shadows |
| 10 | Dreamy Film | Gentle olive wash, optical highlight diffusion |
| 11 | Amber Dinner | Low-key warm nightlife skin and amber lamps |
| 12 | Night Halo | Diffused bright lights and flash, subtle pink cast |
| 13 | Meadow Film | Cream sky, deep foliage, soft warm daylight |
| 14 | Travel 35mm | Dusty terracotta, blue-grey, textured grain |
| 15 | Crimson Ink | Posterized source photograph and strong ink outlines |
| 16 | Travel Sketch | Paper, watercolor-like colour wash, pencil contours |

Color profiles use 9-point tonal curves, six hue-band adjustments, split tone and a small 33-cubed LUT. GPU preview attempts the same LUT on Android 13+ for non-spatial looks. Spatial looks use the sampled renderer and a bounded context image, while output remains at the previous native-detail export dimensions when resources permit. Motion smear is simulated and flash aesthetics work best when actual flash lighting is used. Art looks are non-generative photograph stylization, not character creation. Original JPEGs retain their source bytes. The release gate includes optical spread, ink/sketch render tests, LUT strength, capture and gallery checks.

## smartCamera 2.4: Film and native-detail photography

- Film is the default Look tab, with 28 film profiles covering colour negative, slide, tungsten, cross-process, bleach and distinct spectral B&W renderings. Cinema retains 24 entries including Original. Experimental effects removed from the Android APK; archived Studio files unchanged.
- Photo requests the largest standard 4:3 camera stream that CameraX can negotiate and quality-priority capture except for Action and Fast modes. The native still is saved without modifications.
- New high-resolution Photo/Pro JPEG path decodes the anchor directly at the intended output dimensions, with bounded multiscale clarity and flat-area noise suppression. Aligned frames contribute conservative tone/detail corrections without replacing native texture with a low-res reconstruction. Output targets up to 1.5x each dimension, capped at 48 MP and dynamically limited by available memory/thermal state. Upscaling alone does not recover additional sensor samples; this is not a trained neural SR model.
- The viewer reports actual JPEG dimensions and megapixels, and identifies original vs graded/enhanced copies. The original remains independent from the derived result.
- Physical sensor resolution, capture times, real-scene improvement and thermal limits must be checked on the narzo 50 Pro itself. For a meaningful comparison, use the same scene and lighting, view the original and enhanced file at identical magnification, and compare fine lettering and textures.

## smartCamera 2.3 (photo-only update)

- Camera > Looks contains the entire 72-look catalogue: Cinema (24 including Original), Film (16), Experimental (32). Strength controls the mix with the ungraded image. Original requires no look processing.
- Colour looks use contrast, saturation, split toning, grain and corner shading. Android 13+ attempts GPU colour preview; other devices and Experimental use a low-resolution sampled preview (about 2 updates per second, not full motion). Saved grades are calculated at the bounded still-image resolution. Temporal named looks are still-photo interpretations, not actual video or multi-frame temporal effects.
- The shutter publishes an untouched original first and writes a separate _Look JPEG. Super-resolution processing is retained, but can be skipped when memory or heat constrains processing; spatial effects require extra working memory. No new models or network calls.
- Gallery > open a photograph > Delete > confirm permanently removes only that selected smartCamera-owned MediaStore file. Original and derived copies are independent. Cancel leaves all photos untouched.
- Release gate: python verify.py, Gradle assemble and lint, disposable emulator instrumentation including original byte preservation and exact-file deletion, then personal signature verification against 2.2. Physical phone visual quality, sustained GPU preview and performance still require device testing.

# smartCamera 2.2 for Android

The signed 2.2 native still-photo release builds on 2.1. Android 12 or later. Photo, Night, HDR, Pro, Looks, gallery and viewer retain the retro interface. The app is offline and contains single-image portrait segmentation and optional bundled scene classification. Video, Studio and cloud processing are excluded.

## Capture and quality

- Photo uses Adaptive SR (two frames where resources allow). Tools > Photo quality selects Adaptive SR, Detail SR (three frames), Action (CameraX ZSL where supported), or Fast SR (one frame). ZSL is opt-in to avoid retaining its capture buffer in normal use; flash or unsupported hardware can disable it.
- Every JPEG capture publishes the original first. A second JPEG is generated when the memory, thermal and storage budget allows. Multi-frame SR uses fractional registration and back-projection only where independent samples agree; moving areas use the base. Single-frame enhancement upsamples and restores detail conservatively. The current output limit is 24 megapixels and is reduced dynamically. A high-resolution input may receive a smaller processed copy. Original JPEGs remain unchanged. DNG remains RAW and is never artificially upsampled.
- Night/HDR use manufacturer processing where available, or burst/bracket capture. HDR protects detected faces by blending back reference exposure and applying localized tone correction. Failed alignment retains the original.
- Tools > Portrait uses a local single-image person mask on a small thumbnail. It generates a blurred-background copy only when a confident mask is available. Glass takes three frames and suppresses bright moving glare only where two aligned alternatives agree. Static reflections and severe motion may not be removable.
- Tools > Scene recognition toggles the small post-capture classifier; default processing uses image brightness and contrast statistics without loading the classifier. Detail restoration uses limited directional restoration when motion is estimated and restrained edge enhancement otherwise. These techniques cannot guarantee fully recovered detail from severe blur.
- Tools > Viewfinder or Pro > Scopes enables histogram, zebras and focus peaking. These assists sample a small preview at two updates per second and are off by default.
- Looks permits the ten original/graded choices with strength. The enhanced JPEG incorporates the selected matrix; the source JPEG is unchanged.

## Pro series

The Pro screen retains manual ISO, shutter, focus, AE-L, EV, white balance and hardware-gated RAW DNG capture. Choose Single, Focus stack, Astro or RAW fusion from the series button. Unsupported presets are gated. Focus sweep takes three JPEG exposures at different focus positions. Astro requests four manual long exposures, defaulting to up to two seconds and ISO 800 within camera limits; use a tripod and adjust manual settings when appropriate. RAW fusion requests three RAW_SENSOR captures with a longer final exposure, packs Bayer samples to private files, aligns even-phase shifts and writes a reference-calibrated DNG only if frames agree. The original DNG is always published first. It is limited to supported Bayer sensors. Actual optical focus, exposure timing, native ZSL, RAW sensor calibration and star/scene quality on physical phones need device verification.

## Build and verification

Run the matching release gate with one disposable emulator booted:

    powershell -NoProfile -File .\Verify-and-release-2.2.ps1

Use the optional -Online switch if a cached Gradle dependency is missing. The script runs offline tests, Gradle Android build and lint, the emulator smoke checks, and then signs with the existing personal key. It verifies the certificate matches 2.1 and publishes dist/smartCamera-2.2.apk only on success. The signing key and password remain under %LOCALAPPDATA%\smartCamera\signing. Debug builds have a different signing identity. Keep the signed release and use an in-place upgrade; never uninstall to resolve a signature mismatch. Photos and archived project data remain in local storage.

## 2.2 verification (24 December 2026)

The offline suite and Gradle debug/release builds passed. Lint reported 0 errors and 39 warnings. The emulator generated an original and a multi-frame SR copy (4.9 MP), saved an enhanced Night stack, exercised HDR original-preserving fallback, generated a Glass result, ran the Portrait capture path with no confident person mask in the simulated scene, saved the original and Look copy, captured Pro JPEG plus enhancement, and opened the gallery/viewer. Controlled HDR and recovery, synthetic SR dimensions and original byte preservation passed. A runtime Java record compatibility issue was resolved before the passing run. Sensor-specific focus sweep, Astro, RAW fusion, ZSL capability and person-mask quality still require suitable physical-device tests.

The universal signed release is 138,945,567 bytes, and its signing identity, APK ID/version, alignment, archive integrity and matching Windows Downloads copy were independently verified. The separate ARM64-only APK retains identical application/model/resource/ARM64 library payload bytes and the same signing certificate while removing other processor architectures. Its packaging, signature and alignment pass; physical ARM64 installation has not been tested. Use one APK only. No phone data was changed.

## 2.1 verification (24 December 2026)

Offline checks passed, Gradle debug and release builds succeeded, and Android lint reported zero errors and 34 warnings. The disposable emulator saved a Photo, saved original plus Night, exercised the HDR capture fallback (original saved, merge skipped), passed a controlled HDR merge/recovery check, passed original-plus-look capture, saved a Pro JPEG, and opened the gallery and photo viewer. Actual phone RAW capability, manual sensor response, and Night/HDR quality remain unverified. APK signature, certificate continuity, alignment, ZIP integrity and the Downloads copy were verified. No physical phone installation or data changes were made.

## Archived editions

The rest of this guide describes the older Camera2 and Studio editions. They are separate from the current still-photo APK.

## Archived Camera2 edition (0.4)

Install smartCamera-0.4.apk on Android 12 or newer. This package runs independently from the Studio-only APK. It uses Android framework APIs and bundles the Studio editor. No internet permission. The SDK compiled and signed this edition. Official package, signature and alignment checks passed. Installation and hardware tests remain outstanding.

- The launcher opens the native Camera2 viewfinder. Tap a subject, pinch to zoom, choose an available lens or use the volume shutter. Torch is continuous light. The camera chooses a JPEG size up to approximately 16 MP where available. For the largest reported JPEG and manual options choose Pro.
- Photo preserves the original and can add a graded copy. Best 3 selects one frame. Clean 3 also tries to produce an aligned composite. Low space, thermal load and power saver reduce capture to one frame. Only the winning original is saved on a burst. Check DCIM/smartCamera.
- Pro uses the main rear sensor. Manual exposure, focus, exposure lock and DNG availability depend on reported camera capabilities. Stay on screen until saving finishes.
- Studio includes the 72-look library, editing, recording and stack tools. Its temporary strip is separate from the native camera gallery. Use Import to edit a native photo, then Export. Guide on the Camera2 screen gives basic exposure advice using image measurements.
- The separate Gradle project includes CameraX, ML Kit person segmentation, blink ranking, scene and face guidance, and QR recipe support. Those dependencies are unavailable in the offline build. The full edition uses a separate application ID so it can coexist with the Camera2 edition.

## Build the Camera2 edition offline

The 0.5 builder uses the shared Pro implementation and its cached ML Kit dependencies. Install Android SDK Platform 37, Build Tools 36.0.0, JDK 17 through 25, Python, and Gradle 9.4.1, then run the builder from the project folder.

    python native/build.py smartCamera-0.5.apk ../private-build-keys

Add `--online` on the first build if the archive dependencies are missing from the Gradle cache.

The builder creates a development key and its password in the indicated private directory on first use. Keep them out of source control. Generated keys differ from the key used for the supplied APK.

## Build the separate CameraX edition on Windows

Run Build-Windows.cmd in the extracted folder with Android SDK Platform 37, Build Tools 36.0.0, JDK 17 through 25, and Gradle 9.4.1 already installed and cached. If Gradle fails, see build-log-2.7.txt. No SDK reinstallation is required if the helper already detects these tools. The debug build has been exercised on an API 37 emulator.

## Try Studio

Open app/src/main/assets/Studio.html in a modern browser. It also ships separately as smartCamera-Studio.html. If the browser prevents camera access to downloaded documents, use Import. For a loopback development preview on a computer with Python, run python studio/preview.py and visit http://127.0.0.1:8765 in a browser on the same computer. Press Ctrl+C when finished. This endpoint only serves the Studio document.

1. Select Import for a photo, a matching sequence or one clip. Alternatively choose Camera under the viewfinder. Only allow camera or microphone access when wanted. The initial sailboat scene is drawn by the app.
2. Pick a look. Drag strength, tap Edit and try Auto light, crop, curves, retouch or portrait. Compare toggles the original. Export while comparing saves the original view.
3. A live shutter press adds an ungraded stream frame to the strip. Tap a thumbnail to stop preview and work on a still. Export saves a copy. Use Library for format, quality, paired source and grade, and batch ZIP. Source here means a decoded, potentially resized image without edits. It does not retain original camera metadata.
4. Use Motion for burst, stacks, tracking, stabilization, cinematography and interval work. Use Camera for viewfinder aids, delay and hardware settings. The Camera tab and Camera start button have separate jobs.
5. For Living Photograph, use a steady video, tap the subject, choose Freeze outside and adjust motion radius. Press Video, then Stop. Clips loop on playback. Recording is real-time and does not automatically trim to a seamless loop.
6. Enable Rewind in Camera before the action. Open the buffer in Motion before stopping the stream. Up to 12 preview frames are held at roughly 200 ms intervals. For time-lapse, collect intervals, stop the stream and choose Film from strip.
7. Choose Library to match a photo, load or export a 3D LUT, calibrate on a grey card, or save a named recipe. My style takes the most frequent look and median tone settings from up to 12 recent recipes. This is a transparent preference summary.
8. To make a portable preset use Save JSON. It includes normalized clone stamps, crop, colours and mask position. External LUTs are separate. Only import files you trust.

### Storage and recording limits

The strip is temporary. It evicts older frames above 16 photos or 27 million pixels. A single import is capped at 4096 px on the long edge and 10 MP. Multiple imports are limited to 1600 px each. Batch exports apply the current adjustments to all frames. Reset unwanted clone marks before changing subjects. Undo covers adjustment settings but does not restore discarded images or LUT files. Live still export uses the displayed preview resolution. For higher resolution select the source from the strip and export the edit.

Studio video records the processed canvas. Real frame rates and codecs depend on browser and hardware. The recorder stops around 95 MB, may stop on backgrounding and excludes original clip audio. Microphone input is optional. Time-lapse assembly re-encodes strip frames to a silent video. Performance adapts by lowering preview resolution. Large images and subject masks can still exhaust memory.

## CameraX edition source (separate Gradle build)

Photo uses CameraX. Tap to focus, pinch to zoom or press a volume key. Photos go to DCIM/smartCamera. Best 3 and Clean 3 capture sequential JPEGs. The winning original is published first and other burst frames are deleted. Power saver, moderate heat, flash or low space can reduce bursts to one shot. Original JPEG size and crop depend on CameraX. Graded copies are capped at 12 MP. Portrait and merged images use up to 2048 px on the long edge.

- People offers eye-aware selection, portrait blur, soft side light and image replacement. The bundled face, scene and selfie segmentation models require an Android build. Director analyzes a preview snapshot on demand. It does not continuously monitor the camera.
- Pro opens a separate Camera2 session on the first exposed rear camera. M enables manual ISO and shutter, MF enables manual focus, AE-L locks exposure, DNG switches from JPEG to RAW where exposed. Long-exposure preview is capped at 125 ms. Wait for saves before leaving this screen. DNG development is outside the app.
- Sensor displays camera metadata. Recipe handles SC1 matrix codes and QR images. The previous ColourLab.html is retained for SC1 interoperability testing. Studio JSON recipes contain additional editing parameters and are a separate format.
- Studio opens the bundled HTML via a local WebView. Android uses the system document pickers for import and export. The manifest removes internet permission. The Gradle build downloads dependencies including CameraX, ZXing and bundled ML Kit artifacts.

## Build and checks

Use JDK 17–25, Android SDK platform 37, build tools 36.0.0 and Gradle 9.4.1. Set ANDROID_HOME and JAVA_HOME and add Gradle and platform-tools to PATH. Run from the extracted smartCamera directory.

    python studio/build.py
    gradle :app:assembleDebug
    adb install -r app/build/outputs/apk/debug/app-debug.apk

The Gradle wrapper is not included. First build requires network access. The optional GitHub Actions workflow runs checks and builds a debug artifact when this folder is at the root of a repository. It has not been run. No repository was uploaded.

For offline tests with Python 3, Node 20+ and JDK 17+ in PowerShell run

    python verify.py

See FEATURES.md for feature scope, limitations and the device release checklist.#   s m a r t C a m e r a  
 