# callrec-engine

Headless Android `app_process` audio capture engine + direct Tasker project for silent two-way call recording on rooted Android (tested on Android 17 / SDK 37, RMX3371).

- **Zero dialer announcement:** Captures at the OS audio layer (`VOICE_CALL` and `AudioPolicy` loopback) without touching Google Phone's Record button.
- **Zero idle background footprint:** Launched on-demand by Tasker when a call begins and exits cleanly when the call ends.
- **Standalone-app ready:** The compiled `callrec-engine.jar` can later be embedded in your standalone Android app and run via either Root (`su`) or ADB Wi-Fi / Shizuku (`com.android.shell`).

## Recordings Output
Saved by default as stereo AAC-LC (`.m4a`, 48 kHz, 96 kbps) — or configurable via `%audio` in Tasker (`m4a`, `aac`, `ogg`/`opus`, `wav`) — automatically sorted by app folder under `/sdcard/Recordings/CallRec/`:
- Regular cellular calls: `/sdcard/Recordings/CallRec/PhoneCalls/Call_YYYYMMDD_HHMMSS_<Caller>.m4a`
- WhatsApp: `/sdcard/Recordings/CallRec/WhatsApp/WhatsApp_YYYYMMDD_HHMMSS_<Caller>.m4a`
- WhatsApp Business: `/sdcard/Recordings/CallRec/WhatsAppBusiness/WhatsAppBusiness_YYYYMMDD_HHMMSS_<Caller>.m4a`
- FB Messenger: `/sdcard/Recordings/CallRec/Messenger/Messenger_YYYYMMDD_HHMMSS_<Caller>.m4a`
- Telegram: `/sdcard/Recordings/CallRec/Telegram/Telegram_YYYYMMDD_HHMMSS_<Caller>.m4a`
- *(VoIP recordings have Left = You, Right = Caller)*

## Build & Deploy

```powershell
# Build callrec-engine.jar (requires JDK 21 + Android SDK platform 36 + build-tools 35.0.0)
powershell -ExecutionPolicy Bypass -File .\build.ps1

# Push engine and Tasker project to device
adb shell mkdir -p /sdcard/Tasker/CallRec/engine
adb push .\build\callrec-engine.jar /sdcard/Tasker/CallRec/engine/callrec-engine.jar
adb push .\tasker\CallRec.prj.xml /sdcard/Tasker/projects/CallRec.prj.xml
```

## Diagnostics Check

```powershell
adb shell "CLASSPATH=/sdcard/Tasker/CallRec/engine/callrec-engine.jar app_process /sdcard/Tasker/CallRec/engine com.sohan.callrec.Main --mode check"
```

## Tasker Setup
1. Ensure **Tasker** (`net.dinglisch.android.taskerm`) has **Root** permission in **ReSukiSU Manager** (or Magisk/KernelSU).
2. Ensure **Tasker** has **Notification Access** enabled in Android Settings (needed for the VoIP notification trigger).
3. In Tasker, long-press the Projects bar (bottom) → **Import Project** → pick `Tasker/projects/CallRec.prj.xml`.
4. Ensure both profiles (`CallRec - Phone Call` and `CallRec - VoIP Call`) are toggled **ON**.
