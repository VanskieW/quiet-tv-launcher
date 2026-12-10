package io.github.vanskiew.quiettv;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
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
        final Button save = findViewById(R.id.save);
        city.setText(prefs.getString(Prefs.CITY, ""));
        weatherOn.setChecked(prefs.getBoolean(Prefs.WEATHER_ON, true));

        save.setOnClickListener(v -> {
            final String name = city.getText().toString().trim();
            final boolean on = weatherOn.isChecked();
            if (name.isEmpty() || !on) {
                prefs.edit().putBoolean(Prefs.WEATHER_ON, on).remove(Prefs.WEATHER_TEXT)
                        .putLong(Prefs.WEATHER_AT, 0L).apply();
                toast("Saved");
                finish();
                return;
            }
            save.setEnabled(false);
            Weather.findPlace(this, name, new Weather.PlaceCallback() {
                @Override
                public void onPlace(String label, String lat, String lon) {
                    prefs.edit()
                            .putString(Prefs.CITY, label.contains(",") ? label.substring(0, label.indexOf(',')) : label)
                            .putString(Prefs.LAT, lat)
                            .putString(Prefs.LON, lon)
                            .putBoolean(Prefs.WEATHER_ON, true)
                            .remove(Prefs.WEATHER_TEXT)
                            .putLong(Prefs.WEATHER_AT, 0L)
                            .apply();
                    toast("Weather set to " + label);
                    finish();
                }

                @Override
                public void onError(String message) {
                    save.setEnabled(true);
                    toast(message);
                }
            });
        });

        findViewById(R.id.unhide).setOnClickListener(v -> {
            new AppStore(this).unhideAll();
            toast("Hidden apps are back in All apps");
        });
        findViewById(R.id.reset_row).setOnClickListener(v -> {
            new AppStore(this).resetPins();
            toast("App row reset");
        });

        TextView version = findViewById(R.id.version);
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            version.setText("Quiet Home " + pi.versionName + " · github.com/VanskieW/quiet-tv-launcher");
        } catch (Exception ignored) {
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
