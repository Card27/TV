package home.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
    private static final int INPUT_COLUMNS = 5, INPUT_W = 326, INPUT_H = 160, SMALL_INPUT_H = 120;
    private static final int APP_COLUMNS = 6, APP_W = 268, APP_H = 150;
    private static final int GAME_COLUMNS = 4, GAME_W = 414, GAME_H = 186;
    /** Only the top edge of the first app row shows until the highlight moves down. */
    private static final int APPS_Y = 1038, INPUTS_Y = APPS_Y - ROW_GAP - INPUT_H, GAMES_Y = INPUTS_Y - ROW_GAP - GAME_H;
    /** How far the page slides when the highlight leaves the inputs. */
    private static final int FIRST_SLIDE = INPUTS_Y - 54;

    private float u;
    private Choices choices;
    private FrameLayout page;
    private Wallpaper wallpaper;
    private View clock;
    private LinearLayout customizeBar;
    private TextView customizeTitle, customizeHelp;

    private List<Item> foundInputs = new ArrayList<Item>(), foundApps = new ArrayList<Item>();
    private List<Item> inputs = new ArrayList<Item>(), apps = new ArrayList<Item>();
    private final Map<String, Tile> tiles = new HashMap<String, Tile>();
    private final Map<String, Integer> tileBottom = new HashMap<String, Integer>();

    private boolean customizing;
    private Item grabbed;
    private List<Item> orderBeforeGrab;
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
    private final Map<String, List<Scores.Game>> gamesByLeague = new HashMap<String, List<Scores.Game>>();
    private String scoreProblem = "";
    private boolean showing;
    private final Runnable scoreTimer = new Runnable() {
        @Override public void run() { loadScores(); }
    };

    // ---- Starting and stopping ----

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        u = getResources().getDisplayMetrics().widthPixels / 1920f;
        choices = new Choices(this);
        sample = getIntent().getBooleanExtra("sample", false);
        buildPage();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showing = true;
        load();
        loadScores();
        TvInputManager manager = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (manager != null) manager.registerCallback(inputChanges, handler);
        Updater.onChange = new Runnable() {
            @Override public void run() { updateStatusChanged(); }
        };
        Updater.check(this, false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        showing = false;
        handler.removeCallbacks(scoreTimer);
        TvInputManager manager = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (manager != null) manager.unregisterCallback(inputChanges);
        handler.removeCallbacks(reload);
        Updater.onChange = null;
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
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        page = new FrameLayout(this);
        page.setClipChildren(false);
        root.addView(page, new FrameLayout.LayoutParams(-1, px(1080)));

        wallpaper = new Wallpaper(this);
        page.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout time = new LinearLayout(this);
        time.setOrientation(LinearLayout.VERTICAL);
        TextClock hours = new TextClock(this);
        hours.setFormat12Hour("h:mm");
        hours.setFormat24Hour("H:mm");
        style(hours, 150, "sans-serif-light");
        hours.setIncludeFontPadding(false);
        time.addView(hours);
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, MMMM d");
        date.setFormat24Hour("EEEE, MMMM d");
        style(date, 34, "sans-serif");
        time.addView(date);
        clock = time;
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
                if (on) slideTo(0);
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
        inputs = choices.arrange("inputs", foundInputs);
        apps = choices.arrange("apps", foundApps);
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
        if (!inputs.isEmpty()) return tiles.get(inputs.get(0).key);
        return apps.isEmpty() ? null : tiles.get(apps.get(0).key);
    }

    /** Puts every tile where its place in the lists says. */
    private void place() {
        for (int i = 0; i < inputs.size() && i < INPUT_COLUMNS; i++) {
            put(inputs.get(i), LEFT + i * (INPUT_W + GAP), INPUTS_Y, INPUT_W, INPUT_H, false);
        }
        int y = APPS_Y;
        for (int i = 0; i < apps.size(); i++) {
            y = APPS_Y + i / APP_COLUMNS * (APP_H + ROW_GAP);
            put(apps.get(i), LEFT + i % APP_COLUMNS * (APP_W + GAP), y, APP_W, APP_H, false);
        }
        y += APP_H + ROW_GAP;
        int bottom = y;
        for (int i = INPUT_COLUMNS; i < inputs.size(); i++) {
            int n = i - INPUT_COLUMNS, top = y + n / INPUT_COLUMNS * (SMALL_INPUT_H + ROW_GAP);
            put(inputs.get(i), LEFT + n % INPUT_COLUMNS * (INPUT_W + GAP), top, INPUT_W, SMALL_INPUT_H, true);
            bottom = top + SMALL_INPUT_H + ROW_GAP;
        }
        put(settings, LEFT, bottom, INPUT_W, SMALL_INPUT_H, true);
        bottom += SMALL_INPUT_H + ROW_GAP;
        page.getLayoutParams().height = px(Math.max(1080 + FIRST_SLIDE, bottom + 54));
        page.requestLayout();
    }

    /** The last tile. It is not in the lists, so it can't be moved or hidden. */
    private final Item settings = new Item("settings", true, "Settings", "", null, false);

    private void put(final Item item, int x, int y, int width, int height, boolean small) {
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
                    if (item == settings) settingsMenu(); else tileMenu(item);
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
        tile.set(choices.name(item), icon, small);
        tileBottom.put(item.key, y + height);
    }

    private void slideToTile(Item item) {
        Integer bottom = tileBottom.get(item.key);
        if (bottom == null) return;
        slideTo(bottom <= INPUTS_Y + INPUT_H ? 0 : Math.max(FIRST_SLIDE, bottom + 54 - 1080));
    }

    private void slideTo(int units) {
        page.animate().translationY(-px(units)).setDuration(220).start();
        // The picture stays put while the tiles slide over it. The drawn scenes slide along.
        boolean still = choices.wallpaper() == Wallpaper.PICTURE;
        wallpaper.animate().translationY(still ? px(units) : 0).setDuration(220).start();
    }

    private void open(Item item) {
        for (Intent intent : item.open) {
            try {
                startActivity(intent);
                return;
            } catch (RuntimeException e) {
                // Try the next way.
            }
        }
        toast(choices.name(item) + " did not open.");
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
        wallpaper.show(choices.wallpaper(), customizing);
        // The monster's head fills the top, so the clock goes in the empty sky below its snout.
        ((FrameLayout.LayoutParams) clock.getLayoutParams()).topMargin =
                px(choices.wallpaper() == Wallpaper.PICTURE ? 190 : 50);
        clock.requestLayout();
        wallpaper.animate().cancel();
        wallpaper.setTranslationY(choices.wallpaper() == Wallpaper.PICTURE ? -page.getTranslationY() : 0);
    }

    private void tileMenu(final Item item) {
        final List<Item> list = item.isInput ? inputs : apps;
        final int columns = item.isInput ? INPUT_COLUMNS : APP_COLUMNS;
        final boolean main = list.indexOf(item) < columns;
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> actions = new ArrayList<Runnable>();
        labels.add("Move");
        actions.add(new Runnable() {
            @Override public void run() { grab(item); }
        });
        if (list.size() > columns) {
            labels.add(main ? "Move to lower rows" : "Move to main row");
            actions.add(new Runnable() {
                @Override public void run() {
                    list.remove(item);
                    list.add(main ? columns : columns - 1, item);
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
                if (!list(item).isEmpty()) {
                    tiles.get(list(item).get(Math.min(index, list(item).size() - 1)).key).requestFocus();
                }
                toast(choices.name(item) + " is hidden. Bring it back in Settings, Customize home.");
            }
        });
        menu(choices.name(item), labels, actions);
    }

    private List<Item> list(Item item) {
        return item.isInput ? inputs : apps;
    }

    private void grab(Item item) {
        customizing = true;
        grabbed = item;
        orderBeforeGrab = new ArrayList<Item>(list(item));
        showMode();
        Tile tile = tiles.get(item.key);
        tile.requestFocus();
        tile.setGrabbed(true);
    }

    private void drop(boolean keep) {
        Item item = grabbed;
        grabbed = null;
        if (!keep) {
            list(item).clear();
            list(item).addAll(orderBeforeGrab);
        }
        tiles.get(item.key).setGrabbed(false);
        orderChanged(item);
        showMode();
    }

    private void orderChanged(Item item) {
        choices.saveOrder(item.isInput ? "inputs" : "apps", list(item));
        place();
        tiles.get(item.key).requestFocus();
        slideToTile(item);
    }

    private void moveGrabbed(int by) {
        List<Item> list = list(grabbed);
        int from = list.indexOf(grabbed), to = from + by;
        if (to < 0) return;
        if (to >= list.size()) {
            // Down from the last full row lands on the end of the short one below it.
            int columns = grabbed.isInput ? INPUT_COLUMNS : APP_COLUMNS;
            if (by == 1 || from / columns == (list.size() - 1) / columns) return;
            to = list.size() - 1;
        }
        list.remove(from);
        list.add(to, grabbed);
        place();
        slideToTile(grabbed);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (grabbed != null) {
            int columns = grabbed.isInput ? INPUT_COLUMNS : APP_COLUMNS;
            boolean first = down && event.getRepeatCount() == 0;
            switch (key) {
                case KeyEvent.KEYCODE_DPAD_LEFT: if (down) moveGrabbed(-1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) moveGrabbed(1); return true;
                case KeyEvent.KEYCODE_DPAD_UP: if (down) moveGrabbed(-columns); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: if (down) moveGrabbed(columns); return true;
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
        if (customizing) {
            setCustomizing(false);
        } else if (page.getTranslationY() < 0 && firstTile() != null) {
            firstTile().requestFocus();
        } else {
            super.onBackPressed();
        }
    }

    private void rename(final Item item) {
        final EditText box = new EditText(this);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        box.setSingleLine();
        box.setText(choices.name(item));
        box.setSelectAllOnFocus(true);
        box.setImeOptions(EditorInfo.IME_ACTION_DONE);
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Name for " + item.label).setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        choices.setName(item, box.getText().toString().trim());
                        place();
                    }
                })
                .setNegativeButton("Cancel", null).show();
        // The keyboard's check mark saves too.
        box.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int action, KeyEvent event) {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                return true;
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
        pick("Wallpaper", Wallpaper.NAMES, new Picked() {
            @Override public void picked(int index) {
                choices.setWallpaper(index);
                showMode();
            }
        });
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

    /** Fetches now, then again in a minute if a game is on, or in five if not. Stops when the screen is left. */
    private void loadScores() {
        handler.removeCallbacks(scoreTimer);
        if (!choices.showScores()) {
            gamesByLeague.clear();
            showScores();
            return;
        }
        if (sample) {
            gamesByLeague.put("", Scores.samples());
            showScores();
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                final Map<String, List<Scores.Game>> found = new HashMap<String, List<Scores.Game>>();
                String problem = "";
                for (String league : new String[] {Scores.NFL, Scores.MLB}) {
                    try {
                        found.put(league, Scores.fetch(league));
                    } catch (Exception e) {
                        problem = "Couldn't get " + league + " scores: " + e.getMessage();
                    }
                }
                final String said = problem;
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (!showing) return;
                        // A league that failed keeps its last scores.
                        gamesByLeague.putAll(found);
                        scoreProblem = said;
                        boolean live = showScores();
                        handler.removeCallbacks(scoreTimer);
                        handler.postDelayed(scoreTimer, live ? 60 * 1000 : 5 * 60 * 1000);
                    }
                });
            }
        }, "scores").start();
    }

    /** Draws the row. Returns whether any game is on. */
    private boolean showScores() {
        List<Scores.Game> all = new ArrayList<Scores.Game>();
        for (List<Scores.Game> games : gamesByLeague.values()) all.addAll(games);
        if (gamesByLeague.containsKey(Scores.NFL)) {
            for (Scores.Game game : gamesByLeague.get(Scores.NFL)) game.local = Scores.Game.YES;
            Scores.markLocal(gamesByLeague.get(Scores.NFL), choices.localTeam());
        }
        List<Scores.Game> live = Scores.live(all, choices.favoriteTeams(), choices.onlyFavorites());
        Map<String, GameCard> old = new HashMap<String, GameCard>(cards);
        boolean lostFocus = false;
        cards.clear();
        for (int i = 0; i < live.size(); i++) {
            final Scores.Game game = live.get(i);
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
            card.set(game, channelText(game));
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { watchMenu(game); }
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
        for (GameCard gone : old.values()) {
            lostFocus |= gone.isFocused();
            scoreRow.removeView(gone);
        }
        if (live.size() <= GAME_COLUMNS) scoreRow.setTranslationX(0);
        if (lostFocus && firstTile() != null) firstTile().requestFocus();
        return !live.isEmpty();
    }

    /** Such as "FOX 4.1", "FOX 4.1 or Ticket", "Sunday Ticket" or "Prime Video". */
    private String channelText(Scores.Game game) {
        if (game.antenna == null) return game.networks.isEmpty() ? "" : game.networks.get(0);
        if (game.local == Scores.Game.NO) return "Sunday Ticket";
        String station = (game.antenna + " " + choices.channel(game.antenna)).trim();
        return game.local == Scores.Game.MAYBE ? station + " or Ticket" : station;
    }

    /** Ways to watch a game, from what is on this TV. */
    private void watchMenu(Scores.Game game) {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        if (game.antenna != null && game.local != Scores.Game.NO) {
            for (final Item item : foundInputs) {
                if (!item.key.contains("Tuner") && !item.label.contains("Antenna")) continue;
                String number = choices.channel(game.antenna);
                labels.add(choices.name(item) + ": " + game.antenna + (number.isEmpty() ? "" : ", channel " + number));
                actions.add(opener(item));
                break;
            }
        }
        for (Item app : foundApps) {
            String name = app.label.toLowerCase();
            // Sunday Ticket is on YouTube and YouTube TV.
            boolean ticket = game.antenna != null && game.local != Scores.Game.YES
                    && (name.equals("youtube") || name.equals("youtube tv"));
            boolean carries = false;
            for (String network : game.networks) {
                String n = network.toLowerCase();
                carries |= name.contains(n) || (name.length() > 2 && n.contains(name)) || (n.startsWith("prime") && name.contains("prime video"));
            }
            if (ticket || carries) {
                labels.add(app.label + (ticket ? ": Sunday Ticket" : ""));
                actions.add(opener(app));
            }
        }
        String title = game.away.shortName + " at " + game.home.shortName;
        if (labels.isEmpty()) {
            toast(game.networks.isEmpty() ? "No channel listed for " + title + "." : title + " is on " + game.networks.get(0) + ".");
        } else {
            menu(title, labels, actions);
        }
    }

    private Runnable opener(final Item item) {
        return new Runnable() {
            @Override public void run() { open(item); }
        };
    }

    private void scoreSettings() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        final boolean on = choices.showScores(), only = choices.onlyFavorites();
        labels.add(on ? "Turn scores off" : "Turn scores on");
        actions.add(new Runnable() {
            @Override public void run() {
                choices.setShowScores(!on);
                loadScores();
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
        menu(scoreProblem.isEmpty() ? "Scores" : scoreProblem, labels, actions);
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

    // ---- Settings and updates ----

    private AlertDialog updateBox;

    private void settingsMenu() {
        List<String> labels = new ArrayList<String>();
        List<Runnable> actions = new ArrayList<Runnable>();
        labels.add("Customize home");
        actions.add(new Runnable() {
            @Override public void run() { setCustomizing(true); }
        });
        labels.add("TV settings");
        actions.add(new Runnable() {
            @Override public void run() { start(new Intent(Settings.ACTION_SETTINGS)); }
        });
        labels.add("Scores");
        actions.add(new Runnable() {
            @Override public void run() { scoreSettings(); }
        });
        labels.add("Updates");
        actions.add(new Runnable() {
            @Override public void run() { showUpdates(); }
        });
        menu("Settings", labels, actions);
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

    private void updateStatusChanged() {
        if (updateBox != null && updateBox.isShowing()) updateBox.setMessage(Updater.status);
        else if (Updater.status.contains("Installing")) toast(Updater.status);
    }

    // ---- Small helpers ----

    private interface Picked {
        void picked(int index);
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
