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

Version 0.2.0, built on GeckoView 118 for 32-bit ARM (the SH-01G).

- Tabs and private tabs, restored after the app is closed; at most 3 pages stay loaded to save memory
- Bookmarks, history, downloads, find in page, desktop site, share
- Choice of search engine and tracker blocking
- Page dialogs, drop-down lists, date and file pickers, full-screen video

GeckoView 118 no longer receives security fixes. Avoid using this browser for banking or important accounts.
