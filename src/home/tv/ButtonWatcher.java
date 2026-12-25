package home.tv;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Sees the remote's buttons in every app. Android only runs it once it has been allowed on the TV.
 * It acts on the buttons picked for the lights and passes every other press on, so the rest of the remote works as always.
 */
public class ButtonWatcher extends AccessibilityService {
    /** Whether Android is running it now. */
    static boolean on;
    /** Gets the next press instead of the TV, to pick a button. */
    static Listener next;

    interface Listener {
        void pressed(String key, String name);
    }

    /** The button being held down that was used here, so that letting go of it isn't passed on either. */
    private String used = "";

    @Override
    protected void onServiceConnected() {
        on = true;
        prefs(this).edit().putBoolean("watch", true).apply();
    }

    // ---- Staying on ----

    private static final String LIST = "enabled_accessibility_services", NAME = "home.tv/home.tv.ButtonWatcher";
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static boolean restoring;

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("lights", Context.MODE_PRIVATE);
    }

    /** Whether this app may turn the watcher on by itself. */
    static boolean mayRestore(Context context) {
        return context.checkCallingOrSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    /** False once it has been turned off in TV Home. Granting the permission by hand is the sign that it is wanted. */
    static boolean wanted(Context context) {
        return prefs(context).getBoolean("watch", true);
    }

    /** Some TVs take the access away after a restart or an update. This turns it on again if the person still wants it. */
    static void restore(Context context) {
        final Context app = context.getApplicationContext();
        if (restoring || !wanted(app) || !mayRestore(app)) return;
        restoring = true;
        // Android may be about to start it anyway.
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (on || !wanted(app)) {
                    restoring = false;
                    return;
                }
                // If it is still listed but not running, only taking it off the list first makes Android start it.
                String others = others(app);
                write(app, others);
                final String all = others.isEmpty() ? NAME : others + ":" + NAME;
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        restoring = false;
                        if (wanted(app)) write(app, all);
                    }
                }, 1000);
            }
        }, 4000);
    }

    /** Turned off in TV Home: stays off until it is turned on there again. */
    static void setWanted(Context context, boolean want) {
        prefs(context).edit().putBoolean("watch", want).apply();
        if (want) restore(context);
        else write(context, others(context));
    }

    /** The other accessibility services that are on. */
    private static String others(Context context) {
        String list = Settings.Secure.getString(context.getContentResolver(), LIST);
        StringBuilder others = new StringBuilder();
        if (list != null) for (String name : list.split(":")) {
            if (name.isEmpty() || name.equals("null") || name.startsWith("home.tv/")) continue;
            others.append(others.length() > 0 ? ":" : "").append(name);
        }
        return others.toString();
    }

    private static void write(Context context, String list) {
        try {
            Settings.Secure.putString(context.getContentResolver(), LIST, list);
            if (!list.isEmpty()) Settings.Secure.putInt(context.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        } catch (SecurityException ignored) {
            // The permission was taken away a moment ago.
        }
    }

    @Override
    public void onDestroy() {
        on = false;
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        String key = Lights.buttonKey(event.getKeyCode(), event.getScanCode());
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            boolean mine = key.equals(used);
            if (mine) used = "";
            return mine;
        }
        if (event.getRepeatCount() > 0) return key.equals(used);
        String name = KeyEvent.keyCodeToString(event.getKeyCode()).replace("KEYCODE_", "");
        // Only while the check screen is open, so that a PIN typed on the remote is never noted.
        if (CheckLog.onChange != null) CheckLog.button(name + " (" + event.getKeyCode() + ", scan " + event.getScanCode() + ")");
        if (isNeeded(event.getKeyCode())) return false;
        Listener listener = next;
        if (listener != null) {
            next = null;
            listener.pressed(key, name);
        } else if (Lights.chosen(this, key) != null) {
            Lights.run(this, key);
        } else if (CheckLog.onChange == null) { // While the check screen is open, buttons only show up there.
            return false;
        }
        used = key;
        return true;
    }

    /** Buttons the TV can't be used without. They can't be picked for the lights. */
    static boolean isNeeded(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_POWER:
                return true;
            default:
                return false;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
