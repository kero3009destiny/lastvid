# LastVid

A simple native Android app (Kotlin, Jetpack Compose, Material 3, CameraX, OkHttp, DataStore) that records a video sized to fit your ticked upload servers, uploads the recording to all selected hosts in parallel, and sends alerts with the links to all selected webhooks.

## Flow

1. **Initial Configuration** (modifiable anytime via the Settings icon):
   - **Upload Servers**: Prefilled with the 6 working hosts from the provided list (excluding SSL-broken `share.mogul.mn`), with the 4 Uguu/Pomf instances ticked by default. Custom servers can be added or defaults restored.
   - **Webhooks**: Add Discord or generic JSON webhooks. Discord URLs are autodetected and sent as rich Discord embeds; all other URLs receive a structured JSON POST.
2. **Every App Launch (Session Setup)** asks for 4 settings:
   - Video length (minutes)
   - Muted or not
   - Resolution (`480p`, `720p`, `1080p`, `4K`)
   - FPS (`15`, `24`, `30`, `60`)
   - Calculates and auto-fills a **recommended video bitrate** to fit the smallest ticked upload server (with 5% container overhead margin and 128 kbps audio deducted when unmuted). You can override the bitrate before recording.
3. **Record**: Full-screen CameraX recorder with live timer, recorded size, start/stop, flip camera, and automatic stop when the configured duration limit is reached.
4. **Upload & Notify**: Streams the video to all ticked servers with progress bars and retry support, then automatically triggers all selected webhooks with the succeeded links.

## Prefilled Upload Servers

| Server | Protocol | Limit | Default |
| --- | --- | --- | --- |
| Uguu.me (`https://uguu.me/upload`) | Uguu / Pomf | 128 MiB (3 hours) | Ticked |
| Anon.cat (`https://up.anon.cat/upload`) | Uguu / Pomf | 1 GB | Ticked |
| Pone.rs (`https://pone.rs/upload.php`) | Uguu / Pomf | 1 GB | Ticked |
| Pomf Lain (`https://pomf.lain.la/upload.php`) | Uguu / Pomf | 1 GB | Ticked |
| Temp.sh (`https://temp.sh/upload`) | Temp.sh | 4 GB (3 days) | Unticked |
| Catbox.moe (`https://catbox.moe/user/api.php`) | Catbox | 200 MB | Unticked |

## Build & Test

Ensure `JAVA_HOME` points to JDK 17/21 and Android SDK platform 36 is installed (configured in `local.properties`).

```powershell
$env:JAVA_HOME = "C:\Program Files\Amazon Corretto\jdk21.0.1_12"
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
