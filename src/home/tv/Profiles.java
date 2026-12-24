package home.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The people who use the TV. Saved on the TV only. */
final class Profiles {
    static final int MOST = 6;

    static final class Profile {
        /** Names the file with this profile's choices. Empty for the first one, which has the choices made before profiles. */
        final String id;
        String name;
        /**
         * Four digits, or empty for none. Not scrambled: other apps can't read it, and with only 10,000
         * possibilities, scrambling would not stop anyone who could.
         */
        String pin;

        Profile(String id, String name, String pin) {
            this.id = id;
            this.name = name;
            this.pin = pin;
        }
    }

    private final Context context;
    private final SharedPreferences prefs;
    /** Never empty. */
    final List<Profile> all = new ArrayList<Profile>();

    Profiles(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE);
        try {
            JSONArray saved = new JSONArray(prefs.getString("all", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject one = saved.getJSONObject(i);
                all.add(new Profile(one.getString("id"), one.getString("name"), one.getString("pin")));
            }
        } catch (JSONException e) {
            all.clear();
        }
        if (all.isEmpty()) all.add(new Profile("", "Profile 1", ""));
    }

    void save() {
        JSONArray list = new JSONArray();
        try {
            for (Profile p : all) list.put(new JSONObject().put("id", p.id).put("name", p.name).put("pin", p.pin));
        } catch (JSONException e) {
            throw new IllegalStateException(e); // Can't happen: only text goes in.
        }
        prefs.edit().putString("all", list.toString()).apply();
    }

    Profile current() {
        String id = prefs.getString("current", "");
        for (Profile p : all) if (p.id.equals(id)) return p;
        return all.get(0);
    }

    void setCurrent(Profile profile) {
        prefs.edit().putString("current", profile.id).apply();
    }

    void add(String name) {
        // Numbers are never used twice, so a new profile can't pick up what a deleted one left behind.
        int number = prefs.getInt("last_number", 1) + 1;
        prefs.edit().putInt("last_number", number).apply();
        all.add(new Profile(String.valueOf(number), name, ""));
        save();
    }

    void delete(Profile profile) {
        all.remove(profile);
        save();
        Choices.forget(context, profile.id);
    }

    /** Once someone has a PIN, profiles without one can't change settings unless a PIN is entered. */
    boolean locked() {
        return current().pin.isEmpty() && anyoneHas(null);
    }

    /** Whether any profile has this PIN, or any PIN at all if it is null. */
    boolean anyoneHas(String pin) {
        for (Profile p : all) if (!p.pin.isEmpty() && (pin == null || p.pin.equals(pin))) return true;
        return false;
    }

    // ---- When to ask who is watching, after Android has closed the app in the background ----

    void rememberLeaving() {
        prefs.edit().putLong("left", System.currentTimeMillis()).apply();
    }

    /** Too long for one movie, so the TV was probably turned off in between. */
    boolean awayLong() {
        return Math.abs(System.currentTimeMillis() - prefs.getLong("left", 0)) > 4 * 60 * 60 * 1000L;
    }
}
