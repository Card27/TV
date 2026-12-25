package home.tv;

import android.content.Context;
import android.os.Handler;

import java.util.HashMap;
import java.util.Map;

/**
 * Turns what the apps report into three moments: playing, paused and stopped. Each has to last a little first, so
 * that skipping around or a short preview doesn't flicker the lights.
 */
final class Mood {
    private static final int PLAYING_AFTER = 5000, PAUSED_AFTER = 1000, STOPPED_AFTER = 3000;

    private final Context context;
    private final Handler handler = new Handler();
    /** The last word from each session, by a key that stays the same for that session. */
    private final Map<Object, String> sessions = new HashMap<Object, String>();
    private String next = Lights.STOPPED;
    /** The same for the whole app, so that turning movie lighting on or off can act on it. */
    private static String current = Lights.STOPPED;
    private final Runnable change = new Runnable() {
        @Override public void run() {
            current = next;
            if (Lights.automatic(context)) Lights.run(context, current);
        }
    };

    Mood(Context context) {
        this.context = context;
        current = Lights.STOPPED;
    }

    /** Movie lighting was turned on or off. In the middle of a movie, the lights change right away. */
    static void switched(Context context, boolean on) {
        if (!current.equals(Lights.STOPPED)) Lights.run(context, on ? current : Lights.STOPPED);
    }

    /** Tells it that a session is now PLAYING, PAUSED or STOPPED. Null means it is loading, which changes nothing. */
    void heard(Object session, String app, String state) {
        if (state == null) return;
        if (state.equals(Lights.STOPPED) || !Lights.apps(context).contains(app)) sessions.remove(session);
        else sessions.put(session, state);
        String now = sessions.containsValue(Lights.PLAYING) ? Lights.PLAYING
                : sessions.containsValue(Lights.PAUSED) ? Lights.PAUSED : Lights.STOPPED;
        // An app that opens already paused hasn't played anything yet.
        if (now.equals(Lights.PAUSED) && current.equals(Lights.STOPPED)) now = Lights.STOPPED;
        if (now.equals(next)) return;
        next = now;
        handler.removeCallbacks(change);
        if (next.equals(current)) return;
        handler.postDelayed(change, next.equals(Lights.PLAYING) ? PLAYING_AFTER
                : next.equals(Lights.PAUSED) ? PAUSED_AFTER : STOPPED_AFTER);
    }

    void stop() {
        handler.removeCallbacks(change);
    }
}
