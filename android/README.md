# voxwin — Android client

Native Kotlin + Jetpack Compose app with four tabs:

- **Voice:** listens with the on-device `SpeechRecognizer`, maps spoken phrases
  to commands, and (with AI Mode on) sends anything else to the PC's Ollama as
  `llm_query`. The connection settings live here too.
- **Touchpad:** pointer, clicks, two-finger scrolling, drag-lock, and a keyboard
  with quick keys.
- **Gamepad:** a virtual Xbox 360 controller (needs ViGEmBus on the PC).
- **Desktop:** a live view of the PC's screen; tap to click.

Commands go as JSON to the voxwin Rust daemon on a Windows PC, over a WebSocket
(`ws://`, or `wss://` with the **Secure** switch; on the same LAN or a Tailscale
tailnet) or over Bluetooth RFCOMM to a paired PC. The Desktop tab opens a second
WebSocket on the control port + 1 for the screen stream.

## Module layout

```
android/
  settings.gradle.kts
  build.gradle.kts            # root, plugin versions
  gradle.properties
  gradlew / gradlew.bat       # Gradle wrapper launchers (committed)
  gradle/wrapper/             # gradle-wrapper.jar + .properties (Gradle 8.7, committed)
  app/
    build.gradle.kts
    proguard-rules.pro
    src/main/AndroidManifest.xml
    src/main/res/...           # theme, strings, launcher icon, network config
    src/main/java/dev/voxwin/app/
      MainActivity.kt          # app shell, Voice tab, connection settings
      TouchpadScreen.kt        # touchpad, mouse buttons, keyboard, quick keys
      GamepadScreen.kt         # virtual Xbox 360 controller
      DesktopScreen.kt         # screen stream view, tap to click
      SpeechController.kt      # SpeechRecognizer wrapper
      CommandParser.kt         # pure phrase -> Command mapping (unit-tested)
      VoxwinClient.kt          # control client: OkHttp WebSocket (ws/wss) + Bluetooth RFCOMM
      StreamClient.kt          # screen-stream WebSocket client
      Models.kt                # serializable wire models, gamepad button bits
      Theme.kt                 # Material 3 theme
    src/test/java/dev/voxwin/app/
      CommandParserTest.kt     # JUnit tests
```

## Building

Needs **JDK 17** (AGP 8.5.2 requirement) and an Android SDK with **API 34**. The
Gradle wrapper (including `gradle-wrapper.jar`, pinned to Gradle 8.7) is
committed, so no separate Gradle install is needed:

```
cd android
# One-time: point the build at your SDK (git-ignored, machine-specific):
#   Use forward slashes even on Windows; backslashes break the .properties parser.
#   echo "sdk.dir=C:/path/to/Android/Sdk" > local.properties

./gradlew test             # run CommandParserTest (no device needed)
./gradlew assembleDebug    # build the debug APK
./gradlew installDebug     # build + install onto a connected device (adb)
```

On Windows `cmd`/PowerShell use `gradlew.bat`. Or open `android/` in Android
Studio and Run.

`./gradlew assembleRelease` signs the APK only when `VOXWIN_KEYSTORE_FILE`,
`VOXWIN_KEYSTORE_PASSWORD`, `VOXWIN_KEY_ALIAS` and `VOXWIN_KEY_PASSWORD` are set
(CI's release workflow sets them; see [../docs/RELEASING.md](../docs/RELEASING.md)).

Settings are entered in the UI and persisted across restarts via
`SharedPreferences`: transport, host / port / token / Secure (wss://), the
Bluetooth token, AI Mode, and the touchpad's pointer and scroll speeds.

## Wire protocol (ws:// or wss://, default port 8787; or Bluetooth RFCOMM)

Client -> daemon:
```json
{ "type": "command", "token": "voxwin-dev", "action": "volume_up", "args": {} }
```

Daemon -> client: `hello` on connect, then `ack` / `error` per command. Over
Bluetooth the same JSON objects go one per line. The full protocol, including
the touchpad, gamepad, AI and screen-stream messages, is in
[../docs/PROTOCOL.md](../docs/PROTOCOL.md).

### Voice -> action
| say | action |
|-----|--------|
| volume up / louder | `volume_up` |
| volume down / quieter | `volume_down` |
| mute / unmute | `mute` |
| play / pause / play pause | `media_play_pause` |
| next / next track / skip | `media_next` |
| previous / back / last track | `media_prev` |
| open/launch/start X | `launch {app:X}` |
| type TEXT… | `type_text {text:TEXT}` |
| press COMBO | `key {combo:…}` (`control`->`ctrl`, spaces->`+`) |
| scroll up / scroll down | `scroll {direction, amount:3}` |
| lock / lock (the) computer | `lock` |
| anything else | ignored, UI shows "didn't catch that" (sent as `llm_query` when AI Mode is on) |

## Assumed library versions
- Android Gradle Plugin 8.5.2, Gradle 8.7
- Kotlin 1.9.24, Compose compiler ext 1.5.14, Compose BOM 2024.09.00 (incl. material3, material-icons-extended)
- activity-compose 1.9.2, core-ktx 1.13.1, lifecycle-runtime-ktx 2.8.5
- OkHttp 4.12.0, kotlinx-serialization-json 1.6.3, kotlinx-coroutines-android 1.8.1
- JUnit 4.13.2
