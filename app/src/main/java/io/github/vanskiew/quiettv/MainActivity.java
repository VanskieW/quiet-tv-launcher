package io.github.vanskiew.quiettv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final int GRID_COLUMNS = 6;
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
        if (dirty) reload();
        Weather.refresh(this, text -> {
            weatherView.setText(text);
            weatherView.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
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
            View tile = inflater.inflate(R.layout.item_app, pinnedRow, false);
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
                lp.bottomMargin = dp(10);
                grid.addView(row, lp);
            }
            final AppStore.App app = visible.get(i);
            View tile = inflater.inflate(R.layout.item_app_small, row, false);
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
        if (row != null) {
            // Keep the last row's tiles the same width as the others.
            for (int k = row.getChildCount(); k < GRID_COLUMNS; k++) {
                View spacer = new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
                lp.setMarginEnd(dp(14));
                row.addView(spacer, lp);
            }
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

    private void bindTile(View tile, final AppStore.App app, final boolean inGrid) {
        ((ImageView) tile.findViewById(R.id.icon)).setImageDrawable(app.icon);
        ((TextView) tile.findViewById(R.id.label)).setText(app.label);
        tile.setTag(app.pkg);
        tile.setContentDescription(app.label);
        tile.setOnClickListener(v -> launch(app));
        tile.setOnFocusChangeListener((v, has) -> {
            float s = has ? 1.08f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
            if (has) scroll.smoothScrollTo(0, inGrid ? allSection.getTop() : 0);
        });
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
        String[] items = {"Move left", "Move right", "Remove from this row", "Hide app", "App info"};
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
        String[] items = {pinned ? "Remove from home row" : "Add to home row", "Hide app", "App info"};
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
