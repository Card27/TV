package home.tv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Asks the TV which inputs and apps it has. */
final class Sources {
    /** These go in the main row the first time, if they are installed. */
    private static final String[] FAVORITES = {
        "com.google.android.youtube.tv", "com.netflix.ninja", "com.amazon.amazonvideo.livingroom",
        "com.disney.disneyplus", "com.hulu.livingroomplus", "com.wbd.stream", "com.apple.atve.androidtv.appletv",
        "com.peacocktv.peacockandroid", "com.cbs.ott", "com.plexapp.android", "com.spotify.tv.android"};

    private Sources() {}

    // ---- Inputs ----

    static List<Item> inputs(Context context) {
        List<Item> items = new ArrayList<Item>();
        TvInputManager manager = (TvInputManager) context.getSystemService(Context.TV_INPUT_SERVICE);
        if (manager == null) return items;
        List<TvInputInfo> all;
        try {
            all = manager.getTvInputList();
        } catch (RuntimeException e) {
            return items;
        }
        // A device that names itself, such as a PlayStation, is a second entry whose parent is the port.
        Map<String, TvInputInfo> deviceOnPort = new HashMap<String, TvInputInfo>();
        Set<String> ids = new HashSet<String>();
        for (TvInputInfo input : all) ids.add(input.getId());
        for (TvInputInfo input : all) {
            String parent = input.getParentId();
            if (parent != null && ids.contains(parent)) deviceOnPort.put(parent, input);
        }
        for (TvInputInfo input : all) {
            String id = input.getId();
            if (deviceOnPort.containsValue(input)) continue;
            String name = label(context, input);
            if (input.isPassthroughInput()) {
                TvInputInfo device = deviceOnPort.get(id);
                if (device == null) {
                    items.add(new Item(id, true, name, "", null, false, switchTo(id)));
                } else {
                    items.add(new Item(id, true, label(context, device), name, null, false,
                            switchTo(device.getId()), switchTo(id)));
                }
            } else if (input.getType() == TvInputInfo.TYPE_TUNER && id.contains("/HW")) {
                // The antenna socket. Apps that offer channels are also "tuners", but have no hardware number.
                items.add(new Item(id, true, name, "", null, false,
                        switchTo(id).setComponent(Antenna.TCL_PLAYER), view(TvContract.buildChannelsUriForInput(id)), view(TvContract.Channels.CONTENT_URI)));
            }
        }
        Collections.sort(items, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return rank(a).compareTo(rank(b)); }
        });
        return items;
    }

    private static String rank(Item item) {
        String port = item.port.isEmpty() ? item.label : item.port;
        return (port.startsWith("HDMI") ? "0" : item.key.contains("Tuner") ? "1" : "2") + port;
    }

    private static Intent switchTo(String inputId) {
        return view(TvContract.buildChannelUriForPassthroughInput(inputId));
    }

    private static Intent view(Uri uri) {
        return new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static String label(Context context, TvInputInfo input) {
        CharSequence name = null;
        try {
            name = input.loadLabel(context);
        } catch (RuntimeException ignored) {
            // Use the id.
        }
        return name == null || name.length() == 0 ? input.getId() : name.toString();
    }

    /** The antenna among the inputs, or null. */
    static Item antenna(List<Item> inputs) {
        for (Item item : inputs) if (item.key.contains("Tuner") || item.label.contains("Antenna")) return item;
        return null;
    }

    // ---- Apps ----

    static List<Item> apps(Context context) {
        PackageManager pm = context.getPackageManager();
        List<Item> items = new ArrayList<Item>();
        Set<String> seen = new HashSet<String>();
        for (String category : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            List<ResolveInfo> found = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0);
            Collections.sort(found, new ResolveInfo.DisplayNameComparator(pm));
            for (ResolveInfo app : found) {
                ActivityInfo info = app.activityInfo;
                // Apps made for phones only count if the person installed them.
                boolean builtIn = (info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (category.equals(Intent.CATEGORY_LAUNCHER) && builtIn) continue;
                if (info.packageName.equals(context.getPackageName()) || !seen.add(info.packageName)) continue;
                Drawable art = info.loadBanner(pm);
                boolean banner = art != null;
                if (!banner) art = app.loadIcon(pm);
                items.add(new Item(info.packageName, false, String.valueOf(app.loadLabel(pm)), "", art, banner,
                        new Intent(Intent.ACTION_MAIN).addCategory(category)
                                .setComponent(new ComponentName(info.packageName, info.name))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)));
            }
        }
        int next = 0;
        for (String favorite : FAVORITES) {
            for (int i = next; i < items.size(); i++) {
                if (items.get(i).key.equals(favorite)) {
                    items.add(next++, items.remove(i));
                    break;
                }
            }
        }
        return items;
    }

    /** Stand-ins for trying the layout on a device without inputs. */
    static List<Item> sampleInputs() {
        List<Item> items = new ArrayList<Item>();
        String[][] samples = {{"PlayStation 5", "HDMI 1"}, {"HDMI 2", ""}, {"HDMI 3", ""}, {"HDMI 4", ""}, {"Antenna TV", ""}};
        for (String[] s : samples) {
            items.add(new Item("sample/" + s[0], true, s[0], s[1], null, false, view(Uri.parse("sample:none"))));
        }
        return items;
    }
}
