package home.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLException;

/**
 * The room lights, through Home Assistant on the home network. Its address and access token are sent from a phone
 * and kept on the TV only. What to do and when is the same for every profile.
 */
final class Lights {
    /** Something in Home Assistant that can be run: a scene, a script or a light. */
    static final class Action {
        final String id, name;

        Action(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    interface Result<T> {
        /** Called on the main thread. One of the two is null. */
        void done(T value, String problem);
    }

    /** When something plays, is paused, and is over. */
    static final String PLAYING = "playing", PAUSED = "paused", STOPPED = "stopped";

    /** For a button that should do nothing, not even what the TV uses it for. */
    static final Action OFF = new Action("off", "turned off");
    /** For a button that turns movie lighting on and off. */
    static final Action SWITCH = new Action("switch", "movie lighting on/off");

    /** One at a time, so that a quick pause and play arrive in order. */
    private static final ExecutorService line = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    private Lights() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("lights", Context.MODE_PRIVATE);
    }

    // ---- What was picked ----

    static boolean connected(Context context) {
        return !prefs(context).getString("token", "").isEmpty();
    }

    /** The action for PLAYING, PAUSED, STOPPED or a button's name from buttonKey. Null if none. */
    static Action chosen(Context context, String when) {
        String id = prefs(context).getString("do_" + when, "");
        return id.isEmpty() ? null : new Action(id, prefs(context).getString("name_" + when, id));
    }

    /** A null action removes it. */
    static void choose(Context context, String when, Action action) {
        SharedPreferences.Editor edit = prefs(context).edit();
        if (action == null) edit.remove("do_" + when).remove("name_" + when);
        else edit.putString("do_" + when, action.id).putString("name_" + when, action.name);
        edit.apply();
    }

    /** Movie lighting: whether playing, pausing and stopping change the lights. Buttons always do. */
    static boolean automatic(Context context) {
        return prefs(context).getBoolean("automatic", true);
    }

    static void setAutomatic(Context context, boolean on) {
        prefs(context).edit().putBoolean("automatic", on).apply();
        Mood.switched(context, on);
    }

    static String buttonKey(int keyCode, int scanCode) {
        // Buttons Android has no name for all share code 0, so those go by the number the remote sends.
        return keyCode == 0 ? "button_scan_" + scanCode : "button_" + keyCode;
    }

    /** The names from buttonKey that have an action. */
    static List<String> buttons(Context context) {
        List<String> found = new ArrayList<String>();
        for (String key : prefs(context).getAll().keySet()) if (key.startsWith("do_button_")) found.add(key.substring(3));
        Collections.sort(found);
        return found;
    }

    /** The apps whose playback changes the lights. Only picked ones do, so music doesn't. */
    static Set<String> apps(Context context) {
        return new HashSet<String>(prefs(context).getStringSet("apps", new HashSet<String>()));
    }

    static void setApps(Context context, Set<String> apps) {
        prefs(context).edit().putStringSet("apps", apps).apply();
    }

    // ---- Home Assistant ----

    /**
     * Checks an address and token, and saves them if they work. Returns null, or what went wrong. Not for the main thread.
     */
    static String connect(Context context, String address, String token) {
        address = address.trim();
        token = token.trim();
        if (address.isEmpty() || token.isEmpty()) return "Enter both the address and the token.";
        // Forgives a whole address copied from a browser, such as http://192.168.1.50:8123/lovelace/0.
        boolean secure = address.toLowerCase().startsWith("https://");
        if (address.contains("://")) address = address.substring(address.indexOf("://") + 3).trim();
        if (address.indexOf('/') >= 0) address = address.substring(0, address.indexOf('/'));
        address = (secure ? "https://" : "http://") + address;
        // Without a port, Home Assistant is usually on 8123, but some setups put it on the ordinary web port.
        boolean guess = !secure && address.indexOf(':', 7) < 0;
        String first = guess ? address + ":8123" : address;
        try {
            request(first, token, "/api/", null);
            address = first;
        } catch (IOException e) {
            if (!guess || e instanceof Refused || e instanceof Odd) return problem(e) + " (Tried " + first + ")";
            try {
                request(address, token, "/api/", null);
            } catch (IOException second) {
                return problem(second) + " (Tried " + first + " and " + address + ")";
            }
        }
        prefs(context).edit().putString("address", address).putString("token", token).apply();
        return null;
    }

    static void disconnect(Context context) {
        prefs(context).edit().remove("address").remove("token").apply();
    }

    /** Everything that can be run: scenes first, then scripts, then lights. */
    static void list(Context context, final Result<List<Action>> result) {
        final SharedPreferences prefs = prefs(context);
        line.execute(new Runnable() {
            @Override public void run() {
                List<Action> found = null;
                String problem = null;
                try {
                    found = actions(request(prefs.getString("address", ""), prefs.getString("token", ""), "/api/states", null));
                } catch (IOException e) {
                    problem = problem(e);
                } catch (JSONException e) {
                    problem = "Home Assistant sent something unexpected.";
                }
                final List<Action> value = found;
                final String wrong = problem;
                main.post(new Runnable() {
                    @Override public void run() { result.done(value, wrong); }
                });
            }
        });
    }

    private static final String[] KINDS = {"scene", "script", "light"};

    private static List<Action> actions(String states) throws JSONException {
        JSONArray all = new JSONArray(states);
        List<Action> result = new ArrayList<Action>();
        for (String kind : KINDS) {
            List<Action> some = new ArrayList<Action>();
            for (int i = 0; i < all.length(); i++) {
                JSONObject state = all.getJSONObject(i);
                String id = state.getString("entity_id");
                if (!id.startsWith(kind + ".")) continue;
                JSONObject about = state.optJSONObject("attributes");
                String name = about == null ? id : about.optString("friendly_name", id);
                some.add(new Action(id, kind.equals("light") ? name + " on/off" : name));
            }
            Collections.sort(some, new Comparator<Action>() {
                @Override public int compare(Action a, Action b) { return a.name.compareToIgnoreCase(b.name); }
            });
            result.addAll(some);
        }
        return result;
    }

    /** Runs what was picked for this moment, if anything. */
    static void run(Context context, String when) {
        final Action action = chosen(context, when);
        final SharedPreferences prefs = prefs(context);
        if (action == null || action.id.equals(OFF.id)) return;
        if (action.id.equals(SWITCH.id)) {
            setAutomatic(context, !automatic(context));
            Toast.makeText(context, automatic(context) ? "Movie lighting is on" : "Movie lighting is off", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!connected(context)) return;
        line.execute(new Runnable() {
            @Override public void run() {
                String outcome = "done";
                try {
                    String kind = action.id.substring(0, action.id.indexOf('.'));
                    String path = "/api/services/" + kind + (kind.equals("light") ? "/toggle" : "/turn_on");
                    request(prefs.getString("address", ""), prefs.getString("token", ""), path,
                            new JSONObject().put("entity_id", action.id).toString());
                } catch (IOException e) {
                    outcome = problem(e);
                } catch (JSONException e) {
                    outcome = "could not be sent";
                }
                final String text = action.name + ": " + outcome;
                main.post(new Runnable() {
                    @Override public void run() { CheckLog.lights(text); }
                });
            }
        });
    }

    private static final class Refused extends IOException {
        final int code;

        Refused(int code) {
            super("Answer " + code);
            this.code = code;
        }
    }

    private static final class Odd extends IOException {
    }

    private static String problem(IOException e) {
        int code = e instanceof Refused ? ((Refused) e).code : 0;
        if (code == 401 || code == 403) return "Home Assistant did not accept the token.";
        if (code != 0) return "Home Assistant answered with error " + code + ".";
        if (e instanceof Odd) return "The token has characters in it that don't belong. Copy it again.";
        if (e instanceof UnknownHostException) return "The TV can't find anything by that name. Use the number address.";
        if (e instanceof ConnectException) return "Something is at that address, but Home Assistant isn't answering there, or the TV can't get to it.";
        if (e instanceof SocketTimeoutException) return "Nothing answered at that address.";
        if (e instanceof SSLException) return "The secure connection failed. Try the address with http instead of https.";
        return "Home Assistant can't be reached at that address.";
    }

    /** Sends a GET, or a POST if there is a body. */
    private static String request(String address, String token, String path, String body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address + path).openConnection();
        try {
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(8000);
            // The token must not follow a redirect to somewhere else.
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = connection.getResponseCode();
            if (code < 200 || code > 299) throw new Refused(code);
            InputStream in = connection.getInputStream();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int read = in.read(part); read >= 0; read = in.read(part)) all.write(part, 0, read);
            return all.toString("UTF-8");
        } catch (IllegalArgumentException e) { // A token or address with odd characters in it.
            throw new Odd();
        } finally {
            connection.disconnect();
        }
    }
}
