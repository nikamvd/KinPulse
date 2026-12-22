<p align="center">
  <img src="docs/design/icon/kinpulse-icon-1024.png" width="120" alt="KinPulse app icon">
</p>

<h1 align="center">KinPulse</h1>

<p align="center">
  A home vital-signs app that reads a Bluetooth pulse oximeter,<br>
  plus an Android app that pretends to be one, so you can build and test without the hardware.
</p>

<p align="center">
  Kotlin Multiplatform · Compose Multiplatform · Bluetooth LE · iOS and Android
</p>

> [!IMPORTANT]
> KinPulse is a personal learning project and prototype. It is **not a medical device**. Don't use it to
> diagnose, monitor or treat any condition. All readings in the screenshots are simulated.

## What's in here

| App | Runs on | What it does |
|---|---|---|
| **KinPulse** | iPhone, Android | Finds a pulse oximeter over Bluetooth LE, streams SpO₂ and pulse rate, and shows them on a live "Bio-Orb" |
| **KinPulse Simulator** | Android | Acts as a pulse oximeter using the standard Bluetooth Pulse Oximeter Service (`0x1822`), with scripted scenarios and faults |

The two apps talk over real Bluetooth, using the same public profile that real oximeters use.

## The KinPulse app

| Home | Live | History | Devices |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/app-home.png" width="200" alt="Home screen: a glowing teal orb showing 98% SpO2 and 63 bpm, with session average and battery below"> | <img src="docs/screenshots/app-live.png" width="200" alt="Live screen: orb showing 98%, pulse 71 bpm, perfusion 3.1%, a pulse wave, five-minute ranges, and Record and Spot-check buttons"> | <img src="docs/screenshots/app-history.png" width="200" alt="Your readings screen: 98.4% average SpO2, 68 bpm average, and a timeline chart of the session"> | <img src="docs/screenshots/app-devices.png" width="200" alt="Devices screen: KinPulse PLX-SIM connected at 82% battery, with manufacturer, model, serial and supported features"> |
| Latest reading at a glance | Streaming values and five-minute ranges | Averages and a timeline for this session | Device details and supported features |

- **The orb beats at your pulse rate.** Its colour shows signal and connection state only (steady, weak signal,
  no finger, reconnecting). It never judges whether a reading is good or bad.
- **Simulated data is always labelled.** The simulator sets the "data from a testing device" status bit, and the app shows a badge.
- **Connection progress is visible.** You see each step while connecting, can cancel, and can retry after a failure.
  If a connection drops, the app reconnects by itself.
- **Data quality is handled explicitly.** Status flags such as low perfusion or sensor off the finger are decoded
  and change what the app shows.

The wave on the Live screen is an animation timed to the pulse rate, not a recorded pulse waveform.

## The simulator

| Control | Manual | Faults | Log |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/simulator-control.png" width="200" alt="Control tab: scenario chips such as Healthy, Desaturation and Motion, with current SpO2, pulse and perfusion values"> | <img src="docs/screenshots/simulator-manual.png" width="200" alt="Manual tab: sliders for SpO2, pulse and perfusion, and switches for individual status bits"> | <img src="docs/screenshots/simulator-faults.png" width="200" alt="Faults tab: Drop connection and Send malformed packet buttons, and switches for clock and fast/slow values"> | <img src="docs/screenshots/simulator-log.png" width="200" alt="Log tab: each notification as raw hex bytes with its decoded SpO2 and pulse values"> |
| Pick a scenario | Set exact values and status bits | Break things on purpose | See every packet, raw and decoded |

**Scenarios:** Healthy, Desaturation, Tachycardia, Bradycardia, Low perfusion, Motion, Finger out, Warm-up, Manual.

**Faults:** drop the connection, send a malformed packet, unset the device clock, report fast and slow averages.

**Device label:** each simulator makes up its own serial number, like the sticker on a real oximeter. **Setup mode** makes
it appear in KinPulse's Add list, and **New oximeter** turns it into a different device.

## How it's built

```mermaid
flowchart LR
  subgraph A["Android phone"]
    SIM["simulator<br/>GATT server + scenarios"]
  end
  subgraph B["iPhone or Android phone"]
    BLE["ble<br/>Kable transport"] --> DEV["devices<br/>session, PLX handler, quality rules"]
    DEV --> UI["shared-ui<br/>Compose, Bio-Orb"]
    UI --> APPS["androidApp / iosApp"]
  end
  SIM -- "Bluetooth LE 0x1822" --> BLE
  PROTO["protocol<br/>encode / decode"] -.-> SIM
  PROTO -.-> DEV
```

| Module | Purpose |
|---|---|
| `protocol` | Pure Kotlin encoding and decoding: SFLOAT numbers, Bluetooth date-time, pulse oximeter packets |
| `domain` | Device, reading, quality and signal-state models |
| `ble` | Transport interface, a fake for tests, and the real one built on [Kable](https://github.com/JuulLabs/kable) |
| `devices` | Connect, configure, stream and reconnect, plus data-quality rules |
| `data` | SQLDelight schema and repository (not yet used by the app) |
| `shared-ui` | Screens, theme and Bio-Orb, shared by iOS and Android |
| `androidApp`, `iosApp` | Thin app shells |
| `simulator` | The Android device simulator |

More detail: [technical design](docs/DESIGN.md) · [design tokens](docs/design/design-tokens.md) ·
[screen designs](docs/design/bio-orb-screens.html) (download and open in a browser)

## Try it

You need two phones, because Bluetooth doesn't work in emulators: an Android phone (Android 10 or later) for the
simulator, and an iPhone (iOS 16 or later) or a second Android phone for KinPulse. You also need Android Studio
and JDK 17, plus a Mac with Xcode for the iPhone app.

**1. Run the simulator**

Open the project in Android Studio, let Gradle sync, and run the `simulator` configuration on the Android phone.
Allow Bluetooth and tap **Start simulator**.

**2. Run KinPulse**

- *iPhone:* open `iosApp/KinPulse.xcodeproj` in Xcode, choose your signing team, set your own bundle identifier,
  and run on the phone. See [`iosApp/README.md`](iosApp/README.md).
- *Android:* run the `androidApp` configuration.

**3. Connect**

Tap **Setup mode** on the simulator, then **Add oximeter** in KinPulse, and pick the one whose last 4 digits match. The
orb should start beating with a "Simulated data" badge. You only do this once: from then on KinPulse connects by itself.
Now change the scenario on the simulator, or use **Drop connection** to watch it recover.

**Run the tests**

```sh
./gradlew :protocol:jvmTest :devices:jvmTest :shared-ui:testDebugUnitTest :simulator:testDebugUnitTest
```

## Status

| Area | State |
|---|---|
| Simulator on Android | Working on a Pixel 9 |
| KinPulse on iPhone | Working on an iPhone 15, streaming live from the simulator |
| KinPulse on Android | Shares the same code, but **not built or tested yet** |
| Saving readings | Not yet: readings are kept in memory and lost when the app closes |
| Real oximeters | **Not tested.** The packet layout still needs checking against the official Bluetooth specification |
| Scenarios and faults | Implemented; not all have been tested phone to phone |

## Roadmap

1. Save readings and sessions on the phone
2. Check the protocol against the Bluetooth specification and a real oximeter
3. Remaining faults (going silent, delayed replies, encryption), pairing screens and settings
4. More devices: weight scale, blood pressure, glucose

## Author

Vinayak Nikam
