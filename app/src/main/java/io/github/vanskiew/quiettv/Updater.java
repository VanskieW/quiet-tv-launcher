package io.github.vanskiew.quiettv;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Finds newer releases on GitHub and installs them with Android's own installer, which always asks
 * the user to confirm. Checks at most twice a day, only when the home screen opens.
 */
final class Updater {

    static final String REPO = "VanskieW/quiet-tv-launcher";
    private static final long CHECK_EVERY_MS = 12L * 60L * 60L * 1000L;
    private static volatile boolean busy;

    interface CheckCallback {
        /** tag is the newer release's tag ("v1.0.12"), or null when this is the latest. */
        void onResult(String tag, String error);
    }

    interface Progress {
        void onStatus(String text, boolean done);
    }

    private Updater() {}

    static int installedBuild(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return Integer.MAX_VALUE;
        }
    }

    /** The build number in a tag like "v1.0.12", or -1. */
    static int buildOf(String tag) {
        if (tag == null) return -1;
        int dot = tag.lastIndexOf('.');
        try {
            return Integer.parseInt(tag.substring(dot + 1));
        } catch (Exception e) {
            return -1;
        }
    }

    /** A newer release already found and not yet installed, or null. */
    static String pendingTag(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
        String tag = p.getString(Prefs.UPDATE_TAG, null);
        return buildOf(tag) > installedBuild(ctx) ? tag : null;
    }

    /** Checks GitHub if the last check is old (or always, when force). Calls back on the UI thread. */
    static void check(final Activity act, boolean force, final CheckCallback cb) {
        final SharedPreferences p = act.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
        if (busy) return;
        if (!force && System.currentTimeMillis() - p.getLong(Prefs.UPDATE_AT, 0L) < CHECK_EVERY_MS) {
            cb.onResult(pendingTag(act), null);
            return;
        }
        busy = true;
        new Thread(() -> {
            String tag = null, url = null, error = null;
            try {
                JSONObject j = new JSONObject(get("https://api.github.com/repos/" + REPO + "/releases/latest"));
                tag = j.optString("tag_name", null);
                JSONArray assets = j.optJSONArray("assets");
                for (int i = 0; assets != null && i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name", "").endsWith(".apk")) {
                        url = a.optString("browser_download_url", null);
                        break;
                    }
                }
                SharedPreferences.Editor e = p.edit().putLong(Prefs.UPDATE_AT, System.currentTimeMillis());
                if (tag != null && url != null) e.putString(Prefs.UPDATE_TAG, tag).putString(Prefs.UPDATE_URL, url);
                e.apply();
            } catch (Exception ex) {
                error = "Couldn't reach GitHub. Check the internet connection.";
            } finally {
                busy = false;
            }
            final String newer = error == null && url != null && buildOf(tag) > installedBuild(act) ? tag : null;
            final String err = error;
            act.runOnUiThread(() -> {
                if (!act.isFinishing()) cb.onResult(newer, err);
            });
        }).start();
    }

    /** Whether Android lets Quiet Home hand APKs to the installer. */
    static boolean mayInstall(Context ctx) {
        return Build.VERSION.SDK_INT < 26 || ctx.getPackageManager().canRequestPackageInstalls();
    }

    static String grantCommand(Context ctx) {
        return "adb shell appops set " + ctx.getPackageName() + " REQUEST_INSTALL_PACKAGES allow";
    }

    /** Downloads the release found by check() and hands it to Android's installer. */
    static void install(final Activity act, final Progress progress) {
        final SharedPreferences p = act.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE);
        final String url = p.getString(Prefs.UPDATE_URL, null);
        if (url == null || busy) return;
        busy = true;
        progress.onStatus("Downloading the update…", false);
        new Thread(() -> {
            PackageInstaller.Session session = null;
            try {
                PackageInstaller installer = act.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(act.getPackageName());
                int id = installer.createSession(params);
                session = installer.openSession(id);

                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(20000);
                c.setInstanceFollowRedirects(true);
                long size = c.getContentLengthLong();
                try (InputStream in = c.getInputStream();
                     OutputStream out = session.openWrite("quiet-home.apk", 0, size > 0 ? size : -1)) {
                    byte[] buf = new byte[32 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                } finally {
                    c.disconnect();
                }

                Intent done = new Intent(act, InstallResult.class);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent pi = PendingIntent.getBroadcast(act, id, done, flags);
                session.commit(pi.getIntentSender());
                session.close();
                session = null;
                act.runOnUiThread(() -> progress.onStatus("Confirm the update on screen", true));
            } catch (Exception e) {
                if (session != null) session.abandon();
                act.runOnUiThread(() -> progress.onStatus("Update failed: couldn't download it. Try again later.", true));
            } finally {
                busy = false;
            }
        }).start();
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "QuietHome");
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }

    /** Receives the installer's answer; shows Android's confirmation screen when it asks for one. */
    public static final class InstallResult extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        context.startActivity(confirm);
                    } catch (Exception ignored) {
                    }
                }
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                android.widget.Toast.makeText(context, "Update not installed" + (msg == null ? "" : ": " + msg),
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }
}
