package home.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The home screen. Sizes and positions are on a 1920-wide grid, like the mockups; px() turns them into pixels.
 *
 * Everything sits in one tall page. Moving the highlight to a lower row slides the page up.
 */
public class MainActivity extends Activity {
    private static final int LEFT = 96, GAP = 24, ROW_GAP = 36;
    private static final int MAIN_COLUMNS = 5, MAIN_W = 326, MAIN_H = 160, SETTINGS_H = 120;
    private static final int APP_COLUMNS = 6, APP_W = 268, APP_H = 150;
    private static final int GAME_COLUMNS = 4, GAME_W = 414, GAME_H = 186;
    /** Only the top edge of the first app row shows until the highlight moves down. */
    private static final int APPS_Y = 1038, MAIN_Y = APPS_Y - ROW_GAP - MAIN_H, GAMES_Y = MAIN_Y - ROW_GAP - GAME_H;
    /** How far the page slides when the highlight leaves the main row. */
    private static final int FIRST_SLIDE = MAIN_Y - 54;

    private float u;
    private Profiles profiles;
    /** The current profile's. */
    private Choices choices;
    private FrameLayout root, page;
    private Wallpaper wallpaper;
    private View clock;
    private LinearLayout customizeBar;
    private TextView customizeTitle, customizeHelp;

    private List<Item> foundInputs = new ArrayList<Item>(), foundApps = new ArrayList<Item>();
    /** What is shown where. Either list can hold both inputs and apps. */
    private List<Item> mainRow = new ArrayList<Item>(), lowerRows = new ArrayList<Item>();
    private final Map<String, Tile> tiles = new HashMap<String, Tile>();
    private final Map<String, Integer> tileBottom = new HashMap<String, Integer>();

    private AlertDialog photoBox, buttonBox, checkBox;
    /** "Who's watching?", or null when it isn't showing. */
    private View picker;
    private boolean mayClosePicker;
    /** Still true after a restart of the screen. */
    private static boolean askWho;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (profiles.all.size() < 2) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                // Starting over also closes any menu that was left open.
                askWho = true;
                recreate();
            } else if (askWho && isHomeScreen()) {
                // The TV may wake up in whatever app was open. Android lets the home screen come forward.
                startActivity(new Intent(MainActivity.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        }
    };
    private boolean customizing;
    private Item grabbed;
    private List<Item> mainBeforeGrab, lowerBeforeGrab;
    /** The tile that made room when the grabbed one entered a full main row. It goes back if the grabbed one leaves. */
    private Item swappedOut;
    private boolean sample;
    private int loads;
    private boolean started;

    private final Handler handler = new Handler();
    private final Runnable reload = new Runnable() {
        @Override public void run() { load(); }
    };
    private final TvInputManager.TvInputCallback inputChanges = new TvInputManager.TvInputCallback() {
        @Override public void onInputAdded(String id) { reloadSoon(); }
        @Override public void onInputRemoved(String id) { reloadSoon(); }
        // Android 7 and up. No @Override because the app is compiled against an older version.
        public void onInputUpdated(String id) { reloadSoon(); }
    };

    private FrameLayout scoreRow;
    private final Map<String, GameCard> cards = new HashMap<String, GameCard>();
    /** The ids of the games in the row, from left to right. */
    private final List<String> shown = new ArrayList<String>();
    private boolean showing;
    private final ScoreFeed feed = new ScoreFeed(this, new Runnable() {
        @Override public void run() { showScores(); }
    });

    // ---- Starting and stopping ----

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        u = getResources().getDisplayMetrics().widthPixels / 1920f;
        profiles = new Profiles(this);
        choices = new Choices(this, profiles.current().id);
        sample = ScoreFeed.sample = getIntent().getBooleanExtra("sample", false);
        if (saved == null || profiles.awayLong()) askWho = true;
        buildPage();
        if (askWho && profiles.all.size() > 1) showPicker(false);
        IntentFilter changes = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        changes.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screen, changes);
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(screen);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showing = true;
        load();
        feed.start(choices);
        TvInputManager manager = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (manager != null) manager.registerCallback(inputChanges, handler);
        Updater.onChange = new Runnable() {
            @Override public void run() { updateStatusChanged(); }
        };
        Updater.check(this, false);
        ButtonWatcher.restore(this);
        PlaybackWatcher.restore(this);
        ScreenSaver.restore(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        showing = false;
        closePreview();
        feed.stop();
        TvInputManager manager = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (manager != null) manager.unregisterCallback(inputChanges);
        handler.removeCallbacks(reload);
        Updater.onChange = null;
        profiles.rememberLeaving();
        // Also stops the photo page.
        if (photoBox != null) photoBox.dismiss();
        // Otherwise a button pressed in another app would be picked for the lights, or do nothing.
        if (buttonBox != null) buttonBox.dismiss();
        if (checkBox != null) checkBox.dismiss();
    }

    private void reloadSoon() {
        handler.removeCallbacks(reload);
        handler.postDelayed(reload, 500);
    }

    /** Finds inputs and apps off the main thread, because reading every app's artwork takes a moment. */
    private void load() {
        final int mine = ++loads;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Item> newInputs = sample ? Sources.sampleInputs() : Sources.inputs(MainActivity.this);
                final List<Item> newApps = Sources.apps(MainActivity.this);
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (mine != loads || isDestroyed()) return;
                        if (grabbed != null) { // Don't shuffle tiles while one is being moved.
                            reloadSoon();
                            return;
                        }
                        foundInputs = newInputs;
                        foundApps = newApps;
                        arrange();
                    }
                });
            }
        }, "loader").start();
    }

    // ---- The page ----

    private void buildPage() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        page = new FrameLayout(this);
        page.setClipChildren(false);
        root.addView(page, new FrameLayout.LayoutParams(-1, px(1080)));

        wallpaper = new Wallpaper(this);
        page.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));

        TextClock hours = new TextClock(this);
        hours.setFormat12Hour("h:mm");
        hours.setFormat24Hour("H:mm");
        style(hours, 150, "sans-serif-light");
        hours.setIncludeFontPadding(false);
        // Keeps the clock readable over a bright photo.
        hours.setShadowLayer(px(14), 0, px(2), 0xB0000000);
        clock = hours;
        page.addView(clock, at(LEFT, 50, -2, -2));

        customizeTitle = new TextView(this);
        customizeTitle.setText("Customize home");
        style(customizeTitle, 78, "sans-serif-medium");
        page.addView(customizeTitle, at(LEFT, 50, -2, -2));
        customizeHelp = new TextView(this);
        style(customizeHelp, 32, "sans-serif");
        page.addView(customizeHelp, at(LEFT, 154, -2, -2));

        scoreRow = new FrameLayout(this);
        scoreRow.setClipChildren(false);
        page.addView(scoreRow, at(0, GAMES_Y, -1, GAME_H));

        customizeBar = bar();
        customizeBar.addView(pill("Wallpaper", new Runnable() {
            @Override public void run() { wallpaperMenu(); }
        }));
        customizeBar.addView(pill("Hidden tiles", new Runnable() {
            @Override public void run() { hiddenMenu(); }
        }));
        customizeBar.addView(pill("Done", new Runnable() {
            @Override public void run() { setCustomizing(false); }
        }));
        // Left from the first button stays put instead of jumping down to the tiles.
        View first = customizeBar.getChildAt(0);
        first.setId(View.generateViewId());
        first.setNextFocusLeftId(first.getId());
        setContentView(root);
        showMode();
    }

    private LinearLayout bar() {
        LinearLayout bar = new LinearLayout(this);
        FrameLayout.LayoutParams params = at(0, 54, -2, 76);
        params.gravity = Gravity.TOP | Gravity.END;
        params.rightMargin = px(LEFT);
        page.addView(bar, params);
        return bar;
    }

    private TextView pill(String text, final Runnable action) {
        return button(text, action, new Runnable() {
            @Override public void run() { slideTo(0); }
        });
    }

    private TextView button(String text, final Runnable action, final Runnable whenHighlighted) {
        final TextView pill = new TextView(this);
        pill.setText(text);
        style(pill, 28, "sans-serif-medium");
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(px(30), 0, px(30), 0);
        pill.setFocusable(true);
        pill.setClickable(true);
        View.OnFocusChangeListener look = new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean on) {
                GradientDrawable shape = new GradientDrawable();
                shape.setCornerRadius(px(38));
                shape.setColor(on ? 0xFFFFFFFF : 0xF0101A2E);
                if (on) shape.setStroke(px(6), 0xFFF3C24F);
                pill.setBackground(shape);
                pill.setTextColor(on ? 0xFF14213A : 0xFFFFFFFF);
                if (on && whenHighlighted != null) whenHighlighted.run();
            }
        };
        pill.setOnFocusChangeListener(look);
        look.onFocusChange(pill, false);
        pill.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, px(76));
        params.leftMargin = px(20);
        pill.setLayoutParams(params);
        return pill;
    }

    private void style(TextView view, int size, String font) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u);
        view.setTypeface(Typeface.create(font, Typeface.NORMAL));
        view.setTextColor(0xFFFFFFFF);
    }

    private int px(int units) {
        return Math.round(units * u);
    }

    private FrameLayout.LayoutParams at(int x, int y, int width, int height) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                width < 0 ? width : px(width), height < 0 ? height : px(height));
        params.leftMargin = px(x);
        params.topMargin = px(y);
        return params;
    }

    // ---- Tiles ----

    /** Applies the saved order and names, then draws. */
    private void arrange() {
        List<Item> found = new ArrayList<Item>(foundInputs);
        found.addAll(foundApps);
        if (choices.hasLayout()) {
            mainRow = choices.arrange("main", found);
            lowerRows = choices.arrange("lower", found);
            // A new tile is in neither saved list, so it comes out last in both. It belongs in the lower rows.
            mainRow.retainAll(choices.saved("main", found));
            lowerRows.removeAll(mainRow);
        } else {
            // Until something is moved: inputs in the main row, then apps, then the inputs that didn't fit.
            mainRow = choices.arrange("inputs", foundInputs);
            lowerRows = choices.arrange("apps", foundApps);
        }
        List<Item> extra = mainRow.subList(Math.min(MAIN_COLUMNS, mainRow.size()), mainRow.size());
        lowerRows.addAll(extra);
        extra.clear();
        // New artwork or intents need new tiles.
        String focused = focusedKey();
        for (Tile tile : tiles.values()) page.removeView(tile);
        tiles.clear();
        place();
        Tile target = tiles.get(focused);
        // The first time, Android has already put the highlight on a button, before there were any tiles.
        if (target == null && (!started || focused != null || getCurrentFocus() == null)) target = firstTile();
        started = true;
        if (target != null) target.requestFocus();
    }

    private String focusedKey() {
        View focused = getCurrentFocus();
        return focused instanceof Tile ? ((Tile) focused).item.key : null;
    }

    private Tile firstTile() {
        if (!mainRow.isEmpty()) return tiles.get(mainRow.get(0).key);
        return lowerRows.isEmpty() ? null : tiles.get(lowerRows.get(0).key);
    }

    /** Puts every tile where its place in the lists says. */
    private void place() {
        for (int i = 0; i < mainRow.size(); i++) {
            put(mainRow.get(i), LEFT + i * (MAIN_W + GAP), MAIN_Y, MAIN_W, MAIN_H, Tile.MAIN);
        }
        int bottom = APPS_Y;
        for (int i = 0; i < lowerRows.size(); i++) {
            int y = APPS_Y + i / APP_COLUMNS * (APP_H + ROW_GAP);
            put(lowerRows.get(i), LEFT + i % APP_COLUMNS * (APP_W + GAP), y, APP_W, APP_H, Tile.LOWER);
            bottom = y + APP_H + ROW_GAP;
        }
        put(settings, LEFT, bottom, MAIN_W, SETTINGS_H, Tile.FLAT);
        bottom += SETTINGS_H + ROW_GAP;
        page.getLayoutParams().height = px(Math.max(1080 + FIRST_SLIDE, bottom + 54));
        page.requestLayout();
    }

    /** The last tile. It is not in the lists, so it can't be moved or hidden. */
    private final Item settings = new Item("settings", true, "Settings", "", null, false);

    private void put(final Item item, int x, int y, int width, int height, int shape) {
        Tile tile = tiles.get(item.key);
        if (tile == null) {
            tile = new Tile(this, item, u);
            tiles.put(item.key, tile);
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (item == settings) settingsMenu();
                    else if (customizing) tileMenu(item);
                    else open(item);
                }
            });
            tile.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    if (item == settings) {
                        settingsMenu();
                    } else if (customizing) {
                        tileMenu(item);
                    } else {
                        guard(new Runnable() {
                            @Override public void run() { tileMenu(item); }
                        });
                    }
                    return true;
                }
            });
            page.addView(tile, at(x, y, width, height));
            tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean on) { if (on) slideToTile(item); }
            });
        } else {
            tile.setLayoutParams(at(x, y, width, height));
        }
        int icon = item == settings ? R.drawable.ic_settings : item.isInput ? choices.icon(item) : 0;
        tile.set(choices.name(item), icon, shape);
        tileBottom.put(item.key, y + height);
    }

    private void slideToTile(Item item) {
        Integer bottom = tileBottom.get(item.key);
        if (bottom == null) return;
        slideTo(bottom <= MAIN_Y + MAIN_H ? 0 : Math.max(FIRST_SLIDE, bottom + 54 - 1080));
    }

    private void slideTo(int units) {
        page.animate().translationY(-px(units)).setDuration(220).start();
        // The picture stays put while the tiles slide over it. The drawn scenes slide along.
        wallpaper.animate().translationY(isPicture() ? px(units) : 0).setDuration(220).start();
    }

    private void open(Item item) {
        if (!openFirst(item.open)) toast(choices.name(item) + " did not open.");
    }

    /** Tries each until one opens. */
    private boolean openFirst(Intent[] ways) {
        for (Intent intent : ways) {
            try {
                startActivity(intent);
                return true;
            } catch (RuntimeException e) {
                // Try the next way.
            }
        }
        return false;
    }

    // ---- Customize ----

    private void setCustomizing(boolean on) {
        customizing = on;
        showMode();
        Tile first = firstTile();
        if (first != null) first.requestFocus(); else page.requestFocus();
    }

    private void showMode() {
        int home = customizing ? View.GONE : View.VISIBLE, custom = customizing ? View.VISIBLE : View.GONE;
        clock.setVisibility(home);
        scoreRow.setVisibility(home);
        customizeTitle.setVisibility(custom);
        customizeHelp.setVisibility(custom);
        customizeBar.setVisibility(custom);
        customizeHelp.setText(grabbed == null
                ? "Pick a tile and press OK to change it."
                : "Arrows move " + choices.name(grabbed) + ". OK drops it. Back cancels.");
        wallpaper.show(choices.wallpaper(), photo(), customizing);
        ((FrameLayout.LayoutParams) clock.getLayoutParams()).topMargin = px(choices.clockTop());
        clock.requestLayout();
        wallpaper.animate().cancel();
        wallpaper.setTranslationY(isPicture() ? -page.getTranslationY() : 0);
    }

    private boolean isPicture() {
        return photo() != null || choices.wallpaper() == Wallpaper.PICTURE;
    }

    /** The person's own photo that is the wallpaper, or null. */
    private File photo() {
        return choices.photoFile();
    }

    private void tileMenu(final Item item) {
        final List<Item> list = list(item);
        final boolean main = list == mainRow;
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> actions = new ArrayList<Runnable>();
        labels.add("Move");
        actions.add(new Runnable() {
            @Override public void run() { grab(item); }
        });
        // The main row keeps at least one tile.
        if (!main || mainRow.size() > 1) {
            labels.add(main ? "Move to lower rows" : "Move to main row");
            actions.add(new Runnable() {
                @Override public void run() {
                    int index = list.indexOf(item);
                    list.remove(item);
                    if (main) {
                        lowerRows.add(0, item);
                    } else {
                        // The last tile of a full main row trades places with this one.
                        if (mainRow.size() >= MAIN_COLUMNS) lowerRows.add(index, mainRow.remove(mainRow.size() - 1));
                        mainRow.add(item);
                    }
                    orderChanged(item);
                }
            });
        }
        if (item.isInput) {
            labels.add("Rename");
            actions.add(new Runnable() {
                @Override public void run() { rename(item); }
            });
            labels.add("Change icon");
            actions.add(new Runnable() {
                @Override public void run() { iconMenu(item); }
            });
        } else {
            labels.add("App info");
            actions.add(new Runnable() {
                @Override public void run() {
                    start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + item.key)));
                }
            });
        }
        labels.add("Hide");
        actions.add(new Runnable() {
            @Override public void run() {
                int index = list.indexOf(item);
                choices.setHidden(item.key, true);
                arrange();
                List<Item> rest = main ? mainRow : lowerRows;
                Tile next = rest.isEmpty() ? firstTile() : tiles.get(rest.get(Math.min(index, rest.size() - 1)).key);
                if (next != null) next.requestFocus();
                toast(choices.name(item) + " is hidden. Bring it back in Settings, Customize home.");
            }
        });
        menu(choices.name(item), labels, actions);
    }

    private List<Item> list(Item item) {
        return mainRow.contains(item) ? mainRow : lowerRows;
    }

    private void grab(Item item) {
        customizing = true;
        grabbed = item;
        swappedOut = null;
        mainBeforeGrab = new ArrayList<Item>(mainRow);
        lowerBeforeGrab = new ArrayList<Item>(lowerRows);
        showMode();
        Tile tile = tiles.get(item.key);
        tile.requestFocus();
        tile.setGrabbed(true);
    }

    private void drop(boolean keep) {
        Item item = grabbed;
        grabbed = null;
        if (!keep) {
            mainRow = mainBeforeGrab;
            lowerRows = lowerBeforeGrab;
        }
        tiles.get(item.key).setGrabbed(false);
        orderChanged(item);
        showMode();
    }

    private void orderChanged(Item item) {
        choices.saveLayout(mainRow, lowerRows);
        place();
        tiles.get(item.key).requestFocus();
        slideToTile(item);
    }

    private void moveSideways(int by) {
        List<Item> list = list(grabbed);
        int from = list.indexOf(grabbed), to = from + by;
        if (to < 0 || to >= list.size()) return;
        list.remove(from);
        list.add(to, grabbed);
        showMove();
    }

    private void moveUp() {
        int from = lowerRows.indexOf(grabbed);
        if (from < 0) return;
        lowerRows.remove(from);
        if (from >= APP_COLUMNS) {
            lowerRows.add(from - APP_COLUMNS, grabbed);
        } else {
            int to = Math.min(nearest(from, APP_W, MAIN_W, MAIN_COLUMNS), mainRow.size());
            if (mainRow.size() >= MAIN_COLUMNS) {
                swappedOut = mainRow.remove(to);
                lowerRows.add(from, swappedOut);
            }
            mainRow.add(to, grabbed);
        }
        showMove();
    }

    private void moveDown() {
        int from = mainRow.indexOf(grabbed);
        if (from >= 0) {
            if (mainRow.size() == 1) {
                toast("The main row keeps at least one tile.");
                return;
            }
            mainRow.remove(from);
            if (swappedOut != null) {
                lowerRows.remove(swappedOut);
                mainRow.add(from, swappedOut);
                swappedOut = null;
            }
            lowerRows.add(Math.min(nearest(from, MAIN_W, APP_W, APP_COLUMNS), lowerRows.size()), grabbed);
        } else {
            from = lowerRows.indexOf(grabbed);
            int last = lowerRows.size() - 1;
            if (from / APP_COLUMNS == last / APP_COLUMNS) return;
            lowerRows.remove(from);
            // Down from the last full row lands on the end of the short one below it.
            lowerRows.add(Math.min(from + APP_COLUMNS, last), grabbed);
        }
        showMove();
    }

    /** The column in a row of another tile width that is closest to straight above or below. */
    private static int nearest(int column, int width, int otherWidth, int otherColumns) {
        int center = column * (width + GAP) + width / 2;
        return Math.min(center / (otherWidth + GAP), otherColumns - 1);
    }

    private void showMove() {
        place();
        slideToTile(grabbed);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (preview != null) { // Any button closes it, and does nothing else.
            if (down) closePreview();
            return true;
        }
        if (grabbed != null) {
            boolean first = down && event.getRepeatCount() == 0;
            switch (key) {
                case KeyEvent.KEYCODE_DPAD_LEFT: if (down) moveSideways(-1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) moveSideways(1); return true;
                case KeyEvent.KEYCODE_DPAD_UP: if (down) moveUp(); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: if (down) moveDown(); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER: if (first) drop(true); return true;
                case KeyEvent.KEYCODE_BACK: if (first) drop(false); return true;
                default: return super.dispatchKeyEvent(event);
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (picker != null) {
            if (mayClosePicker) closePicker(); else leave();
        } else if (customizing) {
            setCustomizing(false);
        } else if (page.getTranslationY() < 0 && firstTile() != null) {
            firstTile().requestFocus();
        } else {
            leave();
        }
    }

    /** Back at the top closes the app, but there is nothing behind the home screen to go back to. */
    private void leave() {
        if (!isHomeScreen()) finish();
    }

    /** Whether the Home button opens this app. */
    private boolean isHomeScreen() {
        ResolveInfo home = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return home != null && getPackageName().equals(home.activityInfo.packageName);
    }

    /** The Home button was pressed, here or in another app: go to the first tile. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return;
        if (picker != null) {
            if (!mayClosePicker) return;
            closePicker();
        }
        if (grabbed != null) drop(false);
        if (customizing) setCustomizing(false);
        else if (firstTile() != null) firstTile().requestFocus();
    }

    private void rename(final Item item) {
        askText("Name for " + item.label, choices.name(item), new Typed() {
            @Override public void typed(String text) {
                choices.setName(item, text);
                place();
            }
        });
    }

    private void iconMenu(final Item item) {
        pick("Icon for " + choices.name(item), Choices.ICON_NAMES, new Picked() {
            @Override public void picked(int index) {
                choices.setIcon(item, index);
                place();
            }
        });
    }

    private void wallpaperMenu() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        labels.add("Add photo");
        actions.add(new Runnable() {
            @Override public void run() { addPhoto(); }
        });
        final File current = photo();
        if (current != null) {
            labels.add("Delete this photo");
            actions.add(new Runnable() {
                @Override public void run() { deletePhoto(current); }
            });
        }
        String[] photos = photoFolder().list();
        if (photos != null) {
            Arrays.sort(photos); // The names are the times they were added.
            for (int i = 0; i < photos.length; i++) {
                final String name = photos[i];
                if (!name.endsWith(".jpg")) continue;
                labels.add("Photo " + (i + 1));
                actions.add(new Runnable() {
                    @Override public void run() {
                        choices.setPhoto(name);
                        showMode();
                    }
                });
            }
        }
        for (int i = 0; i < Wallpaper.NAMES.length; i++) {
            final int scene = i;
            labels.add(Wallpaper.NAMES[i]);
            actions.add(new Runnable() {
                @Override public void run() {
                    choices.setWallpaper(scene);
                    showMode();
                }
            });
        }
        menu("Wallpaper", labels, actions);
    }

    // ---- The person's own photos, kept only in the app's private storage ----

    private File photoFolder() {
        return choices.photos;
    }

    private void deletePhoto(final File photo) {
        new AlertDialog.Builder(this).setTitle("Delete this photo from the TV?")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (!photo.delete()) toast("The photo could not be deleted.");
                        else choices.setPhoto("");
                        showMode();
                    }
                })
                .setNegativeButton("Keep", null).show();
    }

    private void addPhoto() {
        phonePage("Add photo", R.raw.photo, new PhotoServer.Receiver() {
            @Override public String receive(byte[] picture) {
                return savePhoto(picture) ? null : "The TV can't use that file.";
            }
        });
    }

    /** Shows a QR code that opens a page, served by this TV, for sending something from a phone. */
    private void phonePage(String title, int page, PhotoServer.Receiver receiver) {
        final PhotoServer server;
        try {
            server = new PhotoServer(readAll(getResources().openRawResource(page)), receiver);
        } catch (IOException e) {
            toast("The TV is not on a home network, so a phone can't reach it.");
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(px(48), px(30), px(48), px(10));
        ImageView code = new ImageView(this);
        code.setImageBitmap(drawCode(new QrCode(server.address)));
        box.addView(code, new LinearLayout.LayoutParams(px(370), px(370)));
        TextView help = new TextView(this);
        style(help, 30, "sans-serif");
        help.setPadding(px(40), 0, 0, 0);
        help.setText("Scan this with your phone's camera. The phone must be on the same Wi-Fi as the TV.\n\n"
                + "Or type this address in the phone's browser:\n" + server.address);
        box.addView(help, new LinearLayout.LayoutParams(0, -2, 1));
        photoBox = new AlertDialog.Builder(this).setTitle(title).setView(box)
                .setNegativeButton("Cancel", null).create();
        photoBox.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) { server.stop(); }
        });
        photoBox.show();
    }

    private static Bitmap drawCode(QrCode code) {
        int scale = 10, edge = 4, size = (QrCode.SIZE + 2 * edge) * scale;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int column = x / scale - edge, row = y / scale - edge;
                boolean inside = column >= 0 && column < QrCode.SIZE && row >= 0 && row < QrCode.SIZE;
                bitmap.setPixel(x, y, inside && code.dark[row][column] ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        return bitmap;
    }

    /** Called off the main thread. The page sends 1920 by 1080 JPEGs, so anything much bigger is refused. */
    private boolean savePhoto(byte[] picture) {
        BitmapFactory.Options size = new BitmapFactory.Options();
        size.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(picture, 0, picture.length, size);
        if (size.outWidth <= 0 || size.outWidth > 3840 || size.outHeight > 2160) return false;
        final File file = new File(photoFolder(), System.currentTimeMillis() + ".jpg");
        photoFolder().mkdirs();
        try {
            FileOutputStream out = new FileOutputStream(file);
            try {
                out.write(picture);
            } finally {
                out.close();
            }
        } catch (IOException e) {
            file.delete();
            return false;
        }
        handler.post(new Runnable() {
            @Override public void run() {
                choices.setPhoto(file.getName());
                if (isDestroyed()) return;
                if (photoBox != null) photoBox.dismiss();
                showMode();
                toast("Photo added.");
            }
        });
        return true;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        try {
            byte[] part = new byte[8192];
            for (int read = in.read(part); read >= 0; read = in.read(part)) all.write(part, 0, read);
        } finally {
            in.close();
        }
        return all.toByteArray();
    }

    private void hiddenMenu() {
        final List<Item> hidden = new ArrayList<Item>();
        List<String> names = new ArrayList<String>();
        for (List<Item> found : Arrays.asList(foundInputs, foundApps)) {
            for (Item item : found) {
                if (choices.hidden().contains(item.key)) {
                    hidden.add(item);
                    names.add(choices.name(item));
                }
            }
        }
        if (hidden.isEmpty()) {
            toast("No tiles are hidden.");
            return;
        }
        pick("Show again", names.toArray(new String[0]), new Picked() {
            @Override public void picked(int index) {
                choices.setHidden(hidden.get(index).key, false);
                arrange();
            }
        });
    }

    // ---- Scores ----

    /** Draws the row. */
    private void showScores() {
        List<Scores.Game> current = ScoreFeed.current(choices);
        Map<String, GameCard> old = new HashMap<String, GameCard>(cards);
        // If the highlighted game goes away, the one that takes its place is highlighted.
        int highlighted = -1;
        for (int i = 0; i < shown.size(); i++) if (cards.get(shown.get(i)).isFocused()) highlighted = i;
        shown.clear();
        for (Scores.Game game : current) shown.add(game.id);
        cards.clear();
        for (int i = 0; i < current.size(); i++) {
            final Scores.Game game = current.get(i);
            final int left = i * (GAME_W + GAP);
            GameCard card = old.remove(game.id);
            FrameLayout.LayoutParams params = at(LEFT + left, 0, GAME_W, GAME_H);
            if (card == null) {
                card = new GameCard(this, u);
                scoreRow.addView(card, params);
            } else {
                card.setLayoutParams(params);
            }
            cards.put(game.id, card);
            card.set(game, choices.channelText(game));
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { watch(game); }
            });
            card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean on) {
                    if (!on) return;
                    slideTo(0);
                    // Four fit. Going further right slides the row.
                    int over = Math.max(0, left + GAME_W - (1920 - 2 * LEFT));
                    scoreRow.animate().translationX(-px(over)).setDuration(220).start();
                }
            });
        }
        boolean lost = false;
        for (GameCard gone : old.values()) lost |= gone.isFocused();
        if (lost && !shown.isEmpty()) cards.get(shown.get(Math.min(highlighted, shown.size() - 1))).requestFocus();
        else if (lost && firstTile() != null) firstTile().requestFocus();
        for (GameCard gone : old.values()) scoreRow.removeView(gone);
        if (current.size() <= GAME_COLUMNS) scoreRow.setTranslationX(0);
    }

    /** Apps that stream what the local station is showing. */
    private static final String[][] STATION_APPS = {
        {"CBS", "paramount+"}, {"NBC", "peacock"}, {"FOX", "fox one"}, {"FOX", "fox sports"}, {"ABC", "espn"}};

    /** Lists the ways to watch the game on this TV, then taking it off the screen. */
    private void watch(final Scores.Game game) {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        boolean onStation = game.antenna != null && game.local;
        if (onStation && !game.isOver()) {
            final Item item = Sources.antenna(foundInputs);
            if (item != null) {
                final String number = choices.channel(game.antenna);
                labels.add(choices.name(item) + ": " + (game.antenna + " " + number).trim());
                actions.add(new Runnable() {
                    @Override public void run() { tune(item, game.antenna, number); }
                });
            }
        }
        for (final Item app : game.isOver() ? new ArrayList<Item>() : foundApps) {
            // A game must not be a way around tiles that were hidden for a kid.
            if (profiles.locked() && choices.hidden().contains(app.key)) continue;
            String name = app.label.toLowerCase();
            boolean ticket = game.antenna != null && !game.local && name.equals("youtube");
            boolean stationApp = false;
            for (String[] pair : STATION_APPS) stationApp |= onStation && pair[0].equals(game.antenna) && name.startsWith(pair[1]);
            boolean carries = false;
            for (String network : game.networks) {
                if (Scores.ANTENNA.contains(network)) continue;
                String n = network.toLowerCase();
                carries |= name.contains(n) || (name.length() > 2 && n.contains(name)) || (n.startsWith("prime") && name.contains("prime video"));
            }
            if (!ticket && !stationApp && !carries) continue;
            labels.add(app.label + (ticket ? ": Sunday Ticket" : ""));
            actions.add(new Runnable() {
                @Override public void run() { open(app); }
            });
        }
        String title = game.away.shortName + " at " + game.home.shortName;
        if (labels.isEmpty() && !game.isOver()) {
            title += game.networks.isEmpty() ? ": no channel listed" : " is on " + game.networks.get(0) + ", which isn't on this TV";
        }
        final List<Scores.Game> nfl = ScoreFeed.nfl();
        if (!game.isOver() && Scores.isUnsure(game, nfl, choices.localTeam())) {
            labels.add(game.local ? "It isn't on " + game.antenna + " here" : "It's on " + game.antenna + " here");
            actions.add(new Runnable() {
                @Override public void run() { correctStation(game, nfl); }
            });
        }
        labels.add("Remove for today");
        actions.add(new Runnable() {
            @Override public void run() {
                Set<String> removed = choices.removedGames();
                removed.add(game.id);
                choices.setRemovedGames(removed);
                showScores();
                toast("Removed. To bring it back: Settings, Scores.");
            }
        });
        menu(title, labels, actions);
    }

    /** The person knows better than the guide. Only one game at a time can be on a station. */
    private void correctStation(Scores.Game game, List<Scores.Game> nfl) {
        Set<String> picked = choices.pickedGames();
        for (Scores.Game rival : Scores.rivals(game, nfl)) picked.remove(rival.id);
        if (game.local) {
            picked.remove(game.id);
            ScoreFeed.distrustGuide(game);
        } else {
            picked.add(game.id);
        }
        choices.setPickedGames(picked);
        showScores();
    }

    /** What to do once Android has asked about the channel list. */
    private Runnable afterAsking;

    /** Opens the antenna on a channel, or just the antenna if the channel can't be found. */
    private void tune(final Item input, final String network, final String number) {
        if (number.isEmpty()) {
            toast("To go straight to " + network + ", enter its channel number in Settings, Scores.");
            open(input);
            return;
        }
        final Runnable go = new Runnable() {
            @Override public void run() {
                Antenna channel = Antenna.find(MainActivity.this, input.key, number);
                if (channel.open != null && openFirst(channel.open)) return;
                toast(channel.problem + " Change to " + number + " with the remote.");
                open(input);
            }
        };
        if (checkSelfPermission(Antenna.PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            go.run();
        } else {
            afterAsking = go;
            requestPermissions(new String[] {Antenna.PERMISSION}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        Runnable next = afterAsking;
        afterAsking = null;
        // Also when the answer was no: then the antenna opens without changing the channel.
        if (next != null) next.run();
    }

    private void scoreSettings() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        final boolean on = choices.showScores(), only = choices.onlyFavorites();
        labels.add(on ? "Turn scores off" : "Turn scores on");
        actions.add(new Runnable() {
            @Override public void run() {
                choices.setShowScores(!on);
                feed.start(choices);
            }
        });
        labels.add("Favorite NFL teams");
        actions.add(new Runnable() {
            @Override public void run() { pickTeams("Favorite NFL teams", Scores.NFL_TEAMS); }
        });
        labels.add("Favorite MLB teams");
        actions.add(new Runnable() {
            @Override public void run() { pickTeams("Favorite MLB teams", Scores.MLB_TEAMS); }
        });
        labels.add(only ? "Show other games too" : "Show only favorite teams");
        actions.add(new Runnable() {
            @Override public void run() {
                choices.setOnlyFavorites(!only);
                showScores();
            }
        });
        labels.add("Local NFL team" + (choices.localTeam().isEmpty() ? "" : ": " + choices.localTeam()));
        actions.add(new Runnable() {
            @Override public void run() {
                pick("Whose games do your local stations show?", Scores.NFL_TEAMS, new Picked() {
                    @Override public void picked(int index) {
                        choices.setLocalTeam(Scores.NFL_TEAMS[index]);
                        showScores();
                    }
                });
            }
        });
        labels.add("Antenna channel numbers");
        actions.add(new Runnable() {
            @Override public void run() { channelNumbers(); }
        });
        labels.add("Check the TV guide");
        actions.add(new Runnable() {
            @Override public void run() { checkGuide(); }
        });
        final int removed = choices.removedGames().size();
        if (removed > 0) {
            labels.add("Bring back removed games (" + removed + ")");
            actions.add(new Runnable() {
                @Override public void run() {
                    choices.setRemovedGames(new HashSet<String>());
                    showScores();
                }
            });
        }
        menu(ScoreFeed.problem.isEmpty() ? "Scores" : ScoreFeed.problem, labels, actions);
    }

    /** Shows what the TV's guide says is on CBS and FOX now, which is how out-of-town games are told apart. */
    private void checkGuide() {
        if (checkSelfPermission(Antenna.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            afterAsking = new Runnable() {
                @Override public void run() {
                    if (checkSelfPermission(Antenna.PERMISSION) == PackageManager.PERMISSION_GRANTED) checkGuide();
                    else toast("Without that, TV Home can't read the guide.");
                }
            };
            requestPermissions(new String[] {Antenna.PERMISSION}, 1);
            return;
        }
        StringBuilder text = new StringBuilder();
        Item input = Sources.antenna(foundInputs);
        for (String network : new String[] {"CBS", "FOX"}) {
            String number = choices.channel(network), says;
            if (input == null) {
                says = "This TV has no antenna input.";
            } else if (number.isEmpty()) {
                says = "Enter its number in Antenna channel numbers first.";
            } else {
                Antenna channel = Antenna.find(this, input.key, number);
                says = channel.open == null ? channel.problem : channel.program(this, System.currentTimeMillis());
                if (says.isEmpty()) says = "The guide has nothing for this channel right now.";
            }
            text.append(text.length() > 0 ? "\n\n" : "").append((network + " " + number).trim()).append(": ").append(says);
        }
        new AlertDialog.Builder(this).setTitle("On now, says the TV guide").setMessage(text).setPositiveButton("OK", null).show();
    }

    private void pickTeams(String title, final String[] teams) {
        final Set<String> favorites = choices.favoriteTeams();
        boolean[] ticked = new boolean[teams.length];
        for (int i = 0; i < teams.length; i++) ticked[i] = favorites.contains(teams[i]);
        new AlertDialog.Builder(this).setTitle(title)
                .setMultiChoiceItems(teams, ticked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean on) {
                        if (on) favorites.add(teams[which]); else favorites.remove(teams[which]);
                        choices.setFavoriteTeams(favorites); // Saved right away, so Back works too.
                        showScores();
                    }
                })
                .setPositiveButton("Done", null).show();
    }

    private void channelNumbers() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(px(48), px(16), px(48), 0);
        final List<EditText> boxes = new ArrayList<EditText>();
        for (String network : Scores.ANTENNA) {
            EditText box = new EditText(this);
            box.setHint(network + " channel, such as 5.1");
            box.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            box.setSingleLine();
            box.setText(choices.channel(network));
            boxes.add(box);
            form.addView(box);
        }
        new AlertDialog.Builder(this).setTitle("Antenna channels: CBS, FOX, NBC, ABC").setView(form)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        for (int i = 0; i < boxes.size(); i++) {
                            choices.setChannel(Scores.ANTENNA.get(i), boxes.get(i).getText().toString().trim());
                        }
                        showScores();
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ---- Screen saver ----

    /** The screen saver when it was started from Settings, or null. */
    private View preview;

    private boolean closePreview() {
        if (preview == null) return false;
        root.removeView(preview);
        preview = null;
        return true;
    }

    private void saverSettings() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        final boolean on = ScreenSaver.isOn(this);
        labels.add(on ? "Go back to the TV's own screen saver" : "Use TV Home as the screen saver");
        actions.add(new Runnable() {
            @Override public void run() {
                if (on) {
                    ScreenSaver.turnOff(MainActivity.this);
                    toast("The TV's own screen saver is back.");
                } else if (!ButtonWatcher.mayRestore(MainActivity.this)) {
                    new AlertDialog.Builder(MainActivity.this).setTitle("TV Home isn't allowed to do that yet")
                            .setMessage("Run this once on a computer with adb:\n\nadb shell pm grant home.tv android.permission.WRITE_SECURE_SETTINGS")
                            .setPositiveButton("OK", null).show();
                } else {
                    toast(ScreenSaver.turnOn(MainActivity.this) ? "TV Home is now the screen saver." : "The TV did not accept it.");
                }
            }
        });
        labels.add("Show it now");
        actions.add(new Runnable() {
            @Override public void run() {
                preview = new SaverView(MainActivity.this, choices);
                root.addView(preview, new FrameLayout.LayoutParams(-1, -1));
            }
        });
        labels.add("Temperature" + (choices.weatherZip().isEmpty() ? "" : ": " + choices.weatherZip()));
        actions.add(new Runnable() {
            @Override public void run() { askZip(); }
        });
        if (on) {
            int minutes = ScreenSaver.minutes(this);
            labels.add("Starts after" + (minutes > 0 ? ": " + minutes(minutes) : ""));
            actions.add(new Runnable() {
                @Override public void run() { pickMinutes(); }
            });
        }
        menu("Screen saver", labels, actions);
    }

    private static String minutes(int count) {
        return count + (count == 1 ? " minute" : " minutes");
    }

    private void pickMinutes() {
        final int[] choice = {1, 2, 3, 5, 10, 15, 30};
        String[] names = new String[choice.length];
        for (int i = 0; i < choice.length; i++) names[i] = minutes(choice[i]);
        pick("Start the screen saver after", names, new Picked() {
            @Override public void picked(int index) {
                toast(ScreenSaver.setMinutes(MainActivity.this, choice[index])
                        ? "The screen saver starts after " + minutes(choice[index]) + "." : "The TV did not accept that time.");
            }
        });
    }

    private void askZip() {
        final EditText box = new EditText(this);
        box.setHint("ZIP code");
        box.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.setSingleLine();
        box.setText(choices.weatherZip());
        LinearLayout form = new LinearLayout(this);
        form.setPadding(px(48), px(16), px(48), 0);
        form.addView(box, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle("Temperature for which ZIP code?")
                .setMessage("Weather data by Open-Meteo.com. Leave it empty for no temperature.").setView(form)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { findPlace(box.getText().toString().trim()); }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void findPlace(final String zip) {
        if (zip.isEmpty()) {
            choices.setWeather("", "");
            return;
        }
        if (zip.length() != 5) {
            toast("A ZIP code has five digits.");
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                String[] found = null;
                String problem = "There is no ZIP code " + zip + ".";
                try {
                    found = Weather.find(zip);
                } catch (Exception e) {
                    problem = "Couldn't look up the ZIP code: " + e.getMessage();
                }
                final String[] place = found;
                final String said = place == null ? problem : "The screen saver will show the temperature in " + place[1] + ".";
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (place != null) choices.setWeather(zip, place[0]);
                        toast(said);
                    }
                });
            }
        }, "zip").start();
    }

    // ---- Lights ----

    private void lightSettings() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        if (Lights.connected(this)) {
            addMoment(labels, actions, "When something plays", Lights.PLAYING);
            addMoment(labels, actions, "When it's paused", Lights.PAUSED);
            addMoment(labels, actions, "When it's over", Lights.STOPPED);
            labels.add("Apps that change the lights: " + Lights.apps(this).size());
            actions.add(new Runnable() {
                @Override public void run() { pickLightApps(); }
            });
        }
        labels.add("Remote buttons: " + Lights.buttons(this).size());
        actions.add(new Runnable() {
            @Override public void run() { lightButtons(); }
        });
        final boolean automatic = Lights.automatic(this);
        labels.add("Movie lighting: " + (automatic ? "on" : "off"));
        actions.add(new Runnable() {
            @Override public void run() {
                Lights.setAutomatic(MainActivity.this, !automatic);
                lightSettings();
            }
        });
        labels.add("Playback and button check");
        actions.add(new Runnable() {
            @Override public void run() { showCheck(); }
        });
        final boolean connected = Lights.connected(this);
        labels.add(connected ? "Disconnect from Home Assistant" : "Connect to Home Assistant");
        actions.add(new Runnable() {
            @Override public void run() {
                if (connected) Lights.disconnect(MainActivity.this); else connectLights();
            }
        });
        menu("Lights", labels, actions);
    }

    private void addMoment(List<String> labels, List<Runnable> actions, String title, final String when) {
        Lights.Action chosen = Lights.chosen(this, when);
        labels.add(title + ": " + (chosen == null ? "nothing" : chosen.name));
        actions.add(new Runnable() {
            @Override public void run() {
                pickAction(when, new Runnable() {
                    @Override public void run() { lightSettings(); }
                });
            }
        });
    }

    private void connectLights() {
        phonePage("Connect to Home Assistant", R.raw.lights, new PhotoServer.Receiver() {
            @Override public String receive(byte[] sent) {
                String problem;
                try {
                    JSONObject typed = new JSONObject(new String(sent, StandardCharsets.UTF_8));
                    problem = Lights.connect(MainActivity.this, typed.getString("address"), typed.getString("token"));
                } catch (JSONException e) {
                    problem = "The TV can't use that.";
                }
                if (problem == null) handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (isDestroyed() || photoBox == null || !photoBox.isShowing()) return;
                        photoBox.dismiss();
                        lightSettings();
                    }
                }, 500); // The phone gets its answer before the page goes away.
                return problem;
            }
        });
    }

    /** Asks Home Assistant what there is and saves the one that is picked. */
    private void pickAction(final String when, final Runnable after) {
        if (!Lights.connected(this)) { // Only buttons can be set up before then.
            pickFrom(when, new ArrayList<Lights.Action>(), after);
            return;
        }
        Lights.list(this, new Lights.Result<List<Lights.Action>>() {
            @Override public void done(final List<Lights.Action> found, String problem) {
                if (isDestroyed() || !showing) return;
                if (problem != null) {
                    toast(problem);
                    return;
                }
                pickFrom(when, found, after);
            }
        });
    }

    private void pickFrom(final String when, List<Lights.Action> found, final Runnable after) {
        List<String> names = new ArrayList<String>();
        final List<Lights.Action> actions = new ArrayList<Lights.Action>();
        if (when.startsWith("button_")) {
            names.add("Turn it off, so it does nothing");
            actions.add(Lights.OFF);
            names.add("Turn movie lighting on and off");
            actions.add(Lights.SWITCH);
        }
        for (Lights.Action action : found) {
            names.add(action.name);
            actions.add(action);
        }
        names.add(when.startsWith("button_") ? "Give it back to the TV" : "Nothing");
        actions.add(null);
        pick("What should happen?", names.toArray(new String[0]), new Picked() {
            @Override public void picked(int index) {
                Lights.choose(MainActivity.this, when, actions.get(index));
                after.run();
            }
        });
    }

    private void pickLightApps() {
        final Set<String> picked = Lights.apps(this);
        final List<String> packages = new ArrayList<String>();
        List<String> names = new ArrayList<String>();
        for (Item item : foundApps) {
            packages.add(item.key); // For apps, the package name.
            names.add(choices.name(item));
        }
        boolean[] ticked = new boolean[packages.size()];
        for (int i = 0; i < ticked.length; i++) ticked[i] = picked.contains(packages.get(i));
        new AlertDialog.Builder(this).setTitle("Apps that change the lights")
                .setMultiChoiceItems(names.toArray(new String[0]), ticked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean on) {
                        if (on) picked.add(packages.get(which)); else picked.remove(packages.get(which));
                        Lights.setApps(MainActivity.this, picked);
                    }
                })
                .setPositiveButton("Done", null).show();
    }

    private void lightButtons() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        for (final String key : Lights.buttons(this)) {
            labels.add(buttonName(key) + ": " + Lights.chosen(this, key).name);
            actions.add(new Runnable() {
                @Override public void run() { pickForButton(key); }
            });
        }
        labels.add("Add a button");
        actions.add(new Runnable() {
            @Override public void run() { addButton(); }
        });
        if (ButtonWatcher.mayRestore(this)) {
            final boolean wanted = ButtonWatcher.wanted(this);
            labels.add(wanted ? "Stop watching the remote" : "Watch the remote");
            actions.add(new Runnable() {
                @Override public void run() { ButtonWatcher.setWanted(MainActivity.this, !wanted); }
            });
        }
        menu(ButtonWatcher.on ? "Remote buttons" : "Remote buttons (the TV has them turned off)", labels, actions);
    }

    private static String buttonName(String key) {
        if (key.startsWith("button_scan_")) return "Button " + key.substring(12);
        String name = KeyEvent.keyCodeToString(Integer.parseInt(key.substring(7))).replace("KEYCODE_", "").replace('_', ' ');
        // Android has no names for buttons the TV's maker added.
        return Character.isDigit(name.charAt(0)) && name.length() > 1 ? "Button " + name : name;
    }

    private void pickForButton(String key) {
        pickAction(key, new Runnable() {
            @Override public void run() { lightButtons(); }
        });
    }

    private void addButton() {
        if (!ButtonWatcher.on) {
            toast("The TV doesn't let TV Home see the remote yet.");
            return;
        }
        final AlertDialog box = new AlertDialog.Builder(this).setTitle("Press the button to use")
                .setMessage("The TV won't use it for anything else from then on. Arrows, OK, Back, Home and Power can't be used.")
                .setNegativeButton("Cancel", null).create();
        box.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) { ButtonWatcher.next = null; }
        });
        ButtonWatcher.next = new ButtonWatcher.Listener() {
            @Override public void pressed(String key, String name) {
                box.dismiss();
                if (!isDestroyed()) pickForButton(key);
            }
        };
        buttonBox = box;
        box.show();
    }

    // ---- Settings and updates ----

    private AlertDialog updateBox;

    private void settingsMenu() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        if (profiles.all.size() > 1) {
            labels.add("Switch profile");
            actions.add(new Runnable() {
                @Override public void run() { showPicker(true); }
            });
        }
        labels.add("Customize home");
        actions.add(guarded(new Runnable() {
            @Override public void run() { setCustomizing(true); }
        }));
        labels.add("TV settings");
        actions.add(guarded(new Runnable() {
            @Override public void run() { start(new Intent(Settings.ACTION_SETTINGS)); }
        }));
        labels.add("Scores");
        actions.add(guarded(new Runnable() {
            @Override public void run() { scoreSettings(); }
        }));
        labels.add("Profiles");
        actions.add(guarded(new Runnable() {
            @Override public void run() { profilesMenu(); }
        }));
        labels.add("Updates");
        actions.add(guarded(new Runnable() {
            @Override public void run() { showUpdates(); }
        }));
        labels.add("Lights");
        actions.add(guarded(new Runnable() {
            @Override public void run() { lightSettings(); }
        }));
        labels.add("Screen saver");
        actions.add(guarded(new Runnable() {
            @Override public void run() { saverSettings(); }
        }));
        menu("Settings", labels, actions);
    }

    // ---- Profiles ----

    private Runnable guarded(final Runnable action) {
        return new Runnable() {
            @Override public void run() { guard(action); }
        };
    }

    /** Asks for a PIN first if this profile isn't allowed to change things. */
    private void guard(final Runnable action) {
        if (!profiles.locked()) {
            action.run();
            return;
        }
        askPin("Enter a PIN to change this", new PinTyped() {
            @Override public boolean typed(String pin) {
                if (!profiles.anyoneHas(pin)) return false;
                action.run();
                return true;
            }
        });
    }

    private void showPicker(boolean mayClose) {
        if (picker != null) return;
        mayClosePicker = mayClose;
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setGravity(Gravity.CENTER);
        screen.setBackgroundColor(0xFF0B1220);
        TextView title = new TextView(this);
        title.setText("Who's watching?");
        style(title, 72, "sans-serif-medium");
        screen.addView(title, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, px(70), 0, px(60));
        row.setClipToPadding(false);
        screen.addView(row, new LinearLayout.LayoutParams(-2, -2));
        picker = screen;
        root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        // Keeps the highlight off the tiles behind the picker.
        page.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        View current = null;
        for (int i = 0; i < profiles.all.size(); i++) {
            final Profiles.Profile profile = profiles.all.get(i);
            View face = face(profile, i);
            row.addView(face);
            if (profile == profiles.current()) current = face;
        }
        if (current != null) current.requestFocus();
    }

    private View face(final Profiles.Profile profile, int index) {
        final int[] colors = {0xFFB3262E, 0xFF2F6FB0, 0xFF2E8B57, 0xFF8A4FB0, 0xFFC27A1A, 0xFF3B8C94};
        final int color = colors[index % colors.length];
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(px(22), 0, px(22), 0);
        final TextView letter = new TextView(this);
        letter.setText(profile.name.substring(0, profile.name.offsetByCodePoints(0, 1)).toUpperCase());
        style(letter, 110, "sans-serif-medium");
        letter.setGravity(Gravity.CENTER);
        letter.setContentDescription(profile.name);
        letter.setFocusable(true);
        letter.setClickable(true);
        View.OnFocusChangeListener look = new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean on) {
                GradientDrawable shape = new GradientDrawable();
                shape.setCornerRadius(px(36));
                shape.setColor(color);
                if (on) shape.setStroke(px(9), 0xFFF3C24F);
                letter.setBackground(shape);
                letter.setAlpha(on ? 1 : 0.7f);
            }
        };
        letter.setOnFocusChangeListener(look);
        look.onFocusChange(letter, false);
        letter.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { choose(profile); }
        });
        column.addView(letter, new LinearLayout.LayoutParams(px(220), px(220)));
        TextView name = new TextView(this);
        name.setText(profile.name);
        style(name, 34, "sans-serif-medium");
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, px(18), 0, 0);
        column.addView(name, new LinearLayout.LayoutParams(px(220), -2));
        TextView pin = new TextView(this);
        pin.setText(profile.pin.isEmpty() ? "" : "PIN");
        style(pin, 25, "sans-serif");
        pin.setTextColor(0xFFC3CFE4);
        column.addView(pin, new LinearLayout.LayoutParams(-2, -2));
        return column;
    }

    private void choose(final Profiles.Profile profile) {
        if (profile.pin.isEmpty()) {
            use(profile);
            return;
        }
        askPin("PIN for " + profile.name, new PinTyped() {
            @Override public boolean typed(String pin) {
                if (!pin.equals(profile.pin)) return false;
                use(profile);
                return true;
            }
        });
    }

    private void use(Profiles.Profile profile) {
        askWho = false;
        profiles.setCurrent(profile);
        choices = new Choices(this, profile.id);
        customizing = false;
        closePicker();
        showMode();
        arrange();
        showScores();
        feed.start(choices);
        if (firstTile() != null) firstTile().requestFocus();
    }

    private void closePicker() {
        root.removeView(picker);
        picker = null;
        page.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        if (firstTile() != null) firstTile().requestFocus();
    }

    private void profilesMenu() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        for (final Profiles.Profile profile : profiles.all) {
            labels.add(profile.name + (profile.pin.isEmpty() ? "" : " (PIN)"));
            actions.add(new Runnable() {
                @Override public void run() { profileMenu(profile); }
            });
        }
        if (profiles.all.size() < Profiles.MOST) {
            labels.add("Add profile");
            actions.add(new Runnable() {
                @Override public void run() { addProfile(); }
            });
        }
        menu("Profiles", labels, actions);
    }

    private void addProfile() {
        askText("Name for the new profile", "", new Typed() {
            @Override public void typed(String text) {
                if (text.isEmpty()) return;
                profiles.add(text);
                toast(text + " is added. To set it up, choose Switch profile in Settings.");
                profilesMenu();
            }
        });
    }

    private void profileMenu(final Profiles.Profile profile) {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        labels.add("Rename");
        actions.add(new Runnable() {
            @Override public void run() {
                askText("Name for " + profile.name, profile.name, new Typed() {
                    @Override public void typed(String text) {
                        if (!text.isEmpty()) profile.name = text;
                        profiles.save();
                        profilesMenu();
                    }
                });
            }
        });
        labels.add(profile.pin.isEmpty() ? "Set a PIN" : "Change PIN");
        actions.add(new Runnable() {
            @Override public void run() { newPin(profile); }
        });
        if (!profile.pin.isEmpty()) {
            labels.add("Remove PIN");
            actions.add(new Runnable() {
                @Override public void run() {
                    profile.pin = "";
                    profiles.save();
                    profilesMenu();
                }
            });
        }
        if (profile != profiles.current()) {
            labels.add("Delete");
            actions.add(new Runnable() {
                @Override public void run() { deleteProfile(profile); }
            });
        }
        menu(profile.name, labels, actions);
    }

    private void deleteProfile(final Profiles.Profile profile) {
        new AlertDialog.Builder(this).setTitle("Delete " + profile.name + "?")
                .setMessage("Its layout and photos are deleted from the TV.")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        profiles.delete(profile);
                        profilesMenu();
                    }
                })
                .setNegativeButton("Keep", null).show();
    }

    private void newPin(final Profiles.Profile profile) {
        askPin("New PIN for " + profile.name, new PinTyped() {
            @Override public boolean typed(final String first) {
                askPin("Enter the same PIN again", new PinTyped() {
                    @Override public boolean typed(String second) {
                        if (!second.equals(first)) return false;
                        profile.pin = first;
                        profiles.save();
                        toast("PIN saved. Profiles without a PIN now need one to change settings.");
                        return true;
                    }
                });
                return true;
            }
        });
    }

    private interface PinTyped {
        /** Returns false if the PIN is wrong. */
        boolean typed(String pin);
    }

    /** A number pad for the remote's arrows. Number keys work too, on remotes that have them. */
    private void askPin(String title, final PinTyped check) {
        final StringBuilder typed = new StringBuilder();
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setGravity(Gravity.CENTER_HORIZONTAL);
        pad.setPadding(px(40), px(20), px(40), px(30));
        final TextView dots = new TextView(this);
        style(dots, 44, "sans-serif-medium");
        pad.addView(dots, new LinearLayout.LayoutParams(-2, -2));
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(pad).create();
        final Typed press = new Typed() {
            @Override public void typed(String key) {
                if (key.equals("Clear")) typed.setLength(0); else typed.append(key);
                boolean wrong = false;
                if (typed.length() == 4) {
                    if (check.typed(typed.toString())) {
                        dialog.dismiss();
                        return;
                    }
                    typed.setLength(0);
                    wrong = true;
                }
                StringBuilder line = new StringBuilder();
                for (int i = 0; i < 4; i++) line.append(i < typed.length() ? "\u25CF " : "\u25CB ");
                dots.setText(wrong ? "Wrong PIN" : line.toString().trim());
            }
        };
        View five = null;
        for (String keys : new String[] {"1 2 3", "4 5 6", "7 8 9", "Clear 0"}) {
            LinearLayout row = new LinearLayout(this);
            for (final String key : keys.split(" ")) {
                TextView button = button(key, new Runnable() {
                    @Override public void run() { press.typed(key); }
                }, null);
                button.setPadding(0, 0, 0, 0);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(px(120), px(76));
                params.setMargins(px(10), px(10), px(10), px(10));
                row.addView(button, params);
                if (key.equals("5")) five = button;
            }
            pad.addView(row, new LinearLayout.LayoutParams(px(420), -2));
        }
        press.typed("Clear");
        dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override public boolean onKey(DialogInterface d, int key, KeyEvent event) {
                if (key < KeyEvent.KEYCODE_0 || key > KeyEvent.KEYCODE_9) return false;
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    press.typed(String.valueOf(key - KeyEvent.KEYCODE_0));
                }
                return true;
            }
        });
        dialog.show();
        five.requestFocus();
    }

    private void showUpdates() {
        updateBox = new AlertDialog.Builder(this).setTitle("Updates").setMessage(Updater.status)
                .setPositiveButton(Updater.mayInstall(this) ? "Check now" : "Allow updates",
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                boolean allowed = Updater.mayInstall(MainActivity.this);
                                Updater.press(MainActivity.this);
                                if (allowed) showUpdates();
                            }
                        })
                .setNegativeButton("Close", null).show();
    }

    /** Shows which apps say they are playing and which remote buttons can be seen, as it happens. */
    private void showCheck() {
        final AlertDialog box = new AlertDialog.Builder(this).setTitle("Playback and button check")
                .setMessage(CheckLog.text(MainActivity.this)).setNegativeButton("Close", null).show();
        checkBox = box;
        CheckLog.onChange = new Runnable() {
            @Override public void run() { box.setMessage(CheckLog.text(MainActivity.this)); }
        };
        box.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) { CheckLog.onChange = null; }
        });
    }

    private void updateStatusChanged() {
        if (updateBox != null && updateBox.isShowing()) updateBox.setMessage(Updater.status);
        else if (Updater.status.contains("Installing")) toast(Updater.status);
    }

    // ---- Small helpers ----

    private interface Picked {
        void picked(int index);
    }

    private interface Typed {
        void typed(String text);
    }

    private void askText(String title, String text, final Typed typed) {
        final EditText box = new EditText(this);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        box.setSingleLine();
        box.setText(text);
        box.setSelectAllOnFocus(true);
        box.setImeOptions(EditorInfo.IME_ACTION_DONE);
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        typed.typed(box.getText().toString().trim());
                    }
                })
                .setNegativeButton("Cancel", null).show();
        // The keyboard's check mark saves too, and so does Enter on a real keyboard.
        box.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int action, KeyEvent event) {
                if (action != EditorInfo.IME_ACTION_DONE && action != EditorInfo.IME_NULL) return false;
                dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                return true;
            }
        });
    }

    private void pick(String title, String[] names, final Picked picked) {
        new AlertDialog.Builder(this).setTitle(title).setItems(names, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) { picked.picked(which); }
        }).show();
    }

    private void menu(String title, List<String> labels, final List<Runnable> actions) {
        pick(title, labels.toArray(new String[0]), new Picked() {
            @Override public void picked(int index) { actions.get(index).run(); }
        });
    }

    private void start(Intent intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            toast("The TV could not open that.");
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
