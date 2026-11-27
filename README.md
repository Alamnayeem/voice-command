# Offline Voice Commander (Android 11 / Kotlin)

An offline-first, privacy-respecting Android voice assistant built in Kotlin for non-rooted Android 11 (API 30) devices. After downloading the verified offline speech model, voice recognition and command execution run locally on-device with no paid APIs, no mandatory cloud services, and no secret background recording.

## Package & Target
- **App Name**: Offline Voice Commander
- **Package Name**: `com.offlinevoicecommander`
- **Language**: Kotlin
- **Min SDK**: 26 (Android 8.0) | **Target SDK**: 30 (Android 11) | **Compile SDK**: 34

## Listening Modes (All 3 Implemented)
1. **Push to Talk Only**: Press the microphone button (or floating mic orb) to start/stop recognition.
2. **Wake Word Only**: Starts a visible foreground microphone service listening offline for `"Hello Phone"`, then opens full command recognition and returns to wake-word mode.
3. **Both Modes (Default)**: Keeps wake-word available while letting Push to Talk cleanly preempt the microphone via `AudioPipelineCoordinator` so two audio pipelines never conflict.

## Language & Speech Model Verification (Bangla vs English)
- **English (`en-US`)**: Uses the verified official Kaldi-based Vosk model `vosk-model-small-en-us-0.15` (~40 MB, Apache-2.0 License, hosted by Alpha Cephei at `https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip`). Works offline via `com.alphacephei:vosk-android:0.3.75` + `net.java.dev.jna:jna:5.18.1@aar`.
- **Bangla (`bn`) Honest Limitation**: Alpha Cephei does **not** publish a classic Kaldi-format `vosk-model-small-bn` compatible with `vosk-android`'s `libvosk` Kaldi recognizer. Their official Bangla release (`alphacep/vosk-model-small-streaming-bn`, Apache-2.0 on Hugging Face) is a **Zipformer2 ONNX transducer model** built for `k2-fsa/sherpa-onnx`, not Kaldi `vosk-android`.
  - This app **never** pretends English Vosk recognizes Bangla speech.
  - Bangla voice command matching, Bangla custom commands, Bangla Text-to-Speech (`bn-BD` / `bn-IN`), and local Bangla phrase testing work natively.
  - Live offline Bangla ASR requires either integrating `sherpa-onnx` for `vosk-model-small-streaming-bn` or importing a compatible Kaldi-format Bangla model directory in Settings.

## Implemented Features
- Voice-controlled app launcher (English & Bangla phrases, e.g., `"Open YouTube"`, `"Facebook খোলো"`)
- Installed app list & real-time search (`QUERY_ALL_PACKAGES`)
- Flashlight ON/OFF via `CameraManager` with hardware capability check
- Battery percentage, charging status & device/storage info (`BatteryManager`, `Build`, `StatFs`)
- Android Settings shortcuts (Wi-Fi, Bluetooth, Display, Sound, Battery, Location, App Settings)
- Custom voice commands stored in Room Database (English + Bangla phrases, edit, delete, enable/disable)
- Local Automation Engine with rules, triggers, enable/disable, and execution history
- Movable Floating Command Center (`SYSTEM_ALERT_WINDOW`) with Push-to-Talk, Open App, Hide, and drag-to-reposition
- Notification Reader (`NotificationListenerService`, disabled by default) with app selection, privacy mode, pause/resume, and duplicate suppression
- Command History log & Text-to-Speech feedback
- Permission Dashboard for all Android 11 runtime & special permissions

## Known Android Limitations
- Non-rooted Android apps cannot force-stop other applications; only launching apps and opening App Settings are supported.
- Android OEM battery savers (Xiaomi MIUI, Samsung OneUI, Oppo/Vivo, etc.) may kill long-running foreground services in Doze mode; 24/7 wake-word operation cannot be guaranteed on all devices.
- First-time APK build requires JDK 17 + Android SDK (or the included GitHub Actions workflow `.github/workflows/android-build.yml`).

## Building the APK Without Local Setup (GitHub Actions)
1. Extract `OfflineVoiceCommander_Full_Project.zip`.
2. Create a new GitHub repository and upload all extracted files (making sure `.github/workflows/android-build.yml` is included).
3. Open the **Actions** tab in your GitHub repository and run **Android Debug APK Build**.
4. Download the generated `OfflineVoiceCommander-debug-apk` artifact containing `app-debug.apk`.
