# FreeFlow

A free, open-source voice keyboard for Android. Tap the mic, speak, and your
words are typed into whatever app you are using — WhatsApp, Gmail, notes,
search. No account, no subscription, no key.

This is an independent free alternative to apps like Wispr Flow. It is not
affiliated with them.

## What works today

- A real Android input method (IME), so dictation works in **every** app.
- Tap-to-start / tap-to-stop dictation with the words committed into the
  focused text field.
- Live preview: recognised words appear in the field as you speak, then get
  committed when you stop.
- Utility keys: space, delete, enter (respects the field's IME action), hide.
- A collapsible QWERTY for when you want to type instead of talk.
- 12 dictation languages, including English (India), Hindi, Tamil, Telugu,
  Kannada, Malayalam, Marathi, Bengali, Gujarati, Punjabi and Urdu.
- Settings: language, auto-space after dictated text, live preview,
  continuous dictation.
- Onboarding screen that walks through the three things Android requires:
  microphone permission, enabling the keyboard, selecting it.

## How it recognises speech

v1 uses the phone's own speech recogniser through Android's
`SpeechRecognizer` API. That is free, needs no API key, and on most modern
phones runs on-device. Depending on the phone and the language, it may use
the network.

The recogniser sits behind a small interface in `VoiceImeService`, so it can
be replaced with a bundled open-source model (sherpa-onnx + Whisper) without
touching the keyboard UI. That is the next milestone — see Roadmap.

## Build

Requirements: JDK 17 and the Android SDK (platform 34, build-tools 34.0.0).

```bash
gradle assembleDebug
```

The APK lands at `app/build/outputs/apk/debug/app-debug.apk`.

Or let CI build it: push to `main` and download the `freeflow-debug-apk`
artifact from the Actions tab.

## Install and set up

1. Install the APK (allow "install unknown apps" for your browser or file
   manager if prompted).
2. Open FreeFlow and tap **Allow microphone**.
3. Tap **Open keyboard settings**, turn on **FreeFlow Voice Keyboard**.
4. Tap **Choose keyboard** and pick FreeFlow.
5. Open any app, tap a text field, and tap the mic.

## Project layout

```
app/src/main/java/com/freeflow/voiceime/
  VoiceImeService.kt   the keyboard: mic, recognition, text insertion, QWERTY
  MainActivity.kt      onboarding and permission/IME status checks
  SettingsActivity.kt  language and behaviour settings
  Prefs.kt             settings storage
app/src/main/res/xml/method.xml   IME declaration and language subtypes
```

## Roadmap

- [ ] Bundle a small open-source model (sherpa-onnx + Whisper tiny int8) so
      dictation works with no system speech service.
- [ ] Optional download of a larger Whisper model for better Telugu/Tenglish
      accuracy.
- [ ] Telugu-script to Latin transliteration, so Telugu speech comes out as
      "ela unnav" rather than ఎలా ఉన్నావ్.
- [ ] Punctuation commands ("comma", "full stop", "new line").

## Licence

MIT for this app's code. Bundled models keep their own licences (Whisper
weights are MIT; sherpa-onnx is Apache-2.0).
