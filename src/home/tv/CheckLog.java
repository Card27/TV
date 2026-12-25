package home.tv;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedList;
import java.util.Locale;

/** The last things the two watchers saw, for the check screen. Kept in memory only, on the main thread. */
final class CheckLog {
    private static final int KEEP = 6;
    private static final LinkedList<String> buttons = new LinkedList<String>(),
            playback = new LinkedList<String>(), lights = new LinkedList<String>();
    /** Told about each new line while the check screen is open. */
    static Runnable onChange;

    private CheckLog() {
    }

    static void button(String text) {
        add(buttons, text);
    }

    static void playback(String text) {
        add(playback, text);
    }

    static void lights(String text) {
        add(lights, text);
    }

    private static void add(LinkedList<String> list, String text) {
        list.addFirst(new SimpleDateFormat("h:mm:ss", Locale.US).format(new Date()) + "  " + text);
        if (list.size() > KEEP) list.removeLast();
        if (onChange != null) onChange.run();
    }

    static String text(Context context) {
        return part("Playback", PlaybackWatcher.on, playback)
                + (!PlaybackWatcher.on && PlaybackWatcher.allowed(context) ? "\nThe TV has it on its list but hasn't started it." : "") + "\n\n" + part("Remote buttons", ButtonWatcher.on, buttons)
                + (lights.isEmpty() ? "" : "\n\n" + part("Lights", true, lights));
    }

    private static String part(String title, boolean on, LinkedList<String> list) {
        StringBuilder text = new StringBuilder(title).append(on ? ": allowed" : ": not allowed yet");
        if (on && list.isEmpty()) text.append("\nNothing seen yet.");
        for (String line : list) text.append('\n').append(line);
        return text.toString();
    }
}
