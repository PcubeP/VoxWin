# voxwin — Windows daemon

The Windows side of **voxwin**: a small Rust server that carries out what the
voxwin Android app sends — volume and media keys, typing, key combos,
scrolling, mouse input, launching apps, locking the PC, a virtual gamepad and an
optional local-AI mode — and streams the screen to the app's Desktop tab.

It listens on three channels at once:

- **Control WebSocket** on `VOXWIN_PORT` (default 8787): `ws://`, or `wss://`
  with `VOXWIN_TLS=1`.
- **Screen-stream WebSocket** on the next port (default 8788): JPEG frames for
  the Desktop tab, token-gated.
- **Bluetooth RFCOMM** (Serial Port Profile), when the PC has a Bluetooth
  adapter.

Stack: Rust + Tokio + `tokio-tungstenite` (WebSocket) + `tokio-rustls`/`rcgen`
(TLS with a self-signed certificate) + `enigo` (synthetic input) +
`screenshots`/`image` (screen capture, JPEG) + `vigem-client` (virtual Xbox 360
pad) + `ureq` (Ollama) + the `windows` crate (Bluetooth sockets).
This is deliberately a *different* stack from the other projects in this workspace.

## Build

```sh
cargo build --release
```

The binary lands at `target/release/voxwin-daemon.exe`. CI also builds it on
every push to `master` (artifact `voxwin-daemon-exe`).

## Run

All settings are optional environment variables:

| Variable              | Default                               | Meaning                                                                      |
| --------------------- | ------------------------------------- | ---------------------------------------------------------------------------- |
| `VOXWIN_TOKEN`        | `voxwin-dev`                          | Shared secret the phone must send. Set your own.                             |
| `VOXWIN_PORT`         | `8787`                                | Control port (binds `0.0.0.0`).                                              |
| `VOXWIN_TLS`          | off                                   | `1`/`true`: `wss://` on both ports, with a new self-signed cert each start.  |
| `VOXWIN_STREAM_PORT`  | control port + 1                      | Screen-stream port. The app always uses control port + 1, so leave it unset. |
| `VOXWIN_OLLAMA_URL`   | `http://localhost:11434/api/generate` | Ollama endpoint for AI mode (`llm_query`).                                   |
| `VOXWIN_OLLAMA_MODEL` | `llama3.2`                            | Model AI mode asks.                                                          |

```sh
# PowerShell
$env:VOXWIN_TOKEN="a-long-random-string"; $env:VOXWIN_TLS="1"; .\target\release\voxwin-daemon.exe

# Git Bash
VOXWIN_TOKEN=a-long-random-string VOXWIN_TLS=1 ./target/release/voxwin-daemon.exe
```

On startup it prints the addresses to use, e.g. with the defaults:

```
voxwin daemon  ──────────────────────────────
  WebSocket : ws://192.168.0.42:8787
  Token     : voxwin-dev  (default — set VOXWIN_TOKEN to change)
  Bluetooth : RFCOMM / SPP UUID 00001101-0000-1000-8000-00805F9B34FB

  ⚠  SECURITY: using the default token 'voxwin-dev'.
     ...
──────────────────────────────────────────────
  Stream    : ws://192.168.0.42:8788  (remote desktop, JPEG 10fps, token-gated)
```

Type that IP, the port and the token into the Android app to connect. With
`VOXWIN_TLS=1` the addresses start with `wss://`, the app's **Secure (wss://)**
switch must be on, and the daemon also prints the certificate it generated.

> Allow TCP **8787** and **8788** through Windows Firewall for your private
> network, and keep the phone on the same Wi-Fi/LAN (or Tailscale tailnet, see
> [../docs/INTERNET.md](../docs/INTERNET.md)).

Optional extras: the app's Gamepad tab needs the
[ViGEmBus](https://github.com/nefarius/ViGEmBus/releases/tag/v1.22.0) driver
(archived project, last installer v1.22.0), and AI mode needs
[Ollama](https://ollama.com) running on this PC with the model pulled
(`ollama pull llama3.2`).

## Wire protocol (summary)

JSON commands. Over a WebSocket each command is one text frame; over Bluetooth
it is one line. Every client command:

```json
{ "type": "command", "token": "voxwin-dev", "action": "volume_up", "args": {} }
```

Actions:

- **Voice:** `ping`, `volume_up`, `volume_down`, `mute`, `media_play_pause`,
  `media_next`, `media_prev`, `launch` (`{"app":"notepad"}`), `type_text`
  (`{"text":"hi"}`), `key` (`{"combo":"ctrl+shift+esc"}`), `scroll`
  (`{"direction":"up","amount":3}`), `lock`.
- **Mouse:** `mouse_move_rel` / `mouse_move_abs` (`{"x":10,"y":-4}`),
  `mouse_click` / `mouse_double` / `mouse_down` / `mouse_up`
  (`{"button":"left"}`, `"right"` or `"middle"`), `mouse_scroll`
  (`{"x":0,"y":3}`).
- **AI mode:** `llm_query` (`{"query":"open notepad and type hello"}`).
- **Gamepad:** `gamepad_state` (sticks `lx`/`ly`/`rx`/`ry` from -32767 to 32767,
  triggers `lt`/`rt` from 0 to 255, `buttons` as an XInput bitmask).

Server frames:

```json
{ "type": "hello", "version": "1.0", "host": "MY-PC" }
{ "type": "ack",   "action": "volume_up", "ok": true,  "message": "volume up" }
{ "type": "error", "action": "launch",    "ok": false, "message": "..." }
```

A missing/wrong token gets `{"type":"error","ok":false,"message":"unauthorized"}`
and the connection is closed. The screen stream, the gamepad bitmask and AI
mode are described in [../docs/PROTOCOL.md](../docs/PROTOCOL.md).

### Launch aliases

`notepad`, `calculator` (or `calc`), `explorer` (or `files`), `browser` (opens
the default browser), `terminal` (Windows Terminal, `wt`). Anything else is run
as a raw command/path.
