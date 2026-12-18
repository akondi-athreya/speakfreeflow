# FreeFlow

A free, open-source voice typing app for Android. A small mic bubble floats on
top of every app: tap it, speak, tap again, and your words are typed into the
field you are in. Your own keyboard stays exactly as it is — nothing to
replace, nothing to switch.

This is an independent free alternative to apps like Wispr Flow. It is not
affiliated with them.

## How it works

Three pieces, and Android makes all three necessary:

| Piece | What it does | Why it is needed |
|---|---|---|
| `OverlayService` | The draggable mic bubble, plus a foreground service that records | A floating button above other apps needs the "display over other apps" permission |
| `FreeFlowAccessibilityService` | Types the recognised words into the focused text field | Android has no API for one app to write into another app's field |
| `VoiceImeService` | Optional full keyboard, for when you want to type instead of talk | Some editors reject accessibility text insertion |

The recogniser sits behind a small interface, so it can be replaced with a
bundled open-source model (sherpa-onnx + Whisper) without touching the bubble.

## What works today

- Floating mic bubble, draggable, sits above any app.
- Tap to start dictating, tap to stop; live words appear above the bubble.
- Text is inserted into the focused field by appending to what is already
  there. If an app refuses that, FreeFlow copies to the clipboard and says so.
- Works without replacing your keyboard. The IME is optional.
- 12 dictation languages including English (India), Hindi, Tamil, Telugu,
  Kannada, Malayalam, Marathi, Bengali, Gujarati, Punjabi and Urdu.
- Setup screen that checks each permission and shows what is still missing.

## Setup

1. **Allow microphone.**
2. **Allow the floating button** — "Display over other apps".
3. **Turn on text insertion** — Settings > Accessibility > FreeFlow.
4. **Start floating mic**, then tap the bubble in any app.

Step 3 is the one that surprises people. It is how Android lets an app type
into another app. FreeFlow only writes text; it never reads screen content.

## Known limits

- **Code-mixed speech (Tenglish).** Choosing "Auto-detect" lets the recogniser
  handle English words inside Telugu, but the phone's own speech service
  decides the script. Telugu speech often comes back in Telugu script, not
  Latin letters. Fixing that properly needs the on-device model plus
  transliteration, which is on the roadmap.
- **Insertion varies by app.** Pasting works in most editors. Some WebView and
  Flutter fields refuse both paste and set-text; there FreeFlow copies to the
  clipboard and tells you.
- **Build environment.** Not every phone's recogniser honours the
  "wait longer before ending" extras; FreeFlow restarts listening instead.

## Interface

Material Design 3, via the Material Components for Android library on a
`Theme.Material3.Light` parent. Each setup step is an outlined card with its
own status line and a tonal button; the start action is a filled pill; model
rows are cards with outlined and text buttons by emphasis.

The app is light-theme only. Material's Views library entered maintenance mode
in 2026 in favour of Compose, so a future redesign would move to Compose rather
than extend these XML layouts.

## Build

Requirements: JDK 17 and the Android SDK (platform 34, build-tools 34.0.0).

```bash
gradle assembleDebug
```

The APK lands at `app/build/outputs/apk/debug/app-debug.apk`.

## Project layout

```
app/src/main/java/com/freeflow/voiceime/
  OverlayService.kt              the floating bubble, recording, recognition
  FreeFlowAccessibilityService.kt  inserts text into the focused field
  VoiceImeService.kt             optional voice keyboard
  MainActivity.kt                setup and permission checks
  SettingsActivity.kt            language and behaviour settings
  Prefs.kt                       settings storage
```

## Roadmap

- [ ] Bundle a small open-source model (sherpa-onnx + Whisper tiny int8) so
      dictation works with no system speech service and no network.
- [ ] Optional download of a larger Whisper model for better Telugu/Tenglish.
- [ ] Telugu-script to Latin transliteration, so Telugu speech comes out as
      "ela unnav" rather than ఎలా ఉన్నావ్.
- [ ] Punctuation commands ("comma", "full stop", "new line").
- [ ] Remember bubble position across restarts.

## Licence

MIT for this app's code. Bundled models keep their own licences (Whisper
weights are MIT; sherpa-onnx is Apache-2.0).
