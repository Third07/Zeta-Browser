# Zeta Browser

A lightweight, touch-friendly Android browser project targeting Android 4.4.4 (API 19), with a focus on improved website compatibility on legacy devices.

## Compatibility strategy

The project will evaluate an embeddable legacy browser engine before choosing the app architecture. Android 4.4's stock WebView is based on an obsolete Chromium version and cannot be upgraded independently on this OS. A newer interface around the stock WebView alone will not make modern websites compatible.

## Goals

- Android 4.4.4 / API 19 support
- Touch-friendly navigation and reliable click/tap handling
- Tabs, bookmarks, history, downloads, and desktop/mobile user-agent controls
- JavaScript enabled by default, with site-level controls
- GitHub Actions build producing a debug APK

## Important limitation

No engine that can run on Android 4.4 can guarantee compatibility with every current website. The project will document engine limitations and avoid claiming universal compatibility.

## Status

Initial project setup. Browser engine selection and build pipeline are next.
