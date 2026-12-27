package home.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What was picked in Settings and Customize. Saved on the TV only.
 *
 * Each profile has its own order, hidden tiles, wallpaper and favorite teams. Things about the TV itself, such as
 * what is plugged in and the channel numbers, are the same for everyone.
 */
final class Choices {
    private final SharedPreferences prefs, everyone;
    /** Where this profile's own photos are kept. */
    final File photos;

    Choices(Context context, String profile) {
        prefs = open(context, profile);
        everyone = open(context, "");
        photos = photoFolder(context, profile);
    }

    private static SharedPreferences open(Context context, String profile) {
        return context.getSharedPreferences(profile.isEmpty() ? "choices" : "choices_" + profile, Context.MODE_PRIVATE);
    }

    private static File photoFolder(Context context, String profile) {
        return new File(context.getFilesDir(), profile.isEmpty() ? "photos" : "photos_" + profile);
    }

    /** Clears what a deleted profile saved, but keeps what is the same for everyone. */
    static void forget(Context context, String profile) {
        SharedPreferences prefs = open(context, profile);
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : prefs.getAll().keySet()) if (!isForEveryone(key)) edit.remove(key);
        edit.apply();
        File[] photos = photoFolder(context, profile).listFiles();
        if (photos != null) for (File photo : photos) photo.delete();
    }

    private static boolean isForEveryone(String key) {
        return key.startsWith("name_") || key.startsWith("icon_") || key.startsWith("channel_") || key.startsWith("weather_") || key.equals("picked_games")
                || key.equals("local_team");
    }

    /** Puts items in the saved order. New ones go last. Hidden ones are left out. */
    List<Item> arrange(String list, List<Item> found) {
        Map<String, Item> left = new LinkedHashMap<String, Item>();
        for (Item item : found) left.put(item.key, item);
        List<Item> result = new ArrayList<Item>();
        for (String key : order(list)) {
            Item item = left.remove(key);
            if (item != null) result.add(item);
        }
        result.addAll(left.values());
        Set<String> hidden = hidden();
        for (int i = result.size() - 1; i >= 0; i--) if (hidden.contains(result.get(i).key)) result.remove(i);
        return result;
    }

    /** The found items that the saved list names. */
    List<Item> saved(String list, List<Item> found) {
        List<String> keys = order(list);
        List<Item> result = new ArrayList<Item>();
        for (Item item : found) if (keys.contains(item.key)) result.add(item);
        return result;
    }

    /** Whether the person has moved a tile since both rows could hold anything. */
    boolean hasLayout() {
        return prefs.contains("order_main");
    }

    void saveLayout(List<Item> main, List<Item> lower) {
        List<String> mainKeys = new ArrayList<String>(), lowerKeys = new ArrayList<String>();
        for (Item item : main) mainKeys.add(item.key);
        for (Item item : lower) lowerKeys.add(item.key);
        // Remember tiles that are hidden or gone for now, after the ones on screen.
        for (String key : order("main")) if (!mainKeys.contains(key) && !lowerKeys.contains(key)) mainKeys.add(key);
        for (String key : order("lower")) if (!mainKeys.contains(key) && !lowerKeys.contains(key)) lowerKeys.add(key);
        prefs.edit().putString("order_main", new JSONArray(mainKeys).toString())
                .putString("order_lower", new JSONArray(lowerKeys).toString()).apply();
    }

    private List<String> order(String list) {
        List<String> keys = new ArrayList<String>();
        try {
            JSONArray saved = new JSONArray(prefs.getString("order_" + list, "[]"));
            for (int i = 0; i < saved.length(); i++) keys.add(saved.getString(i));
        } catch (JSONException e) {
            keys.clear();
        }
        return keys;
    }

    Set<String> hidden() {
        return new HashSet<String>(prefs.getStringSet("hidden", new HashSet<String>()));
    }

    void setHidden(String key, boolean hide) {
        Set<String> hidden = hidden();
        if (hide) hidden.add(key); else hidden.remove(key);
        prefs.edit().putStringSet("hidden", hidden).apply();
    }

    String name(Item item) {
        return everyone.getString("name_" + item.key, item.label);
    }

    /** An empty name goes back to the TV's own. */
    void setName(Item item, String name) {
        if (name.isEmpty() || name.equals(item.label)) everyone.edit().remove("name_" + item.key).apply();
        else everyone.edit().putString("name_" + item.key, name).apply();
    }

    static final String[] ICON_NAMES = {"HDMI port", "Game controller", "Computer", "Cable box", "Soundbar", "Streaming stick", "Antenna"};
    static final int[] ICONS = {R.drawable.ic_hdmi, R.drawable.ic_pad, R.drawable.ic_pc, R.drawable.ic_box,
        R.drawable.ic_bar, R.drawable.ic_stream, R.drawable.ic_antenna};

    int icon(Item item) {
        int saved = everyone.getInt("icon_" + item.key, -1);
        if (saved >= 0 && saved < ICONS.length) return ICONS[saved];
        String name = item.label.toLowerCase();
        if (name.contains("playstation") || name.contains("xbox") || name.contains("switch") || name.contains("nintendo")) return ICONS[1];
        if (name.contains("pc") || name.contains("mac")) return ICONS[2];
        if (name.contains("soundbar") || name.contains("receiver")) return ICONS[4];
        if (name.contains("roku") || name.contains("fire tv") || name.contains("chromecast") || name.contains("apple tv")) return ICONS[5];
        return name.contains("antenna") ? ICONS[6] : ICONS[0];
    }

    void setIcon(Item item, int index) {
        everyone.edit().putInt("icon_" + item.key, index).apply();
    }

    int wallpaper() {
        return prefs.getInt("background", Wallpaper.PICTURE);
    }

    void setWallpaper(int index) {
        prefs.edit().putInt("background", index).remove("photo").apply();
    }

    /** The file name of the person's own photo that is the wallpaper. Empty if a built-in one is. */
    String photo() {
        return prefs.getString("photo", "");
    }

    void setPhoto(String name) {
        prefs.edit().putString("photo", name).apply();
    }

    /** The person's own photo that is the wallpaper, or null if a built-in one is. */
    File photoFile() {
        String name = photo();
        File file = new File(photos, name);
        return !name.isEmpty() && file.isFile() ? file : null;
    }

    /** How far down the clock goes. The monster's head fills the top, so there it goes in the empty sky below its snout. */
    int clockTop() {
        return photoFile() == null && wallpaper() == Wallpaper.PICTURE ? 190 : 50;
    }

    // ---- Weather ----

    /** Where the temperature is for, as "latitude,longitude". Empty if not entered. */
    String weatherPlace() {
        return everyone.getString("weather_place", "");
    }

    String weatherZip() {
        return everyone.getString("weather_zip", "");
    }

    void setWeather(String zip, String place) {
        everyone.edit().putString("weather_zip", zip).putString("weather_place", place).apply();
    }

    // ---- Scores ----

    boolean showScores() {
        return prefs.getBoolean("scores", true);
    }

    void setShowScores(boolean show) {
        prefs.edit().putBoolean("scores", show).apply();
    }

    boolean onlyFavorites() {
        return prefs.getBoolean("only_favorites", false);
    }

    void setOnlyFavorites(boolean only) {
        prefs.edit().putBoolean("only_favorites", only).apply();
    }

    Set<String> favoriteTeams() {
        return new HashSet<String>(prefs.getStringSet("favorite_teams", new HashSet<String>()));
    }

    void setFavoriteTeams(Set<String> teams) {
        prefs.edit().putStringSet("favorite_teams", teams).apply();
    }

    /** The games that were taken off the screen today. */
    Set<String> removedGames() {
        return today(prefs, "removed_games");
    }

    void setRemovedGames(Set<String> ids) {
        setToday(prefs, "removed_games", ids);
    }

    /** The games of today that someone said are on the local station. */
    Set<String> pickedGames() {
        return today(everyone, "picked_games");
    }

    void setPickedGames(Set<String> ids) {
        setToday(everyone, "picked_games", ids);
    }

    private static Set<String> today(SharedPreferences prefs, String key) {
        String today = Scores.day(System.currentTimeMillis()) + " ";
        Set<String> ids = new HashSet<String>();
        for (String saved : prefs.getStringSet(key, new HashSet<String>())) {
            if (saved.startsWith(today)) ids.add(saved.substring(today.length()));
        }
        return ids;
    }

    /** Replaces what was saved, so older days don't pile up. */
    private static void setToday(SharedPreferences prefs, String key, Set<String> ids) {
        long today = Scores.day(System.currentTimeMillis());
        Set<String> saved = new HashSet<String>();
        for (String id : ids) saved.add(today + " " + id);
        prefs.edit().putStringSet(key, saved).apply();
    }

    /** The NFL team whose games the local stations always carry. Empty if not picked. */
    String localTeam() {
        return everyone.getString("local_team", "");
    }

    void setLocalTeam(String team) {
        everyone.edit().putString("local_team", team).apply();
    }

    /** The antenna channel number of a network. Empty if not entered. */
    String channel(String network) {
        return everyone.getString("channel_" + network, "");
    }

    void setChannel(String network, String number) {
        everyone.edit().putString("channel_" + network, number).apply();
    }

    /** Such as "FOX 4.1", "Sunday Ticket" or "Prime Video". Empty once the game is over. */
    String channelText(Scores.Game game) {
        if (game.isOver()) return "";
        if (game.antenna == null) return game.networks.isEmpty() ? "" : game.networks.get(0);
        return game.local ? (game.antenna + " " + channel(game.antenna)).trim() : "Sunday Ticket";
    }
}
