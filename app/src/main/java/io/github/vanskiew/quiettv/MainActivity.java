package io.github.vanskiew.quiettv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextClock;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class MainActivity extends Activity {

    private static final int GRID_COLUMNS = 5;
    private static final int[] MONOGRAM_COLORS = {
            0xFFC2413A, 0xFF1F5E8C, 0xFF2F7A5B, 0xFFB0661F, 0xFF4A4F8C, 0xFF7A3F7A, 0xFF3F6F7A,
    };
    private static final int[] SCENES = {
            R.drawable.scene_dusk, R.drawable.scene_savanna, R.drawable.scene_lake, R.drawable.scene_highlands,
    };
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
    private TextView weatherView;
    private TextView focusLabel;
    private TextView bubble;
    private TextClock clock;
    private TextClock date;
    private View background;
    private int backgroundShown = -1;
    private boolean dirty = true;
    private String focusAfterReload;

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
        weatherView = findViewById(R.id.weather);
        focusLabel = findViewById(R.id.focus_label);
        bubble = findViewById(R.id.bubble);
        clock = findViewById(R.id.clock);
        date = findViewById(R.id.date);
        background = findViewById(R.id.background);

        View home = findViewById(R.id.home_section);
        home.getLayoutParams().height = getResources().getDisplayMetrics().heightPixels;
        allSection.setMinimumHeight(getResources().getDisplayMetrics().heightPixels);

        View inputs = findViewById(R.id.btn_inputs);
        inputs.setOnClickListener(v -> showInputs());
        View settings = findViewById(R.id.btn_settings);
        settings.setOnClickListener(v -> openTvSettings());
        settings.setOnLongClickListener(v -> {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        });
        View.OnFocusChangeListener toTop = (v, has) -> {
            if (has) scroll.smoothScrollTo(0, 0);
        };
        inputs.setOnFocusChangeListener(toTop);
        settings.setOnFocusChangeListener(toTop);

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
        applyBackground();
        if (dirty) reload();
        Weather.refresh(this, (text, timeZone) -> {
            weatherView.setText(text);
            weatherView.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            String tz = timeZone.isEmpty() ? null : timeZone;
            clock.setTimeZone(tz);
            date.setTimeZone(tz);
        });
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
        super.onDestroy();
    }

    /** Scenes (one per day), the TV's own wallpaper, or plain dark. */
    private void applyBackground() {
        String mode = getSharedPreferences(Prefs.NAME, MODE_PRIVATE).getString(Prefs.BACKGROUND, Prefs.BG_SCENES);
        int want;
        if (Prefs.BG_WALLPAPER.equals(mode)) {
            want = 0;
        } else if (Prefs.BG_PLAIN.equals(mode)) {
            want = 1;
        } else {
            want = SCENES[Calendar.getInstance().get(Calendar.DAY_OF_YEAR) % SCENES.length];
        }
        if (want == backgroundShown) return;
        backgroundShown = want;
        if (want == 0) {
            background.setBackground(null);
        } else if (want == 1) {
            background.setBackgroundColor(0xFF0F1115);
        } else {
            background.setBackgroundResource(want);
        }
    }

    private void goHomeRow() {
        scroll.smoothScrollTo(0, 0);
        if (pinnedRow.getChildCount() > 0) pinnedRow.getChildAt(0).requestFocus();
    }

    // ---- building the screen ----

    private void reload() {
        dirty = false;
        List<AppStore.App> all = store.loadApps();
        LayoutInflater inflater = getLayoutInflater();

        pinnedRow.removeAllViews();
        List<AppStore.App> pinned = store.pinned(all);
        for (final AppStore.App app : pinned) {
            View tile = inflater.inflate(R.layout.item_dock, pinnedRow, false);
            bindTile(tile, app, false);
            tile.setOnLongClickListener(v -> {
                pinnedMenu(app);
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

        grid.removeAllViews();
        List<AppStore.App> visible = store.visible(all);
        LinearLayout row = null;
        for (int i = 0; i < visible.size(); i++) {
            if (i % GRID_COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(14);
                grid.addView(row, lp);
            }
            final AppStore.App app = visible.get(i);
            View tile = inflater.inflate(R.layout.item_icon, row, false);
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

    private void bindTile(final View tile, final AppStore.App app, final boolean inGrid) {
        showIcon(tile, app, !inGrid);
        tile.setTag(app.pkg);
        tile.setContentDescription(app.label);
        tile.setOnClickListener(v -> launch(app));

        final TextView label = inGrid ? (TextView) tile.findViewById(R.id.label) : null;
        final View dot = inGrid ? tile.findViewById(R.id.dot) : null;
        if (label != null) label.setText(app.label);

        tile.setOnFocusChangeListener((v, has) -> {
            float s = has ? (inGrid ? 1.08f : 1.18f) : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
            if (inGrid) {
                label.setTextColor(has ? 0xFFFFFFFF : getResources().getColor(R.color.text_dim, null));
                label.setTypeface(null, has ? Typeface.BOLD : Typeface.NORMAL);
                dot.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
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

    /** The app's name in a small label above its dock icon. */
    private void showBubble(final View item, CharSequence name) {
        bubble.setText(name);
        bubble.setVisibility(View.VISIBLE);
        bubble.post(() -> {
            float centre = pinnedRow.getLeft() + item.getLeft() + item.getWidth() / 2f;
            bubble.setX(centre - bubble.getWidth() / 2f);
        });
    }

    /** Fills a dock circle or grid square with the app's icon, banner or first letter. */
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

    /** Keeps a focused All apps tile on screen, with the section title visible where possible. */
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

    private void pinnedMenu(final AppStore.App app) {
        String[] items = {"Move left", "Move right", "Remove from the dock", "Hide app", "App info"};
        new AlertDialog.Builder(this)
                .setTitle(app.label)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: store.move(app.pkg, -1); focusAfterReload = app.pkg; break;
                        case 1: store.move(app.pkg, 1); focusAfterReload = app.pkg; break;
                        case 2: store.unpin(app.pkg); break;
                        case 3: store.hide(app.pkg); break;
                        default: appInfo(app.pkg); return;
                    }
                    reload();
                })
                .show();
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
