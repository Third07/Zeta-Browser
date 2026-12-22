package com.third07.zetabrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.os.Bundle;
import android.os.Environment;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.webkit.URLUtil;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebResponse;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final String HOME = "https://www.google.com/";
    private static final String PREFS = "zeta_browser";
    private static final String HISTORY = "history";
    private static final String BOOKMARKS = "bookmarks";

    private GeckoView browser;
    private GeckoRuntime runtime;
    private EditText address;
    private ProgressBar progress;
    private Button back, forward, refresh, tabsButton;
    private final ArrayList<BrowserTab> tabs = new ArrayList<>();
    private BrowserTab activeTab;
    private SharedPreferences prefs;
    private boolean adProtection = true;

    private static class BrowserTab {
        GeckoSession session;
        String url = HOME;
        String title = "New tab";
        boolean privateMode;
        boolean canGoBack;
        boolean canGoForward;
        BrowserTab(GeckoSession s, boolean p) { session = s; privateMode = p; }
        String label() { return (privateMode ? "Incognito · " : "") + title; }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Color.rgb(18, 20, 25));
            getWindow().setNavigationBarColor(Color.rgb(18, 20, 25));
        }
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        adProtection = prefs.getBoolean("ad_protection", true);
        buildInterface();
        runtime = GeckoRuntime.create(getApplicationContext(), runtimeSettings());
        createTab(false, HOME);
    }

    // Android 4.4 GPU drivers can draw text as solid blocks with GeckoView's
    // hardware renderer (Mozilla bug 1716151), so use software rendering there.
    // GeckoView 118 ignores its YAML config file below Android 5, so the
    // setting goes into a user.js inside our own profile folder instead.
    private GeckoRuntimeSettings runtimeSettings() {
        GeckoRuntimeSettings.Builder builder = new GeckoRuntimeSettings.Builder();
        if (android.os.Build.VERSION.SDK_INT < 21) {
            File profile = new File(getFilesDir(), "gecko-profile");
            profile.mkdirs();
            try (FileOutputStream out = new FileOutputStream(new File(profile, "user.js"))) {
                out.write("user_pref(\"gfx.webrender.software\", true);\n".getBytes("UTF-8"));
                builder.arguments(new String[]{"-profile", profile.getAbsolutePath()});
            } catch (IOException e) {
                android.util.Log.e("ZetaBrowser", "Could not write rendering settings", e);
            }
        }
        return builder.build();
    }

    private int dp(float value) {
        return (int)(value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView textButton(String label) {
        TextView v = new TextView(this);
        v.setText(label); v.setTextColor(Color.WHITE); v.setTextSize(18);
        v.setGravity(Gravity.CENTER); v.setBackgroundColor(Color.rgb(34, 38, 46));
        return v;
    }

    private void buildInterface() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(18, 20, 25));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(7), dp(8), dp(7));
        address = new EditText(this);
        address.setSingleLine(true); address.setTextSize(14);
        address.setHint("Search or enter website");
        address.setHintTextColor(Color.LTGRAY); address.setTextColor(Color.WHITE);
        address.setPadding(dp(12), 0, dp(8), 0);
        address.setBackgroundColor(Color.rgb(40, 44, 52));
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        bar.addView(address, new LinearLayout.LayoutParams(0, dp(44), 1));
        TextView go = textButton("GO"); go.setTextSize(14);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dp(48), dp(44));
        gp.leftMargin = dp(6); bar.addView(go, gp);
        go.setOnClickListener(v -> submitAddress());
        address.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                submitAddress(); return true;
            }
            return false;
        });
        root.addView(bar);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100); progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(2)));

        browser = new GeckoView(this);
        root.addView(browser, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER); nav.setPadding(dp(5), dp(5), dp(5), dp(5));
        back = navButton(nav, "‹"); forward = navButton(nav, "›");
        refresh = navButton(nav, "↻"); tabsButton = navButton(nav, "1");
        navButton(nav, "•••").setOnClickListener(v -> showMenu());
        root.addView(nav, new LinearLayout.LayoutParams(-1, dp(52)));
        setContentView(root);
    }

    private Button navButton(LinearLayout parent, String label) {
        Button b = new Button(this);
        b.setText(label); b.setTextSize(19); b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1);
        p.setMargins(dp(3), 0, dp(3), 0); parent.addView(b, p);
        b.setOnClickListener(v -> {
            if (b == back && activeTab != null) activeTab.session.goBack();
            else if (b == forward && activeTab != null) activeTab.session.goForward();
            else if (b == refresh && activeTab != null) activeTab.session.reload();
            else if (b == tabsButton) showTabs();
        });
        return b;
    }

    private GeckoSession newSession(boolean privateMode) {
        GeckoSession session = new GeckoSession(
                new org.mozilla.geckoview.GeckoSessionSettings.Builder()
                        .userAgentMode(org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                        .viewportMode(org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
                        .displayMode(org.mozilla.geckoview.GeckoSessionSettings.DISPLAY_MODE_BROWSER)
                        .usePrivateMode(privateMode)
                        .useTrackingProtection(adProtection)
                        .build());
        session.open(runtime);
        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override public void onCanGoBack(GeckoSession s, boolean value) {
                BrowserTab t = findTab(s); if (t != null) t.canGoBack = value;
                if (s == activeSession()) runOnUiThread(() -> back.setEnabled(value));
            }
            @Override public void onCanGoForward(GeckoSession s, boolean value) {
                BrowserTab t = findTab(s); if (t != null) t.canGoForward = value;
                if (s == activeSession()) runOnUiThread(() -> forward.setEnabled(value));
            }
            @Override public void onLocationChange(GeckoSession s, String url,
                    List<GeckoSession.PermissionDelegate.ContentPermission> perms) {
                runOnUiThread(() -> {
                    BrowserTab tab = findTab(s);
                    if (tab == null) return;
                    tab.url = url;
                    if (tab == activeTab) {
                        if (!address.hasFocus()) address.setText(url);
                        back.setEnabled(tab.canGoBack); forward.setEnabled(tab.canGoForward);
                    }
                    if (!tab.privateMode && url != null && url.startsWith("http")) saveHistory(url);
                });
            }
        });
        session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override public void onPageStart(GeckoSession s, String url) {
                if (s == activeSession()) runOnUiThread(() -> progress.setVisibility(View.VISIBLE));
            }
            @Override public void onProgressChange(GeckoSession s, int value) {
                if (s == activeSession()) runOnUiThread(() -> {
                    progress.setProgress(value);
                    progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
                });
            }
            @Override public void onPageStop(GeckoSession s, boolean success) {
                if (s == activeSession()) runOnUiThread(() -> progress.setVisibility(View.GONE));
            }
        });
        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override public void onTitleChange(GeckoSession s, String title) {
                BrowserTab tab = findTab(s);
                if (tab != null && title != null && !title.trim().isEmpty()) tab.title = title;
                runOnUiThread(() -> updateTabCount());
            }
            @Override public void onExternalResponse(GeckoSession s, WebResponse response) {
                runOnUiThread(() -> startDownload(response.uri));
            }
            @Override public void onContextMenu(GeckoSession s, int x, int y,
                    GeckoSession.ContentDelegate.ContextElement element) {
                runOnUiThread(() -> showContextMenu(element.linkUri, element.srcUri));
            }
        });
        return session;
    }

    private GeckoSession activeSession() { return activeTab == null ? null : activeTab.session; }
    private BrowserTab findTab(GeckoSession s) {
        for (BrowserTab t : tabs) if (t.session == s) return t;
        return null;
    }

    private void createTab(boolean privateMode, String url) {
        BrowserTab tab = new BrowserTab(newSession(privateMode), privateMode);
        tabs.add(tab);
        switchTab(tab);
        if (url != null) tab.session.loadUri(url);
    }

    private void switchTab(BrowserTab tab) {
        if (activeTab != null && browser != null) browser.releaseSession();
        activeTab = tab;
        browser.setSession(tab.session);
        address.setText(tab.url == null ? "" : tab.url);
        tabsButton.setText(String.valueOf(tabs.size()));
        back.setEnabled(tab.canGoBack);
        forward.setEnabled(tab.canGoForward);
        progress.setVisibility(View.GONE);
    }

    private void closeTab(BrowserTab tab) {
        int index = tabs.indexOf(tab);
        if (index < 0) return;
        if (tabs.size() == 1) {
            tab.session.close(); tabs.remove(tab);
            createTab(false, HOME);
            return;
        }
        boolean wasActive = tab == activeTab;
        if (wasActive) browser.releaseSession();
        tab.session.close(); tabs.remove(tab);
        if (wasActive) switchTab(tabs.get(Math.max(0, index - 1)));
        updateTabCount();
    }

    private void updateTabCount() {
        if (tabsButton != null) tabsButton.setText(String.valueOf(tabs.size()));
    }

    private void submitAddress() {
        String value = address.getText().toString().trim();
        if (value.isEmpty() || activeTab == null) return;
        hideKeyboard();
        if (value.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) load(value);
        else if (value.matches("(?i)^[^\\s]+\\.[^\\s]+$")) load("https://" + value);
        else {
            try { load("https://www.google.com/search?q=" + URLEncoder.encode(value, "UTF-8")); }
            catch (Exception e) { load(HOME); }
        }
    }

    private void load(String url) {
        if (activeTab != null) { activeTab.url = url; activeTab.session.loadUri(url); }
    }

    private void hideKeyboard() {
        try {
            ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(address.getWindowToken(), 0);
            address.clearFocus();
        } catch (Exception ignored) {}
    }

    private void showTabs() {
        if (tabs.isEmpty()) { createTab(false, HOME); return; }
        String[] labels = new String[tabs.size() + 1];
        for (int i = 0; i < tabs.size(); i++) labels[i] = tabs.get(i).label() +
                (tabs.get(i) == activeTab ? "  ✓" : "");
        labels[tabs.size()] = "+ New tab";
        new AlertDialog.Builder(this).setTitle("Open tabs (" + tabs.size() + ")")
                .setItems(labels, (d, which) -> {
                    if (which == tabs.size()) createTab(false, HOME);
                    else {
                        BrowserTab chosen = tabs.get(which);
                        new AlertDialog.Builder(this).setTitle(chosen.label())
                                .setItems(new String[]{"Switch to tab", "Close tab"}, (dd, action) -> {
                                    if (action == 0) switchTab(chosen); else { closeTab(chosen); showTabs(); }
                                }).show();
                    }
                }).setNegativeButton("Incognito tab", (d, w) -> createTab(true, HOME))
                .setNeutralButton("Done", null).show();
    }

    private void showMenu() {
        String[] items = {"Home", "Reload", "New tab", "New incognito tab",
                "History", "Bookmarks", "Add bookmark", "Downloads",
                "Ad & tracker protection: " + (adProtection ? "ON" : "OFF"),
                "Share page", "Find in page", "Clear browsing data"};
        new AlertDialog.Builder(this).setItems(items, (d, which) -> {
            switch (which) {
                case 0: load(HOME); break;
                case 1: if (activeTab != null) activeTab.session.reload(); break;
                case 2: createTab(false, HOME); break;
                case 3: createTab(true, HOME); break;
                case 4: showSavedList(HISTORY, "History"); break;
                case 5: showSavedList(BOOKMARKS, "Bookmarks"); break;
                case 6: addBookmark(); break;
                case 7: showDownloads(); break;
                case 8: toggleProtection(); break;
                case 9: sharePage(); break;
                case 10: findInPage(); break;
                case 11: clearData(); break;
            }
        }).show();
    }

    private void toggleProtection() {
        adProtection = !adProtection;
        prefs.edit().putBoolean("ad_protection", adProtection).apply();
        Toast.makeText(this, adProtection ?
                "Tracking protection enabled for new tabs" :
                "Tracking protection disabled for new tabs", Toast.LENGTH_LONG).show();

    }

    private void saveHistory(String url) {
        Set<String> set = new HashSet<>(prefs.getStringSet(HISTORY, new HashSet<String>()));
        set.remove(url); set.add(url);
        while (set.size() > 300) set.remove(set.iterator().next());
        prefs.edit().putStringSet(HISTORY, set).apply();
    }

    private void addBookmark() {
        if (activeTab == null || activeTab.url == null) return;
        Set<String> set = new HashSet<>(prefs.getStringSet(BOOKMARKS, new HashSet<String>()));
        set.add(activeTab.url); prefs.edit().putStringSet(BOOKMARKS, set).apply();
        Toast.makeText(this, "Bookmark saved", Toast.LENGTH_SHORT).show();
    }

    private void showSavedList(String key, String title) {
        Set<String> set = prefs.getStringSet(key, new HashSet<String>());
        ArrayList<String> list = new ArrayList<>(set);
        java.util.Collections.sort(list, java.util.Collections.reverseOrder());
        if (list.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(title).setMessage("Nothing here yet.")
                    .setPositiveButton("OK", null).show(); return;
        }
        String[] entries = list.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle(title).setItems(entries, (d, which) -> load(entries[which]))
                .setNeutralButton("Clear", (d, w) -> {
                    prefs.edit().remove(key).apply();
                    Toast.makeText(this, title + " cleared", Toast.LENGTH_SHORT).show();
                }).setNegativeButton("Close", null).show();
    }

    private void startDownload(String url) {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            Toast.makeText(this, "This download type is not supported yet.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            String filename = URLUtil.guessFileName(url, null, null);
            request.setTitle(filename);
            request.setDescription("Downloading with Zeta Browser");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
            DownloadManager manager = (DownloadManager)getSystemService(DOWNLOAD_SERVICE);
            manager.enqueue(request);
            Toast.makeText(this, "Download started: " + filename, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Unable to start download: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showDownloads() {
        try {
            Intent intent = new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Downloads are stored in the Downloads folder.", Toast.LENGTH_LONG).show();
        }
    }

    private void showContextMenu(String link, String image) {
        final String target = link != null ? link : image;
        if (target == null) return;
        String[] actions = {"Open link", "Open in new tab", "Download link"};
        new AlertDialog.Builder(this).setItems(actions, (d, which) -> {
            if (which == 0) load(target);
            else if (which == 1) createTab(false, target);
            else startDownload(target);
        }).show();
    }

    private void sharePage() {
        if (activeTab == null) return;
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain"); share.putExtra(Intent.EXTRA_TEXT, activeTab.url);
        startActivity(Intent.createChooser(share, "Share page"));
    }

    private void findInPage() {
        if (activeTab == null) return;
        EditText query = new EditText(this); query.setSingleLine(true);
        query.setHint("Find text");
        new AlertDialog.Builder(this).setTitle("Find in page").setView(query)
                .setPositiveButton("Find", (d, w) ->
                        activeTab.session.getFinder().find(query.getText().toString(), 0))
                .setNegativeButton("Close", null).show();
    }

    private void clearData() {
        new AlertDialog.Builder(this).setTitle("Clear browsing data")
                .setMessage("Clear saved history and bookmarks? This does not clear website cookies or downloads.")
                .setPositiveButton("Clear", (d, w) -> {
                    prefs.edit().remove(HISTORY).remove(BOOKMARKS).apply();
                    Toast.makeText(this, "History and bookmarks cleared", Toast.LENGTH_SHORT).show();
                }).setNegativeButton("Cancel", null).show();
    }

    @Override public void onBackPressed() {
        if (activeTab != null && activeTab.canGoBack) activeTab.session.goBack();
        else if (tabs.size() > 1) closeTab(activeTab);
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (browser != null) browser.releaseSession();
        for (BrowserTab tab : tabs) {
            try { tab.session.close(); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }
}
