# Feature and verification register

## smartCamera 2.2 release

Native source includes all requested processing paths. Pure Java tests cover the fractional alignment and residual reconstruction (controlled MSE 2.1477 to 0.6219), moving-region rejection, bright reflection rejection, star matching, focus energy, scopes, same-Bayer-phase RAW registration and highlight rejection. Production and instrumentation Java compiled against the installed SDK and cached dependencies. Full build and lint passed (0 errors, 39 warnings). Signed universal release passed the emulator Photo/SR, Night, HDR fallback, Portrait fallback, Glass, Looks, Pro JPEG, and gallery/viewer smoke gate. ARM64-only release has verified identical retained payload, signature and alignment. Physical hardware behavior remains unverified. The measured synthetic improvement does not predict image quality, capture latency, battery or memory on a physical phone.

See README.md for controls and reliability limitations.

## smartCamera 2.0

The personal APK contains Photo, Night, HDR, timer, grid, flash, lens selection, a gallery and a viewer. Camera, gallery and viewer share the retro frame, amber status display and block controls. Video, Slow Motion, Pro, Studio, and the AI and colour recipe tools belong to earlier editions. Their resources and ML dependencies are excluded from this APK.

On an API 37 emulator, Photo saved a JPEG, the Night fallback saved a second JPEG, and the gallery opened a saved photo in the retro viewer. A controlled bracket merged successfully. The live simulated HDR scene kept its original when merging was skipped. A signed update from 1.3 retained camera permission and displayed the JPEG captured before the update. Offline checks passed. Android lint reported zero errors and 17 warnings. The signed APK is 12,995,986 bytes. Real-phone image quality, frame timing and RAM usage remain unmeasured.

## 1.1 history

## Camera repair update

The main camera uses a static teal viewfinder frame, an amber capture status display and a compact mode row. Advanced tools are grouped under More. The default Photo view requests CameraX performance preview and low-latency capture. Gallery recovery runs when Gallery opens. Video face analysis pauses during recording.

Night and HDR first query for a manufacturer extension. On an API 37 emulator, native preview and capture worked and the Night burst fallback saved a separate Night JPEG. A controlled bracket produced an HDR JPEG. Actual manufacturer extension output, image quality and performance on the user's phone require physical-device testing. Offline checks passed and Android lint reported 0 errors and 60 warnings.

## 1.0 history

## Evidence

The personal 1.0 release passed v3 signature verification, alignment and archive CRC checks. On an Android 17 emulator it upgraded over personal 0.6 without removing the older personal install. Camera permission was retained, and a volume-key press after a cold launch saved a new 512,503-byte JPEG. The release manifest omits INTERNET. The bundled pose dependency brings in AndroidX WorkManager with wake-lock, boot-receive and foreground-service declarations. The camera app does not schedule background capture.

The final debug test decoded a silent 1280 × 720 clip lasting 10,365 ms. It observed pause and resume and verified two distinct segment URIs. The emulator reported no compatible high-speed profile and showed the import alternative. Thus actual high-speed recording was not exercised.

The 1.0 test suite covers the native and Studio HDR paths, pose-model initialization, restoration of adjustment layers and optics, WebView worker execution, Pro recovery, face tracking enabled during silent video capture and segment rollover at a shortened test duration. Tests use an Android 17 x86_64 emulator with simulated cameras. A controlled chart produced a merged HDR JPEG. The emulator camera burst retained its original and skipped the composite. No real-world HDR quality claim follows from this test.

Synthetic tests exercise both DNG byte orders and reject truncated strips and unsupported compression. Flat-field luminance mean squared error dropped from 162.94 to 38.23 on one deterministic noisy grey test. The 2× test checks dimensions and flat-field preservation only. Tests also check correction channels, fusion identity, calibration, layer placement, healing and playback rate curves.

### Earlier builds

The 0.6 personal APK passed Android v3 signature and alignment checks. Installing 0.6 over 0.5 on the API 37 emulator retained camera permission. A cold launch and volume shutter produced a new JPEG.

The 0.6 debug instrumentation run saved and reopened a named still project after saving a second one, and verified the restored adjustment. It recorded a silent 1280 × 720 MP4, confirmed pause and resume events, checked the 9916 ms duration, decoded a frame and verified that there was no audio track. Physical microphone capture, long recordings, 4K, 60 fps, actual stabilization and image quality remain unverified. Smart mode selection passed synthetic exposure, motion and low-light checks. Its thresholds need real-world calibration.

The 0.5 personal release passed APK signature v3 verification and zip alignment checks. It installed and launched on the disposable Android 17 emulator. A volume-up shutter press produced a new 511,432-byte JPEG in DCIM/smartCamera.

The full CameraX build compiled with Gradle 9.4.1. Android lint reported 0 errors and 57 warnings, including untranslated strings, orientation restrictions, WebView JavaScript and dependency versions. The APK manifest omits INTERNET.

On an API 37 x86_64 emulator with simulated cameras the debug instrumentation test saved a CameraX JPEG, published a three-frame Clean composite and original, saved a Pro JPEG and counted 72 presets inside Studio. It also recovered a simulated interrupted JPEG exactly once, round-tripped a QR recipe and ran bundled image labeling, face detection and selfie segmentation on synthetic input. This verifies execution, not portrait quality or accuracy. No phone benchmark or real sensor test has been performed.

To repeat on a disposable emulator, build :app:assembleDebug and :app:assembleDebugAndroidTest. Install both debug APKs, allow camera access on that emulator and run `adb -e shell am instrument -w in.smartcamera.photo.full.test/in.smartcamera.photo.Smoke`. The test writes sample images. A successful run returns code -1. Run `python verify.py` for offline synthetic and mock UI tests.

| Area | In source | Limit or remaining work |
|---|---|---|
| Cinematic camera | Wide frame, gradual exposure correction, simulated focus transition, patch following, translation stabilization | No depth-driven optical rack focus or full rotation/rolling-shutter correction |
| Recipe creator | Native QR matrix import/export, Studio presets, favourites, JSON and 3D LUTs | Separate formats. Verify QR and file picker round trips |
| Living photographs | Frozen frame with a moving circular patch and video recording | Manual mask, no automatic seamless loop synthesis |
| Photography director | Meter-based bilingual hints, native scene labels and face position, turn, pose and lighting advice | Native models tested only on synthetic input, real people and framing accuracy untested |
| Reference grading | Brightness, contrast and cast statistics plus manual edits | No semantic palette transfer or skin segmentation |
| Creative looks | Original plus 71 stylized presets across Cinema, Film and Experimental | Some are simple grades or geometric effects. Temporal effects use the prior preview frame. A still cannot reproduce every video effect |
| People | Native face and open-eye scoring, edge-refined person mask blur, relighting and background replacement | No true depth map, eye reconstruction or verified hair-edge accuracy |
| Capture | Native Photo, HDR, Smart, Best 3, Clean 3, timers, flash, grid and volume shutter. Studio auto on steady, pre-shutter buffer, interval, burst and camera controls | Stream resolution differs from native stills. No guaranteed zero shutter lag |
| Pro | Camera2 manual exposure, focus, compensation, lock, RAW DNG and JPEG, Studio controls from track capabilities | Limited Bayer DNG development. Sensor profiles and simultaneous DNG+JPEG remain open |
| Editor | Non-destructive adjustments, undo/redo, soft clone, texture healing, radial and gradient layers, colour bands, curves, sharpening, grain, glow, crop, distortion, LUT, named local still projects, strip and ZIP | Limited curve shape and colour bands. No AI inpainting or arbitrary brush layers |
| Motion | Native MP4 recording, lens selection, resolution and frame-rate requests, optional stabilization and microphone, pause and resume. Studio recorded filters, bitrate and FPS requests, microphone meter, playback speed and ramps, interval film, light painting, pre-capture, manual patch tracking | High-speed mode and HLG require matching hardware. No original audio editing or verified video quality |
| Personalization | Optional most-used look, grey card and saved recipe summary, adaptive preview, native thermal and power guards | Per-photo training is experimental. No learned sensor calibration or real phone benchmarks |
| Accessibility | Hindi and English main navigation, help and exposure advice | Technical controls and Android UI remain primarily English |
| Privacy | Standalone processing, no cloud API or key, Android internet permission removed by manifest rule | Verify final merged manifest and offline model startup on device |

## Stack modes

Use a tripod where feasible. Multiple photos must have identical processed dimensions. A burst uses five samples. Stack uses up to seven most recent strip photos. Standard inputs are limited to 1280 px on the long edge. Algorithms operate on decoded colour pixels. They are experimental.

- Best ranks detail and clipping. Native Never Blink additionally estimates eye openness.
- Clean averages aligned pixels while rejecting large local differences. Night adds shadow lift. Neither uses a neural denoiser.
- Fusion combines weighted Laplacian bands at up to 960 px on the long edge. The camera requests exposure compensation changes where possible. This is an SDR result and can show ghosting.
- Focus selects local edge peaks. The camera requests a focus sweep where supported. Inspect transitions closely.
- Erase uses the temporal median. Objects must move away from the same location in a majority of frames.
- Ghost averages movement, Trails retains bright pixels and Star trails takes the maximum-brightness sample without registration. Long sequences and astronomical tracking are outside the current implementation.
- Drizzle estimates subpixel translations, combines neighbouring samples and interpolates missing values on a 2× grid. Input limit 960 px. It rejects insufficient shifts. Measured real-world detail gain is unknown.

## Limits

Physical testing is still required for high-speed recording, HLG, microphone audio, portrait quality, lens response, sensor calibration, low-light detail, thermals and battery life. Sensor-native LOG, true depth and individual hair estimation, generative object reconstruction, arbitrary image or brush layers, optical-flow stabilization, astronomical mount tracking and transparent recovery of unfinished video are outside this build. The app uses a local worker for heavy still operations. It has no dedicated GPU inference pipeline. The Studio language switch remains unchanged.

## Release gate

1. Compile and run Android lint. Check all dependency versions, merged permissions, offline model initialization, native library compatibility and install/update signing. Keep private signing keys outside the project.
2. Exercise permission denial, inactivity, screen lock, backgrounding, incoming calls and low storage while capturing. Verify MediaStore rollback and all exported files in another app.
3. Confirm DNG orientation, exposure metadata and RAW data on a supported rear sensor. Test an unsupported device. Compare flat fields and colour charts at multiple ISO settings.
4. Run repeated low light, moving subjects, backlight and portrait tests against the stock camera from matching positions. Measure noise, motion artifacts, clipping, skin tones, click-to-save time, RAM, dropped video frames, temperature and battery consumption.
5. Test on multiple Android release levels, GPU tiers, browser engines, small screens and large fonts. Verify microphone indicators, stop behaviour, audio synchronization, LUT/QR/JSON round trips and that exports never overwrite the original without a picker.
6. Only describe a mode as improving camera quality after the paired measurements support it.