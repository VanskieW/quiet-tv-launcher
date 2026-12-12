package io.github.vanskiew.quiettv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextClock;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

public class MainActivity extends Activity {

    private static final int GRID_COLUMNS = 4;
    private static final int[] MONOGRAM_COLORS = {
            0xFFC2413A, 0xFF1F5E8C, 0xFF2F7A5B, 0xFFB0661F, 0xFF4A4F8C, 0xFF7A3F7A, 0xFF3F6F7A,
    };
    /** Times of day, in order: dawn and dusk are the 90 minutes around sunrise and sunset. */
    private static final String[] SLOTS = {"dawn", "day", "dusk", "night"};
    /** Drawn stand-ins (sky, hills) for when a slot has no photo in assets/photos. */
    private static final int[][] DRAWN = {
            {R.drawable.scene_savanna, R.drawable.scene_savanna_front},
            {R.drawable.scene_highlands, R.drawable.scene_highlands_front},
            {R.drawable.scene_dusk, R.drawable.scene_dusk_front},
            {R.drawable.scene_lake, R.drawable.scene_lake_front},
    };
    private static final String[] PHOTO_TYPES = {".jpg", ".jpeg", ".webp", ".png"};
    private static final long TICK_MS = 5L * 60L * 1000L;
    /** Accent for each time of day when there is no photo to take one from. */
    private static final int[] SLOT_ACCENTS = {0xFFF4A261, 0xFFF2B544, 0xFFE9845E, 0xFF9DB4FF};
    private static final int DEFAULT_ACCENT = 0xFFF2B544;
    /** How strong the top shade is over the drawn scenes: light by day so the sky stays bright. */
    private static final float[] DRAWN_SHADE = {0.7f, 0.35f, 0.7f, 1f};
    private static final int MAX_RECENT_SHOWN = 4;
    /** Recent-app tiles are tagged with this before the package name, so they never join the dock's order. */
    private static final String RECENT_TAG = "r:";
    private static final String[] LIVE_TV_PACKAGES = {
            "com.mediatek.wwtv.tvcenter",
            "com.google.android.tv",
            "com.android.tv",
    };

    private AppStore store;
    private ScrollView scroll;
    private View allSection;
    private LinearLayout pinnedRow;
    private LinearLayout grid;
    private View weatherBlock;
    private ImageView wxIcon;
    private TextView wxTemp;
    private TextView wxDesc;
    private TextView wxCity;
    private TextView wxRain;
    private Button updateButton;
    private Weather.Reading lastReading;
    private int accent = DEFAULT_ACCENT;
    private List<AppStore.App> apps;
    private boolean recentDirty;
    private TextView weatherHint;
    private ImageView photo;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            applyBackground();
            handler.postDelayed(this, TICK_MS);
        }
    };
    private TextView focusLabel;
    private TextView bubble;
    private TextClock clock;
    private TextClock date;
    private View background;
    private View front;
    private View shadeTop;
    private TextView appCount;
    private int backgroundShown = -1;
    private boolean dirty = true;
    private String focusAfterReload;

    /** The dock tile being moved, while move mode is on. */
    private View moving;

    private Button wifiButton;
    private ConnectivityManager.NetworkCallback networkCallback;

    private View nowPlaying;
    private ImageView npArt;
    private TextView npTitle;
    private TextView npSub;
    private ImageButton npPlay;
    private MediaSessionManager sessions;
    private MediaController current;
    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            showNowPlaying();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            showNowPlaying();
        }

        @Override
        public void onSessionDestroyed() {
            pickSession();
        }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener = list -> pickSession();

    /** Re-checks the time of day every minute, and as soon as the screen comes back on. */
    private final BroadcastReceiver clockReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyBackground();
        }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            dirty = true;
            if (hasWindowFocus()) reload();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        store = new AppStore(this);
        scroll = findViewById(R.id.scroll);
        allSection = findViewById(R.id.all_section);
        pinnedRow = findViewById(R.id.pinned_row);
        grid = findViewById(R.id.grid);
        weatherBlock = findViewById(R.id.weather_block);
        wxIcon = findViewById(R.id.wx_icon);
        wxTemp = findViewById(R.id.wx_temp);
        wxDesc = findViewById(R.id.wx_desc);
        wxCity = findViewById(R.id.wx_city);
        wxRain = findViewById(R.id.wx_rain);
        updateButton = findViewById(R.id.btn_update);
        weatherHint = findViewById(R.id.weather_hint);
        photo = findViewById(R.id.photo);
        focusLabel = findViewById(R.id.focus_label);
        bubble = findViewById(R.id.bubble);
        clock = findViewById(R.id.clock);
        date = findViewById(R.id.date);
        background = findViewById(R.id.background);
        front = findViewById(R.id.front);
        shadeTop = findViewById(R.id.shade_top);
        appCount = findViewById(R.id.app_count);
        wifiButton = findViewById(R.id.btn_wifi);
        nowPlaying = findViewById(R.id.now_playing);
        npArt = findViewById(R.id.np_art);
        npTitle = findViewById(R.id.np_title);
        npSub = findViewById(R.id.np_sub);
        npPlay = findViewById(R.id.np_play);
        npPlay.setOnClickListener(v -> {
            if (current == null) return;
            PlaybackState st = current.getPlaybackState();
            if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
                current.getTransportControls().pause();
            } else {
                current.getTransportControls().play();
            }
        });
        findViewById(R.id.np_next).setOnClickListener(v -> {
            if (current != null) current.getTransportControls().skipToNext();
        });
        npArt.setOnClickListener(v -> {
            if (current == null) return;
            Intent open = launchIntentFor(current.getPackageName());
            if (open != null) startActivity(open);
        });

        View home = findViewById(R.id.home_section);
        home.getLayoutParams().height = getResources().getDisplayMetrics().heightPixels;
        allSection.setMinimumHeight(getResources().getDisplayMetrics().heightPixels);

        View inputs = findViewById(R.id.btn_inputs);
        inputs.setOnClickListener(v -> showInputs());
        View.OnFocusChangeListener toTop = (v, has) -> {
            if (has) scroll.smoothScrollTo(0, 0);
        };
        inputs.setOnFocusChangeListener(toTop);
        wifiButton.setOnFocusChangeListener(toTop);
        wifiButton.setOnClickListener(v -> onWifiClicked());
        updateButton.setOnFocusChangeListener(toTop);
        updateButton.setOnClickListener(v -> SettingsActivity.startUpdate(this));
        applyAccent(DEFAULT_ACCENT);

        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    runOnUiThread(MainActivity.this::updateNetwork);
                }

                @Override
                public void onLost(Network network) {
                    runOnUiThread(MainActivity.this::updateNetwork);
                }

                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    runOnUiThread(MainActivity.this::updateNetwork);
                }
            };
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException e) {
            networkCallback = null;
        }

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packageReceiver, f);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(tick);
        tick.run();
        IntentFilter clockEvents = new IntentFilter();
        clockEvents.addAction(Intent.ACTION_TIME_TICK);
        clockEvents.addAction(Intent.ACTION_TIME_CHANGED);
        clockEvents.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        clockEvents.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(clockReceiver, clockEvents);
        askForWifiNameOnce();
        updateNetwork();
        startMedia();
        if (dirty) reload(); else if (recentDirty) buildDock();
        Weather.refresh(this, (reading, timeZone) -> {
            if (reading != null) lastReading = reading;
            showWeather(reading);
            String tz = timeZone.isEmpty() ? null : timeZone;
            clock.setTimeZone(tz);
            date.setTimeZone(tz);
            applyBackground();
        });
        Updater.check(this, false, (tag, error) -> showUpdate(tag));
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        try {
            unregisterReceiver(clockReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        stopMedia();
        if (moving != null) finishMove();
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyBackground();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already home: back to the top row.
        goHomeRow();
    }

    @Override
    public void onBackPressed() {
        // A home screen has nowhere to go back to; Back only returns to the top.
        goHomeRow();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(packageReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        if (networkCallback != null) {
            try {
                getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
            } catch (RuntimeException ignored) {
            }
        }
        super.onDestroy();
    }

    /**
     * Dawn is the 90 minutes around sunrise, dusk the 90 around sunset, using today's times for the
     * weather location (06:20 and 18:40 until the first weather reading arrives).
     */
    private int currentSlot() {
        return slotNow(this, lastReading);
    }

    /** 0 dawn, 1 day, 2 dusk, 3 night, for now at the weather location. Shared with settings. */
    static int slotNow(Context ctx, Weather.Reading r) {
        String tz = ctx.getSharedPreferences(Prefs.NAME, MODE_PRIVATE).getString(Prefs.TIME_ZONE, "");
        Calendar c = tz.isEmpty() ? Calendar.getInstance() : Calendar.getInstance(TimeZone.getTimeZone(tz));
        int now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int rise = r != null && r.sunrise > 0 ? r.sunrise : 6 * 60 + 20;
        int set = r != null && r.sunset > rise ? r.sunset : 18 * 60 + 40;
        if (now >= rise - 45 && now < rise + 45) return 0;
        if (now >= rise + 45 && now < set - 45) return 1;
        if (now >= set - 45 && now < set + 45) return 2;
        return 3;
    }

    /**
     * Time-of-day background: the slot's photo from assets/photos (dawn, day, dusk, night), else a
     * drawn scene. Or the TV's own wallpaper, or plain dark, when chosen in settings.
     */
    private void applyBackground() {
        String mode = getSharedPreferences(Prefs.NAME, MODE_PRIVATE).getString(Prefs.BACKGROUND, Prefs.BG_SCENES);
        int want;
        if (Prefs.BG_WALLPAPER.equals(mode)) {
            want = -2;
        } else if (Prefs.BG_PLAIN.equals(mode)) {
            want = -3;
        } else {
            want = currentSlot();
        }
        if (want == backgroundShown) return;
        backgroundShown = want;
        if (want < 0) {
            photo.setImageDrawable(null);
            photo.setVisibility(View.GONE);
            front.setBackground(null);
            if (want == -2) background.setBackground(null); else background.setBackgroundColor(0xFF0F1115);
            shadeTop.setAlpha(1f);
            applyAccent(DEFAULT_ACCENT);
            return;
        }
        final int slot = want;
        final int w = getResources().getDisplayMetrics().widthPixels;
        final int h = getResources().getDisplayMetrics().heightPixels;
        new Thread(() -> {
            final Bitmap bmp = loadPhoto(SLOTS[slot], w, h);
            final int tint = bmp == null ? SLOT_ACCENTS[slot] : accentFrom(bmp, SLOT_ACCENTS[slot]);
            runOnUiThread(() -> {
                if (isFinishing() || backgroundShown != slot) return;
                shadeTop.setAlpha(bmp != null ? 1f : DRAWN_SHADE[slot]);
                if (bmp != null) {
                    showPhoto(bmp);
                    background.setBackground(null);
                    front.setBackground(null);
                } else {
                    photo.setImageDrawable(null);
                    photo.setVisibility(View.GONE);
                    background.setBackgroundResource(DRAWN[slot][0]);
                    front.setBackgroundResource(DRAWN[slot][1]);
                }
                applyAccent(tint);
            });
        }).start();
    }

    /** Fades from the photo on screen to the next one. */
    private void showPhoto(final Bitmap bmp) {
        Drawable old = photo.getVisibility() == View.VISIBLE ? photo.getDrawable() : null;
        photo.setVisibility(View.VISIBLE);
        if (old == null) {
            photo.setImageBitmap(bmp);
            photo.setAlpha(0f);
            photo.animate().alpha(1f).setDuration(700).start();
            return;
        }
        final TransitionDrawable fade = new TransitionDrawable(new Drawable[]{old, new BitmapDrawable(getResources(), bmp)});
        fade.setCrossFadeEnabled(true);
        photo.setImageDrawable(fade);
        fade.startTransition(1500);
        // Then drop the old photo so only one is held in memory.
        photo.postDelayed(() -> {
            if (photo.getDrawable() == fade) photo.setImageBitmap(bmp);
        }, 1700);
    }

    /**
     * An accent colour from the photo: the strongest hue among its vivid pixels, made bright enough
     * for a focus ring. Falls back to the time of day's colour for grey or dark photos.
     */
    private static int accentFrom(Bitmap b, int fallback) {
        try {
            Bitmap small = Bitmap.createScaledBitmap(b, 32, 18, true);
            float[] weight = new float[12];
            float[] rs = new float[12];
            float[] gs = new float[12];
            float[] bs = new float[12];
            float[] hsv = new float[3];
            for (int y = 0; y < small.getHeight(); y++) {
                for (int x = 0; x < small.getWidth(); x++) {
                    int c = small.getPixel(x, y);
                    Color.colorToHSV(c, hsv);
                    if (hsv[1] < 0.2f || hsv[2] < 0.25f) continue;
                    float wgt = hsv[1] * hsv[2];
                    int bucket = Math.min(11, (int) (hsv[0] / 30f));
                    weight[bucket] += wgt;
                    rs[bucket] += Color.red(c) * wgt;
                    gs[bucket] += Color.green(c) * wgt;
                    bs[bucket] += Color.blue(c) * wgt;
                }
            }
            if (small != b) small.recycle();
            int best = 0;
            for (int i = 1; i < 12; i++) if (weight[i] > weight[best]) best = i;
            if (weight[best] < 2f) return fallback;
            int avg = Color.rgb((int) (rs[best] / weight[best]), (int) (gs[best] / weight[best]),
                    (int) (bs[best] / weight[best]));
            Color.colorToHSV(avg, hsv);
            hsv[1] = Math.max(0.35f, Math.min(0.7f, hsv[1]));
            hsv[2] = Math.max(0.92f, hsv[2]);
            return Color.HSVToColor(hsv);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    // ---- accent colour: focus rings and buttons ----

    private void applyAccent(int color) {
        accent = color;
        int[] pills = {R.id.btn_update, R.id.btn_wifi, R.id.btn_inputs, R.id.np_play, R.id.np_next};
        for (int id : pills) findViewById(id).setBackground(pill());
        for (int i = 0; i < pinnedRow.getChildCount(); i++) {
            View v = pinnedRow.getChildAt(i);
            if (v.isFocusable()) v.setBackground(ring(true));
        }
        for (int r = 0; r < grid.getChildCount(); r++) {
            LinearLayout row = (LinearLayout) grid.getChildAt(r);
            for (int i = 0; i < row.getChildCount(); i++) {
                View frame = row.getChildAt(i).findViewById(R.id.frame);
                if (frame != null) frame.setBackground(ring(false));
            }
        }
    }

    /** A focus ring in the accent colour: round for the dock, rounded rectangle for banners. */
    private Drawable ring(boolean round) {
        GradientDrawable on = new GradientDrawable();
        if (round) {
            on.setShape(GradientDrawable.OVAL);
            on.setStroke(dp(2), accent);
        } else {
            on.setCornerRadius(dp(13));
            on.setStroke(dp(3), accent);
        }
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[0], new GradientDrawable());
        return s;
    }

    private Drawable pill() {
        GradientDrawable on = new GradientDrawable();
        on.setColor(0xEB232833);
        on.setCornerRadius(dp(18));
        on.setStroke(dp(2), accent);
        GradientDrawable off = new GradientDrawable();
        off.setColor(0x8C0F1115);
        off.setCornerRadius(dp(18));
        off.setStroke(dp(1), 0x2EFFFFFF);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[0], off);
        return s;
    }

    private void showUpdate(String tag) {
        if (tag == null) {
            updateButton.setVisibility(View.GONE);
            return;
        }
        updateButton.setText("Update to " + tag.replace("v", ""));
        updateButton.setVisibility(View.VISIBLE);
    }

    /** Decodes assets/photos/<name>.<jpg|jpeg|webp|png> at about screen size, in 16-bit colour to save memory. */
    private Bitmap loadPhoto(String name, int w, int h) {
        for (String type : PHOTO_TYPES) {
            String path = "photos/" + name + type;
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                try (InputStream in = getAssets().open(path)) {
                    BitmapFactory.decodeStream(in, null, o);
                }
                if (o.outWidth <= 0) continue;
                int sample = 1;
                while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
                BitmapFactory.Options d = new BitmapFactory.Options();
                d.inSampleSize = sample;
                d.inPreferredConfig = Bitmap.Config.RGB_565;
                try (InputStream in = getAssets().open(path)) {
                    Bitmap b = BitmapFactory.decodeStream(in, null, d);
                    if (b != null) return b;
                }
            } catch (Exception ignored) {
                // Not there in this format; try the next.
            }
        }
        return null;
    }

    private void showWeather(Weather.Reading r) {
        android.content.SharedPreferences p = getSharedPreferences(Prefs.NAME, MODE_PRIVATE);
        if (r == null) {
            weatherBlock.setVisibility(View.GONE);
            boolean on = p.getBoolean(Prefs.WEATHER_ON, true);
            weatherHint.setText("Finding the weather…");
            weatherHint.setVisibility(on ? View.VISIBLE : View.GONE);
            return;
        }
        weatherHint.setVisibility(View.GONE);
        wxIcon.setImageResource(r.icon());
        wxTemp.setText(r.temp + "°");
        wxDesc.setText(r.desc + "  ·  H " + r.hi + "°  L " + r.lo + "°");
        wxRain.setText(r.rain);
        wxRain.setVisibility(r.rain.isEmpty() ? View.GONE : View.VISIBLE);
        wxCity.setText(r.city);
        wxCity.setVisibility(r.city.isEmpty() ? View.GONE : View.VISIBLE);
        weatherBlock.setVisibility(View.VISIBLE);
    }

    /** Asks once for the permission Android needs before it reveals the Wi-Fi network's name. */
    private void askForWifiNameOnce() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) return;
        android.content.SharedPreferences p = getSharedPreferences(Prefs.NAME, MODE_PRIVATE);
        if (p.getBoolean(Prefs.ASKED_LOCATION, false)) return;
        p.edit().putBoolean(Prefs.ASKED_LOCATION, true).apply();
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 7);
    }

    private void goHomeRow() {
        scroll.smoothScrollTo(0, 0);
        if (pinnedRow.getChildCount() > 0) pinnedRow.getChildAt(0).requestFocus();
    }

    // ---- building the screen ----

    private void reload() {
        dirty = false;
        List<AppStore.App> all = store.loadApps();
        apps = all;
        LayoutInflater inflater = getLayoutInflater();
        buildDock();

        grid.removeAllViews();
        List<AppStore.App> visible = store.visible(all);
        appCount.setText(visible.size() + " apps  ·  hold OK to add to the dock or hide");
        LinearLayout row = null;
        for (int i = 0; i < visible.size(); i++) {
            if (i % GRID_COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(18);
                grid.addView(row, lp);
            }
            final AppStore.App app = visible.get(i);
            View tile = inflater.inflate(R.layout.item_banner, row, false);
            bindTile(tile, app, true);
            tile.setOnLongClickListener(v -> {
                gridMenu(app);
                return true;
            });
            if (i < GRID_COLUMNS) {
                tile.setOnKeyListener((v, keyCode, event) -> {
                    if (keyCode == KeyEvent.KEYCODE_DPAD_UP && event.getAction() == KeyEvent.ACTION_DOWN) {
                        goHomeRow();
                        return true;
                    }
                    return false;
                });
            }
            row.addView(tile);
        }

        final String want = focusAfterReload;
        focusAfterReload = null;
        pinnedRow.post(() -> {
            View target = want == null ? null : findTile(want);
            if (target != null) {
                target.requestFocus();
            } else if (getCurrentFocus() == null || getCurrentFocus().getParent() == null) {
                goHomeRow();
            }
        });
    }

    /** The dock: pinned apps, the settings button, then up to four recently opened apps. */
    private void buildDock() {
        recentDirty = false;
        if (apps == null) return;
        View had = getCurrentFocus();
        boolean hadFocus = had != null && had.getParent() == pinnedRow;
        Object focusTag = hadFocus ? had.getTag() : null;
        LayoutInflater inflater = getLayoutInflater();

        pinnedRow.removeAllViews();
        List<AppStore.App> pinned = store.pinned(apps);
        for (final AppStore.App app : pinned) {
            View tile = inflater.inflate(R.layout.item_dock, pinnedRow, false);
            bindTile(tile, app, false);
            tile.setOnLongClickListener(v -> {
                if (moving == null) pinnedMenu(app, tile);
                return true;
            });
            tile.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.getAction() == KeyEvent.ACTION_DOWN) {
                    focusGrid(0);
                    return true;
                }
                return false;
            });
            pinnedRow.addView(tile);
        }
        pinnedRow.addView(settingsTile(inflater));

        List<AppStore.App> recent = store.recent(apps, MAX_RECENT_SHOWN);
        if (!recent.isEmpty()) {
            View divider = new View(this);
            divider.setBackgroundColor(0x40FFFFFF);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(30));
            lp.setMarginEnd(dp(12));
            pinnedRow.addView(divider, lp);
            for (AppStore.App app : recent) pinnedRow.addView(recentTile(inflater, app));
        }

        if (hadFocus) {
            View back = null;
            for (int i = 0; i < pinnedRow.getChildCount(); i++) {
                View v = pinnedRow.getChildAt(i);
                if (focusTag != null && focusTag.equals(v.getTag())) back = v;
            }
            if (back != null) back.requestFocus(); else goHomeRow();
        }
    }

    /** A smaller dock tile for an app opened recently. */
    private View recentTile(LayoutInflater inflater, final AppStore.App app) {
        final View tile = inflater.inflate(R.layout.item_dock, pinnedRow, false);
        tile.getLayoutParams().width = dp(44);
        tile.getLayoutParams().height = dp(44);
        bindTile(tile, app, false);
        tile.setTag(RECENT_TAG + app.pkg);
        tile.setContentDescription("Recent: " + app.label);
        tile.setOnLongClickListener(v -> {
            if (moving != null) return true;
            new AlertDialog.Builder(this)
                    .setTitle(app.label)
                    .setItems(new String[]{"Add to the dock", "Remove from recent"}, (d, which) -> {
                        if (which == 0) store.pin(app.pkg); else store.forgetRecent(app.pkg);
                        buildDock();
                        goHomeRow();
                    })
                    .show();
            return true;
        });
        tile.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.getAction() == KeyEvent.ACTION_DOWN) {
                focusGrid(0);
                return true;
            }
            return false;
        });
        return tile;
    }

    private void bindTile(final View tile, final AppStore.App app, final boolean inGrid) {
        if (inGrid) showBanner(tile, app); else showIcon(tile, app, true);
        tile.setTag(app.pkg);
        tile.setContentDescription(app.label);
        tile.setOnClickListener(v -> launch(app));
        if (inGrid) tile.findViewById(R.id.frame).setBackground(ring(false)); else tile.setBackground(ring(true));

        final TextView label = inGrid ? (TextView) tile.findViewById(R.id.label) : null;
        if (label != null) label.setText(app.label);

        tile.setOnFocusChangeListener((v, has) -> {
            float s = has ? (inGrid ? 1.14f : 1.18f) : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
            if (inGrid) {
                label.setTextColor(has ? 0xFFFFFFFF : getResources().getColor(R.color.text_dim, null));
                label.setTypeface(null, has ? Typeface.BOLD : Typeface.NORMAL);
                v.setElevation(has ? dp(10) : 0);
                if (has) scrollToShow(v);
            } else if (has) {
                scroll.smoothScrollTo(0, 0);
                showBubble(v, app.label);
            } else {
                pinnedRow.post(() -> {
                    View f = getCurrentFocus();
                    if (f == null || f.getParent() != pinnedRow) bubble.setVisibility(View.INVISIBLE);
                });
            }
        });
    }

    /** The last dock item: press for the TV's settings, hold for Quiet Home's own. */
    private View settingsTile(LayoutInflater inflater) {
        View tile = inflater.inflate(R.layout.item_dock, pinnedRow, false);
        ImageView iv = tile.findViewById(R.id.icon);
        iv.setImageResource(R.drawable.ic_settings);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        tile.setBackground(ring(true));
        tile.setContentDescription(getString(R.string.settings));
        tile.setOnClickListener(v -> openTvSettings());
        tile.setOnLongClickListener(v -> {
            if (moving == null) startActivity(new Intent(this, SettingsActivity.class));
            return true;
        });
        tile.setOnFocusChangeListener((v, has) -> {
            float s = has ? 1.18f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
            if (has) {
                scroll.smoothScrollTo(0, 0);
                showBubble(v, "Settings  ·  hold for Quiet Home");
            } else {
                pinnedRow.post(() -> {
                    View f = getCurrentFocus();
                    if (f == null || f.getParent() != pinnedRow) bubble.setVisibility(View.INVISIBLE);
                });
            }
        });
        tile.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.getAction() == KeyEvent.ACTION_DOWN) {
                focusGrid(0);
                return true;
            }
            return false;
        });
        return tile;
    }

    /** All apps card: the app's TV banner, else its icon (or first letter) on a dark card. */
    private void showBanner(View tile, AppStore.App app) {
        ImageView banner = tile.findViewById(R.id.banner);
        ImageView icon = tile.findViewById(R.id.icon);
        TextView mono = tile.findViewById(R.id.monogram);
        banner.setClipToOutline(true);
        icon.setVisibility(View.GONE);
        mono.setVisibility(View.GONE);
        if (app.banner != null) {
            banner.setImageDrawable(app.banner);
        } else if (app.icon != null) {
            banner.setImageDrawable(null);
            icon.setImageDrawable(app.icon);
            icon.setVisibility(View.VISIBLE);
        } else {
            banner.setImageDrawable(null);
            mono.setText(app.label.isEmpty() ? "?" : app.label.substring(0, 1).toUpperCase());
            mono.setVisibility(View.VISIBLE);
        }
    }

    /** The app's name in a small label above its dock icon. */
    private void showBubble(final View item, CharSequence name) {
        bubble.setText(name);
        bubble.setVisibility(View.VISIBLE);
        bubble.post(() -> {
            float centre = pinnedRow.getLeft() + item.getLeft() + item.getWidth() / 2f;
            bubble.setX(centre - bubble.getWidth() / 2f);
        });
    }

    /** Fills a dock circle with the app's icon, banner or first letter. */
    private void showIcon(View tile, AppStore.App app, boolean round) {
        ImageView iv = tile.findViewById(R.id.icon);
        TextView mono = tile.findViewById(R.id.monogram);
        iv.setClipToOutline(true);
        iv.setVisibility(View.VISIBLE);
        mono.setVisibility(View.GONE);
        if (app.style == AppStore.FILL && app.icon != null) {
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setPadding(0, 0, 0, 0);
            iv.setImageDrawable(app.icon);
        } else if (app.style == AppStore.FIT && app.icon != null) {
            int pad = dp(round ? 8 : 14);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(pad, pad, pad, pad);
            iv.setImageDrawable(app.icon);
        } else if (app.banner != null) {
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setPadding(0, 0, 0, 0);
            iv.setImageDrawable(app.banner);
        } else {
            iv.setVisibility(View.GONE);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(MONOGRAM_COLORS[(app.pkg.hashCode() & 0x7fffffff) % MONOGRAM_COLORS.length]);
            if (round) bg.setShape(GradientDrawable.OVAL); else bg.setCornerRadius(dp(19));
            mono.setBackground(bg);
            mono.setText(app.label.isEmpty() ? "?" : app.label.substring(0, 1).toUpperCase());
            mono.setVisibility(View.VISIBLE);
        }
    }

    /** Keeps a focused All apps card on screen, with the section title visible where possible. */
    private void scrollToShow(View tile) {
        View row = (View) tile.getParent();
        int rowTop = allSection.getTop() + grid.getTop() + row.getTop();
        int rowBottom = rowTop + row.getHeight();
        int viewport = scroll.getHeight();
        int target = allSection.getTop();
        if (rowBottom + dp(30) > target + viewport) target = rowBottom + dp(30) - viewport;
        scroll.smoothScrollTo(0, target);
    }

    private View findTile(String pkg) {
        for (int i = 0; i < pinnedRow.getChildCount(); i++) {
            View v = pinnedRow.getChildAt(i);
            if (pkg.equals(v.getTag())) return v;
        }
        return null;
    }

    private void focusGrid(int index) {
        if (grid.getChildCount() == 0) return;
        LinearLayout first = (LinearLayout) grid.getChildAt(0);
        if (first.getChildCount() > index) first.getChildAt(index).requestFocus();
    }

    // ---- actions ----

    private void launch(AppStore.App app) {
        store.noteLaunch(app.pkg);
        recentDirty = true;
        try {
            startActivity(app.launchIntent());
        } catch (Exception e) {
            Intent fallback = launchIntentFor(app.pkg);
            if (fallback != null) {
                try {
                    startActivity(fallback);
                    return;
                } catch (Exception ignored) {
                }
            }
            Toast.makeText(this, "Can't open " + app.label, Toast.LENGTH_SHORT).show();
        }
    }

    private Intent launchIntentFor(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        return i;
    }

    private void pinnedMenu(final AppStore.App app, final View tile) {
        String[] items = {"Move", "Remove from the dock", "Hide app", "App info"};
        new AlertDialog.Builder(this)
                .setTitle(app.label)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: startMove(tile); return;
                        case 1: store.unpin(app.pkg); break;
                        case 2: store.hide(app.pkg); break;
                        default: appInfo(app.pkg); return;
                    }
                    reload();
                })
                .show();
    }

    // ---- move mode: the left and right arrows carry the app along the dock, OK drops it ----

    private void startMove(View tile) {
        moving = tile;
        tile.requestFocus();
        tile.animate().scaleX(1.3f).scaleY(1.3f).translationY(-dp(6)).setDuration(120).start();
        showBubble(tile, "◀  " + tile.getContentDescription() + "  ▶");
        focusLabel.setText("Use ◀ ▶ to move it  ·  OK to place");
    }

    private void shiftMoving(int delta) {
        int i = pinnedRow.indexOfChild(moving);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= pinnedRow.getChildCount()) return;
        View other = pinnedRow.getChildAt(j);
        if (other.getTag() == null || other.getTag().toString().startsWith(RECENT_TAG)) return;
        pinnedRow.removeViewAt(j);
        pinnedRow.addView(other, i);
        moving.requestFocus();
        final View m = moving;
        pinnedRow.post(() -> showBubble(m, bubble.getText()));
    }

    private void finishMove() {
        View tile = moving;
        moving = null;
        List<String> order = new ArrayList<>();
        for (int i = 0; i < pinnedRow.getChildCount(); i++) {
            Object tag = pinnedRow.getChildAt(i).getTag();
            if (tag != null && !tag.toString().startsWith(RECENT_TAG)) order.add(tag.toString());
        }
        store.setPinned(order);
        tile.animate().scaleX(1.18f).scaleY(1.18f).translationY(0).setDuration(120).start();
        focusLabel.setText(hasMediaAccess(this) ? R.string.hint : R.string.hint_media);
        showBubble(tile, tile.getContentDescription());
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (moving != null) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) shiftMoving(k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                    || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A
                    || k == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) finishMove();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ---- network pill ----

    private void updateNetwork() {
        String text = "Offline";
        int icon = R.drawable.ic_wifi_off;
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            if (caps != null) {
                icon = R.drawable.ic_wifi;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                    text = "Ethernet";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    text = wifiName();
                } else {
                    text = "Connected";
                }
            }
        } catch (RuntimeException ignored) {
        }
        wifiButton.setText(text);
        wifiButton.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
    }

    /** The network's name, which Android only shares with apps that have location access. */
    private String wifiName() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return "Wi-Fi";
        }
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            if (ssid == null || ssid.contains("unknown ssid") || ssid.isEmpty()) return "Wi-Fi";
            if (ssid.length() > 1 && ssid.startsWith("\"") && ssid.endsWith("\"")) {
                ssid = ssid.substring(1, ssid.length() - 1);
            }
            return ssid;
        } catch (RuntimeException e) {
            return "Wi-Fi";
        }
    }

    private void onWifiClicked() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 7);
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
        } catch (Exception e) {
            openTvSettings();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        updateNetwork();
    }

    // ---- now playing ----

    private ComponentName listenerName() {
        return new ComponentName(this, NowPlayingListener.class);
    }

    static boolean hasMediaAccess(Context ctx) {
        ComponentName me = new ComponentName(ctx, NowPlayingListener.class);
        if (Build.VERSION.SDK_INT >= 27) {
            try {
                NotificationManager nm = ctx.getSystemService(NotificationManager.class);
                if (nm != null) return nm.isNotificationListenerAccessGranted(me);
            } catch (RuntimeException ignored) {
            }
        }
        String enabled = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.contains(me.flattenToString());
    }

    private void startMedia() {
        if (!hasMediaAccess(this)) {
            nowPlaying.setVisibility(View.GONE);
            focusLabel.setText(R.string.hint_media);
            return;
        }
        if (moving == null) focusLabel.setText(R.string.hint);
        try {
            sessions = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            sessions.addOnActiveSessionsChangedListener(sessionsListener, listenerName());
            pickSession();
        } catch (RuntimeException e) {
            sessions = null;
            nowPlaying.setVisibility(View.GONE);
        }
    }

    private void stopMedia() {
        if (current != null) {
            current.unregisterCallback(mediaCallback);
            current = null;
        }
        if (sessions != null) {
            try {
                sessions.removeOnActiveSessionsChangedListener(sessionsListener);
            } catch (RuntimeException ignored) {
            }
            sessions = null;
        }
    }

    /** Follows the app that is playing, or else the one most recently paused. */
    private void pickSession() {
        if (sessions == null) return;
        List<MediaController> list;
        try {
            list = sessions.getActiveSessions(listenerName());
        } catch (RuntimeException e) {
            return;
        }
        MediaController best = null;
        for (MediaController c : list) {
            PlaybackState st = c.getPlaybackState();
            if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
                best = c;
                break;
            }
            if (best == null && c.getMetadata() != null) best = c;
        }
        if (current != null && (best == null || !current.getSessionToken().equals(best.getSessionToken()))) {
            current.unregisterCallback(mediaCallback);
            current = null;
        }
        if (best != null && current == null) {
            current = best;
            current.registerCallback(mediaCallback);
        }
        showNowPlaying();
    }

    private void showNowPlaying() {
        MediaController c = current;
        MediaMetadata m = c == null ? null : c.getMetadata();
        PlaybackState st = c == null ? null : c.getPlaybackState();
        int state = st == null ? PlaybackState.STATE_NONE : st.getState();
        boolean active = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_PAUSED
                || state == PlaybackState.STATE_BUFFERING;
        if (m == null || !active) {
            nowPlaying.setVisibility(View.GONE);
            return;
        }
        String title = firstOf(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String artist = firstOf(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (title == null) {
            nowPlaying.setVisibility(View.GONE);
            return;
        }
        String app = appLabel(c.getPackageName());
        npTitle.setText(title);
        npSub.setText(artist == null ? app : artist + "  ·  " + app);

        Bitmap art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        npArt.setClipToOutline(true);
        if (art != null) {
            npArt.setImageBitmap(art);
        } else {
            try {
                npArt.setImageDrawable(getPackageManager().getApplicationIcon(c.getPackageName()));
            } catch (Exception e) {
                npArt.setImageDrawable(null);
            }
        }
        npPlay.setImageResource(state == PlaybackState.STATE_PLAYING ? R.drawable.ic_pause : R.drawable.ic_play);
        nowPlaying.setVisibility(View.VISIBLE);
    }

    private static String firstOf(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence v = m.getText(k);
            if (v != null && v.length() > 0) return v.toString();
        }
        return null;
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private void gridMenu(final AppStore.App app) {
        final boolean pinned = store.isPinned(app.pkg);
        String[] items = {pinned ? "Remove from the dock" : "Add to the dock", "Hide app", "App info"};
        new AlertDialog.Builder(this)
                .setTitle(app.label)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        if (pinned) store.unpin(app.pkg); else store.pin(app.pkg);
                    } else if (which == 1) {
                        store.hide(app.pkg);
                    } else {
                        appInfo(app.pkg);
                        return;
                    }
                    reload();
                })
                .show();
    }

    private void appInfo(String pkg) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
        } catch (Exception e) {
            Toast.makeText(this, "App info isn't available on this TV", Toast.LENGTH_SHORT).show();
        }
    }

    private void openTvSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "Settings isn't available", Toast.LENGTH_SHORT).show();
        }
    }

    /** Lists the TV's inputs (HDMI, AV, tuner) and opens the one picked. */
    private void showInputs() {
        final List<CharSequence> labels = new ArrayList<>();
        final List<Intent> intents = new ArrayList<>();
        Intent live = null;
        for (String pkg : LIVE_TV_PACKAGES) {
            live = launchIntentFor(pkg);
            if (live != null) break;
        }
        final Intent liveTv = live;

        try {
            TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim != null) {
                for (TvInputInfo info : tim.getTvInputList()) {
                    if (info.isHidden(this)) continue;
                    CharSequence label = info.loadCustomLabel(this);
                    if (label == null || label.length() == 0) label = info.loadLabel(this);
                    if (label == null || label.length() == 0) continue;
                    Intent open;
                    if (info.isPassthroughInput()) {
                        open = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.getId()));
                        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    } else if (liveTv != null) {
                        open = liveTv;
                    } else {
                        continue;
                    }
                    labels.add(label);
                    intents.add(open);
                }
            }
        } catch (Exception ignored) {
        }

        if (liveTv != null) {
            labels.add("Live TV app");
            intents.add(liveTv);
        }
        if (labels.isEmpty()) {
            Toast.makeText(this, "No TV inputs found", Toast.LENGTH_SHORT).show();
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Inputs")
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    try {
                        startActivity(intents.get(which));
                    } catch (Exception e) {
                        if (liveTv != null) {
                            try {
                                startActivity(liveTv);
                                return;
                            } catch (Exception ignored) {
                            }
                        }
                        Toast.makeText(this, "Couldn't switch input", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
