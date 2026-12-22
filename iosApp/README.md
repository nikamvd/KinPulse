# iOS app

A small SwiftUI shell around the shared Compose UI (`:shared-ui`, framework name `KinPulseUI`).

1. Open `KinPulse.xcodeproj` in Xcode.
2. Select the **KinPulse** target → **Signing & Capabilities**. Choose your team and change the bundle identifier
   to one of your own.
3. Connect an iPhone (iOS 16 or later) with Developer Mode on, select it, and press **Run**.

The first build takes a few minutes: a build phase runs Gradle to compile the Kotlin framework. It needs JDK 17,
or Android Studio installed in `/Applications`.

With a free Apple account, trust the developer on the phone the first time:
**Settings → General → VPN & Device Management**.

Use a real iPhone, because the iOS Simulator has no Bluetooth.
