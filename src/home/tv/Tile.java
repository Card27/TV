package home.tv;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/** The picture of one Item. u is the size of one unit on the 1920-wide design grid, in screen pixels. */
final class Tile extends FrameLayout {
    private static final int GOLD = 0xFFF3C24F;
    private static final int DARK = 0xF0101A2E;

    /** Shapes: big in the main row, smaller in the lower rows, or one flat line. */
    static final int MAIN = 0, LOWER = 1, FLAT = 2;

    final Item item;
    private final float u;
    private final ImageView picture;
    private final TextView name;
    private final TextView port;
    private int shape;
    private boolean grabbed;

    Tile(Context context, Item item, float u) {
        super(context);
        this.item = item;
        this.u = u;
        picture = new ImageView(context);
        name = label(context, 38);
        port = label(context, 25);
        addView(picture);
        addView(name);
        addView(port);
        setFocusable(true);
        setClickable(true);
        setLongClickable(true);
        final float radius = 22 * u;
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        setClipToOutline(true);
    }

    private TextView label(Context context, float size) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    /** Places the parts to suit the row the tile is in. */
    void set(String title, int icon, int shape) {
        this.shape = shape;
        boolean flat = shape == FLAT, main = shape == MAIN;
        setContentDescription(item.port.isEmpty() ? title : title + ", " + item.port);
        name.setText(title);
        if (item.isInput) {
            // A renamed port still says which port it is.
            String where = !item.port.isEmpty() ? item.port : title.equals(item.label) ? "" : item.label;
            port.setText(where);
            picture.setImageDrawable(getResources().getDrawable(icon, null).mutate());
            if (flat) {
                place(picture, 56, 56, Gravity.START | Gravity.CENTER_VERTICAL, 30, 0, 0, 0);
                place(name, -2, -2, Gravity.START | Gravity.CENTER_VERTICAL, 110, 0, 30, 0);
                name.setTextSize(TypedValue.COMPLEX_UNIT_PX, 32 * u);
            } else {
                place(picture, 60, 60, Gravity.START | Gravity.TOP, 24, 18, 0, 0);
                place(name, -2, -2, Gravity.START | Gravity.BOTTOM, 26, 0, 20, 18);
                name.setTextSize(TypedValue.COMPLEX_UNIT_PX, (main ? 34 : 30) * u);
            }
            place(port, -2, -2, Gravity.END | Gravity.TOP, 0, 26, 26, 0);
            port.setVisibility(flat ? GONE : VISIBLE);
        } else {
            port.setVisibility(GONE);
            picture.setImageDrawable(item.art);
            if (item.artIsBanner) {
                picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
                place(picture, -1, -1, Gravity.CENTER, 0, 0, 0, 0);
                name.setVisibility(GONE);
            } else {
                place(picture, 72, 72, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 20, 0, 0);
                place(name, -2, -2, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM, 12, 0, 12, 14);
                name.setTextSize(TypedValue.COMPLEX_UNIT_PX, (main ? 30 : 26) * u);
            }
        }
        paint();
    }

    private void place(View view, int width, int height, int gravity, int left, int top, int right, int bottom) {
        LayoutParams params = new LayoutParams(size(width), size(height), gravity);
        params.setMargins(size(left), size(top), size(right), size(bottom));
        view.setLayoutParams(params);
    }

    private int size(int units) {
        return units < 0 ? units : Math.round(units * u);
    }

    void setGrabbed(boolean grabbed) {
        this.grabbed = grabbed;
        paint();
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        paint();
        float scale = focused ? (shape == FLAT ? 1.03f : 1.05f) : 1f;
        animate().scaleX(scale).scaleY(scale).setDuration(120).start();
        setTranslationZ(focused ? 8 * u : 0);
    }

    private void paint() {
        boolean on = isFocused();
        int text = on ? 0xFF14213A : 0xFFFFFFFF;
        GradientDrawable back = new GradientDrawable();
        back.setColor(on ? 0xFFFFFFFF : DARK);
        setBackground(back);
        name.setTextColor(text);
        port.setTextColor(on ? 0xFF3B4A66 : 0xFFC3CFE4);
        Drawable icon = picture.getDrawable();
        if (item.isInput && icon != null) icon.setTint(text);
        GradientDrawable ring = null;
        if (on) {
            ring = new GradientDrawable();
            ring.setCornerRadius(22 * u);
            ring.setStroke(Math.round((grabbed ? 12 : 7) * u), GOLD);
        }
        setForeground(ring);
    }
}
