<div align="center">

# K.AI Harness

**A private, on-device AI assistant for your phone.**
Chat in English, Bangla or Banglish, turn a plain sentence into a real automation, and let it read your messages and answer them while you are away.

![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4)
![Version](https://img.shields.io/badge/version-1.1.0-blue)
![Languages](https://img.shields.io/badge/languages-English%20%7C%20%E0%A6%AC%E0%A6%BE%E0%A6%82%E0%A6%B2%E0%A6%BE-orange)

</div>

---

## Overview

K.AI Harness is a native Android app that puts a small assistant between you and your phone. It talks to the AI provider you choose (or to a built-in offline brain), remembers what you taught it, and uses the phone's own accessibility and notification APIs to actually do things — open an app, tap, type, and reply to a message.

Nothing is uploaded except the request you send to your chosen model provider. API keys are encrypted with the Android Keystore, the database lives in app-private storage, and a kill switch stops every automation instantly.

## Download

**[⬇ Download K.AI Harness 1.1.0 APK](https://github.com/avrojit-ovi/AI---Phone-Automator-/releases/download/v1.1.0/KAI-Harness-1.1.0-release.apk)** — signed release build, attached to the [v1.1.0 release](https://github.com/avrojit-ovi/AI---Phone-Automator-/releases/tag/v1.1.0). A copy is also committed in this repository.

| File | Version | Size | SHA-256 |
|---|---|---|---|
| [`releases/KAI-Harness-1.1.0-release.apk`](releases/KAI-Harness-1.1.0-release.apk) | 1.1.0 (versionCode 2) | 13.9 MB | `c93c6e8f62659f002654f7d110b23d62f9f4a500d9e62577e34d60c8656f6f83` |

```bash
adb install -r releases/KAI-Harness-1.1.0-release.apk
```

Min SDK 26 (Android 8.0), target SDK 34, signed with the project's release key (`CN=KAI Harness`). To update an installed copy, install this APK over it — do not uninstall first, or the app's chats and automations are wiped.

## Screenshots

| Setup | Chat | Automations |
|:--:|:--:|:--:|
| <img src="docs/screenshots/01-setup.png" width="240" alt="Setup checklist with permission steps"> | <img src="docs/screenshots/02-chat.png" width="240" alt="Chat building an automation from a sentence"> | <img src="docs/screenshots/03-automations.png" width="240" alt="Automations list"> |
| Guided permission checklist | A sentence becomes a scheduled automation | Every automation is editable and can run on demand |

| Auto-reply | Settings |
|:--:|:--:|
| <img src="docs/screenshots/04-auto-reply.png" width="240" alt="Auto-reply screen with mode, listener status and per-app switches"> | <img src="docs/screenshots/05-settings.png" width="240" alt="Settings with language, model and encrypted API key"> |
| Live listener status, per-app switches, learned replies | Language, model, encrypted key, security and permissions |

## Features

### Chat assistant
- Multi-chat history with titles generated from the first message, stored in Room.
- Attach photos or files from the picker; images are sent to Gemini so the model can actually look at them, other files are referenced by name and type.
- Streaming-free, low-latency requests over OkHttp against Gemini, Groq, OpenRouter, OpenAI, Claude, Grok, a custom Muse endpoint, or the built-in **Local Brain** that works with no key and no network.
- Every reply is attributed, so you always know whether it came from the model or the offline brain.

### Automations from natural language
Say *"wake me up every day at 8 am"* or *"open WhatsApp every day at 9"* and the app builds a real automation:

| Part | Supported |
|---|---|
| Triggers | `NOW`, `ONCE`, `DAILY`, `INTERVAL` (minimum 15 minutes) |
| Actions | Notification, Open app, Tap, Swipe, Type text, Key event, Wait, Unlock (PIN) |

- Daily and one-shot runs use `AlarmManager` with exact alarms when the system allows it.
- Intervals run on `WorkManager`, plus a quarter-hourly watchdog that survives reboots.
- A run the system skipped (phone off, OEM killer, denied exact alarm) is caught up on the next start instead of being lost — the next due time is stored with each row.
- Toggle, edit, run immediately or delete any automation, and read the action log for every executed step.

### Reply while you are away
The notification listener reads messaging notifications and answers through the notification's own `RemoteInput` action — the same channel your keyboard's quick reply uses, so no private app APIs are touched.

- **Three modes:** `Off`, `Auto` (answers by itself) and `With approval` (asks you in chat first).
- Access is picked up automatically: once notification access is granted, the app arms itself and shows a live **Listening** status, the last message it read, and the detected messaging apps.
- **Learned replies:** when the assistant does not know how you would answer, it asks you once; your answer is stored per contact and reused next time.
- **Safe by design:** OTP and verification messages, notifications whose body Android has hidden, group summaries and the app's own notifications are skipped. Duplicate notifications for the same message are debounced.
- If no learned or AI answer is available in `Auto` mode, a short away-message is sent so the other person is not left on read.
- Per-app switches let you silence any messaging app you do not want answered.

### Security and control
- **Kill switch** — cancels alarms and pending work, and stops every notification handler.
- **API keys** encrypted with `SecureVault` (Android Keystore); no key is ever logged, and the app only ever sends it to the provider it belongs to.
- **Optional PIN + device admin** to unlock the lock screen for automations and to lock the phone again.
- **Action log** for every automations run, so nothing happens silently.

### Made for both languages
The whole UI, plus generated automation titles and action labels, exist in **English** and **বাংলা**. Titles are derived from the trigger and actions instead of being stored as text, so switching language renames every existing automation.

## How it works

```mermaid
flowchart TD
    U[Chat UI · Compose] --> VM[HarnessViewModel]
    VM --> E[AssistantEngine]
    E --> P{Parser}
    P -->|plain chat| AI[AiClient · Gemini / Groq / OpenRouter / OpenAI / Claude / Grok / Muse / LocalBrain]
    P -->|automation sentence| C[CommandParser]
    C --> DB[(Room)]
    DB --> S[AutomationScheduler]
    S --> A1[AlarmManager · exact daily / once]
    S --> A2[WorkManager · intervals + watchdog]
    A1 --> X[AutomationExecutor]
    A2 --> X
    X --> AS[AccessibilityService · tap, swipe, type, open app]
    N[NotificationListenerService] --> R[ReplyComposer]
    R --> AI
    R --> RI[RemoteInput reply]
```

## Permissions

| Permission | Why it is needed | Optional |
|---|---|---|
| **Accessibility service** | Opens apps, taps, swipes and types to run automations | No, automations need it |
| **Notification access** | Reads messaging notifications so a reply can be written | No, auto-reply needs it |
| **Device admin** | Runs automations on the lock screen and can lock the device | Yes |
| **Display over other apps** | Shows status prompts while an automation runs | Yes |
| **Ignore battery optimisation** | Keeps the listener and alarms alive on aggressive OEM builds | Yes |
| **Exact alarms / notifications** | Fires daily automations on time and shows their result | Yes |

Chat works without any of these. The setup screen marks each step with a status chip and jumps straight to the right system screen.

## Getting started

### Requirements
- JDK 17
- Android SDK with **Platform 37** (`compileSdk = 37`)
- Gradle 9.6.1 or newer (Android Studio ships a compatible version; no wrapper is committed)
- A device or emulator running Android 8.0 (API 26) or newer

### Build

```bash
# Debug build
gradle :app:assembleDebug

# Release build (needs the signing setup below)
gradle :app:assembleRelease
```

Output: `app/build/outputs/apk/debug/app-debug.apk` or `app/build/outputs/apk/release/app-release.apk`.

### Signing a release build

The keystore itself and its passwords are never committed.

```bash
cp keystore.properties.example keystore.properties   # fill in the passwords
# put the key at keystore/kai-release.jks
# — or set KAI_KEYSTORE_PASSWORD and KAI_KEY_PASSWORD instead
```

Keep the same keystore for every update: Android treats a differently signed APK as a different app and wipes its data.

### Install

```bash
# build it yourself
adb install -r app/build/outputs/apk/release/app-release.apk

# or install the committed release build
adb install -r releases/KAI-Harness-1.1.0-release.apk
```

Then open the app, follow the setup checklist, and grant at least notification access (for replies) and the accessibility service (for automations). After changing notification access, reopen the app once so the listener rebinds — the status card tells you when it is listening.

## AI providers

| Provider | Default model | Key required | Notes |
|---|---|---|---|
| Google Gemini | `gemini-2.5-flash` | Yes (free tier) | Only provider that receives attached images |
| Groq | `openai/gpt-oss-120b` | Yes (free tier) | Fast OpenAI-compatible endpoint |
| OpenRouter | `openrouter/free` | Yes (free tier) | Many models behind one key |
| OpenAI | `gpt-4o-mini` | Yes | Paid |
| Claude | `claude-sonnet-4-5` | Yes | Paid |
| Grok (xAI) | `grok-3-mini` | Yes | Paid |
| Muse | `muse-1` | Yes | Custom OpenAI-compatible base URL |
| Local Brain | `kai-local-1` | No | Fully offline, no network, no key |

## Privacy

- Chat, automations, learned replies, logs and attachments stay in the app's private storage on the phone.
- Notification text is used only to write the reply; it is never stored on a server.
- Only the request you send goes to the provider you selected, using your own key.
- No analytics, no telemetry, no third-party SDKs beyond the HTTP client.

## Troubleshooting

| Symptom | Fix |
|---|---|
| Auto-reply says *not listening* | Enable notification access for K.AI Harness, then reopen the app |
| Replies stop after a while | Turn off battery optimisation for the app; aggressive OEM builds kill listeners |
| Daily automation fires late | Allow exact alarms (`Settings → Apps → Special access → Alarms & reminders`) |
| Last message shows *Sensitive notification content hidden* | Android hid that notification's body; such messages are skipped on purpose |
| Nothing happens on an automation | Check the kill switch, the automation's toggle, and the action log |

## Project structure

```
app/src/main/java/com/kai/harness/
├── ai/          AiClient, providers, prompt, LocalBrain, CommandParser, ReplyComposer
├── agent/       AssistantEngine — chat, parsing, execution glue
├── automation/  ActionSpec, scheduler, executor, alarm receiver, WorkManager workers
├── data/        Room entities + DAOs, repositories, SecureVault, AttachmentStore
├── i18n/        LangPack — English and বাংলা strings
├── service/     Notification listener, accessibility service, foreground service, receivers
└── ui/          Compose screens (chat, automations, auto-reply, settings, permissions, logs)
```

## Disclaimer

K.AI Harness controls your phone through Android's accessibility APIs and answers messages on your behalf. Automations can tap, type and send, so review what you create before leaving it enabled. Some apps restrict automated interaction; respect their terms and the people you message.
