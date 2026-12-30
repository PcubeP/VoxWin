# voxwin

**Control your Windows PC from your Android phone: by voice, touchpad,
keyboard or gamepad, with a live view of its screen.**

voxwin is a small, self-hosted remote-control bridge: a Kotlin Android app and a
Rust daemon on the PC. Hold the mic button and say *"volume up"*, *"open
notepad"*, *"type dear team"* or *"lock the computer"*, and the daemon carries it
out. The other tabs turn the phone into a touchpad and keyboard, an Xbox 360
controller, or a remote screen you can tap.

The phone's own speech recogniser turns your voice into text (offline on
Android 12+ where available), and only short JSON commands go to the PC: over
your **Wi-Fi/LAN**, over **Bluetooth**, or across the internet inside your own
**Tailscale** network. voxwin itself has no cloud service, no account and no
telemetry; the phone talks straight to your PC.

> **Status:** feature-complete hobby project, build-verified, not yet released.
> The Android app builds and passes its unit tests locally and on CI; the Rust
> daemon is format-checked, built and tested on CI (`windows-latest`). Before a
> first tagged release it still needs an end-to-end run on an unmanaged Windows
> PC and a check on a few phones; see [docs/PROGRESS.md](docs/PROGRESS.md).

---

## Table of contents

- [What it can do](#what-it-can-do) — [Voice](#voice-commands-complete-list) · [AI mode](#ai-mode-optional) · [Touchpad & keyboard](#touchpad--keyboard) · [Gamepad](#gamepad) · [Desktop](#desktop)
- [How it works](#how-it-works)
- [Prerequisites](#prerequisites) — [Windows side](#windows-side-the-daemon) · [Android side](#android-side-the-app) · [Network](#network)
- [Getting the binaries](#getting-the-binaries)
- [Build & run](#build--run) — [1. Daemon](#1-windows-daemon) · [2. App](#2-android-app) · [3. Connect](#3-connect)
- [Using it over the internet](#using-it-over-the-internet)
- [Configuration reference](#configuration-reference)
- [Troubleshooting](#troubleshooting)
- [Security model](#security-model)
- [Limitations / not production](#limitations--not-production)
- [Project layout](#project-layout)
- [Continuous integration and releases](#continuous-integration-and-releases)

---

## What it can do

The app has four tabs. **Voice** sends spoken commands; **Touchpad**,
**Gamepad** and **Desktop** send the same kind of JSON commands from touch
controls. The connection settings live on the Voice tab, and every tab shares
that one connection.

### Voice commands (complete list)

You speak a phrase; the app matches it (case-insensitive, whitespace-trimmed) to
one action and sends it. If nothing matches, it sends **nothing** and shows a
"didn't catch that" hint (unless [AI mode](#ai-mode-optional) is on). It never
guesses.

| Say | Action sent | What happens on Windows |
|-----|-------------|-------------------------|
| "volume up" / "louder" | `volume_up` | Presses the *Volume Up* media key |
| "volume down" / "quieter" | `volume_down` | Presses the *Volume Down* media key |
| "mute" / "unmute" | `mute` | Presses the *Mute* key (toggles) |
| "play" / "pause" / "play pause" | `media_play_pause` | Presses *Play/Pause* media key |
| "next" / "next track" / "skip" | `media_next` | Presses *Next Track* media key |
| "previous" / "back" / "last track" | `media_prev` | Presses *Previous Track* media key |
| "open X" / "launch X" / "start X" | `launch {app: X}` | Launches app **X** (see aliases below) |
| "type **TEXT**" | `type_text {text: TEXT}` | Types **TEXT** verbatim as keystrokes into the focused window (casing preserved) |
| "press **COMBO**" (e.g. "press control c") | `key {combo: ctrl+c}` | Presses a key combination |
| "scroll up" / "scroll down" | `scroll {direction, amount: 3}` | Scrolls the mouse wheel 3 steps |
| "lock" / "lock computer" / "lock the computer" | `lock` | Locks the Windows session |
| *(anything else)* | — (`llm_query` in [AI mode](#ai-mode-optional)) | Nothing; the app shows "didn't catch that" |

The **Try saying** chips under the mic (*volume up*, *mute*, *play pause*,
*next*, *open notepad*, *type hello team*, *press control c*, *lock the
computer*) send the same commands with a tap.

**Launch aliases** (matched case-insensitively; anything else is run as a raw
command or path):

| Alias | Runs |
|-------|------|
| `notepad` | `notepad` |
| `calculator` | `calc` |
| `explorer` / `files` | `explorer` |
| `browser` | `explorer https://www.google.com` (opens your default browser) |
| `terminal` | `wt` (Windows Terminal — errors if it isn't installed) |
| *anything else* | the spoken word(s) run as a program/path, e.g. "open spotify" → `spotify` |

**"press" normalization.** Spoken modifier words are rewritten to canonical
tokens and spaces become `+`: `control`→`ctrl`, `option`→`alt`,
`windows`/`super`/`meta`→`win`, `escape`→`esc`, `return`→`enter`, `spacebar`→`space`,
`del`/`delete`→`del`. So *"press control shift escape"* → `ctrl+shift+esc`. The
daemon understands modifiers `ctrl`/`alt`/`shift`/`win`, named keys
(`esc`, `enter`, `tab`, `space`, `backspace`, `delete`, `insert`, `home`, `end`,
`pageup`, `pagedown`, arrow keys `up`/`down`/`left`/`right`, `f1`–`f12`), and any
single character (e.g. the `c` in `ctrl+c`).

### AI mode (optional)

Switch on **AI Mode** on the Voice tab, and a phrase that matches none of the
commands above goes to the PC as an `llm_query`. The daemon asks a local
[Ollama](https://ollama.com) model (default `llama3.2` at
`http://localhost:11434`) to turn it into a list of actions (volume, media,
launch, type, key, scroll, lock), runs them in order, and replies with a summary
such as `AI: launched notepad, typed 5 chars`. Ollama must be running on the PC
with the model pulled (`ollama pull llama3.2`), and a request gives up after 30
seconds. `VOXWIN_OLLAMA_URL` and `VOXWIN_OLLAMA_MODEL` point it at another
server or model. Read the [Security model](#security-model) before turning it on.

### Touchpad & keyboard

| Gesture or control | What happens on the PC |
|--------------------|------------------------|
| Drag one finger | Moves the pointer |
| Tap | Left click |
| Tap with two fingers | Right click |
| Drag two fingers | Scrolls up or down |
| Hold one finger still for 0.4 s | Presses and holds the left button ("Drag locked"); lifting the finger releases it, so you can drag and drop |
| **LEFT** / **RIGHT** / **MID** | Left, right or middle click |
| Keyboard button, then type in *Type to send to PC* | Each character is typed on the PC as you enter it; each deleted character sends a Backspace, and the keyboard's Send key presses Enter |
| Quick keys (shown with the keyboard) | Ctrl+C, Ctrl+V, Ctrl+Z, Ctrl+A, Ctrl+X, Ctrl+S, Tab, Esc, Win, Del |
| Settings button | Pointer speed 0.5–4× (default 1.5×) and scroll speed 0.05–1× (default 0.4×), remembered |

### Gamepad

The Gamepad tab is a virtual **Xbox 360 controller** for the PC: two thumbsticks
that spring back to the centre, L3/R3 stick buttons, a D-pad, A/B/X/Y, LB/RB,
Back/Start (*SEL*/*START*) and LT/RT sliders. Every change sends the whole
controller state (`gamepad_state`). The first time it is used, the daemon plugs
in a virtual wired Xbox 360 pad through the
[ViGEmBus](https://github.com/nefarius/ViGEmBus) driver, so games that support
XInput controllers see an ordinary controller. Without ViGEmBus the gamepad
commands fail with a clear error, and everything else keeps working.

### Desktop

The Desktop tab shows the PC's screen (the first monitor the capture library
finds, normally the primary one) at half resolution, as JPEG frames at about 10
per second, stretched to fit the phone. Tap to click at that spot; drag to move
the pointer with your finger. The stream has its own WebSocket on the control
port + 1 (default **8788**) and uses the LAN/Internet host, token and Secure
setting, so the PC must be reachable over the network even when the other tabs
use Bluetooth.

---

## How it works

```
  +------------------------------+                     +------------------------------+
  |        Android phone         |                     |          Windows PC          |
  |                              |                     |                              |
  | Compose tabs: Voice,         |                     | Rust daemon (tokio)          |
  | Touchpad, Gamepad, Desktop   |   control (JSON)    |                              |
  |                              |   ws:// or wss://   | :8787 WebSocket server       |
  | SpeechRecognizer (STT)       | ==================> | Bluetooth RFCOMM server      |
  | phrase -> action mapping     |    or Bluetooth     |   -> enigo: keys, media,     |
  |                              |                     |      typing, mouse, scroll   |
  | OkHttp WebSocket client      |                     |   -> launch apps / lock      |
  | Bluetooth RFCOMM client      |                     |   -> ViGEmBus virtual pad    |
  |                              |    screen (JPEG)    |   -> Ollama (AI mode)        |
  | Desktop tab                  | <================== | :8788 screen stream          |
  +------------------------------+   ws:// or wss://   +------------------------------+
```

Commands are JSON. Over Wi-Fi or Tailscale they travel as WebSocket text frames
on port **8787** (`ws://`, or `wss://` when the daemon runs with
`VOXWIN_TLS=1`); over Bluetooth the same JSON goes one object per line on an
RFCOMM (Serial Port Profile) socket. Every command looks like:

```json
{ "type": "command", "token": "voxwin-dev", "action": "volume_up", "args": {} }
```

The daemon replies `hello` once on connect, then `ack` or `error` per command.
The Desktop tab opens a second WebSocket on the control port + 1 (**8788**),
sends the token as its first message, receives the screen size, and then
receives JPEG frames. The full, canonical wire protocol is in
**[docs/PROTOCOL.md](docs/PROTOCOL.md)**.

---

## Prerequisites

### Windows side (the daemon)

| Requirement | Detail |
|-------------|--------|
| **OS** | Windows 10 or 11 (x64). It uses Windows media virtual-key codes, `rundll32 user32.dll,LockWorkStation`, Windows Bluetooth sockets and ViGEmBus, so it is Windows-only. |
| **Rust toolchain** (to build it) | Install via [rustup](https://rustup.rs/). Stable channel, default `x86_64-pc-windows-msvc` target. `cargo` must be on your `PATH`. |
| **MSVC build tools** (to build it) | The `msvc` target needs the **Visual Studio C++ Build Tools** (the "Desktop development with C++" workload, which provides `link.exe`). rustup will point you to these if they're missing. |
| **An interactive desktop session** | `enigo` injects input into the active session via `SendInput`, and the screen stream captures that desktop. The daemon must run as **you**, logged in to the desktop — not as a headless background service with no session. |
| **Firewall allowance** | Inbound TCP on **8787** (control) and **8788** (screen stream) must be allowed for your **Private** network profile. Windows usually prompts the first time; otherwise add a rule (see Troubleshooting). |
| *(optional)* **Admin rights** | Only needed if you want to drive **elevated** windows. Windows UIPI blocks synthetic input from a normal process into an elevated app; to type into an admin window the daemon itself must run elevated. Volume/media keys, launching, and lock work fine without admin. |
| *(optional)* **Windows Terminal** | Only for the `terminal` launch alias (`wt`). |
| *(optional)* **Bluetooth** | Only for the Bluetooth transport: an adapter that's switched on, with the phone paired to the PC. |
| *(optional)* **ViGEmBus driver** | Only for the Gamepad tab. The project is archived, but its last installer ([v1.22.0](https://github.com/nefarius/ViGEmBus/releases/tag/v1.22.0)) is still available. |
| *(optional)* **Ollama** | Only for AI mode: [Ollama](https://ollama.com) running on the PC, with the model pulled (`ollama pull llama3.2`). |
| *(optional)* **Tailscale** | Only for use over the internet; see [docs/INTERNET.md](docs/INTERNET.md). |

### Android side (the app)

**To build the app you need:**

| Requirement | Detail |
|-------------|--------|
| **JDK 17** | Android Gradle Plugin 8.5.2 requires **JDK 17**. JDK 8/11 will not work. Point `JAVA_HOME` at a JDK 17 (e.g. Temurin 17). |
| **Android SDK** | Platform **API 34** + matching build-tools, and **platform-tools** (for `adb`). Easiest via **Android Studio** (Hedgehog or newer). Create `android/local.properties` with `sdk.dir=C:/path/to/Android/Sdk` — **use forward slashes** (backslashes are parsed as escape sequences and break the build). This file is git-ignored and machine-specific. |
| **Gradle** | **Not needed separately** — the Gradle **wrapper is committed** (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, pinned to Gradle 8.7). The first run downloads the Gradle 8.7 distribution automatically. |
| **Internet (first build only)** | To fetch Gradle 8.7, the Android Gradle Plugin, and the AndroidX/Compose/OkHttp dependencies from Google's and Maven Central. |

**To run the app you need a device/emulator with:**

| Requirement | Detail |
|-------------|--------|
| **Android 8.0+ (API 26)** | `minSdk = 26`. |
| **A speech-recognition engine** | On-device recognition (`createOnDeviceSpeechRecognizer`) is used on **Android 12+** when available; the engine's offline language pack may need downloading (Settings → System → Languages & input → On-device speech recognition). On older/other devices it falls back to the **network** recognizer, which needs internet and the Google app / Google Speech Services. |
| **Microphone** | The app requests the `RECORD_AUDIO` runtime permission on first use. |
| **Bluetooth permission** | Bluetooth transport only: on Android 12+ the app shows **Grant Bluetooth Permission** to ask for `BLUETOOTH_CONNECT` ("Nearby devices"). |
| **A route to the PC** | The same Wi-Fi/LAN or Tailscale tailnet as the PC, or a Bluetooth pairing with it (see Network). |

### Network

- Phone and PC must be on the **same local network / subnet** (e.g. both on
  `192.168.0.x`), or on the same **Tailscale** tailnet for use away from home
  (see [Using it over the internet](#using-it-over-the-internet)). Bluetooth
  needs no network, except for the Desktop tab.
- The Wi-Fi must not have **client/AP isolation** enabled (common on guest
  networks), which blocks device-to-device traffic.
- Traffic is plain `ws://` (cleartext) unless the daemon runs with
  `VOXWIN_TLS=1` and the app's **Secure (wss://)** switch is on. The app ships a
  network-security config permitting cleartext so you can point it at any IP you
  type.

---

## Getting the binaries

No GitHub release has been published yet, so for now either build both halves
(next section) or take them from CI:

- **CI artifacts:** every push to `master` builds `voxwin-daemon-exe` (the PC
  daemon) and `voxwin-app-debug-apk` (a debug-signed APK you can sideload).
  Download them from the run's page in the
  [Actions](https://github.com/PcubeP/VoxWin/actions) tab while signed in to
  GitHub; GitHub keeps them for a limited time.
- **Releases:** once a version tag is pushed, the
  [Releases](https://github.com/PcubeP/VoxWin/releases) page gets
  `voxwin-daemon.exe` and a release-signed `voxwin.apk` (see
  [Continuous integration and releases](#continuous-integration-and-releases)).

The daemon `.exe` is not code-signed, so SmartScreen may warn the first time you
run it, and company-managed PCs may block it outright.

---

## Build & run

### 1. Windows daemon

```powershell
cd windows-daemon
cargo run --release
```

The binary is produced at `target\release\voxwin-daemon.exe`. On startup with
the default settings it prints something like:

```
voxwin daemon  ──────────────────────────────
  WebSocket : ws://192.168.0.42:8787
  Token     : voxwin-dev  (default — set VOXWIN_TOKEN to change)
  Bluetooth : RFCOMM / SPP UUID 00001101-0000-1000-8000-00805F9B34FB

  ⚠  SECURITY: using the default token 'voxwin-dev'.
     Anyone who can reach this PC can control it. Before using
     voxwin over Wi-Fi/Tailscale/the internet, set a strong token:
        setx VOXWIN_TOKEN "<long-random-string>"   (then reopen the shell)
     and enable encryption with  VOXWIN_TLS=1.
──────────────────────────────────────────────
  Stream    : ws://192.168.0.42:8788  (remote desktop, JPEG 10fps, token-gated)
```

Note the **IP**, **port** and **token**: you'll type them into the phone. A
`[bt] RFCOMM listening` line follows once Bluetooth is ready (or a `[bt]` error
if the PC has no usable adapter). With `VOXWIN_TLS=1` the addresses start with
`wss://`, and the daemon also prints its freshly generated self-signed
certificate.

Set a strong token, and TLS, with environment variables:

```powershell
# PowerShell, this window only
$env:VOXWIN_TOKEN = "a-long-random-string"; $env:VOXWIN_TLS = "1"
.\target\release\voxwin-daemon.exe

# Or keep them for every new window (then open a new one)
setx VOXWIN_TOKEN "a-long-random-string"
setx VOXWIN_TLS "1"
```

```bash
# Git Bash
VOXWIN_TOKEN=a-long-random-string VOXWIN_TLS=1 ./target/release/voxwin-daemon.exe
```

Every variable is listed in the [Configuration reference](#configuration-reference).

### 2. Android app

```bash
cd android
# One-time: create local.properties pointing at your SDK (git-ignored).
#   Use forward slashes even on Windows — backslashes break the .properties parser.
#   echo "sdk.dir=C:/Users/you/AppData/Local/Android/Sdk" > local.properties

./gradlew test           # run the CommandParser unit tests (no device needed)
./gradlew assembleDebug  # build app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug   # build + install onto a connected device (adb)
```

On Windows `cmd`/PowerShell use `gradlew.bat` instead of `./gradlew`. Or simply
open the `android/` folder in **Android Studio** and press **Run**.

`./gradlew assembleRelease` signs the APK only when the signing variables from
[docs/RELEASING.md](docs/RELEASING.md) are set; for your own phone the debug
build is enough.

### 3. Connect

1. Start the daemon and note the IP, port and token it prints.
2. Open the **voxwin** app. On the **Voice** tab, pick a transport:
   - **LAN / Internet:** enter the **Host / IP** (e.g. `192.168.0.42`, or the
     PC's `100.x.y.z` Tailscale address), the **Port** (`8787`) and the
     **Token**, and turn on **Secure (wss://)** only if the daemon runs with
     `VOXWIN_TLS=1`.
   - **Bluetooth:** pair the phone with the PC in Android's Bluetooth settings
     first, tap **Grant Bluetooth Permission** if asked, pick the PC under
     **Bluetooth device**, and enter the **Token**.

   The app remembers these for next time.
3. Tap **Connect**. The chip in the top bar turns green (**Connected**) and the
   daemon's `hello` appears in the activity log.
4. **Hold the mic button**, speak a command and release (or tap it for a single
   command). The transcript shows what it heard; the log shows the JSON sent and
   the daemon's reply. The Touchpad, Gamepad and Desktop tabs use the same
   connection.

---

## Using it over the internet

Put the phone and the PC on the same [Tailscale](https://tailscale.com) tailnet
and connect to the PC's `100.x.y.z` address exactly as on a LAN. It works over
mobile data and behind CGNAT, with no port-forwarding. Set a strong
`VOXWIN_TOKEN` and `VOXWIN_TLS=1` first, and never port-forward 8787/8788 to the
internet. Step-by-step guide: **[docs/INTERNET.md](docs/INTERNET.md)**.

---

## Configuration reference

**Daemon environment variables**

| Variable | Default | Meaning |
|----------|---------|---------|
| `VOXWIN_TOKEN` | `voxwin-dev` | Shared secret the phone must send with every command (any transport) and as the first message of the screen stream. The daemon prints a warning while it's the default. |
| `VOXWIN_PORT` | `8787` | Control WebSocket port (binds `0.0.0.0`). |
| `VOXWIN_TLS` | off | `1` or `true`: `wss://` on the control and stream ports, with a new self-signed certificate on every start. |
| `VOXWIN_STREAM_PORT` | control port + 1 | Screen-stream port. The app always connects to the control port + 1, so leave this unset. |
| `VOXWIN_OLLAMA_URL` | `http://localhost:11434/api/generate` | Ollama endpoint for AI mode. |
| `VOXWIN_OLLAMA_MODEL` | `llama3.2` | Model AI mode asks. |

**App settings** (entered in the UI, saved on the phone)

| Setting | Default | Meaning |
|---------|---------|---------|
| Transport | LAN / Internet | Or Bluetooth. |
| Host / IP | `192.168.0.` | The PC's LAN or Tailscale IP (as printed on startup for the LAN). |
| Port | `8787` | Must match `VOXWIN_PORT`; the Desktop stream uses this + 1. |
| Token | `voxwin-dev` | Must match `VOXWIN_TOKEN`. |
| Secure (wss://) | off | Must match `VOXWIN_TLS`. |
| Bluetooth device | — | Chosen from the phone's paired devices. |
| Token (Bluetooth) | `voxwin-dev` | Must match `VOXWIN_TOKEN`. |
| AI Mode | off | Send unmatched phrases to Ollama on the PC. |
| Pointer speed / scroll speed | 1.5× / 0.4× | Touchpad settings. |

---

## Troubleshooting

| Symptom | Likely cause & fix |
|---------|--------------------|
| App stuck on **Connecting** / shows **Error** | Firewall is blocking the port, wrong IP, AP isolation, or the **Secure (wss://)** switch doesn't match `VOXWIN_TLS`. Allow the ports (below), re-check the IP the daemon printed, and confirm both devices are on the same subnet or tailnet. |
| Daemon replies **`unauthorized`** and disconnects | Token mismatch. The app's Token field must equal the daemon's `VOXWIN_TOKEN` (default `voxwin-dev`). |
| Connected, but **volume/media do nothing** | Some keyboards/apps swallow media keys; verify on the desktop. Confirm the `ack` arrives in the log (daemon side worked). |
| **`type`/`press` do nothing in an admin app** | Windows UIPI blocks synthetic input into **elevated** windows from a non-elevated process. Run the daemon elevated, or target a non-admin window. |
| **Win** quick key or *"press windows"* fails with `combo has no main (non-modifier) key` | The daemon needs a non-modifier key in every combo, so Win on its own is rejected. Combos such as *"press windows d"* (`win+d`) work. |
| **"Speech recognition is not available"** | The device has no recognizer / offline pack. Install/enable the Google app or an on-device speech pack (Settings → Languages & input → On-device speech recognition). |
| **`terminal` fails** | Windows Terminal (`wt`) isn't installed. Install it or use a different app. |
| Desktop tab says **Stream unavailable** | Port 8788 (control port + 1) is blocked, `VOXWIN_STREAM_PORT` is set to something else, or the host isn't reachable over the network (the stream never uses Bluetooth). |
| Gamepad commands fail with **ViGEmBus not installed** | Install the ViGEmBus driver (see Prerequisites), then try again. |
| AI mode replies **Ollama request failed** | Ollama isn't running on the PC, or `VOXWIN_OLLAMA_URL` is wrong. If it says **model not found** or **could not parse action list**, pull the model (`ollama pull llama3.2`) or try a larger one. |
| **No paired Bluetooth devices found** | Pair the PC in Android's Bluetooth settings first, and grant the Bluetooth permission. |
| Bluetooth connects, then fails | Check the daemon printed `[bt] RFCOMM listening`. If it printed `SDP registration failed`, the phone may not find the service; restart the daemon with Bluetooth switched on. |
| **Gradle build fails on JDK version** | AGP 8.5.2 needs **JDK 17**. Set `JAVA_HOME` to a JDK 17. |
| **`SDK location not found`** | Create `android/local.properties` with `sdk.dir=C:/path/to/Android/Sdk` — use **forward slashes** (backslashes are parsed as escape sequences by Java's `.properties` parser and will cause a cryptic build failure). |

**Allow the ports through Windows Firewall (PowerShell, as admin):**

```powershell
New-NetFirewallRule -DisplayName "voxwin" -Direction Inbound -Action Allow `
  -Protocol TCP -LocalPort 8787,8788 -Profile Private
```

---

## Security model

voxwin is deliberately simple and makes explicit trade-offs:

- **One shared token.** Every command carries it, over any transport, and the
  screen stream needs it as its first message. A missing/wrong one is rejected
  and the connection closed. This is a basic gate, **not** real authentication:
  there's no per-device identity, no rotation, no rate limiting. The daemon
  warns at startup while the token is still `voxwin-dev`.
- **Encryption is optional, and the certificate isn't checked.** By default the
  control channel and the screen stream are plain `ws://`: anyone who can sniff
  the network can read the commands, the token and your screen. With
  `VOXWIN_TLS=1` both use `wss://`, but the certificate is self-signed,
  regenerated on every start, and accepted by the app without verification.
  That stops passive eavesdropping, not an active man-in-the-middle. Bluetooth
  uses Android's secure RFCOMM socket, which requires pairing and encrypts the
  link.
- **Keep it on your LAN or tailnet.** The daemon listens on all interfaces
  (`0.0.0.0`) on 8787 and 8788. **Do not** port-forward them or expose them to
  the internet; use Tailscale instead ([docs/INTERNET.md](docs/INTERNET.md)).
- **Launched commands are not sandboxed.** "open X" with an unknown alias runs
  the spoken text as a program/path. Since any connected, authorized client can
  do this, treat the token as a password to your desktop.
- **AI mode runs whatever the model returns.** The daemon executes the model's
  action list, including `launch`, without asking. Keep `VOXWIN_OLLAMA_URL`
  pointing at a model you run yourself; your spoken text is sent there.
- **The screen stream shows your desktop** to anyone who has the token and can
  reach port 8788.

## Limitations / not production

This is a small personal/hobby project and a tech demo, not production software:

- Shared-token authentication only, and TLS without certificate verification.
- No command sandboxing, and limited input validation.
- Hold-to-talk or tap only; no wake word.
- Launch aliases are hard-coded (no user config file yet).
- The screen stream is half-resolution JPEG at about 10 fps from one monitor.
- The Gamepad tab depends on ViGEmBus, whose project is archived.
- Not yet verified end to end on an unmanaged Windows PC.

Run it at your own risk on a network you trust. Planned improvements are
tracked in [docs/PROGRESS.md](docs/PROGRESS.md).

## Project layout

```
voxwin/
  README.md                  <- you are here
  docs/
    PROTOCOL.md              <- canonical wire protocol
    INTERNET.md              <- using voxwin over the internet with Tailscale
    RELEASING.md             <- tagged releases and Android release signing
    PROGRESS.md              <- status + roadmap
  .github/workflows/
    ci.yml                   <- builds and tests both halves
    release.yml              <- publishes voxwin.apk + voxwin-daemon.exe
  windows-daemon/            <- Rust daemon (see its own README)
    Cargo.toml
    src/main.rs              <- startup, WebSocket and screen-stream servers
    src/actions.rs           <- input, launch, lock, mouse, AI mode, gamepad
    src/protocol.rs          <- JSON frames
    src/tls.rs               <- self-signed certificate for wss://
    src/bluetooth.rs         <- Bluetooth RFCOMM server
  android/                   <- Kotlin/Compose app (see its own README)
    gradlew / gradlew.bat / gradle/wrapper/
    app/src/main/java/dev/voxwin/app/
      MainActivity.kt        <- app shell, Voice tab, connection settings
      TouchpadScreen.kt  GamepadScreen.kt  DesktopScreen.kt
      SpeechController.kt  CommandParser.kt
      VoxwinClient.kt        <- WebSocket + Bluetooth control client
      StreamClient.kt        <- screen-stream client
      Models.kt  Theme.kt
    app/src/test/java/dev/voxwin/app/CommandParserTest.kt
```

Per-half build details: [windows-daemon/README.md](windows-daemon/README.md)
and [android/README.md](android/README.md).

## Continuous integration and releases

[.github/workflows/ci.yml](.github/workflows/ci.yml) builds both halves on
hosted runners on every push to `master` and every pull request:

- **Rust daemon** on `windows-latest` — `cargo fmt --check`, clippy
  (non-blocking), `cargo build --release`, `cargo test`, and uploads the
  `voxwin-daemon-exe` artifact.
- **Android app** on `ubuntu-latest` — JDK 17 + Android SDK, `./gradlew test`
  and `assembleDebug`, and uploads the `voxwin-app-debug-apk` artifact.

These hosted runners are also the authoritative build signal for the Rust side,
since an enterprise-managed dev machine may block running freshly compiled
native binaries (see [docs/PROGRESS.md](docs/PROGRESS.md)).

[.github/workflows/release.yml](.github/workflows/release.yml) publishes a
GitHub Release with `voxwin-daemon.exe` and a release-signed `voxwin.apk` when a
tag like `v1.0.0` is pushed (or when it's run by hand from the Actions tab). The
APK signing needs four repository secrets; the one-time setup is in
[docs/RELEASING.md](docs/RELEASING.md). No release has been published yet.
