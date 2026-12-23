package com.third07.zetabrowser;

import org.mozilla.geckoview.GeckoSession;

/**
 * One browser tab. The engine session is only created when needed and may be
 * dropped to save memory; url and state are enough to bring the page back.
 */
final class Tab {
    final boolean isPrivate;
    GeckoSession session;
    GeckoSession.SessionState state;
    String url = "";
    String title = "";
    boolean showStart = true;
    boolean desktop;
    boolean canGoBack, canGoForward;
    boolean loading, secure, failed;
    boolean openedByPage;
    int progress;
    long lastUsed, lastCrash;

    Tab(boolean isPrivate) { this.isPrivate = isPrivate; }

    String label() {
        if (showStart) return "New tab";
        return title.isEmpty() ? url : title;
    }
}
