# Begenc VPN (Kotlin + Go Android VPN)

Modern Android VPN client built with **Kotlin (Jetpack Compose Material 3 + VpnService)** and **Go (`gomobile` TUN core engine)**.

## Key Features
- **Modern Dark UI**: Animated Connection Orb, live RX/TX throughput & uptime telemetry, server latency badges, and clean 3-tab navigation.
- **Kotlin + Go Hybrid Architecture**:
  - `go-core/`: Go VPN core (`vpncore`) handling TUN packet loops, protected outbound sockets (`SocketProtector` -> `VpnService.protect`), DNS relay, TCP latency probing, Happ/proxy share link parsing, and subscription fetching.
  - `app/`: Kotlin Android client with `BegencVpnService` (`VpnService` + Android 14+ `specialUse` foreground service), DataStore persistence, and Jetpack Compose UI.
- **Background Execution**:
  - Persistent foreground notification with live speed stats and one-tap **Disconnect** action.
  - Battery optimization status checker & one-tap exemption prompt in **Settings**.
  - `BootReceiver` for optional auto-reconnect on device restart.
- **Happ Codes & Subscriptions**:
  - Supports `happ://`, `happ://add/...`, `happ://crypt/...`, `vless://`, `vmess://`, `trojan://`, `ss://`, and `hysteria2://` / `hy2://` links (including deep-link intent filters and 1-tap clipboard paste).
  - Full subscription manager parsing `Subscription-Userinfo` (`upload`, `download`, `total`, `expire`), `Profile-Title`, and `Profile-Update-Interval`.
- **Bilingual UI (English & Русский)**:
  - Full English (`values/strings.xml`) and Russian (`values-ru/strings.xml`) translations with instant in-app switching (`EN / RU`).

## Project Structure
```text
menin vpnim/
├── go-core/                  # Go VPN engine (compiled via gomobile bind)
│   ├── go.mod
│   ├── types.go
│   ├── parser.go             # Happ / VLESS / VMess / Trojan / SS / Hy2 parser
│   ├── subscription.go       # HTTP subscription fetcher & TCP ping
│   └── tun_engine.go         # TUN loop, protected dialer, DNS relay & stats
├── app/
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/Begenc VPN/app/
│       │   ├── core/GoCoreBridge.kt
│       │   ├── data/VpnRepository.kt
│       │   ├── service/BegencVpnService.kt
│       │   ├── service/BootReceiver.kt
│       │   └── ui/screens/{HomeScreen,SubscriptionsScreen,SettingsScreen}.kt
│       └── res/
│           ├── values/strings.xml     (English)
│           └── values-ru/strings.xml  (Russian)
└── scripts/
    ├── build_go_core.ps1
    └── build_go_core.sh
```

## Build Instructions

### 1. Prerequisites
- **Android Studio** (Ladybug or newer) with Android SDK 35 & Android NDK installed
- **JDK 17**
- **Go 1.22+** & `gomobile` (`go install golang.org/x/mobile/cmd/gomobile@latest && gomobile init`)

### 2. Compile the Go Core (`vpncore.aar`)
On Windows PowerShell:
```powershell
.\scripts\build_go_core.ps1
```
This produces `app/libs/vpncore.aar`.

> **Note:** Even before compiling `vpncore.aar`, the Android project compiles and lets you test the UI, Happ/subscription import, ping, and language switching via Kotlin fallbacks in `GoCoreBridge.kt`. Building `vpncore.aar` activates the native Go tunnel engine.

### 3. Build & Run on Android
Open `c:\Users\Begenç\Desktop\menin vpnim` in **Android Studio**, let Gradle sync, and click **Run** on an Android 7.0+ (API 24+) device or emulator.
