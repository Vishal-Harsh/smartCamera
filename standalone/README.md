# Studio APK · platform-only development package

This is a separate WebView edition using package in.smartcamera.studio. It uses the same Studio document as the native project. It does not contain the full native Photo, Pro, Director or People screens. The shell uses Android framework APIs directly. Minimum Android 12, target API 34. A current Android System WebView is recommended. No network permission.

Launch Studio, test the demo, then press Camera to request permission. Microphone access is optional when recording. For a still, press the shutter, tap a strip thumbnail, then Export. The strip is temporary. Exports are written to Download/smartCamera through the system Downloads provider. The first device test should use an unimportant photo. Check a saved image before relying on the app. If the camera feed fails, test Import and note your Android and WebView versions.

The APK is assembled from a binary manifest and two small Dalvik classes generated in this folder. The packaged HTML is a DEX constant. The renderer never fetches any remote script. A prompt callback handles local exports. The JDK generates a self-signed, local development certificate. Use the following commands from the project root with Python 3.11+, Node and a JDK.

    python studio/build.py
    python -B standalone/package.py Studio.apk ../private-studio-keys
    python -B standalone/check.py Studio.apk

The private directory will contain a development signing key and its password. Keep it private and outside source control. Rebuilding with new keys changes the signing identity. The private key for the supplied package is excluded from the archive. Keep backups of your own data before changing installations.

The checker reads the package, validates the content digest, verifies the signer with JDK cryptography, reads the manifest and DEX structure and checks JavaScript syntax. This is not equivalent to device testing, the Android package installer, ART verification or the official Android build tools. With Android SDK Build Tools available, independently check the APK using apksigner verify --verbose and test the permissions, camera, imports, video and exports on a physical device.
