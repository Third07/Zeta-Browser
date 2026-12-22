# Zeta Browser implementation plan

## Target device
- Android 4.4.4 (API 19), including the Sharp SH-01G.
- Java-based Android application.

## Engine decision gate

Do not assume the platform WebView is sufficient. Android 4.4's built-in WebView is based on Chromium 30 (Chromium 33 on Android 4.4.3+), and its JavaScript/CSS support is far behind current browsers.

Evaluate an engine that genuinely runs on API 19:
1. GeckoView / Firefox engine releases with verified API 19 support and obtainable, reproducible Android artifacts.
2. Crosswalk (legacy Chromium 53 runtime) as a fallback if Gecko integration is not feasible.
3. Platform WebView only as a lightweight fallback, not the main compatibility claim.

Any candidate must be checked for minSdk, ABI support (especially ARMv7), TLS/certificate behavior, APK size, licensing, security status, and whether current HTTPS sites can load.

## Milestones
1. Verify engine/API/ABI feasibility.
2. Create app shell and navigation UI.
3. Integrate selected engine and test touch/click behavior.
4. Add tabs, downloads, bookmarks, history, and user-agent controls.
5. Add GitHub Actions APK build and test on the SH-01G.

## Acceptance tests
- Buttons and links respond to taps on representative sites.
- Login fields and forms accept input.
- Downloads can be saved and opened.
- Back/forward/refresh and tab switching work.
- No claim of universal compatibility; document unsupported modern web features.
