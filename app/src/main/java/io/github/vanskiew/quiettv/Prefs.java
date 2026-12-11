package io.github.vanskiew.quiettv;

/** Keys in the launcher's one SharedPreferences file. */
final class Prefs {
    static final String NAME = "quiet_home";

    static final String PINNED = "pinned";
    static final String HIDDEN = "hidden";

    /** A city the user typed. Empty means "detect from the network". */
    static final String CITY = "city";
    static final String LAT = "lat";
    static final String LON = "lon";

    /** Last location found from the network (IP lookup). */
    static final String AUTO_CITY = "auto_city";
    static final String AUTO_LAT = "auto_lat";
    static final String AUTO_LON = "auto_lon";
    static final String AUTO_AT = "auto_at";

    static final String WEATHER_ON = "weather_on";
    static final String WEATHER_TEXT = "weather_text";
    static final String WEATHER_AT = "weather_at";

    /** IANA time zone of the weather location, e.g. Africa/Nairobi. */
    static final String TIME_ZONE = "time_zone";
    static final String CLOCK_TZ_ON = "clock_tz_on";

    /** Whether the one-time location prompt (for the Wi-Fi name) has been shown. */
    static final String ASKED_LOCATION = "asked_location";

    static final String BACKGROUND = "background";
    static final String BG_SCENES = "scenes";
    static final String BG_WALLPAPER = "wallpaper";
    static final String BG_PLAIN = "plain";

    /** Apps opened from Quiet Home, newest first. */
    static final String RECENT = "recent";

    /** Last update check, and the newer release found (tag and APK link), if any. */
    static final String UPDATE_AT = "update_at";
    static final String UPDATE_TAG = "update_tag";
    static final String UPDATE_URL = "update_url";

    private Prefs() {}
}
