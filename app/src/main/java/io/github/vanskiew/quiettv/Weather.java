package io.github.vanskiew.quiettv;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Current weather from Open-Meteo (free, no key). Fetched only when the home screen resumes and
 * the cached reading is older than 30 minutes. No background service.
 */
final class Weather {

    interface Callback {
        void onText(String text);
    }

    interface PlaceCallback {
        void onPlace(String name, String lat, String lon);
        void onError(String message);
    }

    private static final long MAX_AGE_MS = 30L * 60L * 1000L;
    private static volatile boolean busy;

    private Weather() {}

    static void refresh(final Activity act, final Callback cb) {
        final SharedPreferences p = act.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
        if (!p.getBoolean(Prefs.WEATHER_ON, true)) {
            cb.onText("");
            return;
        }
        final String lat = p.getString(Prefs.LAT, "");
        final String lon = p.getString(Prefs.LON, "");
        final String city = p.getString(Prefs.CITY, "");
        if (lat.isEmpty() || lon.isEmpty()) {
            cb.onText("Hold Settings to set your city for weather");
            return;
        }
        String cached = p.getString(Prefs.WEATHER_TEXT, "");
        cb.onText(cached);
        boolean fresh = System.currentTimeMillis() - p.getLong(Prefs.WEATHER_AT, 0L) < MAX_AGE_MS;
        if ((fresh && !cached.isEmpty()) || busy) return;
        busy = true;
        new Thread(() -> {
            try {
                String url = "https://api.open-meteo.com/v1/forecast?latitude=" + enc(lat)
                        + "&longitude=" + enc(lon)
                        + "&current=temperature_2m,weather_code"
                        + "&daily=temperature_2m_max,temperature_2m_min"
                        + "&timezone=auto&forecast_days=1";
                JSONObject j = new JSONObject(get(url));
                JSONObject cur = j.getJSONObject("current");
                JSONObject daily = j.getJSONObject("daily");
                long t = Math.round(cur.getDouble("temperature_2m"));
                long hi = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0));
                long lo = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0));
                final String text = t + "°  " + describe(cur.getInt("weather_code"))
                        + "  ·  H " + hi + "°  L " + lo + "°"
                        + (city.isEmpty() ? "" : "  ·  " + city);
                p.edit().putString(Prefs.WEATHER_TEXT, text)
                        .putLong(Prefs.WEATHER_AT, System.currentTimeMillis()).apply();
                act.runOnUiThread(() -> {
                    if (!act.isFinishing()) cb.onText(text);
                });
            } catch (Exception ignored) {
                // Offline or the service is down: keep showing the last reading.
            } finally {
                busy = false;
            }
        }).start();
    }

    /** Looks a city name up with Open-Meteo's geocoding service. Calls back on the UI thread. */
    static void findPlace(final Activity act, final String name, final PlaceCallback cb) {
        new Thread(() -> {
            try {
                String url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" + enc(name);
                JSONObject j = new JSONObject(get(url));
                JSONArray results = j.optJSONArray("results");
                if (results == null || results.length() == 0) {
                    act.runOnUiThread(() -> cb.onError("No place called \"" + name + "\" found"));
                    return;
                }
                JSONObject r = results.getJSONObject(0);
                final String label = r.optString("name", name)
                        + (r.has("country") ? ", " + r.optString("country") : "");
                final String lat = String.valueOf(r.getDouble("latitude"));
                final String lon = String.valueOf(r.getDouble("longitude"));
                act.runOnUiThread(() -> cb.onPlace(label, lat, lon));
            } catch (Exception e) {
                act.runOnUiThread(() -> cb.onError("Couldn't reach the weather service. Check the internet connection."));
            }
        }).start();
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    /** WMO weather codes, as Open-Meteo documents them. */
    static String describe(int code) {
        if (code == 0) return "Clear";
        if (code <= 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Fog";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code == 85 || code == 86) return "Snow showers";
        if (code >= 95) return "Thunderstorm";
        return "—";
    }
}
