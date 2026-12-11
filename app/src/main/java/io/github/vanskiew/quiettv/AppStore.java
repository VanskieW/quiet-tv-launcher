package io.github.vanskiew.quiettv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Installed apps, plus the user's pinned order and hidden list, kept in SharedPreferences. */
final class AppStore {

    static final class App {
        final String pkg;
        final String label;
        /** Square icon; null when it is blank (see style). */
        final Drawable icon;
        /** The app's wide TV banner, or null when it has none. */
        final Drawable banner;
        /** How to show the icon: FILL, FIT or BLANK. */
        final int style;
        final ComponentName component;
        final boolean leanback;

        App(String pkg, String label, Drawable icon, Drawable banner, int style,
            ComponentName component, boolean leanback) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.banner = banner;
            this.style = style;
            this.component = component;
            this.leanback = leanback;
        }

        Intent launchIntent() {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(leanback ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
            i.setComponent(component);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            return i;
        }
    }

    /** Icon fills its circle or square edge to edge. */
    static final int FILL = 0;
    /** Icon has transparent corners: draw it smaller on a dark backing. */
    static final int FIT = 1;
    /** Icon is empty or plain white (common on TV-only apps): use the banner or a letter. */
    static final int BLANK = 2;

    static final int MAX_PINNED = 10;
    private static final int DEFAULT_PIN_COUNT = 7;

    /** Common TV apps pinned first on a fresh install, when present. */
    private static final String[] DEFAULT_PINS = {
            "com.google.android.youtube.tv",
            "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom",
            "com.mediatek.wwtv.tvcenter",
            "com.google.android.tv",
            "com.spotify.tv.android",
            "org.smarttube.stable",
            "com.mediatek.wwtv.mediaplayer",
            "com.android.vending",
    };

    /**
     * Never listed. Factory and test menus on many TV boards (CVTE, MediaTek): opening one by
     * accident can switch a factory mode on, so this launcher never offers them.
     */
    private static final String[] BLOCKED_PREFIXES = {
            "com.at.factory",
            "com.cvte.tv.fac",
            "com.cvte.tv.at",
            "com.cvte.tv.hkcfac",
            "mediatek.factorymenu",
            "com.mediatek.factorymenu",
            "com.haier.oemmanualtest",
            "com.android.tv.settings",
    };

    private final Context ctx;
    private final SharedPreferences prefs;

    AppStore(Context ctx) {
        this.ctx = ctx;
        this.prefs = ctx.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
    }

    List<App> loadApps() {
        PackageManager pm = ctx.getPackageManager();
        Map<String, App> byPkg = new LinkedHashMap<>();
        collect(pm, byPkg, Intent.CATEGORY_LEANBACK_LAUNCHER, true);
        collect(pm, byPkg, Intent.CATEGORY_LAUNCHER, false);
        List<App> list = new ArrayList<>(byPkg.values());
        Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return list;
    }

    private void collect(PackageManager pm, Map<String, App> out, String category, boolean leanback) {
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(category);
        List<ResolveInfo> found;
        try {
            found = pm.queryIntentActivities(query, 0);
        } catch (RuntimeException e) {
            return;
        }
        for (ResolveInfo ri : found) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(ctx.getPackageName()) || out.containsKey(pkg) || isBlocked(pkg)) continue;
            CharSequence label = ri.loadLabel(pm);
            Drawable icon = ri.loadIcon(pm);
            int style = classify(icon);
            if (style == BLANK) icon = null;
            Drawable banner = null;
            if (leanback) {
                try {
                    banner = ri.activityInfo.loadBanner(pm);
                    if (banner == null) banner = pm.getApplicationBanner(pkg);
                } catch (Exception ignored) {
                }
            }
            out.put(pkg, new App(pkg, label == null ? pkg : label.toString(), icon, banner, style,
                    new ComponentName(pkg, ri.activityInfo.name), leanback));
        }
    }

    /** Draws the icon small and looks at it: blank, transparent-cornered, or full. */
    static int classify(Drawable d) {
        if (d == null) return BLANK;
        final int n = 32;
        Bitmap b = null;
        try {
            b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            android.graphics.Rect old = d.copyBounds();
            d.setBounds(0, 0, n, n);
            d.draw(c);
            d.setBounds(old);
            int empty = 0;
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    int px = b.getPixel(x, y);
                    if (Color.alpha(px) < 24
                            || (Color.red(px) > 232 && Color.green(px) > 232 && Color.blue(px) > 232)) {
                        empty++;
                    }
                }
            }
            if (empty >= n * n * 9 / 10) return BLANK;
            return Color.alpha(b.getPixel(1, 1)) < 40 ? FIT : FILL;
        } catch (RuntimeException e) {
            return FIT;
        } finally {
            if (b != null) b.recycle();
        }
    }

    private static boolean isBlocked(String pkg) {
        for (String p : BLOCKED_PREFIXES) {
            if (pkg.startsWith(p)) return true;
        }
        return false;
    }

    // ---- pinned row ----

    List<App> pinned(List<App> all) {
        Map<String, App> byPkg = new HashMap<>();
        for (App a : all) byPkg.put(a.pkg, a);
        Set<String> hidden = hidden();

        List<String> pins = readList(Prefs.PINNED);
        if (pins == null) {
            pins = new ArrayList<>();
            for (String d : DEFAULT_PINS) {
                if (pins.size() >= DEFAULT_PIN_COUNT) break;
                if (byPkg.containsKey(d)) pins.add(d);
            }
            for (App a : all) {
                if (pins.size() >= DEFAULT_PIN_COUNT) break;
                if (!pins.contains(a.pkg) && !hidden.contains(a.pkg)) pins.add(a.pkg);
            }
        }

        List<String> clean = new ArrayList<>();
        List<App> out = new ArrayList<>();
        for (String p : pins) {
            App a = byPkg.get(p);
            if (a == null || hidden.contains(p) || clean.contains(p)) continue;
            clean.add(p);
            out.add(a);
        }
        writeList(Prefs.PINNED, clean);
        return out;
    }

    boolean isPinned(String pkg) {
        List<String> pins = readList(Prefs.PINNED);
        return pins != null && pins.contains(pkg);
    }

    void pin(String pkg) {
        List<String> pins = orEmpty(readList(Prefs.PINNED));
        if (pins.contains(pkg) || pins.size() >= MAX_PINNED) return;
        pins.add(pkg);
        writeList(Prefs.PINNED, pins);
    }

    void unpin(String pkg) {
        List<String> pins = orEmpty(readList(Prefs.PINNED));
        pins.remove(pkg);
        writeList(Prefs.PINNED, pins);
    }

    void move(String pkg, int delta) {
        List<String> pins = orEmpty(readList(Prefs.PINNED));
        int i = pins.indexOf(pkg);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= pins.size()) return;
        Collections.swap(pins, i, j);
        writeList(Prefs.PINNED, pins);
    }

    /** Saves a new dock order (package names, left to right). */
    void setPinned(List<String> pkgs) {
        writeList(Prefs.PINNED, new ArrayList<>(pkgs));
    }

    void resetPins() {
        prefs.edit().remove(Prefs.PINNED).apply();
    }

    // ---- recently opened ----

    private static final int MAX_RECENT = 8;

    /** Up to max recently opened apps that are not already in the dock. */
    List<App> recent(List<App> all, int max) {
        Map<String, App> byPkg = new HashMap<>();
        for (App a : all) byPkg.put(a.pkg, a);
        Set<String> hidden = hidden();
        List<String> pins = orEmpty(readList(Prefs.PINNED));
        List<App> out = new ArrayList<>();
        for (String p : orEmpty(readList(Prefs.RECENT))) {
            if (out.size() >= max) break;
            App a = byPkg.get(p);
            if (a == null || hidden.contains(p) || pins.contains(p)) continue;
            out.add(a);
        }
        return out;
    }

    void noteLaunch(String pkg) {
        List<String> r = orEmpty(readList(Prefs.RECENT));
        r.remove(pkg);
        r.add(0, pkg);
        while (r.size() > MAX_RECENT) r.remove(r.size() - 1);
        writeList(Prefs.RECENT, r);
    }

    void forgetRecent(String pkg) {
        List<String> r = orEmpty(readList(Prefs.RECENT));
        r.remove(pkg);
        writeList(Prefs.RECENT, r);
    }

    // ---- hidden apps ----

    List<App> visible(List<App> all) {
        Set<String> hidden = hidden();
        List<App> out = new ArrayList<>();
        for (App a : all) if (!hidden.contains(a.pkg)) out.add(a);
        return out;
    }

    void hide(String pkg) {
        List<String> h = orEmpty(readList(Prefs.HIDDEN));
        if (!h.contains(pkg)) h.add(pkg);
        writeList(Prefs.HIDDEN, h);
        unpin(pkg);
    }

    void unhideAll() {
        prefs.edit().remove(Prefs.HIDDEN).apply();
    }

    private Set<String> hidden() {
        return new HashSet<>(orEmpty(readList(Prefs.HIDDEN)));
    }

    // ---- storage ----

    private List<String> readList(String key) {
        String s = prefs.getString(key, null);
        if (s == null) return null;
        List<String> out = new ArrayList<>();
        if (s.isEmpty()) return out;
        out.addAll(Arrays.asList(s.split(",")));
        return out;
    }

    private void writeList(String key, List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        prefs.edit().putString(key, sb.toString()).apply();
    }

    private static List<String> orEmpty(List<String> l) {
        return l == null ? new ArrayList<>() : l;
    }
}
