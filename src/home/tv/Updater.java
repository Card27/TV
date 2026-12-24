package home.tv;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Keeps the app up to date from this repo's latest GitHub release.
 *
 * Each release holds version.txt (one number) and tv.apk. If the number is higher than the
 * installed version, the APK is downloaded and handed to Android to install. Android itself
 * refuses an APK that was not signed with the same key as the installed one.
 */
final class Updater {
    private static final String LATEST = "https://github.com/Card27/tv/releases/latest/download/";
    private static final long CHECK_EVERY_MS = 15 * 60 * 1000;
    // Newer than the Android version this is compiled against, so written out here.
    private static final int FLAG_MUTABLE = 0x02000000;
    private static final int USER_ACTION_NOT_REQUIRED = 2;

    /** Shown on the update tile. */
    static volatile String status = "Press OK to check for updates.";
    /** Runs on the main thread when status changes, while the screen is showing. */
    static volatile Runnable onChange;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean busy;
    private static long lastCheck;

    private Updater() {}

    /** The person pressed OK on the update tile. */
    static void press(Activity activity) {
        if (!mayInstall(activity)) {
            try {
                activity.startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                        Uri.parse("package:" + activity.getPackageName())));
                return;
            } catch (RuntimeException e) {
                say("Open Settings, Apps, Special app access, Install unknown apps, and allow TV Home.");
                return;
            }
        }
        check(activity, true);
    }

    /** Checks in the background. Unless forced, at most once every 15 minutes. */
    static synchronized void check(Context context, boolean force) {
        final Context app = context.getApplicationContext();
        if (!mayInstall(app)) {
            say(name(app) + ". Press OK to let this app install its own updates.");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (busy || (!force && lastCheck != 0 && now - lastCheck < CHECK_EVERY_MS)) return;
        busy = true;
        lastCheck = now;
        say(name(app) + ". Checking for updates.");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    update(app);
                } catch (Exception e) {
                    say(name(app) + ". Update check failed: " + e.getMessage());
                } finally {
                    synchronized (Updater.class) { busy = false; }
                }
            }
        }, "updater").start();
    }

    private static void update(Context app) throws Exception {
        int installed = version(app);
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        download("version.txt", text);
        int latest = Integer.parseInt(text.toString("UTF-8").trim());
        if (latest <= installed) {
            say(name(app) + ". Up to date.");
            return;
        }
        say(name(app) + ". Downloading version " + latest + ".");
        File apk = new File(app.getCacheDir(), "update.apk");
        OutputStream out = new FileOutputStream(apk);
        try {
            download("tv.apk", out);
        } finally {
            out.close();
        }
        PackageInfo info = app.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
        if (info == null || !app.getPackageName().equals(info.packageName) || info.versionCode <= installed) {
            throw new IOException("the downloaded file is not a newer version of this app");
        }
        say(name(app) + ". Installing version " + info.versionCode + ". The app will close; open it again.");
        install(app, apk);
    }

    private static void download(String file, OutputStream out) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(LATEST + file).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setUseCaches(false);
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new IOException("GitHub answered " + code + " for " + file);
            copy(connection.getInputStream(), out);
        } finally {
            connection.disconnect();
        }
    }

    private static void install(Context app, File apk) throws IOException {
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            try { // Android 12 and up can skip the "Update this app?" question for later updates.
                PackageInstaller.SessionParams.class.getMethod("setRequireUserAction", int.class)
                        .invoke(params, USER_ACTION_NOT_REQUIRED);
            } catch (ReflectiveOperationException e) {
                // Android will ask instead.
            }
        }
        int id = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(id);
        try {
            InputStream in = new FileInputStream(apk);
            OutputStream out = session.openWrite("tv.apk", 0, apk.length());
            try {
                copy(in, out);
                session.fsync(out);
            } finally {
                in.close();
                out.close();
            }
            // Android fills in the result, so the intent has to be changeable.
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? FLAG_MUTABLE : 0);
            IntentSender answer = PendingIntent.getBroadcast(
                    app, id, new Intent(app, UpdateReceiver.class), flags).getIntentSender();
            session.commit(answer);
        } catch (IOException e) {
            session.abandon();
            throw e;
        } catch (RuntimeException e) {
            session.abandon();
            throw e;
        } finally {
            session.close();
        }
    }

    static void say(final String message) {
        status = message;
        MAIN.post(new Runnable() {
            @Override public void run() {
                Runnable changed = onChange;
                if (changed != null) changed.run();
            }
        });
    }

    private static boolean mayInstall(Context context) {
        try {
            return (Boolean) PackageManager.class.getMethod("canRequestPackageInstalls")
                    .invoke(context.getPackageManager());
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static int version(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String name(Context context) {
        return "Version " + version(context);
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
    }
}
