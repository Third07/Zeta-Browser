package com.third07.zetabrowser;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Bookmarks, history, open tabs and settings, kept in SharedPreferences. */
final class Store {
    static final String BOOKMARKS = "bookmarks_v2";
    static final String HISTORY = "history_v2";
    private static final String TABS = "tabs_v2";
    private static final int MAX_HISTORY = 300;

    static final class Page {
        final String url;
        final String title;
        Page(String url, String title) { this.url = url; this.title = title; }
    }

    final SharedPreferences prefs;

    Store(Context c) {
        prefs = c.getSharedPreferences("zeta_browser", Context.MODE_PRIVATE);
    }

    /** Newest first. */
    List<Page> list(String key) {
        ArrayList<Page> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Page(o.getString("url"), o.optString("title")));
            }
        } catch (JSONException ignored) {}
        return out;
    }

    private void write(String key, List<Page> pages) {
        JSONArray a = new JSONArray();
        try {
            for (Page p : pages) a.put(new JSONObject().put("url", p.url).put("title", p.title));
        } catch (JSONException ignored) {}
        prefs.edit().putString(key, a.toString()).apply();
    }

    /** Adds to the top, replacing an older entry for the same address. */
    void add(String key, String url, String title) {
        List<Page> pages = list(key);
        remove(pages, url);
        pages.add(0, new Page(url, title == null ? "" : title));
        while (key.equals(HISTORY) && pages.size() > MAX_HISTORY) pages.remove(pages.size() - 1);
        write(key, pages);
    }

    /** Fills in the title once the page reports it. */
    void retitle(String url, String title) {
        List<Page> pages = list(HISTORY);
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i).url.equals(url)) {
                pages.set(i, new Page(url, title));
                write(HISTORY, pages);
                return;
            }
        }
    }

    boolean isBookmarked(String url) {
        for (Page p : list(BOOKMARKS)) if (p.url.equals(url)) return true;
        return false;
    }

    void remove(String key, String url) {
        List<Page> pages = list(key);
        remove(pages, url);
        write(key, pages);
    }

    private static void remove(List<Page> pages, String url) {
        for (int i = pages.size() - 1; i >= 0; i--) {
            if (pages.get(i).url.equals(url)) pages.remove(i);
        }
    }

    void clear(String key) {
        prefs.edit().remove(key).apply();
    }

    /** Private tabs are never written to storage. */
    void saveTabs(List<Tab> tabs, Tab active) {
        JSONArray a = new JSONArray();
        int activeIndex = 0;
        try {
            for (Tab t : tabs) {
                if (t.isPrivate) continue;
                if (t == active) activeIndex = a.length();
                JSONObject o = new JSONObject().put("url", t.url).put("title", t.title)
                        .put("start", t.showStart).put("desktop", t.desktop);
                if (t.state != null) o.put("state", t.state.toString());
                a.put(o);
            }
        } catch (JSONException ignored) {}
        prefs.edit().putString(TABS, a.toString()).putInt("active_tab", activeIndex).apply();
    }

    List<Tab> loadTabs() {
        ArrayList<Tab> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString(TABS, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Tab t = new Tab(false);
                t.url = o.optString("url");
                t.title = o.optString("title");
                t.showStart = o.optBoolean("start", t.url.isEmpty());
                t.desktop = o.optBoolean("desktop");
                if (o.has("state")) {
                    t.state = org.mozilla.geckoview.GeckoSession.SessionState
                            .fromString(o.getString("state"));
                }
                out.add(t);
            }
        } catch (JSONException ignored) {}
        return out;
    }

    int activeTabIndex() {
        return prefs.getInt("active_tab", 0);
    }
}
