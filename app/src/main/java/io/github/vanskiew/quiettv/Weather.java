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
 * Weather and time zone for the home screen.
 *
 * Location: a city the user typed, or else an approximate one from the internet connection's
 * address (ipinfo.io, then ipwho.is), looked up at most every 12 hours. Weather and the location's
 * time zone come from Open-Meteo, at most every 30 minutes, only when the home screen resumes.
 * There is no background service.
 */
final class Weather {

    /** One weather reading, ready to show. */
    static final class Reading {
        final long temp;
        final String desc;
        final long hi;
        final long lo;
        final String city;
        final int code;
        final boolean day;
        /** e.g. "Rain likely from 4 pm (70%)", or empty. */
        final String rain;
        /** Today's sunrise and sunset in minutes after midnight, location time; -1 when unknown. */
        final int sunrise;
        final int sunset;

        Reading(long temp, String desc, long hi, long lo, String city, int code, boolean day,
                String rain, int sunrise, int sunset) {
            this.temp = temp;
            this.desc = desc;
            this.hi = hi;
            this.lo = lo;
            this.city = city;
            this.code = code;
            this.day = day;
            this.rain = rain;
            this.sunrise = sunrise;
            this.sunset = sunset;
        }

        String store() {
            return temp + "|" + desc + "|" + hi + "|" + lo + "|" + city.replace("|", " ") + "|" + code + "|" + (day ? 1 : 0)
                    + "|" + rain.replace("|", " ") + "|" + sunrise + "|" + sunset;
        }

        static Reading parse(String s) {
            if (s == null) return null;
            String[] f = s.split("\\|", -1);
            if (f.length != 10) return null;
            try {
                return new Reading(Long.parseLong(f[0]), f[1], Long.parseLong(f[2]), Long.parseLong(f[3]), f[4],
                        Integer.parseInt(f[5]), "1".equals(f[6]), f[7], Integer.parseInt(f[8]), Integer.parseInt(f[9]));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        /** The icon for this reading. */
        int icon() {
            if (code <= 1) return day ? R.drawable.wx_sun : R.drawable.wx_moon;
            if (code == 2) return day ? R.drawable.wx_partly : R.drawable.wx_cloud;
            if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) return R.drawable.wx_rain;
            if (code >= 95) return R.drawable.wx_storm;
            return R.drawable.wx_cloud;
        }
    }

    interface Callback {
        /** reading may be null (nothing yet, or weather off); timeZone may be empty (the TV's own setting applies). */
        void onUpdate(Reading reading, String timeZone);
    }

    interface PlaceCallback {
        void onPlace(String name, String lat, String lon);
        void onError(String message);
    }

    private static final long WEATHER_MAX_AGE_MS = 30L * 60L * 1000L;
    private static final long LOCATION_MAX_AGE_MS = 12L * 60L * 60L * 1000L;
    private static volatile boolean busy;

    private Weather() {}

    static void refresh(final Activity act, final Callback cb) {
        final SharedPreferences p = act.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
        final boolean weatherOn = p.getBoolean(Prefs.WEATHER_ON, true);
        final boolean clockTzOn = p.getBoolean(Prefs.CLOCK_TZ_ON, true);
        final Reading cached = weatherOn ? Reading.parse(p.getString(Prefs.WEATHER_TEXT, null)) : null;
        final String cachedTz = clockTzOn ? p.getString(Prefs.TIME_ZONE, "") : "";
        cb.onUpdate(cached, cachedTz);

        if (!weatherOn && !clockTzOn) return;
        long now = System.currentTimeMillis();
        boolean fresh = now - p.getLong(Prefs.WEATHER_AT, 0L) < WEATHER_MAX_AGE_MS;
        if ((fresh && cached != null && !p.getString(Prefs.TIME_ZONE, "").isEmpty()) || busy) return;
        busy = true;

        new Thread(() -> {
            try {
                String lat, lon, city;
                if (!p.getString(Prefs.CITY, "").isEmpty() && !p.getString(Prefs.LAT, "").isEmpty()) {
                    lat = p.getString(Prefs.LAT, "");
                    lon = p.getString(Prefs.LON, "");
                    city = p.getString(Prefs.CITY, "");
                } else {
                    if (System.currentTimeMillis() - p.getLong(Prefs.AUTO_AT, 0L) > LOCATION_MAX_AGE_MS
                            || p.getString(Prefs.AUTO_LAT, "").isEmpty()) {
                        locateFromNetwork(p);
                    }
                    lat = p.getString(Prefs.AUTO_LAT, "");
                    lon = p.getString(Prefs.AUTO_LON, "");
                    city = p.getString(Prefs.AUTO_CITY, "");
                }
                if (lat.isEmpty() || lon.isEmpty()) return;

                String url = "https://api.open-meteo.com/v1/forecast?latitude=" + enc(lat)
                        + "&longitude=" + enc(lon)
                        + "&current=temperature_2m,weather_code,is_day"
                        + "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset"
                        + "&hourly=precipitation_probability"
                        + "&timezone=auto&forecast_days=2";
                JSONObject j = new JSONObject(get(url));
                JSONObject cur = j.getJSONObject("current");
                JSONObject daily = j.getJSONObject("daily");
                long t = Math.round(cur.getDouble("temperature_2m"));
                long hi = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0));
                long lo = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0));
                int code = cur.getInt("weather_code");
                int sunrise = minutesOf(daily.optJSONArray("sunrise"));
                int sunset = minutesOf(daily.optJSONArray("sunset"));
                String rain = rainSoon(j.optJSONObject("hourly"), cur.optString("time", ""),
                        android.text.format.DateFormat.is24HourFormat(act));
                final Reading reading = new Reading(t, describe(code), hi, lo, city, code,
                        cur.optInt("is_day", 1) == 1, rain, sunrise, sunset);
                final String tz = j.optString("timezone", "");
                p.edit().putString(Prefs.WEATHER_TEXT, reading.store())
                        .putString(Prefs.TIME_ZONE, tz)
                        .putLong(Prefs.WEATHER_AT, System.currentTimeMillis()).apply();
                act.runOnUiThread(() -> {
                    if (!act.isFinishing()) {
                        cb.onUpdate(weatherOn ? reading : null, clockTzOn ? tz : "");
                    }
                });
            } catch (Exception ignored) {
                // Offline or a service is down: keep showing the last reading.
            } finally {
                busy = false;
            }
        }).start();
    }

    /** Approximate location from the connection's public address. Blocking; call off the UI thread. */
    private static void locateFromNetwork(SharedPreferences p) {
        String lat = "", lon = "", city = "";
        try {
            JSONObject j = new JSONObject(get("https://ipinfo.io/json"));
            String[] loc = j.optString("loc", "").split(",");
            if (loc.length == 2) {
                lat = loc[0].trim();
                lon = loc[1].trim();
                city = j.optString("city", "");
            }
        } catch (Exception ignored) {
        }
        if (lat.isEmpty()) {
            try {
                JSONObject j = new JSONObject(get("https://ipwho.is/"));
                if (j.optBoolean("success", false)) {
                    lat = String.valueOf(j.getDouble("latitude"));
                    lon = String.valueOf(j.getDouble("longitude"));
                    city = j.optString("city", "");
                }
            } catch (Exception ignored) {
            }
        }
        if (!lat.isEmpty()) {
            p.edit().putString(Prefs.AUTO_LAT, lat).putString(Prefs.AUTO_LON, lon)
                    .putString(Prefs.AUTO_CITY, city)
                    .putLong(Prefs.AUTO_AT, System.currentTimeMillis()).commit();
        }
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
        c.setRequestProperty("Accept", "application/json");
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

    /** "2026-12-11T06:21" (first entry) to 381; -1 if missing. */
    private static int minutesOf(JSONArray times) {
        if (times == null || times.length() == 0) return -1;
        String t = times.optString(0, "");
        int at = t.indexOf('T');
        if (at < 0 || t.length() < at + 6) return -1;
        try {
            return Integer.parseInt(t.substring(at + 1, at + 3)) * 60 + Integer.parseInt(t.substring(at + 4, at + 6));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * The first hour in the next 12 with a real chance of rain, as a short line, or "" if none.
     * Hourly times are local to the location, like the current time they are compared with.
     */
    static String rainSoon(JSONObject hourly, String now, boolean use24) {
        if (hourly == null || now.length() < 13) return "";
        JSONArray times = hourly.optJSONArray("time");
        JSONArray probs = hourly.optJSONArray("precipitation_probability");
        if (times == null || probs == null) return "";
        String hourNow = now.substring(0, 13);
        int seen = 0;
        for (int i = 0; i < times.length() && i < probs.length() && seen < 12; i++) {
            String t = times.optString(i, "");
            if (t.length() < 13 || t.substring(0, 13).compareTo(hourNow) < 0) continue;
            seen++;
            if (probs.isNull(i)) continue;
            int p = probs.optInt(i, 0);
            if (p < 40) continue;
            String word = p >= 60 ? "Rain likely" : "Chance of rain";
            if (t.substring(0, 13).equals(hourNow)) return word + " now (" + p + "%)";
            int h;
            try {
                h = Integer.parseInt(t.substring(11, 13));
            } catch (NumberFormatException e) {
                return "";
            }
            String when = use24 ? String.format(java.util.Locale.US, "%02d:00", h)
                    : (h % 12 == 0 ? 12 : h % 12) + (h < 12 ? " am" : " pm");
            return word + " from " + when + " (" + p + "%)";
        }
        return "";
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
