# TAKER OTP Pro v5.1

Clean from-scratch rebuild of TAKER OTP Pro (package `com.unlimitade.sumonarif`,
versionCode 27, versionName 5.1). Built from source with plain `javac` + `d8` +
`aapt2` — no Gradle, no ad SDKs, no Firebase, no Unity. About 50 KB.

v5.1 fixes the v5.0 server-reachability bug: the DNS-over-HTTPS fallback
retry now wraps the request execution (DNS resolves at connect time, so the
old retry around `open()` never fired).

Organized like the old DGD/XWD apps: a live number card with OTP pending →
arrived status, tabbed sessions, manual Facebook signup in a WebView tab,
temp-mail providers, floating WebView windows, proxy + TOTP tools. Every
number/code shown comes from a fresh API response — no stale data, no dead
buttons, no fill-in fields. No auto account-creation bot, no auto-fill/click,
no automatic OTP entry (display/copy only).

## Build locally

```bash
TAKER_API_KEY_OBF='<obfuscated key>' bash build.sh
# produces an UNSIGNED aligned APK; sign it yourself afterwards
```

The takersms API key reaches the build **only** via the `TAKER_API_KEY_OBF`
environment variable (XOR + Base64 obfuscated, same scheme as the 4.x builds).
It is **never** committed to this repo — the source tree keeps the
`__TAKER_API_KEY_OBF__` placeholder. CI gets it as a GitHub Secret.

## Emulator test (CI)

`.github/workflows/v5-emulator-test.yml` — manual run only
(Actions → v5-emulator-test → Run workflow). It:

1. Probes for `/dev/kvm` and **fails loudly** if hardware acceleration is
   absent (never silently falls back to software emulation).
2. Builds v5.1 from source with the key from the `TAKER_API_KEY_OBF` secret.
3. Debug-signs the APK with a throwaway key generated inside the job.
4. Boots a hardware-accelerated Android emulator (API 33, x86_64, Pixel 6),
   installs the APK, launches the app, screenshots the main screen, dumps the
   UI hierarchy and logcat, and uploads them as artifacts (kept even on failure).

What CI proves: the app installs, launches without a splash hang or crash,
and the main screen renders. What it **cannot** prove: the takersms numbers
flow on the user's phone/carrier (the runner's DNS resolves the site fine —
only a real phone test proves the keyed generate/check-otp flow and the
DNS-over-HTTPS fallback).

CI never taps "Get Number" — that would generate a real number on the live
account. The signed release APK is never uploaded as a public artifact.
