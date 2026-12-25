package home.tv;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.provider.Settings;
import android.service.dreams.DreamService;
import android.util.TypedValue;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.List;

/**
 * The screen saver: the wallpaper, the clock, the temperature, and the games, which fade in and out a few at a time.
 * Android starts it when the TV has been left alone, once it has been turned on in Settings.
 */
public class ScreenSaver extends DreamService {
    private static final int LEFT = 96, GAP = 24, CARD_W = 414, CARD_H = 186, AT_ONCE = 4;
    private static final int SHOW_MS = 15000, HIDE_MS = 5000, FADE_MS = 1500;
    /** Where things sit, in turn, so that nothing stays on the same spot for hours. */
    private static final int[][] NUDGES = {{0, 0}, {12, 6}, {20, -4}, {8, -12}, {-10, -8}, {-18, 2}, {-8, 12}};

    private final Handler handler = new Handler();
    private float u;
    private Choices choices;
    private LinearLayout time, row;
    private TextView temperature;
    private ScoreFeed feed;
    private Weather weather;
    private int next, turns;
    private boolean running;

    private final Runnable fadeIn = new Runnable() {
        @Override public void run() { showNext(); }
    };
    private final Runnable fadeOut = new Runnable() {
        @Override public void run() {
            row.animate().alpha(0).setDuration(FADE_MS).start();
            handler.postDelayed(fadeIn, FADE_MS + HIDE_MS);
        }
    };

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false); // Any button closes it.
        setFullscreen(true);
        u = getResources().getDisplayMetrics().widthPixels / 1920f;
        choices = new Choices(this, new Profiles(this).current().id);
        feed = new ScoreFeed(new Runnable() {
            @Override public void run() {} // The next fade picks up what is new.
        });
        weather = new Weather(new Runnable() {
            @Override public void run() { showTemperature(); }
        });

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        Wallpaper wallpaper = new Wallpaper(this);
        wallpaper.show(choices.wallpaper(), choices.photoFile(), false);
        root.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));

        time = new LinearLayout(this);
        time.setOrientation(LinearLayout.VERTICAL);
        time.setGravity(Gravity.CENTER_HORIZONTAL);
        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setIncludeFontPadding(false);
        style(clock, 150);
        time.addView(clock);
        temperature = new TextView(this);
        style(temperature, 64);
        time.addView(temperature);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        at.leftMargin = px(LEFT);
        at.topMargin = px(choices.clockTop());
        root.addView(time, at);

        row = new LinearLayout(this);
        row.setAlpha(0);
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, px(CARD_H), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = px(64);
        root.addView(row, bottom);
        setContentView(root);
        showTemperature();
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        running = true;
        feed.start(choices);
        weather.start(choices.weatherPlace());
        showTemperature();
        handler.postDelayed(fadeIn, 3000);
    }

    @Override
    public void onDreamingStopped() {
        stop();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void stop() {
        running = false;
        handler.removeCallbacks(fadeIn);
        handler.removeCallbacks(fadeOut);
        if (feed != null) feed.stop();
        if (weather != null) weather.stop();
    }

    private void showTemperature() {
        String now = weather.now();
        temperature.setText(now);
        temperature.setVisibility(now.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Puts the next few games in the row, which is invisible now, and fades it in. */
    private void showNext() {
        if (!running) return;
        int[] nudge = NUDGES[++turns % NUDGES.length];
        time.animate().translationX(px(nudge[0])).translationY(px(nudge[1])).setDuration(FADE_MS).start();
        showTemperature(); // It goes away once it is too old.
        List<Scores.Game> games = ScoreFeed.current(choices);
        row.removeAllViews();
        if (games.isEmpty()) {
            handler.postDelayed(fadeIn, SHOW_MS);
            return;
        }
        if (next >= games.size()) next = 0;
        int end = Math.min(games.size(), next + AT_ONCE);
        for (int i = next; i < end; i++) {
            GameCard card = new GameCard(this, u);
            card.setFocusable(false);
            card.set(games.get(i), choices.channelText(games.get(i)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(px(CARD_W), px(CARD_H));
            if (i > next) params.leftMargin = px(GAP);
            row.addView(card, params);
        }
        next = end;
        row.setTranslationX(px(nudge[0]));
        row.setTranslationY(px(nudge[1]));
        row.animate().alpha(1).setDuration(FADE_MS).start();
        handler.postDelayed(fadeOut, FADE_MS + SHOW_MS);
    }

    private void style(TextView view, int size) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u);
        view.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        view.setTextColor(0xFFFFFFFF);
        // Keeps it readable over a bright photo.
        view.setShadowLayer(px(14), 0, px(2), 0xB0000000);
    }

    private int px(float units) {
        return Math.round(units * u);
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
