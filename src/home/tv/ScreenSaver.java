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
        if (prefs(context).getBoolean("wanted", false) && ButtonWatcher.mayRestore(context) && !isOn(context)) turnOn(context);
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
        return isOn(context);
    }

    /** Puts back the screen saver the TV had before. */
    static void turnOff(Context context) {
        SharedPreferences prefs = prefs(context);
        try {
            for (String name : new String[] {WHICH, ENABLED, WHEN_IDLE}) {
                Settings.Secure.putString(context.getContentResolver(), name, prefs.getString(name, null));
            }
        } catch (SecurityException ignored) {
            // The permission was taken away. The TV's own settings can still change it.
        }
        prefs.edit().clear().apply();
    }
}
