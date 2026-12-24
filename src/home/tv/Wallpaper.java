package home.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.io.File;
import java.util.Random;

/** Draws the background: a picture, such as the person's own photo, or a mountain scene on a 1920-wide grid that is scaled to the screen. */
final class Wallpaper extends View {
    static final String[] NAMES = {"City monster", "Night", "Dusk", "Forest", "Black"};
    /** The scene that is a picture. The ones after it are drawn in COLORS. */
    static final int PICTURE = 0;
    // Sky, far mountains, near mountains, ground, moon
    private static final int[][] COLORS = {
        {0xFF1B2B4B, 0xFF2F4672, 0xFF223558, 0xFF14213A, 0xFFF3E3BD},
        {0xFF3A2440, 0xFF6A3B52, 0xFF4B2B47, 0xFF251830, 0xFFF2B08A},
        {0xFF12332B, 0xFF245445, 0xFF1A4036, 0xFF0F241D, 0xFFE9E6C8},
        {0xFF000000, 0xFF1C1C1C, 0xFF101010, 0xFF000000, 0xFF8C8C8C}};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path far = ridge(640, 210, 500, 340, 580, 560, 390, 760, 560, 900, 480, 1120, 640, 1330, 470, 1500, 590, 1690, 440, 1920, 600);
    private final Path near = ridge(760, 260, 610, 470, 720, 700, 580, 980, 750, 1240, 620, 1480, 740, 1720, 630, 1920, 720);
    private final Path ground = new Path();
    private final float[] stars = new float[3 * 70];
    private Bitmap picture;
    /** Which picture is loaded: a photo's path, or empty for the built-in one. */
    private String loaded;
    private int scene;
    private float dim;

    Wallpaper(Context context) {
        super(context);
        ground.moveTo(0, 850);
        ground.cubicTo(300, 770, 560, 830, 860, 800);
        ground.cubicTo(1200, 770, 1500, 850, 1920, 780);
        ground.lineTo(1920, 1100);
        ground.lineTo(0, 1100);
        ground.close();
        Random random = new Random(4);
        for (int i = 0; i < stars.length; ) {
            float x = random.nextInt(1920), y = random.nextInt(440), r = 1.5f + random.nextInt(3) * 0.5f;
            boolean behindClock = x < 640 && y < 300, behindMoon = Math.hypot(x - 1200, y - 190) < 100;
            if (behindClock || behindMoon || (x > 1400 && y < 150)) continue;
            stars[i++] = x;
            stars[i++] = y;
            stars[i++] = r;
        }
    }

    private static Path ridge(float startY, float... points) {
        Path path = new Path();
        path.moveTo(0, startY);
        for (int i = 0; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        path.lineTo(1920, 1100);
        path.lineTo(0, 1100);
        path.close();
        return path;
    }

    /** Shows the photo, or the scene if photo is null or can't be read. */
    void show(int scene, File photo, boolean dimmed) {
        this.scene = scene >= 0 && scene < NAMES.length ? scene : PICTURE;
        String wanted = photo != null ? photo.getPath() : this.scene == PICTURE ? "" : null;
        if (wanted == null) {
            picture = null;
        } else if (picture == null || !wanted.equals(loaded)) {
            picture = photo != null ? BitmapFactory.decodeFile(wanted)
                    : BitmapFactory.decodeResource(getResources(), R.drawable.city_monster);
        }
        loaded = wanted;
        dim = dimmed ? 0.45f : 0;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float scale = getWidth() / 1920f;
        canvas.scale(scale, scale);
        float bottom = getHeight() / scale;
        if (picture != null) {
            paint.setColor(0xFF000000);
            canvas.drawBitmap(picture, null, new RectF(0, 0, 1920, 1080), paint);
        } else {
            drawMountains(canvas, COLORS[Math.max(0, scene - 1)], bottom);
        }
        if (dim > 0) {
            fill(0x0A1222 | (Math.round(dim * 255) << 24));
            canvas.drawRect(0, 0, 1920, bottom, paint);
        }
    }

    private void drawMountains(Canvas canvas, int[] color, float bottom) {
        fill(color[0]);
        canvas.drawRect(0, 0, 1920, 1100, paint);
        fill(0xFFC9D6F0);
        for (int i = 0; i < stars.length; i += 3) canvas.drawCircle(stars[i], stars[i + 1], stars[i + 2], paint);
        fill(color[4]);
        canvas.drawCircle(1200, 190, 84, paint);
        fill(color[1]);
        canvas.drawPath(far, paint);
        fill(color[2]);
        canvas.drawPath(near, paint);
        fill(color[3]);
        canvas.drawPath(ground, paint);
        canvas.drawRect(0, 1090, 1920, bottom, paint);
    }

    private void fill(int color) {
        paint.setColor(color);
    }
}
