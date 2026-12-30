<div align="center">

<img src="website/assets/screenshots/hero-dashboard.png" alt="BYD Trip Stats live dashboard: projected range against the BMS estimate, live power, speed and SoC, and the battery, HV/12V, motor and tyre cards" />


# BYD Trip Stats
### Trip Analytics & Telemetry Dashboard for BYD DiLink 3, 5 & 100 Vehicles

[![Android](https://img.shields.io/badge/Android-10%2B-green?style=flat-square&logo=android)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.22-purple?style=flat-square&logo=kotlin)](https://kotlinlang.org)
[![Architecture](https://img.shields.io/badge/Architecture-MVVM-orange?style=flat-square)](https://developer.android.com)
[![License](https://img.shields.io/badge/license-BUSL--1.1-blue?style=flat-square)](LICENSE.md)
[![Changelog](https://img.shields.io/badge/changelog-v2.22.0-informational?style=flat-square)](CHANGELOG.md)
[![Website](https://img.shields.io/badge/website-byd--trip--stats-F38020?style=flat-square&logo=cloudflare&logoColor=white)](https://byd-trip-stats.angoikon.workers.dev/)
[![GitHub release](https://img.shields.io/github/v/release/angoikon/byd-trip-stats?style=flat-square)](https://github.com/angoikon/byd-trip-stats/releases)
[![GitHub downloads](https://img.shields.io/github/downloads/angoikon/byd-trip-stats/total?style=flat-square)](https://github.com/angoikon/byd-trip-stats/releases)
[![Unit Tests](https://img.shields.io/github/actions/workflow/status/angoikon/byd-trip-stats/unit-tests.yml?branch=main&label=unit%20tests&style=flat-square&logo=github)](https://github.com/angoikon/byd-trip-stats/actions/workflows/unit-tests.yml)
[![Integration Tests](https://img.shields.io/github/actions/workflow/status/angoikon/byd-trip-stats/integration-tests.yml?label=integration%20tests&style=flat-square&logo=github)](https://github.com/angoikon/byd-trip-stats/actions/workflows/integration-tests.yml)

[🚀 Getting Started](#-getting-started) • [✨ Features](#-feature-overview) • [🖼️ Screenshots](#%EF%B8%8F-visual-showcase) • [🛠️ Technical Stack](#%EF%B8%8F-technical-stack) • [🗺️ Integration Roadmap](#%EF%B8%8F-integration-roadmap) • [🔒 Privacy](#-data-privacy--security) • [📞 Contact](#-contact--proposal) • [🌐 Website](https://byd-trip-stats.angoikon.workers.dev/)

</div>

---

> **BYD Trip Stats** is a feature-complete Android analytics dashboard for BYD DiLink vehicles — built by a BYD Seal owner and running on production hardware. It now uses the BYD SDK and operates as a standalone in-car analytics app without relying on an external companion bridge.

---

## 🚀 Getting Started

### Requirements

A BYD with one of these head units, BEV or PHEV:

| Head unit | Cars | Android | APK to install |
|---|---|---|---|
| **DiLink 3.0** | Seal, Dolphin, Atto 3, Seal U, Seagull, Han, Tang and most others | 10 | `dilink3` |
| **DiLink 5.0** | Sealion 7, Shark 6 | 11 | `dilink5` — see [**Running on DiLink 5.0**](docs/DILINK5.md) |
| **DiLink 50F** (*DiLink 5.1*) | Atto 3 Premium (2026) | 13 | `dilink3` |
| **DiLink 100** | Atto 3 EVO | 14 (Android Automotive) | `dilink3` |

- **Atto 3 EVO:** install the `dilink3` APK, not `dilink5`. The screen says *DiLink 5.0 UI*, but that is
  the interface version; the head unit underneath is DiLink 100, a different platform. Speed, gear,
  power, battery level, range, charging, outside temperature and trip distance work there; the
  odometer, tyre pressures and the battery's health and cell readings can't be read yet.
- **Atto 3 Premium (2026):** the `dilink3` APK too, although BYD calls the head unit DiLink 5.1. Speed,
  gear, power, battery level, odometer, tyre pressures, cell voltages and battery current work there as
  on DiLink 3; the battery's health hasn't been seen yet.

### Installation

1. Download the latest signed APK from the [**Releases**](https://github.com/angoikon/byd-trip-stats/releases) tab — `dilink5` on a DiLink 5.0 car, `dilink3` on every other car, the Atto 3 EVO and the 2026 Atto 3 Premium included
2. On your DiLink unit, open the APK, enable installation from unknown sources and follow the on-screen prompt to install
3. Launch BYD Trip Stats, grant permissions for saving data to your car's internal storage
4. On first launch, select your BYD model and allow the app to finish initial setup
5. When the app asks for its **one-time ADB authorisation**, tap **Authorize**, then **Allow** when the car asks to allow USB debugging. It lets the app keep running in the background and restart itself after the car stops it, streams live speed and power up to 10 times a second on DiLink 3 and DiLink 100, and is what the Wi-Fi keepalive, Tailscale remote access and (on DiLink 5) in-app updates run through

No Electro setup, MQTT broker, or topic configuration is required for normal operation.

> **On a DiLink 5.0 car (e.g. Sealion 7)?** Grab the `dilink5` APK from the same
> [**Releases**](https://github.com/angoikon/byd-trip-stats/releases) page — see
> [**docs/DILINK5.md**](docs/DILINK5.md). **Atto 3 EVO owners:** use the `dilink3` APK instead,
> even though your screen says *DiLink 5.0 UI* — your head unit is DiLink 100.

### Known Limitations

- **Some fields are still inferred or unresolved.** SoH is currently shown as an estimate, and there is no cabin temperature in the SDK. DiLink 5 gives apps no cell voltages, and DiLink 100 no odometer, tyre pressures, SoH or cell voltages.
- **On DiLink 100 the app's screen is hidden while you drive.** Android Automotive covers any app that isn't certified for driving whenever the car leaves P. Trips keep recording, and the optional **driving widget** (Settings → App → Power & background) shows the speed, power, battery, range and outside temperature over other apps instead.
- **Background persistence depends on DiLink firmware behaviour.** The app uses a foreground service, wake lock, boot receiver, and watchdog, but some BYD firmware builds are still aggressive about killing third-party apps while the car is off.
- **Parked WiFi depends on the head unit.** Many BYD units cut the WiFi module ~15 minutes after the car is switched off, which takes the web companion, ADB and a LAN-only MQTT broker offline even though the unit is still on mobile data. Two things in the app help:
  - **Keep Wi-Fi alive when car is off** (DiLink 3, Settings → App → Power & background, off by default) turns Wi-Fi back on whenever it drops while the car is off, and backs off when the 12V battery or state of charge is low. It needs the one-time ADB authorisation and works only in the **Always On** off-state mode, the one that keeps reading the 12V battery and state of charge after you park.
  - **Tailscale** (Settings → Connections) keeps the car reachable over mobile data, so the web companion, ADB and a broker on your tailnet (entered by its `100.x` address or full `.ts.net` name) keep working without Wi-Fi at all.
  - A **cloud/internet-reachable broker** (e.g. HiveMQ Cloud) usually keeps receiving telemetry while parked anyway, because the unit stays on cellular (4G).
  - On **DiLink 5** the head unit powers itself down a few minutes after the car is switched off (two to seven minutes on the Sealion 7s measured), so nothing runs after that. Telemetry resumes when the car powers on, and any charging that happened while parked is reconstructed from the State-of-Charge change.

---

## ✨ Feature Overview

**Driving Intelligence**
- Fully autonomous trip detection — a trip starts when you drive off and ends once the car has been switched off for the auto-stop time (3 minutes by default); waits in traffic or in P with the power on stay part of the same trip. Zero driver input required
- Session distance tracking independent of trip recording state
- Short engine-off breaks can continue the same trip, with current segment and cumulative trip distance shown separately
- Drive and regen modes are recorded for trip timelines and mode-efficiency analysis
- Manual override with confirmation safeguards

**Real-Time Telemetry**
- Live speed, gear, power and front-motor RPM up to 10 times a second on DiLink 3 and DiLink 100 (after the one-time ADB authorisation) and event-driven on DiLink 5; trips record a point every second
- Live motor RPM per driven axle and estimated power split (AWD only: front 160 kW / rear 230 kW proportional to total output)
- Battery SoH, cell voltage range (not on DiLink 5 or DiLink 100), thermal min/max delta
- HV and 12V bus voltage, tyre pressures per wheel (bar / PSI / kPa) and tyre temperatures (×4) where the car exposes them
- Gear state, speed, engine power, regen detection
- Instant consumption (kWh/100 km) on a tap of the dashboard's Power readout: motor power over speed, plus the climate / 12 V load learned per trip from the battery's counter
- Environment card with PM2.5 in/out readings and the ambient temperature under them (the temperature leads where the car has no particulate sensors)
- Driving widget on DiLink 100 — pick which values to show over other apps while you drive, and drag each where you want it

**Range Projection Engine**
- Consumption model (Wh/km) fed from the BMS total-discharge counter — the same source as the live consumption readout — with engine-power integration as a fallback
- Consumption over your **last 10, 100 or 500 km** of driving (Settings → Preferences → Battery and range estimate, or a tap on the dashboard's Range readout; 100 km by default). The window runs back across trips, so the projection is your own from the moment you switch on, not re-learned every drive
- Catalogue baseline only until a fresh install has ~3 km of driving to go on
- Hills don't count as consumption on a BEV: the energy that went into a climb comes off, and what a descent gave back goes on
- PHEVs: kilometres driven on petrol don't dilute the EV rate, and the dashboard shows the petrol and combined range next to the EV projection
- WLTP upper bound prevents implausible projections during low-speed urban starts
- Compared continuously against BMS estimate with signed delta display

**Trip Management**
- Multi-field filtering: date range, distance, energy, duration, efficiency
- Six sort criteria with ascending/descending toggle
- Configurable engine-off trip timeout and a minimum-trip-distance filter (Settings → Preferences → Trip recording)
- Per-trip export as CSV, JSON, or a single self-contained HTML viewer — saved locally or sent straight to a Telegram bot

**Analytics & History**
- Full per-trip storage: route, telemetry timeseries, computed statistics
- Consumption, distance and energy charts for this week, month or year, or dates you pick, by day, week or month
- Up to 14 heatmap dimensions with crosshair bin-range interaction (13 universal + 1 AWD-exclusive torque-split map)
- OpenStreetMap route overlay with energy event markers; map tiles are kept on the car once downloaded
- Physics-based energy breakdown per trip: rolling resistance, aerodynamic drag, gradient (climb/descent), and other losses — always summing to the actual consumed energy
- Drive and regen mode visualisation woven into existing charts: faint colour-coded background bands on Speed and Power charts show active drive mode across the full trip timeline; the Speed chart line itself changes colour segment-by-segment as the mode changes; crosshair tooltips on both charts show the active drive mode and regen mode at the touched moment; the Analysis tab Mode Insights card shows a horizontal stacked-bar summarising time spent in each drive and regen mode as a share of total trip distance

**Reliability & Data**
- Room (SQLite) persistence with WAL, automated maintenance workers, and schema migrations
- Compressed (`.db.gz`) backups to the car, an SD card (Pro) or your own Telegram bot — on demand or on a schedule — with your settings saved alongside
- Full database restore with integrity verification; restores both `.db` and `.db.gz`
- Local safety backup before update installation
- Direct vehicle polling with fallback listeners across charging, statistic, climate, instrument, speed, location, and energy devices
- App Diagnostics monitor: live CPU, RAM, thread, and uptime stats with 60-second history charts, an ADB shell runner and an optional performance overlay, available in Settings → App → App Diagnostics

**Connections**
- Optional ABRP Link Generic upload using your ABRP user token
- Optional outbound MQTT publisher for external brokers, using an Electro-compatible telemetry JSON schema
- Web companion — browse trips, charging history, notifications, the 48-hour 12V / HV chart and the car's backup and log files from any browser on your Wi-Fi, behind a PIN
- Tailscale remote access — sign the car into your own tailnet by scanning a QR code; the web companion and ADB then work from anywhere, optionally over HTTPS
- Telegram — one private bot for backups, notifications (trip summary, charging finished, Pro cell-imbalance alert) and trip exports
- Connection status, test upload/publish actions, and human-readable last-sync timestamps

---

## 🖼️ Visual Showcase


### 📹 Demo Video

<div align="center">
  <a href="https://youtu.be/qmkeVPG8pRo">
    <img src="https://img.youtube.com/vi/qmkeVPG8pRo/hqdefault.jpg" 
         alt="BYD Trip Stats Demo" width="720" />
  </a>
  <br/>
  <em>▶ Click to watch on YouTube</em>
</div>

---

### I. Real-Time Dashboard

Adaptive layouts for both landscape and portrait orientations on the rotating infotainment screen, including full split-screen multi-app support. The UI palette mirrors the DiLink Ocean Series dark and light themes.

<div align="center">
<table>
  <tr>
    <td align="center"><b>Dashboard — Light Theme</b><br><img width="450" alt="Screenshot 2026-03-06 at 19 42 51" src="https://github.com/user-attachments/assets/398b67eb-280f-4978-a542-67e6f7f96143" /></td>
    <td align="center"><b>Dashboard — Dark Theme</b><br><img width="450" src="https://github.com/user-attachments/assets/e16f41b0-febb-4e19-85f3-d74b0dfc5a27" /></td>
  </tr>
  <tr>
    <td align="center"><b>Split-Screen — Horizontal</b><br><img width="450" src="https://github.com/user-attachments/assets/e4275bb8-715d-478f-90cf-0c40870d4ee5" /></td>
    <td align="center"><b>Split-Screen — Vertical</b><br><img width="450" src="https://github.com/user-attachments/assets/f5b07c36-b524-44f4-908a-d566401331cd" /></td>
  </tr>
</table>
</div>

---

### II. Range Projection & Efficiency

A proprietary consumption-modelling algorithm computes realistic remaining range in real time — the energy left in the battery divided by your actual consumption over your last 10, 100 or 500 km of driving (100 km by default), measured from the BMS total-discharge counter rather than taken from the BMS's static range estimate. That stretch runs back across your earlier trips, so the projection is your own from the moment you switch on. A fresh install starts from the car's catalogue figure until it has about 3 km to go on, and the projection is capped at WLTP.

<div align="center">
<table>
  <tr>
    <td align="center"><b>Live Range Projection</b><br><img width="450" src="https://github.com/user-attachments/assets/55189f86-d9be-4977-a9f3-98203d8fbe5b" /></td>
    <td align="center"><b>Consumption Trends</b><br><img width="450" src="https://github.com/user-attachments/assets/49098879-dd97-4402-acd7-80816ed564d4" /></td>
  </tr>
</table>
</div>

---

### III. Trip Management

Trips are captured automatically — they start when you drive off and end once the car has been switched off for a few minutes — no driver input required. The history view supports multi-field filtering, six sort criteria, and per-trip export as CSV, JSON, or a self-contained HTML viewer (saved locally or sent to a Telegram bot).

<div align="center">
<table>
  <tr>
    <td align="center"><b>Trip History</b><br><img width="450" src="https://github.com/user-attachments/assets/ea181e7d-021c-4ec2-9a45-ac48c8dd559a" /></td>
    <td align="center"><b>Trip Filtering</b><br><img width="450" src="https://github.com/user-attachments/assets/79c748bc-83d9-441f-b50a-306744d1021a" /></td>
  </tr>
  <tr>
    <td align="center"><b>Trip Sorting</b><br><img width="450" src="https://github.com/user-attachments/assets/677212bd-8e66-4541-9e4b-7f51b3ca41e6" /></td>
    <td align="center"><b>Export (CSV / JSON)</b><br><img width="450" src="https://github.com/user-attachments/assets/a89fc15e-11fd-47ec-8ff2-5b3a96d74365" /></td>
  </tr>
</table>
</div>

---

### IV. Deep Trip Analysis

Per-trip breakdown of every recorded metric: route path on OpenStreetMap, speed and power profiles, regen events, altitude, battery state, and cell-level data — rendered across dedicated analysis tabs.

<div align="center">
<table>
  <tr>
    <td align="center"><b>Trip Detail</b><br><img width="450" src="https://github.com/user-attachments/assets/8c13fc21-f8f6-4e1c-ac9a-63650fe90cdb" /></td>
    <td align="center"><b>Telemetry Overlays</b><br><img width="450" src="https://github.com/user-attachments/assets/be55662a-3770-484e-96d9-bace4fce330f" /></td>
  </tr>
  <tr>
    <td align="center"><b>Route Map</b><br><img width="450" src="https://github.com/user-attachments/assets/3e191091-b794-4746-b76e-6d3f4a5c0480" /></td>
    <td align="center"><b>Route Analysis</b><br><img width="450" src="https://github.com/user-attachments/assets/88f6f160-f02d-4337-a493-1c35e814e2f9" /></td>
  </tr>
  <tr>
    <td align="center"><b>Route Analysis (continued)</b><br><img width="450" src="https://github.com/user-attachments/assets/5f87cc39-96cc-423a-beea-52ac8719cdcf" /></td>
    <td align="center"></td>
  </tr>
</table>
</div>

---

### V. High-Resolution Charting

Every technical metric the vehicle exposes is charted — front and rear motor RPM, torque distribution, battery cell voltages, thermal delta, SoH, and charging curves. All charts are custom-rendered on Canvas with no third-party charting libraries.

<div align="center">
<table>
  <tr>
    <td align="center"><b>Speed & Motor Distribution</b><br><img width="450" src="https://github.com/user-attachments/assets/61775024-4fe7-48b5-a968-8239b00f5511" /></td>
    <td align="center"><b>Power Profile & Energy Consumption</b><br><img width="450" src="https://github.com/user-attachments/assets/4b5cbeab-e041-4751-a756-75bbcc0d8057" /></td>
  </tr>
  <tr>
    <td align="center"><b>SoC & Elevation Detail</b><br><img width="450" src="https://github.com/user-attachments/assets/8d7d57ba-d5c9-47fb-b946-8e863442cabe" /></td>
    <td align="center"><b>Detailed Chart View</b><br><img width="450" src="https://github.com/user-attachments/assets/3f8dd270-3fab-402e-b158-6051e42fe5be" /></td>
  </tr>
  <tr>
    <td align="center"><b>Charts — Vertical Orientation</b><br><img width="450" src="https://github.com/user-attachments/assets/99b9fa06-3ad5-4729-beef-2b27b2a6767e" /></td>
    <td align="center"><b>Detailed Charts — Vertical</b><br><img width="450" src="https://github.com/user-attachments/assets/461c442d-aff6-471d-80b6-5c6e62e49dbd" /></td>
  </tr>
</table>
</div>

---

### VI. Heatmap Analysis

14 heatmap dimensions correlating any two telemetry axes — speed vs. power, SoC vs. regen, tyre pressure vs. consumption, cell voltage spread vs. SoC, altitude vs. consumption, and more. Crosshair interaction shows exact bin ranges on tap. AWD cars gain an additional front vs. rear RPM torque-split heatmap.

<div align="center">
<table>
  <tr>
    <td align="center"><b>Heatmaps — Landscape</b><br><img width="450" src="https://github.com/user-attachments/assets/477f046a-e07b-4eb5-a02c-8bc35ce615ef" /></td>
    <td align="center"><b>Heatmaps — Vertical</b><br><img width="450" src="https://github.com/user-attachments/assets/ca390ffa-3c91-4e23-810e-0d88a872baca" /></td>
  </tr>
  <tr>
    <td align="center"><b>Heatmaps — Dark Mode</b><br><img width="450" src="https://github.com/user-attachments/assets/486fb0d5-1971-4924-bb5d-b6a20515ac5c" /></td>
    <td align="center"></td>
  </tr>
</table>
</div>

---

### VII. Settings, Backup & Data Integrity

Settings are split into **App**, **Connections**, **Preferences**, **Pro** and **About & FAQ**; App, Connections and Preferences each open on an overview of cards that show the current state at a glance, with every topic on a page of its own. Backups go to the car, an SD card (Pro) or your own Telegram bot, with your settings alongside, and About & FAQ carries an in-app FAQ covering common DiLink behaviour, autostart survival, and charging-session caveats. *(The screenshots below predate the card layout.)*

<div align="center">
<table>
  <tr>
    <td align="center"><b>Preferences</b><br><img width="450" src="https://github.com/user-attachments/assets/18b0de45-3cce-439c-8dbb-38c621ec0257" /></td>
    <td align="center"><b>Data Settings</b><br><img width="450" src="https://github.com/user-attachments/assets/30b9691e-0eb6-4a4a-8a17-8ae4831b5c61" /></td>
  </tr>
  <tr>
    <td align="center"><b>Backup — Telegram Integration</b><br><img width="450" src="https://github.com/user-attachments/assets/f038a553-7375-4629-bc86-778b0f59e74f" /></td>
  </tr>
  <tr>
    <td align="center"><b>About & FAQ</b><br><img width="450" src="https://github.com/user-attachments/assets/90d67634-526e-435d-8894-caa2ba7d6bbd" /></td>
    <td align="center"><b>FAQ (continued)</b><br><img width="450" src="https://github.com/user-attachments/assets/d6cb8144-b29b-4510-9e77-aa383eb5b132" /></td>
  </tr>
</table>
</div>

---

### VIII. Battery Degradation Tracking *(v1.4.0)*

Tap the Battery Health card on the dashboard to open a dedicated SoH-over-time view. A least-squares trend line projects future health and estimates the year the pack will reach 80% — the typical EV warranty threshold.

---

### IX. Seasonal Analysis & Trip Goals *(v1.4.0)*

**Seasonal Analysis** (☀️ in Trip History toolbar) groups all trips by meteorological season and visualises average consumption per season with a reference line from your car's WLTP figures. Automatically generates a winter-penalty insight when both winter and summer data are present.

**Trip Goals & Personal Bests** (Settings → Preferences → Goals & personal bests) tracks lowest ever efficiency, longest single trip, and longest consecutive daily driving streak. Set a consumption target and/or monthly distance goal — animated progress bars update in real time.

---

### X. Cost Tracking *(v1.4.0)*

Set your electricity tariff under Settings → Preferences → Costs, with a separate price for DC charging if you like. Trip cost appears inline in the energy consumed field (`4.40 kWh (€0.62)`) and in a collapsible monthly summary card showing up to 12 months of history.

---

### XI. Hybrid Charging Session Recording *(v1.4.0 → v2.0.0)*

Two complementary mechanisms cover all charging scenarios with no user interaction required:

- **Car ON** — real-time session with full Power / SoC / Voltage / Temperature charts in the Charging Detail view, showing both the energy the battery kept (*kWh added*) and what the car measured coming in (*kWh received*)
- **Car OFF** — SoC delta reconstruction on next wake-up still covers overnight, timed, and remote charging sessions when DiLink kills the app mid-charge

---

### XII. Connections *(v2.0.0)*

The app remains standalone for normal use, but can optionally talk to the outside world. Each connection has its own page under **Settings → Connections**:

- **ABRP** — upload live car telemetry to ABRP via Link Generic token
- **MQTT** — publish Electro-compatible JSON to an external broker and topic, with drive/regen modes exported as readable names. Supports plain TCP, TLS (mqtts), and MQTT-over-WebSocket (ws/wss) so the broker can sit behind an HTTP reverse proxy. A summary of every finished trip and charging session is also published, as retained JSON on its own topic (`…/trip`, `…/charge_session`), always in metric units. *(WebSocket requires a WebSocket listener enabled on the broker itself — e.g. Mosquitto needs a `listener` with `protocol websockets`; the reverse proxy forwards to that listener, it does not create one.)*

- **Web companion** — trips, charging history, notifications, the 12V / HV chart and a PIN-protected **Files** tab (backups, exports, the diagnostics log), in any browser on your Wi-Fi. On by default; it only answers on your own network
- **Tailscale** — puts the car on your own private network, so the web companion and ADB work from anywhere, including over mobile data. Setup is a QR code you scan with your phone
- **Telegram** — your own bot, for backups, notifications and trip exports

All except the web companion are opt-in, and any of them can be disabled without affecting local trip recording, charts, backups, or dashboard telemetry.

---

## 🛠️ Technical Stack

| Layer | Technology | Notes |
|---|---|---|
| Language | Kotlin 1.9 | Kotlin throughout; Java only for the vehicle-SDK compile stubs and one context wrapper |
| UI | Jetpack Compose + Material 3 | Adaptive for DiLink landscape / portrait / split-screen |
| Architecture | MVVM + StateFlow | Clean ViewModel/Repository separation |
| Persistence | Room (SQLite) | WAL mode, versioned migrations, maintenance workers |
| Async | Kotlin Coroutines + Channels | Event-driven telemetry pipeline |
| Charts | Custom Canvas rendering | No third-party chart libraries |
| Maps | OpenStreetMap (OSMDroid) | Tiles cached on the car after the first download |
| Optional outbound connections | ABRP, HiveMQ MQTT client, Telegram Bot API, embedded Tailscale daemon | Disabled by default; used only when configured |
| Build | Gradle KTS | ProGuard release build, signed APK pipeline |
| Min SDK | API 29 (Android 10) | DiLink 3.0; DiLink 5.0 runs Android 11, DiLink 50F Android 13, DiLink 100 Android 14 |

---

## 🗺️ Integration Roadmap

The project now runs as a standalone in-car telemetry application. Remaining work is focused on improving persistence and polishing a few edge cases.

```
Phase 1 — Legacy (External bridge)
  Electro app → MQTT broker → BYD Trip Stats

Phase 2 — Current (Standalone in-car operation)
  BYD Trip Stats running independently on supported vehicles

Phase 3 — Full OEM integration
  Logic absorbed into DiLink firmware; UI surfaced as a native DiLink panel
```

**What changes between phases:** the runtime moved away from the legacy bridge setup and into a self-contained in-car architecture. The ViewModel, Room persistence, charts, range projection engine, charging-session model, and UI remained largely intact, which is exactly why the migration was feasible without rewriting the product.

The competitive case for Phase 2/3 is straightforward:

| Capability | Current DiLink OEM | Competitor Benchmark | BYD Trip Stats |
|---|---|---|---|
| Trip range projection | BMS estimate only | Real-time consumption model (Tesla) | Live consumption-based projection |
| Consumption history | 50 km rolling window | Weekly / Monthly / Annual (BMW, Polestar) | Daily / Weekly / Monthly / Annual |
| Motor telemetry | Not exposed | Front/rear torque split live view (NIO) | Real-time RPM + power distribution |
| Battery granularity | SoC % only | Cell voltage, SoH, thermal ranges | Cell min/max voltage, SoH, thermal delta |
| Trip intelligence | Manual | Gear-event triggered (NIO) | Fully autonomous — drive-off to switch-off |
| Trip filtering & sorting | Not available | Basic date filter | Multi-field filter + 6 sort criteria |
| Data export | Not available | Varies | CSV / JSON / self-contained HTML per trip |
| Data sovereignty | Cloud-dependent | Varies | 100% local by default |

---

## 🔒 Data Privacy & Security

- **Local-first:** 100% of telemetry and trip data stored on-device — no cloud, no third-party analytics
- **Zero default outbound telemetry:** No tracking, no crash reporting, and no data leaves the vehicle unless you explicitly opt in to one of the integrations below
- **Release privacy:** Release builds strip debug log calls and keep sensitive probe/discovery paths out of normal user-facing behaviour
- **GDPR-aligned by design:** No personal data is collected or transmitted by the app itself

### Optional external data flows

All of these are **disabled by default** and require explicit configuration. You control the destination — the app sends nothing unless you set it up.

| Integration | What is sent | Destination |
|---|---|---|
| **Telegram bot** | Database backups (gzip-compressed, **not encrypted**) and the notifications you switch on | Your own private Telegram bot (bot token + chat ID you supply). Data goes to Telegram's servers over Telegram's encrypted connection, as messages and file attachments to your bot. |
| **MQTT broker** | Live telemetry JSON (speed, SoC, power, GPS, gear, etc.) at a configurable interval, and a summary of each finished trip and charging session | An external MQTT broker you specify (e.g. HiveMQ Cloud, a self-hosted broker). You control the host, topic, and credentials. |
| **ABRP (A Better Route Planner)** | Live telemetry snapshot (SoC, speed, power, GPS) | ABRP servers, via the Link Generic API using a user token you provide. Subject to ABRP's own privacy policy. |
| **Tailscale** | Encrypted (WireGuard) traffic between your own devices, to reach the web companion and ADB | Your own Tailscale network. Tailscale's servers handle sign-in and key exchange; your traffic is end-to-end encrypted between your devices, and relayed — still encrypted — through Tailscale's relay servers only when no direct path is possible. |
| **Lyrics** | Title, artist and length of the track that's playing, with the app's name and version — only while you have the lyrics open; no trip or car data | [LRCLIB](https://lrclib.net), a free community lyrics service |
| **Email via QR code** | A compatibility report or the diagnostics log — only when you tap the button | A temporary file host (litterbox.catbox.moe); the link expires after 24 hours |

Two things run without setup: the **web companion**, which is on by default but only *answers* browsers on your own network (or your tailnet) with its PIN — it never sends data anywhere — and a read-only **update check** against GitHub Releases.

This architecture requires no modification to comply with EU data regulations.

---

## 📄 Licence

This project is licensed under the **Business Source Licence 1.1 (BUSL-1.1)**.

You are free to view, fork, and use the source for **personal and non-commercial purposes**. Commercial use — including integration into vehicle firmware, commercial products, or redistribution as part of a paid service — requires a separate written licence agreement.

See [LICENSE.md](LICENSE.md) for the full terms.

---

## 📞 Contact & Proposal

I am an independent software engineer and BYD Seal owner based in Greece. I built this application because the gap between the Seal's hardware capability and its software experience was significant enough to solve myself. The application is feature-complete and running on production hardware today.

If you represent BYD's Smart Device or Product Strategy team, I am open to discussing:

**1. Native System Integration** — Porting the application as a DiLink system-signed APK and turning the current standalone solution into a first-class OEM experience. This would deliver the full feature set to all DiLink-equipped BYD vehicles via OTA.

**2. Analytics Algorithm Licensing** — The range projection engine, trip intelligence logic, and consumption modelling are available for licensing into official BYD firmware or companion applications.

**3. Technical Collaboration** — A scoped engagement to evaluate, extend, or adapt this work for official roadmap integration.

For all other enquiries — bug reports, feature requests, community discussion — please open a [GitHub Issue](https://github.com/angoikon/byd-trip-stats/issues).

---

## 🤝 Contributing

Contributions are welcome! Whether it's bug reporting or new feature requests.

### Areas you might assist

- 🐛 **Testing** on Dolphin, Atto 3, Atto 3 EVO as well as other BYD models
- 🌍 **Translations** to reviews/corrections
- 📊 **New chart types** or visualizations
- 🗺️ **Enhanced route analysis** features
- 📱 **UI/UX improvements**

### Reporting Bugs

Found a bug? Open an [Issue](https://github.com/angoikon/byd-trip-stats/issues) with:
- Your BYD model
- Version app
- Steps to reproduce the problem
- The diagnostics log, if you can (Settings → App → App Diagnostics: send it to your Telegram bot or by email via the QR code)

Alternatively, drop a message at [Discord](https://discord.gg/pf8TjjTce9) at #help channel

### Feature Requests

Have an idea? Open an issue with the "enhancement" label — well-reasoned requests are regularly considered for future releases.

### Testing Help

If you are running BYD Trip Stats on a **Dolphin, Atto 3, Atto 3 EVO, or any other BYD model**, reports about what works and what doesn't are especially valuable.

---

## 🗺️ Roadmap

### Shipped

- [x] Predefined vehicle configuration ✅ *(v1.1.0)*
- [x] Charging session tracking ✅ *(v1.2.0)*
- [x] Trip comparison view ✅ *(v1.2.0)*
- [x] Heatmap: Tyre Pressure vs Consumption ✅ *(v1.4.0)*
- [x] Heatmap: SOC vs Regen Efficiency ✅ *(v1.4.0)*
- [x] Heatmap: Speed vs Battery Temperature ✅ *(v1.4.0)*
- [x] Heatmap: Cell Voltage Spread vs SOC ✅ *(v1.4.0)*
- [x] Battery degradation tracking ✅ *(v1.4.0)*
- [x] Cost tracking ✅ *(v1.4.0)*
- [x] Seasonal consumption analysis ✅ *(v1.4.0)*
- [x] Trip goals & personal bests ✅ *(v1.4.0)*
- [x] Standalone direct BYD telemetry runtime ✅ *(v2.0.0)*
- [x] ABRP and outbound MQTT Connections ✅ *(v2.0.0)*
- [x] Drive/regen mode timelines and analysis ✅ *(v2.0.0)*
- [x] Environmentals PM2.5 display ✅ *(v2.0.0)*
- [x] Slope in degrees display ✅ *(v2.0.0)*
- [x] Live altitude above sea level ✅ *(v2.21.0)*
- [x] App diagnostics CPU/RAM monitor ✅ *(v2.0.0)*
- [x] Physics-based per-trip energy breakdown ✅ *(v2.0.0)*
- [x] 12V DC monitoring when car is off — rolling 48-hour chart overlaying HV bus voltage, cell min/max, and SoC so 12V drain events (and the corresponding HV top-up) are immediately visible ✅ *(v2.1.0)*
- [x] Self-contained HTML trip viewer + one-click "Save as HTML viewer" export ✅ *(v2.5.0)*
- [x] Configurable engine-off trip timeout & minimum-trip-distance filter ✅ *(v2.5.0)*
- [x] Web dashboard companion — browse trip history and charts on any browser offline-first: upload your backup file, charts render locally, nothing leaves your device; built as a PWA so it can be added to your phone's home screen for a near-native experience ✅ *(v2.7.0)*
- [x] **Pro** unlock — optional premium tier via a short per-vehicle unlock code, verified entirely on-device (offline HMAC over the vehicle id, no account, can't be shared); single `EntitlementManager` gate. The free app is unchanged ✅ *(v2.9.0)*
- [x] Battery cell imbalance alert *(Pro)* — opt-in notification when the cell voltage spread exceeds a configurable limit (default 50 mV), with sustained-breach debounce, once-per-episode hysteresis, and a SoC guard; surfaces the diagnostic the Cell Voltage Spread heatmap already visualises ✅ *(v2.9.0)*
- [x] Trip merging — combine two auto-split trips that were the same journey, separated by a brief stop (e.g. petrol station, red light timeout). Select two contiguous completed trips in History → Merge; the earlier trip survives and the later one is absorbed. Cumulative figures (distance, energy, driving time) are the **sum of each trip's own recorded values** — robust to the BYD discharge counter resetting between trips — while the real start of the earlier trip and the real end of the later trip are kept ✅ *(v2.10.0)*
- [x] Recurring route detection — automatically groups completed trips that share the same journey (same start, end and ~distance; direction-sensitive, so the commute *to* work and *home* are tracked separately) once it's been driven 3+ times. A new **Routes** screen (toolbar icon in History) lists each recurring route with its average/best/worst efficiency and a per-trip efficiency trend, so you can compare how each run of your daily commute performed ✅ *(v2.10.0)*
- [x] Trip tagging — label trips with reusable, auto-coloured custom tags (e.g. "commute", "motorway", "errand"). Add/remove tags on a trip's detail screen, or bulk-tag several at once from History's selection mode; tags show as chips in the History list. Filter the list by tag (in the filter sheet), and a dedicated **Tags** screen rolls up each tag's trip count, total distance and average efficiency so you can compare categories ✅ *(v2.10.0)*
- [x] Multilingual support — the whole app is fully translated into **27 languages** (28 with English): Greek, German, French, Spanish, Italian, Dutch, Polish, Czech, Hungarian, Romanian, Swedish, Finnish, Danish, Norwegian, Portuguese, Brazilian Portuguese, Russian, Turkish, Thai, Hindi, Hebrew (RTL), Indonesian, Vietnamese, Japanese, Korean, and Simplified &amp; Traditional Chinese. Pick yours under **Settings → Preferences → Language & units**; it overrides the head unit's system language for the app only (*System default* follows the car). Product terms (mode names like Eco / Normal / Sport, ABRP, MQTT, Pro) stay untranslated across every language ✅ *(v2.11.0)*
- [x] Cards dashboard layout *(Pro)* and Neon theme *(Pro)* ✅ *(v2.12.0)*
- [x] DiLink 5 support (Sealion 7), as a dedicated build — thanks to [@cagdasbas](https://github.com/cagdasbas) ✅ *(v2.13.0)*
- [x] PHEV hybrid breakdown, energy-mode timeline and fuel / combined range ✅ *(v2.15.0)*
- [x] Settings travel with every backup ✅ *(v2.16.0)*
- [x] Notifications via Telegram and the web companion, Tailscale remote access, companion Files tab, compressed backups, and in-app updates on DiLink 5 ✅ *(v2.17.0)*
- [x] Atto 3 EVO (DiLink 100): battery, range, charging and on/off state through Android Automotive's vehicle data, plus the driving widget ✅ *(v2.17.2)*
- [x] MQTT summaries of every finished trip and charging session; 4G for the app on DiLink 5 cars where BYD blocks it ✅ *(v2.18.0)*
- [x] Range projected from your last 10, 100 or 500 km of driving across trips; distance and energy charts with custom dates; instant consumption on the dashboard ✅ *(v2.19.0)*
- [x] Essentials dashboard layout *(Pro)* — what the car's own display doesn't show, beside a picture of your car, with Trip 1 and Trip 2 for weekends and holidays, and a trip card that floats over your navigation ✅ *(v2.22.0)*

### Planned

- [ ] Odometer and tyre pressures on DiLink 100 (Atto 3 EVO)

**Vote on features** by 👍 reacting to issues!

---

## 🐛 Known Issues

### Current Limitations

1. **Route maps need internet the first time** - each area's map tiles download once, then stay on the car
2. **No trip editing** - Can't modify trip start/end times
3. **No cloud sync** - All data is local only

### Workarounds

- **Route not showing:** Check that GPS coordinates are non-zero and that DiLink location permissions/autostart are still enabled
- **Trip not auto-starting:** Verify auto-detection is ON, gear is D/R
- **Service not auto-starting:** In the car's Disable Autostart app, make sure BYD Trip Stats is switched OFF (installs and updates can switch it back on), then open the app once. No reboot is needed

See [Issues](https://github.com/angoikon/byd-trip-stats/issues) for full list.

---

## ❓ FAQ

### Q: Does this work with other BYD EVs?
**A:** Yes. Any DiLink 3 car works with the `dilink3` build, DiLink 5 cars (Sealion 7, Shark 6) with the `dilink5` build, and the Atto 3 EVO (DiLink 100) and the 2026 Atto 3 Premium (DiLink 50F) with the `dilink3` build. A few readings aren't available on DiLink 5 and DiLink 100; see [Requirements](#requirements).

### Q: Will this drain my car's 12V battery?
**A:** It uses your 12V which is always being charged via your high-voltage EV battery. Very minimal battery impact.

### Q: Can I use this without side-loading?
**A:** No. The ultimate goal is for BYD to implement it natively as part of the infotainment system, without the need to side-load.

### Q: Is my data secure?
**A:** Yes. All telemetry stays on your device by default. No analytics, no crash reporting, no advertising. The only optional outbound traffic is: **Telegram** (backups — compressed, not encrypted — and notifications, to your own private bot), **MQTT publish** (live telemetry to a broker you configure), **ABRP upload** (live snapshot to ABRP via your own user token), **Tailscale** (your own private network) and **Email via QR code** (a report you choose to send). All are opt-in and disabled unless you configure them. The web companion is on by default but only answers browsers on your own network, with a PIN. See the [Data Privacy](#-data-privacy--security) section for details.

### Q: Can I export to Excel?
**A:** Export as CSV, then open in Excel, Google Sheets, etc.

### Q: Why isn't the app receiving live data?
**A:** Check:
1. The app was started at least once after boot/update
2. DiLink's "Disable Autostart" blocker is switched off for BYD Trip Stats (no reboot needed afterwards)
3. Location/storage permissions are still granted

---

## 🙏 Acknowledgments

### Built With

- [Jetpack Compose](https://developer.android.com/jetpack/compose) - Modern Android UI
- [HiveMQ MQTT Client](https://github.com/hivemq/hivemq-mqtt-client) - Optional outbound MQTT publishing
- [osmdroid](https://github.com/osmdroid/osmdroid) - OpenStreetMap for Android
- [Room](https://developer.android.com/training/data-storage/room) - Local database

---

## 💬 Community & Support

### Get Help
- 🐛 [GitHub Issues](https://github.com/angoikon/byd-trip-stats/issues)
- 💬 [Discussions](https://github.com/angoikon/byd-trip-stats/discussions)
- 🎮 [Discord — BYD Trip Stats](https://discord.gg/pf8TjjTce9)

### Share Your Experience
- ⭐ **Star this repo** if you find it useful!
- 🗣️ Share on BYD communities (Reddit, Facebook)
- 📸 Post screenshots of your trips

### Stay Updated
- 👁️ **Watch** this repo for release notifications
- 🔔 Enable notifications for issues you're interested in

---

## ☕ Support Development

If you'd like to support development:

- ⭐ **Star this repository** (it's free and motivates me!)
- 🐛 **Report bugs** to improve the app
- 💡 **Suggest features** you'd love to see
- 📣 **Spread the word** in BYD communities
- 🤝 **Contribute code** via pull requests

**Optional donation:**
- [Ko-fi](https://ko-fi.com/angoikon) ☕
- [GitHub Sponsors](https://github.com/sponsors/angoikon) ❤️

Every contribution helps make this app better for everyone!

---

## ⚖️ Disclaimer

This software is provided "as is" without warranty of any kind. Use at your own risk.

- Not responsible for any vehicle damage or data loss
- Always prioritize safe driving over app usage
- When Telegram backup is enabled, your database backup is sent to Telegram's servers as a file attachment to your bot. It is compressed, **not encrypted**: anyone with access to that chat can read your trip history. If you do not want a third-party server to hold it, use local or SD-card backup instead


---

<div align="center">

**Angelos Oikonomou**
*Software Engineer · BYD Seal Owner*

📧 [bydtripstats@gmail.com](mailto:bydtripstats@gmail.com)

🔗 [github.com/angoikon](https://github.com/angoikon)

🎮  <a href="https://discord.gg/pf8TjjTce9"><img src="https://img.shields.io/badge/Discord-BYD_Trip_Stats-5865F2?style=flat-square&logo=discord&logoColor=white" alt="Discord"/></a>

---

*Independent project. Not affiliated with BYD Auto Co., Ltd. or any other BYD division.*
*All trademarks belong to their respective owners.*

</div>
