package home.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One screen: what the TV reports about itself, its inputs, and its apps. */
public class MainActivity extends Activity {
    /** Result of the last input test. InsideActivity writes to it too. */
    static String lastResult = "Pick an input to test it.";

    private TextView result;
    private TextView update;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (result != null) result.setText(lastResult);
        Updater.onChange = new Runnable() {
            @Override public void run() { update.setText(Updater.status); }
        };
        Updater.onChange.run();
        Updater.check(this, false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        Updater.onChange = null;
    }

    private void build() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(48), dp(27), dp(48), dp(27));

        page.addView(text("TV Home (test build)", 26, Color.WHITE));
        page.addView(text(Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + "\nCurrent home screen: " + currentHome(), 14, 0xFFC3CFE4));
        update = text(Updater.status, 14, Color.WHITE);
        makeTile(update);
        update.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Updater.press(MainActivity.this); }
        });
        LinearLayout.LayoutParams updateSize = new LinearLayout.LayoutParams(dp(420), -2);
        updateSize.topMargin = dp(12);
        page.addView(update, updateSize);

        result = text(lastResult, 16, 0xFFF3C24F);
        result.setPadding(0, dp(8), 0, 0);
        page.addView(result);

        addInputs(page);
        addApps(page);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF14213A);
        scroll.addView(page);
        setContentView(scroll);
    }

    private String currentHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo r = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return r == null ? "not reported" : r.activityInfo.packageName;
    }

    // ---- Inputs ----

    private void addInputs(LinearLayout page) {
        List<TvInputInfo> inputs = new ArrayList<TvInputInfo>();
        String problem = null;
        TvInputManager manager = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (manager == null) {
            problem = "This device has no TV input service.";
        } else {
            try {
                inputs.addAll(manager.getTvInputList());
            } catch (RuntimeException e) {
                problem = "The TV refused to list inputs: " + e;
            }
        }
        page.addView(heading("Inputs the TV reports: " + inputs.size()));
        if (problem != null) page.addView(text(problem, 16, Color.WHITE));

        GridLayout grid = grid(3);
        for (final TvInputInfo input : inputs) {
            final String name = label(input);
            TextView tile = text(name + "\n" + describe(manager, input), 14, Color.WHITE);
            makeTile(tile);
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { choose(input, name); }
            });
            grid.addView(tile, cell(270, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        page.addView(grid);
    }

    private String label(TvInputInfo input) {
        CharSequence name = null;
        try {
            name = input.loadLabel(this);
        } catch (RuntimeException ignored) {
            // Fall through to the id.
        }
        return name == null || name.length() == 0 ? input.getId() : name.toString();
    }

    private String describe(TvInputManager manager, TvInputInfo input) {
        String state;
        try {
            switch (manager.getInputState(input.getId())) {
                case TvInputManager.INPUT_STATE_CONNECTED: state = "connected"; break;
                case TvInputManager.INPUT_STATE_CONNECTED_STANDBY: state = "connected, asleep"; break;
                case TvInputManager.INPUT_STATE_DISCONNECTED: state = "nothing connected"; break;
                default: state = "state unknown";
            }
        } catch (RuntimeException e) {
            state = "state not available";
        }
        return typeName(input.getType()) + ", " + state + "\n" + input.getId();
    }

    private static String typeName(int type) {
        switch (type) {
            case TvInputInfo.TYPE_HDMI: return "HDMI";
            case TvInputInfo.TYPE_TUNER: return "Tuner or app channels";
            case TvInputInfo.TYPE_COMPOSITE: return "Composite (AV)";
            case TvInputInfo.TYPE_COMPONENT: return "Component";
            default: return "Type " + type;
        }
    }

    /** Two ways to switch inputs. The real home screen will use whichever works here. */
    private void choose(final TvInputInfo input, final String name) {
        if (!input.isPassthroughInput()) {
            show(name + ": this is a channel source, not a plug-in port, so this test skips it.");
            return;
        }
        final Uri uri = TvContract.buildChannelUriForPassthroughInput(input.getId());
        new AlertDialog.Builder(this)
                .setTitle("Test " + name)
                .setItems(new String[] {"Way 1: ask the TV to switch", "Way 2: show it inside this app"},
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                if (which == 0) askTv(uri, name); else showInside(input, uri, name);
                            }
                        })
                .show();
    }

    private void askTv(Uri uri, String name) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            show(name + ", way 1: the TV accepted the request. Did the picture change?");
        } catch (RuntimeException e) {
            show(name + ", way 1 failed: " + e);
        }
    }

    private void showInside(TvInputInfo input, Uri uri, String name) {
        startActivity(new Intent(this, InsideActivity.class)
                .setData(uri).putExtra("id", input.getId()).putExtra("name", name));
    }

    private void show(String message) {
        lastResult = message;
        result.setText(message);
    }

    // ---- Apps ----

    private void addApps(LinearLayout page) {
        final PackageManager pm = getPackageManager();
        List<ResolveInfo> apps = new ArrayList<ResolveInfo>();
        Set<String> seen = new HashSet<String>();
        // TV apps first, then apps that only have a phone-style icon.
        for (String category : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            List<ResolveInfo> found = pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(category), 0);
            Collections.sort(found, new ResolveInfo.DisplayNameComparator(pm));
            for (ResolveInfo app : found) {
                String pkg = app.activityInfo.packageName;
                if (!pkg.equals(getPackageName()) && seen.add(pkg)) apps.add(app);
            }
        }
        page.addView(heading("Installed apps: " + apps.size()));

        GridLayout grid = grid(5);
        for (ResolveInfo app : apps) {
            final ActivityInfo info = app.activityInfo;
            final String name = String.valueOf(app.loadLabel(pm));
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            makeTile(tile);
            Drawable art = info.loadBanner(pm);
            if (art == null) art = app.loadIcon(pm);
            ImageView image = new ImageView(this);
            image.setImageDrawable(art);
            tile.addView(image, new LinearLayout.LayoutParams(dp(128), dp(72)));
            TextView caption = text(name, 13, Color.WHITE);
            caption.setSingleLine();
            caption.setGravity(Gravity.CENTER);
            tile.addView(caption);
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { open(info, name); }
            });
            grid.addView(tile, cell(158, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        page.addView(grid);
    }

    private void open(ActivityInfo info, String name) {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN)
                    .setComponent(new ComponentName(info.packageName, info.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            show(name + ": opened.");
        } catch (RuntimeException e) {
            show(name + " did not open: " + e);
        }
    }

    // ---- Drawing helpers ----

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int sp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return view;
    }

    private TextView heading(String value) {
        TextView view = text(value, 20, Color.WHITE);
        view.setPadding(0, dp(20), 0, dp(8));
        return view;
    }

    private GridLayout grid(int columns) {
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(columns);
        return grid;
    }

    private GridLayout.LayoutParams cell(int width, int height) {
        GridLayout.LayoutParams params = new GridLayout.LayoutParams();
        params.width = dp(width);
        params.height = height;
        params.setMargins(0, 0, dp(12), dp(12));
        return params;
    }

    /** Lets the remote land on the tile, and outlines the one it is on. */
    private void makeTile(final View tile) {
        tile.setPadding(dp(12), dp(10), dp(12), dp(10));
        tile.setFocusable(true);
        tile.setClickable(true);
        tile.setBackground(tileBackground(false));
        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean focused) {
                v.setBackground(tileBackground(focused));
            }
        });
    }

    private GradientDrawable tileBackground(boolean focused) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(focused ? 0xFF3A5180 : 0xFF26364F);
        shape.setCornerRadius(dp(10));
        if (focused) shape.setStroke(dp(3), 0xFFF3C24F);
        return shape;
    }
}
