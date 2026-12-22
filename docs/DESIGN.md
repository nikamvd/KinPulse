# KinPulse — Technical Design (Phase 1: Pulse Oximetry)

> Product name: **KinPulse** · UI direction: **Bio-Orb** (see docs/design/)
> Author: Vinayak Nikam · Status: Draft v0.2 · Last updated: 2026-12-21

---

## 1. Overview

KinPulse is a remote-patient-monitoring (RPM) style system made of two apps:

| App | Role | Platforms |
|---|---|---|
| **Health App** | BLE *central*. Discovers home medical devices, receives readings over standard Bluetooth SIG health profiles, stores them locally, shows them to the user, and (later) syncs them to a backend. | Android + iOS (Kotlin Multiplatform) |
| **Device Simulator** | BLE *peripheral*. Emulates a standard medical device (starting with a pulse oximeter) with scripted scenarios and fault injection, so the Health App can be built and tested without hardware. | Android (native Kotlin) |

Both apps share one pure-Kotlin **protocol library** containing UUIDs, data models and the encoders/decoders for each profile.

### 1.1 Phase 1 goals

1. Simulator advertises a **Pulse Oximeter Service (0x1822)** and streams continuous SpO₂ / pulse rate, plus on-demand spot-check measurements.
2. Health App scans, connects, configures, and displays live SpO₂ / pulse rate with signal-quality state.
3. Readings are stored locally and shown as history and trends.
4. Status flags (unavailable / questionable / invalid / test data) are decoded and handled correctly.
5. Reconnection and error handling are robust and testable via simulator fault scenarios.

### 1.2 Non-goals for Phase 1

- Cloud backend, FHIR sync, clinician dashboard (Phase 3).
- Stored-record retrieval via RACP (Phase 1b — design included in §5.6).
- Clinical alerts or any interpretation of readings (regulatory implications — see §13).
- Weight, blood pressure, glucose (Phase 2, same architecture).

---

## 2. System context

```
                     ┌───────────────────────────────────────────┐
                     │              health-protocol              │
                     │  UUIDs · SFLOAT · DateTime · PLX codecs   │
                     │  domain models · test vectors             │
                     └───────────────┬─────────────┬─────────────┘
                          encode     │             │  decode
┌───────────────────────────────┐    │             │    ┌────────────────────────────────────┐
│  Device Simulator (Android)   │◄───┘             └───►│  Health App (Android / iOS)        │
│                               │                       │                                    │
│  Scenario engine ─► GATT      │   BLE (GATT)          │  BLE transport (Kable)             │
│  server (0x1822)              │══════════════════════►│  ─► PLX device handler             │
│  Fault injector, packet log   │  notify / indicate    │  ─► Repository (SQLDelight)        │
│                               │◄══════════════════════│  ─► ViewModels ─► Compose UI       │
└───────────────────────────────┘  read / CCCD writes   │  ─► (later) Sync ─► FHIR backend   │
                                                        └────────────────────────────────────┘
```

Two physical devices are needed: an Android phone running the simulator, and an Android or iOS phone running the Health App.

---

## 3. Technology choices

| Concern | Choice | Notes |
|---|---|---|
| Language | Kotlin (Multiplatform) | Shared logic across Android/iOS and simulator |
| UI | Compose Multiplatform (Health App), Jetpack Compose (Simulator) | SwiftUI shell on iOS hosts the Compose view |
| BLE central | **Kable** (JuulLabs) | Coroutine/Flow-based KMP BLE library |
| BLE peripheral | Android `BluetoothGattServer` + `BluetoothLeAdvertiser` | Native API, full control |
| Persistence | **SQLDelight** | Typed SQL, KMP drivers for Android/iOS |
| DI | Manual constructor wiring (Phase 1); Koin later if needed | Lightweight |
| Concurrency | kotlinx.coroutines, `Flow`/`StateFlow` | Unidirectional data flow |
| Date/time | kotlinx-datetime | |
| Logging | Napier (or Kermit) | Per-module tags; packet hex logging in debug |
| Testing | kotlin.test, Turbine (Flow testing), Kotest property tests (optional) | |
| Build | Gradle (Kotlin DSL) + version catalog | |

---

## 4. Repository layout

```
KinPulse/
├── docs/
│   ├── DESIGN.md                ← this file
│   └── design/                  bio-orb-screens.html, design-tokens.md, ui-directions.html, wireframes-v1.html
├── gradle/libs.versions.toml
├── settings.gradle.kts
│
├── protocol/                    KMP · pure Kotlin, no platform deps
│   └── src/commonMain/…/protocol/
│       ├── GattUuids.kt         service/characteristic UUIDs
│       ├── codec/SFloat.kt      IEEE-11073 16-bit float
│       ├── codec/DateTime.kt    7-byte Bluetooth Date Time
│       ├── codec/ByteReader.kt / ByteWriter.kt
│       └── plx/                 PlxContinuous, PlxSpotCheck, PlxFeatures,
│                                PlxMeasurementStatus, PlxDeviceSensorStatus,
│                                PlxCodec (encode + decode)
│   └── src/commonTest/          test vectors, round-trip tests
│
├── domain/                      KMP · Device, Reading, Quality, Session models
├── ble/                         KMP · BleTransport + FakeTransport (common), KableTransport (mobileMain = Android+iOS)
├── devices/                     KMP · DeviceHandler interface, PlxHandler (Phase 2: WeightHandler…)
├── data/                        KMP · SQLDelight schema, repositories
├── shared-ui/                   KMP · Compose Multiplatform screens + ViewModels
├── androidApp/                  Health App Android entry point
├── iosApp/                      Health App Xcode project (SwiftUI host)
│
└── simulator/                   Android-only app
    └── src/main/…/simulator/
        ├── gatt/PlxGattServer.kt
        ├── gatt/Advertiser.kt
        ├── scenario/ScenarioEngine.kt, Scenarios.kt, SignalGenerator.kt
        ├── fault/FaultInjector.kt
        ├── service/SimulatorForegroundService.kt
        └── ui/…
```

Dependency rule: `protocol` depends on nothing; `domain` depends on nothing; `devices` depends on `protocol`, `domain`, `ble`; UI depends on `devices` + `data` through interfaces. The simulator depends only on `protocol`.

---

## 5. Pulse Oximeter Service (PLXS) — protocol summary

> Source of truth is the Bluetooth SIG *Pulse Oximeter Service 1.0.1* spec (with mandatory Errata 23224). The bit layouts below have **not** been verified against that document yet. Only the field names and their order were compared with Wireshark's `packet-btatt.c` dissector, so check them against the spec PDF before relying on them (see §16).

### 5.1 Service and characteristics

| Item | UUID | Properties | Requirement |
|---|---|---|---|
| Pulse Oximeter Service | `0x1822` | — | — |
| PLX Spot-Check Measurement | `0x2A5E` | Indicate | Mandatory if spot-check supported (at least one of Spot-Check/Continuous is required) |
| PLX Continuous Measurement | `0x2A5F` | Notify | Mandatory if continuous supported |
| PLX Features | `0x2A60` | Read | Mandatory |
| Record Access Control Point | `0x2A52` | Write, Indicate | Only if measurement storage supported (Phase 1b) |

Also exposed by the simulator (and read by the app if present): Device Information `0x180A` (Manufacturer `0x2A29`, Model `0x2A24`, Serial `0x2A25`, FW rev `0x2A26`) and Battery `0x180F` (Battery Level `0x2A19`, Read + Notify).

Full 128-bit form of any 16-bit UUID: `0000xxxx-0000-1000-8000-00805F9B34FB`.

### 5.2 PLX Continuous Measurement (0x2A5F)

All multi-byte fields are little-endian.

| # | Field | Type | Present when |
|---|---|---|---|
| 1 | Flags | uint8 | always |
| 2 | SpO₂PR-Normal: SpO₂ (%) | SFLOAT | always |
| 3 | SpO₂PR-Normal: Pulse rate (bpm) | SFLOAT | always |
| 4 | SpO₂PR-Fast (SpO₂, PR) | 2 × SFLOAT | flag bit 0 |
| 5 | SpO₂PR-Slow (SpO₂, PR) | 2 × SFLOAT | flag bit 1 |
| 6 | Measurement Status | uint16 | flag bit 2 |
| 7 | Device and Sensor Status | uint24 | flag bit 3 |
| 8 | Pulse Amplitude Index (%) | SFLOAT | flag bit 4 |

Flags: bit0 Fast present · bit1 Slow present · bit2 Measurement Status present · bit3 Device & Sensor Status present · bit4 Pulse Amplitude Index present · bits5–7 reserved.

Max size: 1 + 4 + 4 + 4 + 2 + 3 + 2 = **20 bytes** → fits the default ATT MTU (23) without MTU negotiation.

### 5.3 PLX Spot-Check Measurement (0x2A5E)

| # | Field | Type | Present when |
|---|---|---|---|
| 1 | Flags | uint8 | always |
| 2 | SpO₂ (%) | SFLOAT | always |
| 3 | Pulse rate (bpm) | SFLOAT | always |
| 4 | Timestamp | Date Time (7 bytes) | flag bit 0 |
| 5 | Measurement Status | uint16 | flag bit 1 |
| 6 | Device and Sensor Status | uint24 | flag bit 2 |
| 7 | Pulse Amplitude Index (%) | SFLOAT | flag bit 3 |

Flags: bit0 Timestamp present · bit1 Measurement Status present · bit2 Device & Sensor Status present · bit3 PAI present · bit4 **Device Clock is Not Set** · bits5–7 reserved.

Max size: 1 + 4 + 7 + 2 + 3 + 2 = **19 bytes**.

Date Time (7 bytes): year uint16 (LE), month uint8 (1–12), day uint8, hours, minutes, seconds.

### 5.4 PLX Features (0x2A60)

| # | Field | Type | Present when |
|---|---|---|---|
| 1 | Supported Features | uint16 | always |
| 2 | Measurement Status Support | uint16 | Supported Features bit 0 |
| 3 | Device and Sensor Status Support | uint24 | Supported Features bit 1 |

Supported Features bits:

| Bit | Meaning |
|---|---|
| 0 | Measurement Status support present |
| 1 | Device and Sensor Status support present |
| 2 | Measurement storage for spot-check supported (→ RACP) |
| 3 | Timestamp for spot-check supported |
| 4 | SpO₂PR-Fast supported |
| 5 | SpO₂PR-Slow supported |
| 6 | Pulse Amplitude Index supported |
| 7 | Multiple bonds supported |
| 8–15 | Reserved |

The support bitmasks (fields 2 and 3) use the same bit positions as the status fields below and tell the app which status bits the device can actually report.

### 5.5 Status fields

**Measurement Status (uint16)**

| Bit | Meaning | App handling |
|---|---|---|
| 0–4 | Reserved | ignore |
| 5 | Measurement ongoing | show "measuring…" |
| 6 | Early estimated data | show value, mark *provisional* |
| 7 | Validated data | normal |
| 8 | Fully qualified data | normal |
| 9 | Data from measurement storage | historic record, not live |
| 10 | Data for demonstration | mark **simulated**, exclude from trends |
| 11 | Data for testing | mark **simulated**, exclude from trends |
| 12 | Calibration ongoing | show "calibrating", don't store |
| 13 | Measurement unavailable | show "—", don't store |
| 14 | Questionable measurement detected | store with *questionable* quality |
| 15 | Invalid measurement detected | don't store as a reading; log event |

**Device and Sensor Status (uint24)**

| Bit | Meaning | Bit | Meaning |
|---|---|---|---|
| 0 | Extended display update ongoing | 8 | Questionable pulse detected |
| 1 | Equipment malfunction detected | 9 | Signal analysis ongoing |
| 2 | Signal processing irregularity | 10 | Sensor interference detected |
| 3 | Inadequate signal detected | 11 | Sensor unconnected to user (finger out) |
| 4 | Poor signal detected | 12 | Unknown sensor connected |
| 5 | Low perfusion detected | 13 | Sensor displaced |
| 6 | Erratic signal detected | 14 | Sensor malfunctioning |
| 7 | Non-pulsatile signal detected | 15 | Sensor disconnected |
| | | 16–23 | Reserved |

### 5.6 Phase 1b: stored spot-checks via RACP (0x2A52)

When Supported Features bit 2 is set the device stores spot-check records. The app writes RACP commands and receives the stored records as Spot-Check indications (Measurement Status bit 9 set), followed by an RACP response indication.

| Op code | Meaning | Used for |
|---|---|---|
| 0x01 | Report stored records | operator 0x01 = all records |
| 0x02 | Delete stored records | optional, after successful sync |
| 0x03 | Abort operation | user cancel / disconnect cleanup |
| 0x04 | Report number of stored records | progress UI |
| 0x05 | Number of stored records response | — |
| 0x06 | Response code | success / no records / not supported |

PLXS records have no sequence number, so de-duplication uses timestamp + values (see §8.3).

### 5.7 SFLOAT (IEEE-11073 16-bit float, "medfloat16")

`value = mantissa × 10^exponent`, where the 16-bit word is: exponent = signed 4-bit (bits 15–12), mantissa = signed 12-bit (bits 11–0).

| Raw | Meaning | Decoded as |
|---|---|---|
| `0x07FF` | NaN (not a number) | `null` / unavailable |
| `0x0800` | NRes (not at this resolution) | `null` / unavailable |
| `0x07FE` | +INFINITY | out of range |
| `0x0802` | −INFINITY | out of range |
| `0x0801` | Reserved | `null` |

Encoder picks the smallest exponent that keeps the mantissa within −2048…2047 (e.g. 97.5 → mantissa 975, exponent −1 → `0xF3CF`).

### 5.8 Test vectors (hex, on-air byte order)

| Case | Bytes | Decoded |
|---|---|---|
| Continuous, minimal | `00 62 00 48 00` | SpO₂ 98 %, PR 72 bpm |
| Continuous + status (test data) | `0C 62 00 48 00 00 08 00 00 00` | 98 %, 72 bpm, MS = Data for testing, DSS = 0 |
| Continuous + status + PAI | `1C 62 00 48 00 00 08 00 00 00 23 F0` | … + PAI 3.5 % |
| Continuous, unavailable | `04 FF 07 FF 07 00 20` | SpO₂/PR NaN, MS = Measurement unavailable |
| Spot-check with timestamp | `01 61 00 50 00 EA 07 0C 15 0A 1E 00` | 97 %, 80 bpm, 2026-12-21 10:30:00 |
| SFLOAT 97.5 | `CF F3` | 97.5 |

These live in `protocol/src/commonTest` and are the contract both apps are tested against.

---

## 6. Health App architecture

### 6.1 Layers

```
 UI (Compose screens)
   ▲  StateFlow<UiState>         │ user intents
   │                             ▼
 ViewModels  (DevicesVM, LiveVM, HistoryVM, PairingVM, SettingsVM)
   ▲                             │
   │ Flow<Reading>, Flow<ConnState>
 Use cases   (ScanForDevices, ConnectDevice, ObserveLive, RecordSession, GetHistory)
   ▲                             │
 DeviceManager ──► DeviceHandler registry ──► PlxHandler
   ▲                                              │
 BleTransport (interface) ◄── KableTransport / FakeTransport
   │
 ReadingRepository / DeviceRepository (SQLDelight)
```

### 6.2 Key interfaces

```kotlin
interface BleTransport {
    fun scan(serviceFilter: List<Uuid>): Flow<Advertisement>
    suspend fun connect(id: DeviceId): GattConnection
}

interface GattConnection {
    val state: StateFlow<LinkState>          // Connecting, Connected, Disconnected(reason)
    suspend fun discover(): Set<Uuid>        // services present
    suspend fun read(service: Uuid, char: Uuid): ByteArray
    fun observe(service: Uuid, char: Uuid): Flow<ByteArray>   // enables notify/indicate CCCD
    suspend fun write(service: Uuid, char: Uuid, data: ByteArray, withResponse: Boolean = true)
    suspend fun close()
}

interface DeviceHandler {
    val serviceUuid: Uuid                     // 0x1822 for PLX
    val deviceType: DeviceType
    suspend fun configure(conn: GattConnection): DeviceCapabilities   // reads Features, DIS, battery
    fun readings(conn: GattConnection): Flow<Reading>                 // decoded + quality-tagged
}
```

Adding weight/BP/glucose in Phase 2 = new codec in `protocol` + new `DeviceHandler`; nothing above `DeviceManager` changes.

### 6.3 Connection state machine

```
 Idle ─scan─► Scanning ─select─► Connecting ─ok─► Discovering ─0x1822 found─► Configuring
                                    │                  │ not found                  │ read Features, DIS, Battery
                                    │                  ▼                            │ enable 0x2A5F notify
                                    │             Unsupported                       │ enable 0x2A5E indicate
                                    ▼                                               ▼
                             Failed(reason) ◄──────── error ─────────────────── Streaming
                                    ▲                                               │ link lost
                                    └──── give up after N ◄── Reconnecting ◄────────┘
                                                              (backoff 1s,2s,4s… max 30s)
```

- `Streaming` emits `Reading`s; continuous samples drive the live screen, spot-checks are persisted immediately.
- Reconnection is automatic for *paired* devices; user can cancel.
- Each transition is logged with timestamps for diagnostics.

### 6.4 Connection sequence (happy path)

```
Health App                                   Simulator (PLX)
    │ ── scan (filter 0x1822) ──────────────────►│ advertising
    │ ◄─ ADV: name "SIM-PLX-01", svc 0x1822 ─────│
    │ ── connect ───────────────────────────────►│
    │ ── discover services ─────────────────────►│
    │ ── read 0x2A60 PLX Features ──────────────►│
    │ ◄─ 0x004B (MS, DSS, timestamp, PAI) + supports ────────│
    │ ── read DIS (manufacturer, model, serial) ►│
    │ ── read 0x2A19 battery ───────────────────►│
    │ ── write CCCD 0x2A5F = notify ────────────►│
    │ ── write CCCD 0x2A5E = indicate ──────────►│
    │ ◄─ notify 0x2A5F (1 Hz) ───────────────────│
    │ ◄─ indicate 0x2A5E (on spot-check) ────────│
    │ ── (ATT confirmation, automatic) ─────────►│
```

---

## 7. Domain model

```kotlin
enum class DeviceType { PULSE_OXIMETER, WEIGHT_SCALE, BLOOD_PRESSURE, GLUCOSE_METER }

data class Device(
    val id: DeviceId,              // platform BLE id (Android MAC / iOS UUID)
    val type: DeviceType,
    val displayName: String,       // user-editable
    val manufacturer: String?, val model: String?, val serial: String?, val firmware: String?,
    val capabilities: DeviceCapabilities,
    val pairedAt: Instant, val lastSeenAt: Instant?, val batteryPercent: Int?
)

enum class Quality { VALID, PROVISIONAL, QUESTIONABLE, SIMULATED }

sealed interface Reading {
    val deviceId: DeviceId
    val measuredAt: Instant        // device timestamp if trustworthy, else receive time
    val receivedAt: Instant
    val timeSource: TimeSource     // DEVICE | DEVICE_CLOCK_NOT_SET | RECEIVED
    val quality: Quality
    val rawHex: String             // kept for diagnostics
}

data class PulseOxReading(
    override val …,
    val kind: Kind,                // CONTINUOUS | SPOT_CHECK | STORED_SPOT_CHECK
    val spo2Percent: Double?,      // null if NaN/NRes
    val pulseRateBpm: Double?,
    val perfusionIndexPercent: Double?,
    val measurementStatus: Set<MeasurementStatusFlag>,
    val sensorStatus: Set<SensorStatusFlag>
) : Reading
```

---

## 8. Persistence

### 8.1 Schema (SQLDelight)

```sql
CREATE TABLE device (
  id TEXT PRIMARY KEY,
  type TEXT NOT NULL,
  display_name TEXT NOT NULL,
  manufacturer TEXT, model TEXT, serial TEXT, firmware TEXT,
  capabilities_json TEXT NOT NULL,
  paired_at INTEGER NOT NULL,
  last_seen_at INTEGER,
  battery_percent INTEGER
);

-- Spot-checks and session summaries: the "readings" a user/clinician cares about
CREATE TABLE reading (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT NOT NULL REFERENCES device(id),
  type TEXT NOT NULL,                 -- PULSE_OX_SPOT | PULSE_OX_SESSION | …
  measured_at INTEGER NOT NULL,
  received_at INTEGER NOT NULL,
  time_source TEXT NOT NULL,
  quality TEXT NOT NULL,
  spo2 REAL, pulse_rate REAL, perfusion_index REAL,
  status_bits INTEGER, sensor_bits INTEGER,
  session_id INTEGER REFERENCES session(id),
  raw_hex TEXT,
  sync_state TEXT NOT NULL DEFAULT 'PENDING',   -- PENDING | SYNCED | EXCLUDED (Phase 3)
  dedup_key TEXT NOT NULL UNIQUE
);

-- Continuous recording sessions started by the user
CREATE TABLE session (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT NOT NULL REFERENCES device(id),
  started_at INTEGER NOT NULL, ended_at INTEGER,
  spo2_min REAL, spo2_avg REAL, spo2_max REAL,
  pr_min REAL, pr_avg REAL, pr_max REAL,
  sample_count INTEGER NOT NULL DEFAULT 0,
  valid_sample_count INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE session_sample (
  session_id INTEGER NOT NULL REFERENCES session(id),
  t_offset_ms INTEGER NOT NULL,
  spo2 REAL, pulse_rate REAL, quality TEXT NOT NULL,
  PRIMARY KEY (session_id, t_offset_ms)
);

CREATE TABLE connection_event (          -- diagnostics
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT, at INTEGER NOT NULL, state TEXT NOT NULL, detail TEXT
);
```

### 8.2 What gets stored

| Source | Stored? |
|---|---|
| Continuous samples, no session active | **No** — drive the live screen only (ring buffer of last 5 min in memory) |
| Continuous samples during a user-started session | Yes → `session_sample` at 1 Hz; summary → `session` + one `reading` row |
| Spot-check | Yes → `reading` |
| Stored spot-check (RACP, Phase 1b) | Yes → `reading` (kind STORED) |
| Measurement unavailable / invalid / calibrating | No reading; logged as `connection_event` detail |

### 8.3 De-duplication

`dedup_key = sha1(device_id | type | measured_at(second) | spo2 | pulse_rate)` — makes re-delivery of stored records idempotent. When the device clock is not set, `measured_at` falls back to receive time and stored records are flagged `time_source = DEVICE_CLOCK_NOT_SET`.

---

## 9. Data-quality rules

1. SFLOAT NaN / NRes / reserved → `null`; ±INF → `null` + quality QUESTIONABLE.
2. Plausibility bounds: SpO₂ 50–100 %, PR 25–250 bpm. Outside → QUESTIONABLE (never silently dropped).
3. Measurement Status bits 10 or 11 (demo/testing) → quality **SIMULATED**; shown with a badge, excluded from trends and (later) from sync by default. *The simulator sets bit 11 by default* so simulated data can never be mistaken for real data; a toggle turns it off to mimic a real device exactly.
4. Bit 6 (early estimate) → PROVISIONAL; bit 14 → QUESTIONABLE; bits 12/13/15 → not stored.
5. Sensor bits 11/13/15 (finger out / displaced / disconnected) → live screen shows a "check sensor" state rather than numbers.
6. Spot-check flag bit 4 (clock not set) → use receive time; app may later write Current Time if the device exposes it.

---

## 10. Device Simulator design

### 10.1 Components

```
 ┌─────────────── Simulator UI (Compose) ───────────────┐
 │ Device setup │ Live controls │ Scenarios │ Faults │ Log│
 └───────┬──────────────┬─────────────┬─────────┬───────┘
         ▼              ▼             ▼         ▼
   SimulatorConfig  ScenarioEngine ─► SignalGenerator    FaultInjector
         │              │ (1 Hz tick)                         │
         ▼              ▼                                     ▼
   ┌──────────── PlxGattServer (BluetoothGattServer) ────────────┐
   │ 0x1822: 0x2A5E (indicate) · 0x2A5F (notify) · 0x2A60 (read) │
   │ 0x180A DIS · 0x180F Battery                                 │
   └────────────────────────┬────────────────────────────────────┘
                            ▼
                  Advertiser (BluetoothLeAdvertiser)   PacketLog (hex + decoded)
                  name "SIM-PLX-01", svc 0x1822
```

Runs inside a **foreground service** so advertising/streaming continues with the screen off.

### 10.2 Configuration (persisted, editable in UI)

- Device identity: local name, manufacturer, model, serial, firmware, battery %.
- Feature set: which optional fields are advertised in PLX Features (Fast, Slow, PAI, Measurement Status, Device & Sensor Status, spot-check timestamp, storage).
- Flags: "Mark data as testing" (MS bit 11, default ON), "Device clock not set".
- Stream rate: 1 Hz default (0.5–4 Hz).
- Security: open / require encryption (forces pairing on the central).

### 10.3 Signal generator

`value(t) = baseline + drift(t) + noise(σ) + scenario overlay(t)`, clamped and rounded to device resolution (SpO₂ integer %, PR integer bpm, PAI 0.1 %).

### 10.4 Built-in scenarios

| Scenario | Behaviour |
|---|---|
| Healthy resting | SpO₂ 97–99, PR 62–75, PAI 2–6 % |
| Mild hypoxemia | SpO₂ drifts to 90–93 |
| Desaturation event | SpO₂ drops 97 → 84 over 30 s, recovers over 60 s |
| Tachycardia | PR ramps to 120–140 |
| Bradycardia | PR 40–50 |
| Low perfusion | PAI < 0.5 %, sensor bit 5, occasional questionable bit |
| Motion artifact | erratic values, sensor bits 6/10, MS bit 14 intermittently |
| Finger removed | MS bit 13 + sensor bit 11, values NaN; finger re-inserted after N s |
| Warm-up | first 5–10 s: MS bit 5 (ongoing) + bit 6 (early estimate) |
| Manual | sliders for SpO₂ / PR / PAI and checkboxes for every status bit |

Scenarios are data (sealed class + timeline keyframes), so new ones are cheap to add and can be scripted in tests.

### 10.5 Fault injection

| Fault | Implementation |
|---|---|
| Drop connection | `gattServer.cancelConnection(device)` |
| Stop advertising / go silent | stop advertiser, ignore notifications |
| Delay indications | hold `notifyCharacteristicChanged` for N ms |
| Malformed packet | truncate payload, wrong flags vs length, reserved bits set |
| Out-of-range values | SpO₂ 120 %, PR 0, ±INF SFLOAT |
| Battery low | battery level 5 %, notify |
| Reject CCCD write | respond `GATT_INSUFFICIENT_AUTHENTICATION` |

### 10.6 Spot-check

"Take spot-check" button → generates a reading from the current scenario, builds a 0x2A5E indication (timestamp if enabled), and waits for the ATT confirmation before allowing the next.

### 10.7 Android requirements

- Permissions (API 31+): `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`; `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_CONNECTED_DEVICE` (API 34+).
- Check `BluetoothAdapter.isMultipleAdvertisementSupported`.
- Add a Client Characteristic Configuration Descriptor (`0x2902`) to 0x2A5E and 0x2A5F and track CCCD state per connected central.

---

## 11. Platform considerations (Health App)

| Topic | Android | iOS |
|---|---|---|
| Permissions | `BLUETOOTH_SCAN` (with `neverForLocation`), `BLUETOOTH_CONNECT`; `POST_NOTIFICATIONS` | `NSBluetoothAlwaysUsageDescription` |
| Background | Foreground service (connectedDevice type) while a session is recording | `bluetooth-central` background mode; Core Bluetooth state preservation & restoration; scan only with service-UUID filter |
| Device identity | MAC address (stable for these devices) | Per-phone peripheral UUID — store it, never assume it matches another phone |
| Pairing | System dialog when encryption required | System dialog, triggered by first encrypted characteristic access |
| Quirks | Serialise GATT ops (one in flight); handle status 133 with retry + backoff | Notifications only while app active/background-capable |

---

## 12. Security & privacy

- Phase 1 stores health data on-device only. Enable SQLCipher (Android) / Data Protection class `completeUntilFirstUserAuthentication` (iOS) before any real-user testing.
- No personal identifiers in logs; raw hex is debug-only and stripped in release builds.
- App lock (biometric) setting.
- Phase 3 backend: HIPAA-eligible Azure services under a BAA, TLS 1.2+, per-user tokens.

---

## 13. Regulatory guardrails

- Phase 1 displays and stores readings only — no diagnosis, no clinical alerting, no interpretation beyond data-quality labels. This keeps it in the wellness / Medical Device Data System (MDDS) space.
- UI copy avoids clinical language ("Your oxygen is dangerously low") — use neutral wording and "talk to your clinician" guidance.
- Any future threshold alerts must be clinician-configured and reviewed for regulatory impact first.

---

## 14. Testing strategy

| Level | What | Tooling |
|---|---|---|
| Unit — protocol | Test vectors (§5.8), SFLOAT edge cases, round-trip encode→decode for random readings, malformed input never crashes | kotlin.test, Kotest property tests |
| Unit — handler | `PlxHandler` with `FakeTransport` replaying byte streams | Turbine |
| Unit — rules | Quality rules (§9), dedup key, session summaries | kotlin.test |
| Integration | ViewModel + repository + fake transport; connection state machine incl. reconnect | Turbine, in-memory SQLDelight driver |
| Manual / E2E | Two-phone matrix: every scenario × every fault, Android↔Android and Android↔iOS | Simulator + checklist |
| Hardware (later) | Nonin 3230 validation; nRF52840 HIL in CI | — |

Guard against "shared codec, shared bug": decoder tests use hand-built vectors from the spec, not bytes produced by our own encoder.

---

## 15. Phase 1 milestones

| # | Milestone | Done when |
|---|---|---|
| M0 | Project skeleton | Gradle modules build for Android + iOS; CI runs tests |
| M1 | Protocol library | SFLOAT, DateTime, PLX codecs + all vectors passing |
| M2 | Simulator streaming | Simulator advertises 0x1822, streams continuous at 1 Hz; verified with nRF Connect |
| M3 | Health App live view | Scan → connect → configure → live SpO₂/PR with status states |
| M4 | Persistence & history | Spot-checks + sessions stored; history & trend screens |
| M5 | Scenarios & faults | All §10.4 scenarios and §10.5 faults; app handles each gracefully |
| M6 | Hardening | Reconnect/backoff, iOS background, encryption at rest, polish |
| M1b | RACP stored records | Simulator stores spot-checks; app retrieves & dedups |

---

## 16. Open questions

1. Re-verify all PLX bit layouts against the PLXS 1.0.1 PDF (errata 23224 applied) before M1.
2. Should continuous sessions be user-started only, or auto-record whenever streaming?
3. Units/locale settings needed in Phase 1? (SpO₂/PR are unit-less; matters from Phase 2 for weight.)
4. Single user per phone, or profiles (caregiver managing several people)?
5. Minimum OS versions (proposal: Android 10+/API 29, iOS 16+).

---

## 17. Phase 2+ outlook

| Device | Service | New concepts |
|---|---|---|
| Weight scale | 0x181D (+ 0x181B body composition) | Units & resolution from Feature, user index |
| Blood pressure | 0x1810 | Mandatory pairing, intermediate cuff pressure, status bits |
| Glucose | 0x1808 | RACP with sequence numbers, context records, control-solution flag |

Phase 3: Azure backend, FHIR Observation sync (LOINC: SpO₂ 59408-5, pulse 8867-4), clinician dashboard.

---

## 18. UI direction: Bio-Orb (decided 2026-12-21)

Chosen from four explored directions (`design/ui-directions.html`). Full screen set in `design/bio-orb-screens.html`, tokens in `design/design-tokens.md`.

- The orb is the primary reading; it beats at the live pulse rate (period = 60 / bpm).
- **Orb colour and motion encode signal/connection state only** (steady, measuring, weak, no finger, reconnecting, device error), never a judgement of the SpO₂/pulse value. This keeps Phase 1 within §13.
- Night (dark) default plus a "Dawn" light theme; reduce-motion replaces the beat with a static glow.
- Signal-state mapping is implemented in `devices/…/PlxQualityRules.signalState()` and rendered by `shared-ui/…/BioOrb.kt`.

## 19. Adding, connecting and removing devices (2026-12-22)

Four separate actions: **Add** (once, by the user), **Connect** (every use, automatic), **Disconnect** (the device turns off, or auto-connect is paused) and **Remove**.

- **Broadcast before connecting:** manufacturer data `'K' 'P' · version 1 · flags (bit 0 = setup mode) · 4 ASCII digits` (`protocol/KinPulseAdvert.kt`). Company id `0xFFFF` is for testing only; a product needs its own from the Bluetooth SIG.
- **Identity is the full serial number** (0x2A25), checked after every connection. The four digits only help people choose and help the scan find a saved device. On iOS the Bluetooth identifier differs per phone, so it is never used as the permanent key when a serial exists.
- **Adding always goes through a list,** even with one device in range. KinPulse devices appear only in setup mode; other makes with service 0x1822 always appear.
- **Everyday use:** `AppController.watch()` scans in 10 s windows and joins any saved device. After a drop it shows "reconnecting" for 15 s, then a calm "off", and keeps looking.
- **Remove** works without the device nearby. Readings stay unless the user also deletes them.
- **Storage:** the device list is in NSUserDefaults / SharedPreferences and holds no readings. Readings are still in memory only (M4).
- **Setup mode is not a security control.** It only decides what KinPulse lists. Encrypted pairing is still to do.
- **Decided, not built yet:** several people; a shared oximeter asks who is wearing it every time; two oximeters can stream at once.

## 20. Implementation status

| Area | State |
|---|---|
| `protocol` (SFLOAT, Date Time, PLX codecs) | Done · 23 tests pass |
| `devices` (PlxHandler, quality rules, DeviceSession + backoff) | Done · 9 tests pass |
| Simulator scenario engine | Done · 4 tests pass |
| Simulator GATT server / advertiser / service / UI | Running on a Pixel 9 |
| Health App on iOS: Home, Live, History, Devices (Bio-Orb) | Running on an iPhone 15 against the simulator |
| Health App on Android | Shares the same code; not built or tested yet |
| Persistence, pairing UI, settings | Next (M4–M6); history covers the current session only |
