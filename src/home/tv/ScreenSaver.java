package home.tv;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.service.dreams.DreamService;

/** The screen saver. Android starts it when the TV has been left alone, once it has been turned on in Settings. */
public class ScreenSaver extends DreamService {
    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false); // Any button closes it.
        setFullscreen(true);
        setContentView(new SaverView(this, new Choices(this, new Profiles(this).current().id)));
    }

    // ---- Making it the TV's screen saver ----

    static final String NAME = "home.tv/home.tv.ScreenSaver";
    // Android's own names for these settings.
    private static final String WHICH = "screensaver_components", ENABLED = "screensaver_enabled", WHEN_IDLE = "screensaver_activate_on_sleep";

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("screen_saver", Context.MODE_PRIVATE);
    }

    static boolean isOn(Context context) {
        ContentResolver settings = context.getContentResolver();
        String which = Settings.Secure.getString(settings, WHICH);
        return which != null && which.startsWith("home.tv/") && Settings.Secure.getInt(settings, ENABLED, 1) != 0;
    }

    /** Only after it was turned on in TV Home: turns it on again if the TV went back to its own. */
    static void restore(Context context) {
        if (!prefs(context).getBoolean("wanted", false) || !ButtonWatcher.mayRestore(context)) return;
        if (!isOn(context)) turnOn(context);
        else if (!prefs(context).contains(MINUTES)) setMinutes(context, DEFAULT_MINUTES); // Turned on before there was a choice.
    }

    /** Needs the permission that ButtonWatcher.mayRestore() checks. Returns whether it worked. */
    static boolean turnOn(Context context) {
        ContentResolver settings = context.getContentResolver();
        SharedPreferences prefs = prefs(context);
        if (!prefs.getBoolean("wanted", false)) {
            // What to go back to. Null where the TV had nothing set, which means its default.
            SharedPreferences.Editor edit = prefs.edit().putBoolean("wanted", true);
            for (String name : new String[] {WHICH, ENABLED, WHEN_IDLE}) edit.putString(name, Settings.Secure.getString(settings, name));
            edit.apply();
        }
        try {
            Settings.Secure.putString(settings, WHICH, NAME);
            Settings.Secure.putString(settings, ENABLED, "1");
            Settings.Secure.putString(settings, WHEN_IDLE, "1");
        } catch (SecurityException e) {
            return false;
        }
        return setMinutes(context, prefs.getInt(MINUTES, DEFAULT_MINUTES)) && isOn(context);
    }

    // ---- When it starts ----

    private static final String MINUTES = "minutes", IDLE_BEFORE = "idle_before";
    private static final int DEFAULT_MINUTES = 2;

    /** After how many minutes without a button the TV starts it, or 0 if that isn't a normal number. */
    static int minutes(Context context) {
        long idle = Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 0) / 60000;
        return idle < 24 * 60 ? (int) idle : 0;
    }

    /** The permission to turn the screen saver on covers this too. Returns whether it worked. */
    static boolean setMinutes(Context context, int minutes) {
        ContentResolver settings = context.getContentResolver();
        SharedPreferences prefs = prefs(context);
        String before = Settings.System.getString(settings, Settings.System.SCREEN_OFF_TIMEOUT);
        try {
            Settings.System.putInt(settings, Settings.System.SCREEN_OFF_TIMEOUT, minutes * 60000);
        } catch (RuntimeException e) { // Not allowed, or not a value this TV takes.
            return false;
        }
        SharedPreferences.Editor edit = prefs.edit().putInt(MINUTES, minutes);
        if (!prefs.contains(IDLE_BEFORE)) edit.putString(IDLE_BEFORE, before);
        edit.apply();
        return minutes(context) == minutes;
    }

    /** Puts back the screen saver the TV had before. */
    static void turnOff(Context context) {
        SharedPreferences prefs = prefs(context);
        try {
            for (String name : new String[] {WHICH, ENABLED, WHEN_IDLE}) {
                Settings.Secure.putString(context.getContentResolver(), name, prefs.getString(name, null));
            }
            String idle = prefs.getString(IDLE_BEFORE, null);
            if (idle != null) Settings.System.putString(context.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, idle);
        } catch (SecurityException ignored) {
            // The permission was taken away. The TV's own settings can still change it.
        }
        // The picked time is kept for the next time it is turned on.
        prefs.edit().clear().putInt(MINUTES, prefs.getInt(MINUTES, DEFAULT_MINUTES)).apply();
    }
}
