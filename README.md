# Gemini Flash 2.5 — Stateless Android Test

A minimal Android app that sends one prompt per request to the Gemini API.

## Included
- One API-key field (kept in process memory only; never saved).
- One question field.
- One send button.
- One response area.
- Fixed model: `gemini-2.5-flash`.

## No memory / no conversation history
Every API request contains exactly one `contents` entry with the current question. The app does not append earlier turns, maintain a conversation object, use a database, save prompts or responses, or restore text fields after recreation. The API key is also not persisted. Closing the app clears the key from the app process.

The model itself is a pretrained model and may have general learned knowledge, but this app does not give it memory of earlier questions in the app.

## Build
Requires JDK 17, Android SDK 35, and Gradle 8.9:

```bash
gradle --no-daemon assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

## API
Uses the official Gemini `generateContent` REST endpoint:
`v1beta/models/gemini-2.5-flash:generateContent`.

For a public release, use a backend to protect API keys. This test app deliberately keeps the key only in RAM and asks the user to paste it each time the app process restarts.
