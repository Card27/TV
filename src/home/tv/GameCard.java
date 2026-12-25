package home.tv;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;

/** One game: clock or start time, and channel, on top, then a line for each team. */
final class GameCard extends FrameLayout {
    private final float u;
    private final TextView clock, channel, away, awayScore, home, homeScore;

    GameCard(Context context, float u) {
        super(context);
        this.u = u;
        clock = label(24, false, Gravity.START, 18, 26, 236);
        channel = label(24, true, Gravity.END, 18, 180, 26);
        away = label(36, true, Gravity.START, 62, 26, 110);
        awayScore = label(40, true, Gravity.END, 58, 200, 26);
        home = label(36, true, Gravity.START, 122, 26, 110);
        homeScore = label(40, true, Gravity.END, 118, 200, 26);
        setFocusable(true);
        setClickable(true);
        paint();
    }

    private TextView label(int size, boolean bold, int side, int top, int left, int right) {
        TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u);
        view.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(side);
        LayoutParams params = new LayoutParams(-1, -2, Gravity.TOP);
        params.setMargins(Math.round(left * u), Math.round(top * u), Math.round(right * u), 0);
        addView(view, params);
        return view;
    }

    void set(Scores.Game game, String channelText) {
        clock.setText(game.clock);
        channel.setText(channelText);
        away.setText(game.away.shortName);
        awayScore.setText(game.away.score);
        home.setText(game.home.shortName);
        homeScore.setText(game.home.score);
        setContentDescription((!game.away.score.isEmpty() ? game.away.name + " " + game.away.score + ", " + game.home.name + " " + game.home.score + ", "
                : game.away.name + " at " + game.home.name + ", ") + game.clock + (channelText.isEmpty() ? "" : ", " + channelText));
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        paint();
    }

    private void paint() {
        boolean on = isFocused();
        GradientDrawable back = new GradientDrawable();
        back.setCornerRadius(22 * u);
        back.setColor(on ? 0xFFFFFFFF : 0xF0101A2E);
        if (on) back.setStroke(Math.round(7 * u), 0xFFF3C24F);
        setBackground(back);
        for (TextView view : new TextView[] {away, awayScore, home, homeScore}) view.setTextColor(on ? 0xFF14213A : 0xFFFFFFFF);
        clock.setTextColor(on ? 0xFF3B4A66 : 0xFFC3CFE4);
        channel.setTextColor(on ? 0xFF14213A : 0xFFF3C24F);
    }
}
