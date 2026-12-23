package com.third07.zetabrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.GeckoWebExecutor;
import org.mozilla.geckoview.StorageController;
import org.mozilla.geckoview.WebRequest;
import org.mozilla.geckoview.WebRequestError;
import org.mozilla.geckoview.WebResponse;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    /** How many pages stay loaded at once; older tabs reload when reopened. */
    private static final int MAX_LOADED_TABS = 3;

    private static final String[][] SEARCH_ENGINES = {
            {"Google", "https://www.google.com/search?q="},
            {"DuckDuckGo", "https://duckduckgo.com/?q="},
            {"Bing", "https://www.bing.com/search?q="},
    };

    // The engine can only be created once per process, even if the screen is recreated.
    private static GeckoRuntime runtime;

    private final ArrayList<Tab> tabs = new ArrayList<>();
    private Tab active;
    private Store store;
    private Prompts prompts;

    private GeckoView browser;
    private FrameLayout root;
    private LinearLayout topBar, bottomBar, findBar, startPage, startLinks;
    private View panel;
    private EditText address, findQuery;
    private TextView findCount, startTitle;
    private ProgressBar progress;
    private ImageView back, forward, reload, tabsButton;
    private Ui.Icon tabsIcon;
    private boolean fullScreen, visible;

    // ---------------------------------------------------------------- lifecycle

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        prompts = new Prompts(this);
        if (runtime == null) {
            runtime = GeckoRuntime.create(getApplicationContext(), runtimeSettings());
            delete(new File(getCacheDir(), "uploads"));
        }
        buildInterface();

        tabs.addAll(store.loadTabs());
        String link = linkFrom(getIntent());
        if (link != null && saved == null) openTab(link, false);
        else if (tabs.isEmpty()) newTab(false);
        else switchTo(tabs.get(Math.max(0, Math.min(store.activeTabIndex(), tabs.size() - 1))));
    }

    private GeckoRuntimeSettings runtimeSettings() {
        GeckoRuntimeSettings.Builder builder = new GeckoRuntimeSettings.Builder()
                .consoleOutput(false);
        // GeckoView 118 ignores its config file below Android 5, so settings for
        // KitKat go into a user.js inside our own profile folder.
        if (android.os.Build.VERSION.SDK_INT < 21) {
            File profile = new File(getFilesDir(), "gecko-profile");
            profile.mkdirs();
            String settings =
                    // GPU drawing shows text as solid blocks here (Mozilla bug 1716151).
                    "user_pref(\"gfx.webrender.software\", true);\n"
                    // Keep memory use down on 2 GB phones.
                    + "user_pref(\"browser.cache.memory.capacity\", 16384);\n"
                    + "user_pref(\"browser.sessionhistory.max_total_viewers\", 0);\n";
            try (FileOutputStream out = new FileOutputStream(new File(profile, "user.js"))) {
                out.write(settings.getBytes("UTF-8"));
                builder.arguments(new String[]{"-profile", profile.getAbsolutePath()});
            } catch (IOException e) {
                android.util.Log.e("ZetaBrowser", "Could not write engine settings", e);
            }
        }
        return builder.build();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String link = linkFrom(intent);
        if (link != null) {
            closePanel();
            openTab(link, false);
        }
    }

    private static String linkFrom(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())
                || intent.getData() == null) return null;
        String scheme = intent.getData().getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)
                ? intent.getDataString() : null;
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if (active != null && !active.showStart && active.session == null) {
            attach();
            refresh();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (active != null && active.session != null) active.session.setActive(true);
    }

    @Override protected void onStop() {
        visible = false;
        store.saveTabs(tabs, active);
        if (active != null && active.session != null) active.session.setActive(false);
        super.onStop();
    }

    @Override protected void onDestroy() {
        browser.releaseSession();
        for (Tab t : tabs) unload(t);
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                || level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            for (Tab t : tabs) if (t != active) unload(t);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request == Prompts.FILE_REQUEST) prompts.onFileResult(result, data);
    }

    @Override public void onBackPressed() {
        if (fullScreen && active.session != null) active.session.exitFullScreen();
        else if (panel != null) closePanel();
        else if (findBar.getVisibility() == View.VISIBLE) closeFind();
        else if (address.hasFocus()) stopEditing();
        else if (canGoBack()) goBack();
        else if (active.openedByPage && tabs.size() > 1) closeTab(active);
        else moveTaskToBack(true);
    }

    // ---------------------------------------------------------------- interface

    private int dp(float v) { return Ui.dp(this, v); }

    private void buildInterface() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        root.setFocusableInTouchMode(true);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));

        topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        LinearLayout field = new LinearLayout(this);
        field.setBackgroundDrawable(Ui.rounded(this, Ui.FIELD, 22));
        field.setGravity(Gravity.CENTER_VERTICAL);
        address = new EditText(this);
        address.setSingleLine(true);
        address.setTextSize(15);
        address.setHint("Search or type address");
        address.setHintTextColor(Ui.MUTED);
        address.setTextColor(Ui.TEXT);
        address.setBackgroundDrawable(null);
        address.setSelectAllOnFocus(true);
        address.setPadding(dp(14), 0, dp(4), 0);
        address.setCompoundDrawablePadding(dp(6));
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        address.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_GO && (event == null
                    || event.getAction() != KeyEvent.ACTION_DOWN)) return false;
            String value = address.getText().toString().trim();
            stopEditing();
            if (!value.isEmpty()) load(toUrl(value));
            return true;
        });
        address.setOnFocusChangeListener((v, focused) -> {
            if (!focused) {
                showAddress();
                return;
            }
            address.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null);
            address.setText(active.showStart ? "" : active.url);
            address.post(address::selectAll);
        });
        field.addView(address, new LinearLayout.LayoutParams(0, dp(44), 1));
        reload = Ui.iconButton(this, Ui.RELOAD, "Reload");
        reload.setOnClickListener(v -> reloadOrStop());
        field.addView(reload, new LinearLayout.LayoutParams(dp(44), dp(44)));
        topBar.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        column.addView(topBar);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressDrawable(new android.graphics.drawable.ClipDrawable(
                new ColorDrawable(Ui.ACCENT), Gravity.LEFT,
                android.graphics.drawable.ClipDrawable.HORIZONTAL));
        column.addView(progress, new LinearLayout.LayoutParams(-1, dp(2)));

        buildFindBar(column);

        FrameLayout page = new FrameLayout(this);
        browser = new GeckoView(this);
        browser.coverUntilFirstPaint(Color.WHITE);
        page.addView(browser, new FrameLayout.LayoutParams(-1, -1));
        buildStartPage(page);
        column.addView(page, new LinearLayout.LayoutParams(-1, 0, 1));

        bottomBar = new LinearLayout(this);
        bottomBar.setBackgroundColor(Ui.SURFACE);
        back = barButton(Ui.BACK, "Back", v -> goBack());
        forward = barButton(Ui.FORWARD, "Forward", v -> goForward());
        barButton(Ui.HOME, "Home", v -> goHome());
        tabsButton = barButton(Ui.TABS, "Tabs", v -> showTabs());
        tabsIcon = new Ui.Icon(this, Ui.TABS, Ui.TEXT);
        tabsButton.setImageDrawable(tabsIcon);
        barButton(Ui.MENU, "Menu", v -> showMenu());
        column.addView(bottomBar, new LinearLayout.LayoutParams(-1, dp(50)));
        setContentView(root);
    }

    private ImageView barButton(int icon, String description, View.OnClickListener click) {
        ImageView b = Ui.iconButton(this, icon, description);
        b.setOnClickListener(v -> {
            stopEditing();
            click.onClick(v);
        });
        bottomBar.addView(b, new LinearLayout.LayoutParams(0, -1, 1));
        return b;
    }

    private void buildStartPage(FrameLayout page) {
        startPage = new LinearLayout(this);
        startPage.setOrientation(LinearLayout.VERTICAL);
        startPage.setBackgroundColor(Ui.BG);
        startPage.setClickable(true);
        startTitle = Ui.text(this, "", 30, Ui.TEXT);
        startTitle.setGravity(Gravity.CENTER);
        startTitle.setPadding(dp(16), dp(36), dp(16), dp(20));
        startPage.addView(startTitle);
        TextView search = Ui.text(this, "Search or type address", 16, Ui.MUTED);
        search.setBackgroundDrawable(Ui.rounded(this, Ui.FIELD, 26));
        search.setPadding(dp(20), dp(14), dp(20), dp(14));
        search.setOnClickListener(v -> {
            address.requestFocus();
            ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
                    .showSoftInput(address, 0);
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(20), 0, dp(20), dp(20));
        startPage.addView(search, sp);
        startLinks = new LinearLayout(this);
        startLinks.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(startLinks);
        startPage.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(startPage, new FrameLayout.LayoutParams(-1, -1));
    }

    private void refreshStartPage() {
        startTitle.setText(active.isPrivate ? "Private tab" : "Zeta");
        startPage.setBackgroundColor(active.isPrivate ? Color.rgb(36, 24, 52) : Ui.BG);
        startLinks.removeAllViews();
        List<Store.Page> marks = store.list(Store.BOOKMARKS);
        startLinks.addView(note(marks.isEmpty()
                ? "Bookmarks you add from the menu appear here." : "Bookmarks"));
        for (int i = 0; i < Math.min(8, marks.size()); i++) {
            Store.Page p = marks.get(i);
            View row = Ui.row(this, p.title.isEmpty() ? p.url : p.title, p.url);
            row.setOnClickListener(v -> load(p.url));
            startLinks.addView(row);
        }
    }

    private TextView note(String value) {
        TextView v = Ui.text(this, value, 13, Ui.MUTED);
        v.setPadding(dp(16), dp(8), dp(16), dp(8));
        return v;
    }

    /** Brings every bar and button in line with the current tab. */
    private void refresh() {
        boolean start = active.showStart;
        startPage.setVisibility(start ? View.VISIBLE : View.GONE);
        topBar.setBackgroundColor(active.isPrivate ? Ui.PRIVATE : Ui.SURFACE);
        enable(back, canGoBack());
        enable(forward, canGoForward());
        enable(reload, !start);
        reload.setImageDrawable(new Ui.Icon(this, active.loading && !start
                ? Ui.STOP : Ui.RELOAD, Ui.TEXT));
        tabsIcon.setLabel(tabs.size() > 99 ? "99" : String.valueOf(tabs.size()));
        progress.setProgress(active.progress);
        progress.setVisibility(active.loading && !start ? View.VISIBLE : View.INVISIBLE);
        showAddress();
    }

    private static void enable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1f : 0.35f);
    }

    /** Shows just the site name; the focus listener shows the full address for editing. */
    private void showAddress() {
        // Do not overwrite what the user is typing.
        if (address.hasFocus()) return;
        String full = active == null || active.showStart ? "" : active.url;
        String shown = full;
        if (full.startsWith("http")) {
            String host = Uri.parse(full).getHost();
            if (host != null) shown = host.startsWith("www.") ? host.substring(4) : host;
        }
        boolean lock = active != null && active.secure && full.startsWith("https:");
        address.setCompoundDrawablesWithIntrinsicBounds(
                lock ? new Ui.Icon(this, Ui.LOCK, Ui.MUTED) : null, null, null, null);
        address.setText(shown);
    }

    private void stopEditing() {
        if (!address.hasFocus()) return;
        ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(address.getWindowToken(), 0);
        address.clearFocus();
    }

    // ---------------------------------------------------------------- navigation

    private String toUrl(String input) {
        if (input.matches("(?i)^(https?|file)://.+") || input.startsWith("about:")) return input;
        if (!input.contains(" ") && (input.contains(".") || input.startsWith("localhost"))) {
            return "https://" + input;
        }
        int engine = store.prefs.getInt("search_engine", 0);
        try {
            return SEARCH_ENGINES[engine][1] + URLEncoder.encode(input, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    private void load(String url) {
        closePanel();
        active.url = url;
        active.title = "";
        active.showStart = false;
        active.failed = false;
        if (active.session == null) {
            active.state = null;
            attach();
        } else {
            attach();
            active.session.loadUri(url);
        }
        refresh();
    }

    private boolean canGoBack() {
        // From the home screen, Back returns to the page you left.
        if (active.showStart) return !active.url.isEmpty();
        return active.canGoBack;
    }

    private boolean canGoForward() {
        return !active.showStart && active.canGoForward;
    }

    private void goBack() {
        if (active.showStart && !active.url.isEmpty()) {
            active.showStart = false;
            attach();
            refresh();
        } else if (active.session != null && active.canGoBack) active.session.goBack();
    }

    private void goForward() {
        if (active.session != null) active.session.goForward();
    }

    private void goHome() {
        closeFind();
        active.showStart = true;
        refreshStartPage();
        refresh();
    }

    private void reloadOrStop() {
        stopEditing();
        if (active.session == null) return;
        if (active.loading) active.session.stop();
        else if (active.failed) load(active.url);
        else active.session.reload();
    }

    // ---------------------------------------------------------------- tabs

    private void newTab(boolean isPrivate) {
        Tab t = new Tab(isPrivate);
        tabs.add(t);
        switchTo(t);
    }

    private void openTab(String url, boolean isPrivate) {
        newTab(isPrivate);
        load(url);
    }

    private void switchTo(Tab tab) {
        stopEditing();
        closeFind();
        closePanel();
        if (fullScreen) {
            if (active != null && active.session != null) active.session.exitFullScreen();
            setFullScreen(false);
        }
        detach();
        active = tab;
        tab.lastUsed = SystemClock.elapsedRealtime();
        if (tab.showStart) refreshStartPage();
        else attach();
        refresh();
    }

    private void detach() {
        if (active == null) return;
        if (active.session != null) active.session.setActive(false);
        browser.releaseSession();
    }

    /** Shows the active tab's page, loading or restoring it first if needed. */
    private void attach() {
        if (active.session == null) {
            GeckoSession session = createSession(active);
            session.open(runtime);
            if (active.state != null && !active.state.isEmpty()) session.restoreState(active.state);
            else if (!active.url.isEmpty()) session.loadUri(active.url);
        }
        if (browser.getSession() != active.session) {
            browser.releaseSession();
            browser.setSession(active.session);
        }
        active.session.setActive(true);
        trimTabs();
    }

    /** Drops the least recently used pages so 2 GB phones do not run out of memory. */
    private void trimTabs() {
        while (true) {
            int loaded = 0;
            Tab oldest = null;
            for (Tab t : tabs) {
                if (t.session == null) continue;
                loaded++;
                if (t != active && (oldest == null || t.lastUsed < oldest.lastUsed)) oldest = t;
            }
            if (loaded <= MAX_LOADED_TABS || oldest == null) return;
            unload(oldest);
        }
    }

    private void unload(Tab t) {
        if (t.session == null) return;
        GeckoSession s = t.session;
        t.session = null;
        t.loading = false;
        t.canGoBack = t.state != null && t.canGoBack;
        s.close();
    }

    private void closeTab(Tab tab) {
        int index = tabs.indexOf(tab);
        if (index < 0) return;
        boolean wasActive = tab == active;
        if (wasActive) {
            detach();
            active = null;
        }
        unload(tab);
        tabs.remove(index);
        if (tabs.isEmpty()) newTab(false);
        else if (wasActive) switchTo(tabs.get(Math.max(0, index - 1)));
        else refresh();
    }

    /** Android killed or the engine crashed the page's process: load it again. */
    private void recover(Tab tab) {
        if (tab.session == null) return;
        boolean repeated = tab.lastCrash != 0
                && SystemClock.elapsedRealtime() - tab.lastCrash < 15000;
        tab.lastCrash = SystemClock.elapsedRealtime();
        if (tab == active) browser.releaseSession();
        unload(tab);
        if (tab != active || !visible) return;
        if (repeated) {
            tab.showStart = true;
            refreshStartPage();
            toast("This page keeps closing. It may be too heavy for this phone.");
        } else if (!tab.showStart) attach();
        refresh();
    }

    // ---------------------------------------------------------------- engine callbacks

    private GeckoSession createSession(final Tab tab) {
        GeckoSession session = new GeckoSession(new GeckoSessionSettings.Builder()
                .usePrivateMode(tab.isPrivate)
                .useTrackingProtection(store.prefs.getBoolean("ad_protection", true))
                .userAgentMode(tab.desktop ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                        : GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                .viewportMode(tab.desktop ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                        : GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
                .build());
        tab.session = session;
        session.setPromptDelegate(prompts);

        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override public void onCanGoBack(GeckoSession s, boolean value) {
                tab.canGoBack = value;
                if (tab == active) refresh();
            }

            @Override public void onCanGoForward(GeckoSession s, boolean value) {
                tab.canGoForward = value;
                if (tab == active) refresh();
            }

            @Override public void onLocationChange(GeckoSession s, String url,
                    List<GeckoSession.PermissionDelegate.ContentPermission> perms) {
                // Keep the real address when showing our error page or a blank page.
                if (url == null || url.startsWith("data:") || url.equals("about:blank")) return;
                tab.url = url;
                tab.failed = false;
                if (!tab.isPrivate && url.startsWith("http")) {
                    store.add(Store.HISTORY, url, "");
                }
                if (tab == active) refresh();
            }

            @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,
                    GeckoSession.NavigationDelegate.LoadRequest request) {
                String scheme = Uri.parse(request.uri).getScheme();
                if (scheme == null || scheme.toLowerCase(Locale.US).matches(
                        "https?|about|data|blob|file|javascript|resource|moz-extension")) {
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                }
                openInOtherApp(request.uri);
                return GeckoResult.fromValue(AllowOrDeny.DENY);
            }

            @Override public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
                Tab child = new Tab(tab.isPrivate);
                child.openedByPage = true;
                child.showStart = false;
                child.url = uri;
                child.lastUsed = SystemClock.elapsedRealtime();
                // The engine opens this session itself, so it must be returned unopened.
                GeckoSession opened = createSession(child);
                tabs.add(child);
                browser.post(() -> {
                    if (tabs.contains(child)) switchTo(child);
                });
                return GeckoResult.fromValue(opened);
            }

            @Override public GeckoResult<String> onLoadError(GeckoSession s, String uri,
                    WebRequestError error) {
                tab.failed = true;
                if (uri != null) tab.url = uri;
                String html = "<meta name=viewport content='width=device-width'>"
                        + "<body style='font-family:sans-serif;padding:32px;background:#121419;"
                        + "color:#eceef2'><h2>This page did not load</h2>"
                        + "<p>Check your connection and the address, then tap reload.</p>"
                        + "<p style='color:#949ba8'>Error " + error.code + "</p>";
                return GeckoResult.fromValue("data:text/html;charset=utf-8," + Uri.encode(html));
            }
        });

        session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override public void onPageStart(GeckoSession s, String url) {
                tab.loading = true;
                tab.secure = false;
                tab.progress = 5;
                if (tab == active) refresh();
            }

            @Override public void onProgressChange(GeckoSession s, int value) {
                tab.progress = value;
                if (tab == active) progress.setProgress(value);
            }

            @Override public void onPageStop(GeckoSession s, boolean success) {
                tab.loading = false;
                if (tab == active) refresh();
            }

            @Override public void onSecurityChange(GeckoSession s,
                    GeckoSession.ProgressDelegate.SecurityInformation info) {
                tab.secure = info.isSecure;
                if (tab == active) showAddress();
            }

            @Override public void onSessionStateChange(GeckoSession s,
                    GeckoSession.SessionState state) {
                tab.state = state;
            }
        });

        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override public void onTitleChange(GeckoSession s, String title) {
                if (title == null || title.trim().isEmpty() || tab.failed) return;
                tab.title = title;
                if (!tab.isPrivate) store.retitle(tab.url, title);
            }

            @Override public void onCrash(GeckoSession s) { recover(tab); }

            @Override public void onKill(GeckoSession s) { recover(tab); }

            @Override public void onCloseRequest(GeckoSession s) { closeTab(tab); }

            @Override public void onFullScreen(GeckoSession s, boolean on) {
                if (tab == active) setFullScreen(on);
            }

            @Override public void onExternalResponse(GeckoSession s, WebResponse response) {
                confirmDownload(response);
            }

            @Override public void onContextMenu(GeckoSession s, int x, int y,
                    GeckoSession.ContentDelegate.ContextElement element) {
                showLinkMenu(tab, element.linkUri, element.srcUri);
            }
        });
        return session;
    }

    private void setFullScreen(boolean on) {
        fullScreen = on;
        int bars = on ? View.GONE : View.VISIBLE;
        topBar.setVisibility(bars);
        bottomBar.setVisibility(bars);
        if (on) progress.setVisibility(View.GONE);
        else if (active != null) refresh();
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(on
                ? View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
    }

    private void openInOtherApp(String url) {
        final Intent intent;
        try {
            if (url.startsWith("intent:")) intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            else intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        } catch (java.net.URISyntaxException e) {
            return;
        }
        // Never let a web page pick a specific or private component.
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        intent.setComponent(null);
        intent.setSelector(null);
        new AlertDialog.Builder(this).setMessage("Open this link in another app?")
                .setPositiveButton("Open", (d, w) -> {
                    try {
                        startActivity(intent);
                    } catch (Exception e) {
                        toast("No app can open this link");
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ---------------------------------------------------------------- downloads

    private void confirmDownload(WebResponse response) {
        new AlertDialog.Builder(this).setTitle("Download file?")
                .setMessage(Downloads.fileName(response))
                .setPositiveButton("Download", (d, w) -> Downloads.save(this, response))
                .setNegativeButton("Cancel", (d, w) -> close(response))
                .setOnCancelListener(d -> close(response))
                .show();
    }

    private static void close(WebResponse response) {
        try {
            if (response.body != null) response.body.close();
        } catch (IOException ignored) {}
    }

    private void download(String url, boolean isPrivate) {
        new GeckoWebExecutor(runtime).fetch(new WebRequest.Builder(url).build(),
                        isPrivate ? GeckoWebExecutor.FETCH_FLAGS_PRIVATE
                                : GeckoWebExecutor.FETCH_FLAGS_NONE)
                .accept(response -> runOnUiThread(() -> Downloads.save(this, response)),
                        error -> runOnUiThread(() -> toast("Download failed")));
    }

    // ---------------------------------------------------------------- menus and panels

    private void showLinkMenu(Tab from, String link, String media) {
        final String target = link != null ? link : media;
        if (target == null) return;
        List<String> items = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        items.add("Open in new tab");
        actions.add(() -> openTab(target, from.isPrivate));
        items.add("Open in private tab");
        actions.add(() -> openTab(target, true));
        items.add("Copy address");
        actions.add(() -> copy(target));
        items.add("Share");
        actions.add(() -> share(target));
        if (link != null) {
            items.add("Download link");
            actions.add(() -> download(link, from.isPrivate));
        }
        if (media != null) {
            items.add("Download image or media");
            actions.add(() -> download(media, from.isPrivate));
        }
        new AlertDialog.Builder(this).setTitle(target)
                .setItems(items.toArray(new String[0]), (d, i) -> actions.get(i).run()).show();
    }

    private void showMenu() {
        Dialog sheet = new Dialog(this);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(6), 0, dp(6));
        boolean page = !active.showStart;
        boolean protect = store.prefs.getBoolean("ad_protection", true);

        item(list, sheet, "New tab", () -> newTab(false));
        item(list, sheet, "New private tab", () -> newTab(true));
        item(list, sheet, "Bookmarks", () -> showSaved(Store.BOOKMARKS, "Bookmarks"));
        item(list, sheet, "History", () -> showSaved(Store.HISTORY, "History"));
        item(list, sheet, "Downloads", this::showDownloads);
        if (page) {
            boolean marked = store.isBookmarked(active.url);
            item(list, sheet, marked ? "Remove bookmark" : "Add bookmark", () -> {
                if (marked) store.remove(Store.BOOKMARKS, active.url);
                else store.add(Store.BOOKMARKS, active.url, active.title);
                toast(marked ? "Bookmark removed" : "Bookmark added");
            });
            item(list, sheet, "Find in page", this::openFind);
            item(list, sheet, "Desktop site: " + (active.desktop ? "On" : "Off"),
                    this::toggleDesktop);
            item(list, sheet, "Share page", () -> share(active.url));
            item(list, sheet, "Copy address", () -> copy(active.url));
        }
        item(list, sheet, "Search engine: "
                + SEARCH_ENGINES[store.prefs.getInt("search_engine", 0)][0], this::chooseSearch);
        item(list, sheet, "Tracker blocking: " + (protect ? "On" : "Off"), () -> {
            store.prefs.edit().putBoolean("ad_protection", !protect).apply();
            for (Tab t : tabs) {
                if (t.session != null) t.session.getSettings().setUseTrackingProtection(!protect);
            }
            if (page && active.session != null) active.session.reload();
            toast(protect ? "Tracker blocking off" : "Tracker blocking on");
        });
        item(list, sheet, "Clear browsing data", this::clearData);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        scroll.setBackgroundColor(Ui.SURFACE);
        sheet.setContentView(scroll);
        Window window = sheet.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Ui.SURFACE));
        window.setGravity(Gravity.BOTTOM);
        sheet.show();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void item(LinearLayout list, Dialog sheet, String label, Runnable action) {
        View row = Ui.row(this, label, null);
        row.setOnClickListener(v -> {
            sheet.dismiss();
            action.run();
        });
        list.addView(row);
    }

    private void toggleDesktop() {
        active.desktop = !active.desktop;
        if (active.session == null) return;
        active.session.getSettings().setUserAgentMode(active.desktop
                ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                : GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
        active.session.getSettings().setViewportMode(active.desktop
                ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
        active.session.reload();
    }

    private void chooseSearch() {
        String[] names = new String[SEARCH_ENGINES.length];
        for (int i = 0; i < names.length; i++) names[i] = SEARCH_ENGINES[i][0];
        new AlertDialog.Builder(this).setTitle("Search engine")
                .setSingleChoiceItems(names, store.prefs.getInt("search_engine", 0), (d, i) -> {
                    store.prefs.edit().putInt("search_engine", i).apply();
                    d.dismiss();
                }).show();
    }

    private void clearData() {
        new AlertDialog.Builder(this).setTitle("Clear browsing data?")
                .setMessage("Removes history, cookies, cache and site logins. "
                        + "Bookmarks and downloaded files stay.")
                .setPositiveButton("Clear", (d, w) -> {
                    runtime.getStorageController().clearData(StorageController.ClearFlags.ALL);
                    store.clear(Store.HISTORY);
                    for (Tab t : tabs) if (t != active) t.state = null;
                    toast("Browsing data cleared");
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void showDownloads() {
        try {
            startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
        } catch (Exception e) {
            toast("Files are in your Download folder");
        }
    }

    /** A full-screen list with a title bar, used for tabs, bookmarks and history. */
    private LinearLayout openPanel(String title, String actionLabel, Runnable action) {
        closePanel();
        stopEditing();
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(Ui.BG);
        screen.setClickable(true);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.SURFACE);
        ImageView close = Ui.iconButton(this, Ui.BACK, "Close");
        close.setOnClickListener(v -> closePanel());
        header.addView(close, new LinearLayout.LayoutParams(dp(52), dp(52)));
        header.addView(Ui.text(this, title, 19, Ui.TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        if (actionLabel != null) {
            TextView button = Ui.text(this, actionLabel, 14, Ui.ACCENT);
            button.setGravity(Gravity.CENTER);
            button.setPadding(dp(14), 0, dp(14), 0);
            Ui.pressable(this, button);
            button.setOnClickListener(v -> action.run());
            header.addView(button, new LinearLayout.LayoutParams(-2, dp(52)));
        }
        screen.addView(header);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        panel = screen;
        return list;
    }

    private void closePanel() {
        if (panel == null) return;
        root.removeView(panel);
        panel = null;
    }

    private void showTabs() {
        LinearLayout list = openPanel("Tabs (" + tabs.size() + ")", "+ New", () -> newTab(false));
        TextView privateTab = note("+ New private tab");
        privateTab.setTextColor(Ui.ACCENT);
        privateTab.setTextSize(15);
        privateTab.setPadding(dp(16), dp(14), dp(16), dp(14));
        Ui.pressable(this, privateTab);
        privateTab.setOnClickListener(v -> newTab(true));
        list.addView(privateTab);
        for (final Tab t : tabs) {
            LinearLayout card = new LinearLayout(this);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackgroundDrawable(Ui.rounded(this,
                    t.isPrivate ? Ui.PRIVATE : t == active ? Ui.FIELD : Ui.SURFACE, 10));
            View row = Ui.row(this, (t == active ? "\u25CF  " : "") + t.label(),
                    t.showStart ? "Home screen" : t.url);
            row.setOnClickListener(v -> switchTo(t));
            card.addView(row, new LinearLayout.LayoutParams(0, -2, 1));
            ImageView x = Ui.iconButton(this, Ui.STOP, "Close tab");
            x.setOnClickListener(v -> {
                closeTab(t);
                showTabs();
            });
            card.addView(x, new LinearLayout.LayoutParams(dp(52), dp(52)));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(dp(8), dp(4), dp(8), dp(4));
            list.addView(card, p);
        }
    }

    private void showSaved(String key, String title) {
        LinearLayout list = openPanel(title, "Clear all", () ->
                new AlertDialog.Builder(this).setMessage("Delete all " + title.toLowerCase(Locale.US)
                        + "?").setPositiveButton("Delete", (d, w) -> {
                            store.clear(key);
                            closePanel();
                            if (active.showStart) refreshStartPage();
                        }).setNegativeButton("Cancel", null).show());
        List<Store.Page> pages = store.list(key);
        list.addView(note(pages.isEmpty() ? "Nothing here yet." : "Hold an item to delete it."));
        for (Store.Page p : pages) {
            View row = Ui.row(this, p.title.isEmpty() ? p.url : p.title, p.url);
            row.setOnClickListener(v -> load(p.url));
            row.setOnLongClickListener(v -> {
                store.remove(key, p.url);
                list.removeView(row);
                if (active.showStart) refreshStartPage();
                return true;
            });
            list.addView(row);
        }
    }

    // ---------------------------------------------------------------- find in page

    private void buildFindBar(LinearLayout column) {
        findBar = new LinearLayout(this);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setBackgroundColor(Ui.SURFACE);
        findBar.setVisibility(View.GONE);
        findQuery = new EditText(this);
        findQuery.setSingleLine(true);
        findQuery.setTextSize(15);
        findQuery.setTextColor(Ui.TEXT);
        findQuery.setHintTextColor(Ui.MUTED);
        findQuery.setHint("Find in page");
        findQuery.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        findQuery.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { find(s.toString(), 0); }
        });
        findQuery.setOnEditorActionListener((v, action, event) -> {
            find(null, 0);
            return true;
        });
        findBar.addView(findQuery, new LinearLayout.LayoutParams(0, dp(46), 1));
        findCount = Ui.text(this, "", 13, Ui.MUTED);
        findBar.addView(findCount);
        findButton(Ui.UP, "Previous", v -> find(null, GeckoSession.FINDER_FIND_BACKWARDS));
        findButton(Ui.DOWN, "Next", v -> find(null, 0));
        findButton(Ui.STOP, "Close", v -> closeFind());
        column.addView(findBar);
    }

    private void findButton(int icon, String description, View.OnClickListener click) {
        ImageView b = Ui.iconButton(this, icon, description);
        b.setOnClickListener(click);
        findBar.addView(b, new LinearLayout.LayoutParams(dp(44), dp(46)));
    }

    private void openFind() {
        findBar.setVisibility(View.VISIBLE);
        findQuery.requestFocus();
        ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
                .showSoftInput(findQuery, 0);
    }

    /** A null query repeats the last search, moving to the next match. */
    private void find(String query, int flags) {
        if (active.session == null || (query != null && query.isEmpty())) {
            findCount.setText("");
            return;
        }
        active.session.getFinder().find(query, flags).accept(result -> {
            if (result != null) findCount.setText(result.current + "/" + result.total);
        });
    }

    private void closeFind() {
        if (findBar.getVisibility() != View.VISIBLE) return;
        findBar.setVisibility(View.GONE);
        findQuery.setText("");
        if (active != null && active.session != null) active.session.getFinder().clear();
        ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(findQuery.getWindowToken(), 0);
    }

    // ---------------------------------------------------------------- helpers

    private void copy(String value) {
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("address", value));
        toast("Copied");
    }

    private void share(String url) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, url);
        startActivity(Intent.createChooser(share, "Share"));
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }
}
