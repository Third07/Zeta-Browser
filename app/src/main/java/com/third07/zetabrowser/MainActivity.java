package com.third07.zetabrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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

import java.net.URLEncoder;

public class MainActivity extends Activity {
    private GeckoView browser;
    private GeckoSession session;
    private GeckoRuntime runtime;
    private EditText address;
    private ProgressBar progress;
    private Button back, forward, refresh, tabs;
    private int tabCount = 1;
    private static final String HOME = "https://www.google.com/";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(18, 20, 25));
        getWindow().setNavigationBarColor(Color.rgb(18, 20, 25));
        buildInterface();
        initializeEngine();
        String initial = getIntent() != null && getIntent().getData() != null
                ? getIntent().getData().toString() : HOME;
        load(initial);
    }

    private int dp(float value) {
        return (int)(value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView textButton(String label) {
        TextView v = new TextView(this);
        v.setText(label);
        v.setTextColor(Color.WHITE);
        v.setTextSize(18);
        v.setGravity(Gravity.CENTER);
        v.setBackgroundColor(Color.rgb(34, 38, 46));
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
        address.setSingleLine(true);
        address.setTextSize(14);
        address.setHint("Search or enter website");
        address.setHintTextColor(Color.LTGRAY);
        address.setTextColor(Color.WHITE);
        address.setPadding(dp(12), 0, dp(8), 0);
        address.setBackgroundColor(Color.rgb(40, 44, 52));
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        bar.addView(address, new LinearLayout.LayoutParams(0, dp(44), 1));

        TextView go = textButton("GO");
        go.setTextSize(14);
        LinearLayout.LayoutParams goParams = new LinearLayout.LayoutParams(dp(48), dp(44));
        goParams.leftMargin = dp(6);
        bar.addView(go, goParams);
        go.setOnClickListener(v -> submitAddress());
        address.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                submitAddress();
                return true;
            }
            return false;
        });
        root.addView(bar);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(2)));

        FrameLayout content = new FrameLayout(this);
        browser = new GeckoView(this);
        content.addView(browser, new FrameLayout.LayoutParams(-1, -1));
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(dp(5), dp(5), dp(5), dp(5));
        back = navButton(nav, "‹");
        forward = navButton(nav, "›");
        refresh = navButton(nav, "↻");
        tabs = navButton(nav, "1");
        navButton(nav, "⋮").setOnClickListener(v -> showMenu());
        root.addView(nav, new LinearLayout.LayoutParams(-1, dp(52)));
        setContentView(root);
    }

    private Button navButton(LinearLayout parent, String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(19);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1);
        p.setMargins(dp(3), 0, dp(3), 0);
        parent.addView(b, p);
        b.setOnClickListener(v -> {
            if (b == back && session != null) session.goBack();
            else if (b == forward && session != null) session.goForward();
            else if (b == refresh && session != null) session.reload();
            else if (b == tabs) showTabs();
        });
        return b;
    }

    private void initializeEngine() {
        GeckoRuntimeSettings settings = new GeckoRuntimeSettings.Builder().build();
        runtime = GeckoRuntime.create(getApplicationContext(), settings);
        session = new GeckoSession(new org.mozilla.geckoview.GeckoSessionSettings.Builder()
                .userAgentMode(org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                .viewportMode(org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
                .displayMode(org.mozilla.geckoview.GeckoSessionSettings.DISPLAY_MODE_BROWSER)
                .build());
        session.open(runtime);
        browser.setSession(session);
        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override public void onCanGoBack(GeckoSession s, boolean value) {
                runOnUiThread(() -> back.setEnabled(value));
            }
            @Override public void onCanGoForward(GeckoSession s, boolean value) {
                runOnUiThread(() -> forward.setEnabled(value));
            }
            @Override public void onLocationChange(GeckoSession s, String url,
                    java.util.List<GeckoSession.PermissionDelegate.ContentPermission> perms) {
                runOnUiThread(() -> {
                    if (!address.hasFocus()) address.setText(url);
                    back.setEnabled(s.canGoBack());
                    forward.setEnabled(s.canGoForward());
                });
            }
            @Override public void onCanGoBack(GeckoSession s, boolean canGoBack) {
                runOnUiThread(() -> back.setEnabled(canGoBack));
            }
            @Override public void onCanGoForward(GeckoSession s, boolean canGoForward) {
                runOnUiThread(() -> forward.setEnabled(canGoForward));
            }
        });
        session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override public void onPageStart(GeckoSession s, String url) {
                runOnUiThread(() -> progress.setVisibility(View.VISIBLE));
            }
            @Override public void onProgressChange(GeckoSession s, int value) {
                runOnUiThread(() -> {
                    progress.setProgress(value);
                    progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
                });
            }
            @Override public void onPageStop(GeckoSession s, boolean success) {
                runOnUiThread(() -> progress.setVisibility(View.GONE));
            }
        });
    }

    private void submitAddress() {
        String value = address.getText().toString().trim();
        if (value.isEmpty()) return;
        hideKeyboard();
        if (value.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) {
            load(value);
        } else if (value.matches("(?i)^[^\\s]+\\.[^\\s]+$")) {
            load("https://" + value);
        } else {
            try { load("https://www.google.com/search?q=" + URLEncoder.encode(value, "UTF-8")); }
            catch (Exception e) { load(HOME); }
        }
    }

    private void load(String url) {
        if (session != null) session.loadUri(url);
    }

    private void hideKeyboard() {
        try {
            ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(address.getWindowToken(), 0);
            address.clearFocus();
        } catch (Exception ignored) {}
    }

    private void showTabs() {
        new AlertDialog.Builder(this).setTitle("Tabs")
                .setMessage("This first build has one active tab. Multi-tab support is planned next.")
                .setPositiveButton("New tab", (d, w) -> {
                    tabCount++;
                    tabs.setText(String.valueOf(tabCount));
                    load(HOME);
                })
                .setNegativeButton("Close", null).show();
    }

    private void showMenu() {
        String[] items = {"Home", "Reload", "Share page", "Desktop site (coming soon)", "Downloads (coming soon)"};
        new AlertDialog.Builder(this).setItems(items, (d, which) -> {
            if (which == 0) load(HOME);
            else if (which == 1) session.reload();
            else if (which == 2) {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, session.getCurrentUri());
                startActivity(Intent.createChooser(share, "Share page"));
            } else Toast.makeText(this, "This feature is coming in a later build.", Toast.LENGTH_SHORT).show();
        }).show();
    }

    @Override public void onBackPressed() {
        if (session != null && session.canGoBack()) session.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (browser != null) browser.releaseSession();
        if (session != null) session.close();
        super.onDestroy();
    }
}
