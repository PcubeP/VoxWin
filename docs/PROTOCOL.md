# voxwin wire protocol

This is the **canonical** description of the voxwin wire protocol. The Android
client and the Rust daemon must both conform to what is written here.

## Transport

Commands and replies use the same JSON objects over either control transport:

- **WebSocket** (LAN, or a Tailscale tailnet): one connection from the Android
  client to the daemon on port **8787** (`VOXWIN_PORT`). Every frame is a
  **text** frame holding one JSON object. Plain `ws://` by default; `wss://`
  when the daemon runs with `VOXWIN_TLS=1` (self-signed certificate, generated
  at each start, which the client accepts without verification).
- **Bluetooth RFCOMM** (Serial Port Profile, UUID
  `00001101-0000-1000-8000-00805F9B34FB`) to a paired PC. Each JSON object is
  sent as one line of UTF-8 text ending in `\n`, in both directions.

The Desktop tab's screen stream is a separate WebSocket on the control port + 1;
see [Screen stream](#screen-stream-control-port--1).

## Client -> server: commands

Every message the Android client sends to the daemon has this shape:

```json
{
  "type": "command",
  "token": "<shared secret string>",
  "action": "<action name>",
  "args": { }
}
```

- `type` is always `"command"`.
- `token` is the shared secret the user entered in the app. It is sent on every
  message.
- `action` names the action to perform (see below).
- `args` is an object with per-action parameters. It may be empty `{}` for
  actions that take no arguments.

### Supported actions

| action | args | effect |
|--------|------|--------|
| `ping` | `{}` | health check |
| `volume_up` | `{}` | raise system volume |
| `volume_down` | `{}` | lower system volume |
| `mute` | `{}` | toggle mute |
| `media_play_pause` | `{}` | media play/pause |
| `media_next` | `{}` | next track |
| `media_prev` | `{}` | previous track |
| `launch` | `{ "app": "notepad" }` | launch an app (see aliases) |
| `type_text` | `{ "text": "hello world" }` | type the literal text as keystrokes |
| `key` | `{ "combo": "ctrl+shift+esc" }` | press a key combo |
| `scroll` | `{ "direction": "up"\|"down", "amount": 3 }` | scroll |
| `lock` | `{}` | lock the Windows session |
| `mouse_move_rel` | `{ "x": 12, "y": -4 }` | move the pointer by this many pixels |
| `mouse_move_abs` | `{ "x": 960, "y": 540 }` | move the pointer to this screen position |
| `mouse_click` | `{ "button": "left"\|"right"\|"middle" }` | click (`button` defaults to `left`) |
| `mouse_double` | `{ "button": "left" }` | double-click |
| `mouse_down` | `{ "button": "left" }` | press and hold a button (drag) |
| `mouse_up` | `{ "button": "left" }` | release a held button |
| `mouse_scroll` | `{ "x": 0, "y": 3 }` | scroll the wheel; positive `y` scrolls down, `x` scrolls sideways |
| `llm_query` | `{ "query": "open notepad and type hello" }` | AI mode, see [below](#ai-mode-llm_query) |
| `gamepad_state` | `{ "lx": 0, "ly": 0, "rx": 0, "ry": 0, "lt": 0, "rt": 0, "buttons": 0 }` | update the virtual Xbox 360 controller (Windows, needs ViGEmBus) |

#### `launch` aliases

The `app` value is matched (case-insensitively) against known aliases:

- `notepad`
- `calculator` (or `calc`)
- `explorer` (or `files`)
- `browser` (opens the default browser)
- `terminal` (Windows Terminal, `wt`)

Any other value is treated as a **raw command / path** and launched as-is.

#### `key` combos

`combo` is a `'+'`-separated string: any number of modifiers plus at most one
other key, e.g. `ctrl+c`, `ctrl+shift+esc`, `win+e`, or a single key such as
`enter`.

- Modifiers: `ctrl` (or `control`), `alt`, `shift`, `win` (or `super`, `meta`,
  `cmd`).
- Named keys: `esc`, `enter`, `tab`, `space`, `backspace`, `delete`/`del`,
  `insert`, `home`, `end`, `pageup`, `pagedown`, `up`, `down`, `left`, `right`,
  `f1`–`f12`, or any single character.
- A combo of only modifiers, such as `win` or `ctrl+shift`, presses and
  releases them together; `win` on its own opens the Start menu.

#### `gamepad_state` args

Every frame carries the whole controller state. Sticks `lx`, `ly`, `rx`, `ry`
range from -32767 to 32767, triggers `lt`, `rt` from 0 to 255, and `buttons` is
an XInput bitmask:

| Button | Bit | Button | Bit |
|--------|-----|--------|-----|
| D-pad up | `0x0001` | LB | `0x0100` |
| D-pad down | `0x0002` | RB | `0x0200` |
| D-pad left | `0x0004` | A | `0x1000` |
| D-pad right | `0x0008` | B | `0x2000` |
| Start | `0x0010` | X | `0x4000` |
| Back | `0x0020` | Y | `0x8000` |
| L3 (left stick click) | `0x0040` | R3 (right stick click) | `0x0080` |

The daemon creates the virtual controller on the first `gamepad_state` it
receives. Without the ViGEmBus driver it replies with an `error`.

#### `scroll` args

- `direction`: `"up"` or `"down"`.
- `amount`: integer number of scroll steps (the client defaults to `3`).

## Server -> client: responses

### On connect

Immediately after the WebSocket opens, the server sends exactly one `hello`:

```json
{ "type": "hello", "version": "1.0", "host": "<machine name>" }
```

### After each command

On success:

```json
{ "type": "ack", "action": "<action>", "ok": true, "message": "optional human text" }
```

On failure:

```json
{ "type": "error", "action": "<action>", "ok": false, "message": "what went wrong" }
```

### Authorization failure

If `token` is missing or wrong, the server replies with an error and then
**closes** the connection:

```json
{ "type": "error", "action": "<action>", "ok": false, "message": "unauthorized" }
```

## AI mode (`llm_query`)

With **AI Mode** on, the app sends a phrase that matched no voice command as
`llm_query`. The daemon posts it to Ollama (`VOXWIN_OLLAMA_URL`, default
`http://localhost:11434/api/generate`; model `VOXWIN_OLLAMA_MODEL`, default
`llama3.2`; 30-second timeout) with a system prompt that asks for a JSON array
of actions such as `[{"action":"launch","args":{"app":"notepad"}}]`. It then
runs each action in order (skipping any nested `llm_query`) and replies with one
`ack` whose `message` summarises the results, e.g. `"AI: launched notepad,
typed 5 chars"`. If Ollama can't be reached or its reply isn't a JSON array, the
reply is an `error`.

## Screen stream (control port + 1)

The Desktop tab opens a second WebSocket to the control port + 1 (default
**8788**, `VOXWIN_STREAM_PORT`), using `wss://` when TLS is on.

1. The client sends the token as its first text frame. If it doesn't match, the
   daemon closes the connection before sending anything.
2. The daemon sends one text frame with the captured screen's full resolution:

   ```json
   { "type": "stream_info", "width": 1920, "height": 1080 }
   ```

3. It then sends binary frames, each one JPEG of the screen at half width and
   height, about every 100 ms, until the client disconnects.

The client maps touches to `mouse_move_abs` coordinates with
`x = touchX / viewWidth * width` (and the same for `y`), and sends the commands
on the control connection.

## Voice -> action mapping (client side)

The Android app transcribes speech on-device and maps the recognized phrase to
an action before sending. Matching is **case-insensitive** and the phrase is
**trimmed**.

| spoken phrase | action sent |
|---------------|-------------|
| "volume up" / "louder" | `volume_up` |
| "volume down" / "quieter" | `volume_down` |
| "mute" / "unmute" | `mute` |
| "play" / "pause" / "play pause" | `media_play_pause` |
| "next" / "next track" / "skip" | `media_next` |
| "previous" / "back" / "last track" | `media_prev` |
| "open X" / "launch X" / "start X" | `launch` with `{ "app": "X" }` |
| "type TEXT..." | `type_text` with `{ "text": "TEXT" }` |
| "press COMBO" (e.g. "press control c") | `key` with `{ "combo": <normalized> }` |
| "scroll up" / "scroll down" | `scroll` with `{ "direction": ..., "amount": 3 }` |
| "lock" / "lock computer" / "lock the computer" | `lock` |
| unrecognized | show "didn't catch that" and send **nothing**; with AI Mode on, send `llm_query` with `{ "query": <phrase> }` |

### `press` normalization

For a spoken combo like "press control c":

- drop the leading word "press"
- lower-case
- replace spaces with `+`
- rewrite spoken words to key names: `control` → `ctrl`, `option` → `alt`,
  `windows`/`super`/`meta` → `win`, `escape` → `esc`, `return` → `enter`,
  `delete` → `del`, `spacebar` → `space`

So "press control c" becomes `{ "combo": "ctrl+c" }`, and "press control shift
escape" becomes `{ "combo": "ctrl+shift+esc" }`.
