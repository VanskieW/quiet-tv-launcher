package io.github.vanskiew.quiettv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {

    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);

        final EditText city = findViewById(R.id.city);
        final CheckBox weatherOn = findViewById(R.id.weather_on);
        final CheckBox clockTz = findViewById(R.id.clock_tz);
        final RadioGroup background = findViewById(R.id.background);
        final Button save = findViewById(R.id.save);
        TextView now = findViewById(R.id.location_now);

        city.setText(prefs.getString(Prefs.CITY, ""));
        weatherOn.setChecked(prefs.getBoolean(Prefs.WEATHER_ON, true));
        clockTz.setChecked(prefs.getBoolean(Prefs.CLOCK_TZ_ON, true));
        String bg = prefs.getString(Prefs.BACKGROUND, Prefs.BG_SCENES);
        background.check(Prefs.BG_WALLPAPER.equals(bg) ? R.id.bg_wallpaper
                : Prefs.BG_PLAIN.equals(bg) ? R.id.bg_plain : R.id.bg_scenes);

        Weather.Reading reading = Weather.Reading.parse(prefs.getString(Prefs.WEATHER_TEXT, null));
        String[] slotNames = {"Dawn", "Day", "Dusk", "Night"};
        String sun = reading != null && reading.sunrise > 0
                ? "sunrise " + hhmm(reading.sunrise) + ", sunset " + hhmm(reading.sunset)
                : "sun times not known yet, using 06:20 and 18:40";
        ((TextView) findViewById(R.id.bg_now)).setText("Now showing: "
                + slotNames[MainActivity.slotNow(this, reading)] + "  ·  " + sun);

        String manual = prefs.getString(Prefs.CITY, "");
        String auto = prefs.getString(Prefs.AUTO_CITY, "");
        String tz = prefs.getString(Prefs.TIME_ZONE, "");
        now.setText((manual.isEmpty()
                ? "Detected from your internet connection" + (auto.isEmpty() ? "" : ": " + auto)
                : "Set by you: " + manual)
                + (tz.isEmpty() ? "" : "  ·  time zone " + tz));

        save.setOnClickListener(v -> {
            final String name = city.getText().toString().trim();
            final String bgChoice = background.getCheckedRadioButtonId() == R.id.bg_wallpaper ? Prefs.BG_WALLPAPER
                    : background.getCheckedRadioButtonId() == R.id.bg_plain ? Prefs.BG_PLAIN : Prefs.BG_SCENES;
            SharedPreferences.Editor e = prefs.edit()
                    .putBoolean(Prefs.WEATHER_ON, weatherOn.isChecked())
                    .putBoolean(Prefs.CLOCK_TZ_ON, clockTz.isChecked())
                    .putString(Prefs.BACKGROUND, bgChoice)
                    .remove(Prefs.WEATHER_TEXT)
                    .putLong(Prefs.WEATHER_AT, 0L);

            if (name.isEmpty()) {
                // Back to automatic: forget the typed city and look the location up again.
                e.remove(Prefs.CITY).remove(Prefs.LAT).remove(Prefs.LON).putLong(Prefs.AUTO_AT, 0L).apply();
                toast("Saved. Location will come from your internet connection.");
                finish();
                return;
            }
            if (name.equals(prefs.getString(Prefs.CITY, "")) && !prefs.getString(Prefs.LAT, "").isEmpty()) {
                e.apply();
                toast("Saved");
                finish();
                return;
            }
            e.apply();
            save.setEnabled(false);
            Weather.findPlace(this, name, new Weather.PlaceCallback() {
                @Override
                public void onPlace(String label, String lat, String lon) {
                    prefs.edit()
                            .putString(Prefs.CITY, label.contains(",") ? label.substring(0, label.indexOf(',')) : label)
                            .putString(Prefs.LAT, lat)
                            .putString(Prefs.LON, lon)
                            .remove(Prefs.WEATHER_TEXT)
                            .remove(Prefs.TIME_ZONE)
                            .putLong(Prefs.WEATHER_AT, 0L)
                            .apply();
                    toast("Location set to " + label);
                    finish();
                }

                @Override
                public void onError(String message) {
                    save.setEnabled(true);
                    toast(message);
                }
            });
        });

        findViewById(R.id.np_access).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (Exception ex) {
                TextView status = findViewById(R.id.np_status);
                status.setText("This TV hides that screen. From a computer on the same Wi-Fi, run:\n"
                        + "adb shell cmd notification allow_listener " + getPackageName()
                        + "/" + NowPlayingListener.class.getName());
            }
        });

        findViewById(R.id.unhide).setOnClickListener(v -> {
            new AppStore(this).unhideAll();
            toast("Hidden apps are back in All apps");
        });
        findViewById(R.id.reset_row).setOnClickListener(v -> {
            new AppStore(this).resetPins();
            toast("App row reset");
        });

        findViewById(R.id.update_check).setOnClickListener(v -> {
            setUpdateStatus("Checking…", false);
            Updater.check(this, true, (tag, error) -> {
                if (error != null) setUpdateStatus(error, false);
                else if (tag == null) setUpdateStatus("You have the latest version.", false);
                else setUpdateStatus("Quiet Home " + tag.replace("v", "") + " is available.", true);
            });
        });
        findViewById(R.id.update_install).setOnClickListener(v -> startUpdate(this));
        String pending = Updater.pendingTag(this);
        setUpdateStatus(pending == null ? "Quiet Home checks GitHub for new versions twice a day."
                : "Quiet Home " + pending.replace("v", "") + " is available.", pending != null);

        TextView version = findViewById(R.id.version);
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            version.setText("Quiet Home " + pi.versionName + "  ·  github.com/VanskieW/quiet-tv-launcher");
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        TextView status = findViewById(R.id.np_status);
        if (MainActivity.hasMediaAccess(this)) {
            status.setText("On. The home screen shows what Spotify, YouTube and other apps are playing.");
        } else {
            status.setText("Off. Android only shares what's playing with apps given notification access. "
                    + "Press Allow access. If your TV has no such screen, run this from a computer on the same Wi-Fi:\n"
                    + "adb shell cmd notification allow_listener " + getPackageName()
                    + "/" + NowPlayingListener.class.getName());
        }
    }

    private void setUpdateStatus(String text, boolean canInstall) {
        ((TextView) findViewById(R.id.update_status)).setText(text);
        findViewById(R.id.update_install).setVisibility(canInstall ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    /** Installs the pending update, first asking for (or explaining) the install permission. */
    static void startUpdate(final Activity act) {
        if (!Updater.mayInstall(act)) {
            try {
                act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        android.net.Uri.parse("package:" + act.getPackageName())));
                Toast.makeText(act, "Allow Quiet Home to install apps, then press Back and try again",
                        Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                new android.app.AlertDialog.Builder(act)
                        .setTitle("Allow updates")
                        .setMessage("This TV hides the screen that lets Quiet Home install updates. "
                                + "From a computer on the same Wi-Fi, run once:\n\n" + Updater.grantCommand(act))
                        .setPositiveButton("OK", null)
                        .show();
            }
            return;
        }
        Updater.install(act, (text, done) -> Toast.makeText(act, text,
                done ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show());
    }

    private static String hhmm(int minutes) {
        return String.format(java.util.Locale.US, "%02d:%02d", minutes / 60, minutes % 60);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
