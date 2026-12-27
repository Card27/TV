package home.tv;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.List;

/** What the screen saver shows: the wallpaper, the clock, the temperature, and the games, which fade in and out a few at a time. */
final class SaverView extends FrameLayout {
    private static final int LEFT = 96, GAP = 24, CARD_W = 414, CARD_H = 186, AT_ONCE = 4;
    private static final int SHOW_MS = 15000, HIDE_MS = 300, FADE_MS = 1200;
    /** Where things sit, in turn, so that nothing stays on the same spot for hours. */
    private static final int[][] NUDGES = {{0, 0}, {12, 6}, {20, -4}, {8, -12}, {-10, -8}, {-18, 2}, {-8, 12}};

    private final Handler handler = new Handler();
    private final float u;
    private final Choices choices;
    private final LinearLayout time, row;
    private final TextView temperature;
    private final ScoreFeed feed;
    private final Weather weather;
    private int next, turns;
    /** waiting is true while there are no games to show. */
    private boolean running, waiting;

    private final Runnable fadeIn = new Runnable() {
        @Override public void run() { showNext(); }
    };
    private final Runnable fadeOut = new Runnable() {
        @Override public void run() {
            row.animate().alpha(0).setDuration(FADE_MS).start();
            handler.postDelayed(fadeIn, FADE_MS + HIDE_MS);
        }
    };

    SaverView(Context context, Choices choices) {
        super(context);
        this.choices = choices;
        u = getResources().getDisplayMetrics().widthPixels / 1920f;
        feed = new ScoreFeed(context, new Runnable() {
            @Override public void run() {
                // Games on screen change at the next fade. An empty row doesn't wait for it.
                if (!running || !waiting) return;
                handler.removeCallbacks(fadeIn);
                showNext();
            }
        });
        weather = new Weather(new Runnable() {
            @Override public void run() { showTemperature(); }
        });

        setBackgroundColor(0xFF000000);
        Wallpaper wallpaper = new Wallpaper(context);
        wallpaper.show(choices.wallpaper(), choices.photoFile(), false);
        addView(wallpaper, new LayoutParams(-1, -1));

        time = new LinearLayout(context);
        time.setOrientation(LinearLayout.VERTICAL);
        TextClock clock = new TextClock(context);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setIncludeFontPadding(false);
        style(clock, 150);
        time.addView(clock);
        temperature = new TextView(context);
        style(temperature, 64);
        time.addView(temperature);
        LayoutParams at = new LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        at.leftMargin = px(LEFT);
        at.topMargin = px(choices.clockTop());
        addView(time, at);

        row = new LinearLayout(context);
        row.setAlpha(0);
        LayoutParams bottom = new LayoutParams(-2, px(CARD_H), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = px(64);
        addView(row, bottom);
        showTemperature();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        feed.start(choices);
        weather.start(choices.weatherPlace());
        showTemperature();
        handler.postDelayed(fadeIn, 1000);
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        handler.removeCallbacks(fadeIn);
        handler.removeCallbacks(fadeOut);
        feed.stop();
        weather.stop();
        super.onDetachedFromWindow();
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
        waiting = games.isEmpty();
        if (waiting) {
            handler.postDelayed(fadeIn, SHOW_MS);
            return;
        }
        if (next >= games.size()) next = 0;
        int end = Math.min(games.size(), next + AT_ONCE);
        for (int i = next; i < end; i++) {
            GameCard card = new GameCard(getContext(), u);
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
        view.setGravity(Gravity.CENTER_HORIZONTAL); // The clock and temperature share a column.
        // Keeps it readable over a bright photo.
        view.setShadowLayer(px(14), 0, px(2), 0xB0000000);
    }

    private int px(float units) {
        return Math.round(units * u);
    }
}
