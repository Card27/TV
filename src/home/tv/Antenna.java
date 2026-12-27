package home.tv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.tv.TvContract;

/** Finds an antenna channel in the TV's channel list, so it can be opened directly, and reads what the TV's guide says is on it. */
final class Antenna {
    /** Lets an app see the channels that other apps, such as the TV's tuner, have listed. The person has to allow it. */
    static final String PERMISSION = "android.permission.READ_TV_LISTINGS";
    /** TCL's app for watching inputs. Naming it avoids a "which app?" question. */
    static final ComponentName TCL_PLAYER = new ComponentName("com.tcl.tv", "com.tcl.player.TVActivity");

    /** The channel's number in the TV's list. Only if it was found. */
    private final long id;
    /** Opens the channel, tried in order. Null if it wasn't found. */
    final Intent[] open;
    /** Why it wasn't found, or empty. */
    final String problem;

    private Antenna(long id, Intent[] open, String problem) {
        this.id = id;
        this.open = open;
        this.problem = problem;
    }

    /** input is the tuner's id, such as "com.tcl.tvinput/.TunerInputService/HW2". */
    static Antenna find(Context context, String input, String number) {
        String wanted = tidy(number), maker = input.substring(0, input.indexOf('/') + 1);
        long found = -1;
        int listed = 0;
        try {
            // Android doesn't let ordinary apps filter this list, so that happens here.
            Cursor channels = context.getContentResolver().query(TvContract.Channels.CONTENT_URI, new String[] {
                TvContract.Channels._ID, TvContract.Channels.COLUMN_INPUT_ID, TvContract.Channels.COLUMN_DISPLAY_NUMBER},
                    null, null, null);
            if (channels == null) return new Antenna(-1, null, "The TV has no channel list.");
            try {
                while (channels.moveToNext()) {
                    String owner = channels.getString(1);
                    // Streaming apps list channels too, with numbers of their own.
                    if (owner == null || !owner.startsWith(maker)) continue;
                    listed++;
                    // Prefer the tuner itself to another input from the same maker.
                    if (tidy(channels.getString(2)).equals(wanted) && (found < 0 || owner.equals(input))) found = channels.getLong(0);
                }
            } finally {
                channels.close();
            }
        } catch (RuntimeException e) {
            return new Antenna(-1, null, "TV Home can't read the TV's channel list.");
        }
        if (listed == 0) return new Antenna(-1, null, "The TV doesn't share its channel list.");
        if (found < 0) return new Antenna(-1, null, "Channel " + number + " isn't in the TV's channel list.");
        Intent any = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUri(found)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return new Antenna(found, new Intent[] {new Intent(any).setComponent(TCL_PLAYER), any}, "");
    }

    /** The guide's words for what is on at a time, from the broadcasts themselves. Empty if the guide doesn't say. */
    String program(Context context, long time) {
        if (id < 0) return "";
        StringBuilder words = new StringBuilder();
        try {
            Cursor programs = context.getContentResolver().query(TvContract.buildProgramsUriForChannel(id, time, time + 1), new String[] {
                TvContract.Programs.COLUMN_TITLE, TvContract.Programs.COLUMN_EPISODE_TITLE,
                TvContract.Programs.COLUMN_SHORT_DESCRIPTION, TvContract.Programs.COLUMN_LONG_DESCRIPTION}, null, null, null);
            if (programs == null) return "";
            try {
                while (programs.moveToNext()) {
                    for (int i = 0; i < 4; i++) {
                        String text = programs.getString(i);
                        if (text == null || text.trim().isEmpty() || words.indexOf(text.trim()) >= 0) continue;
                        words.append(words.length() > 0 ? ". " : "").append(text.trim());
                    }
                }
            } finally {
                programs.close();
            }
        } catch (RuntimeException e) {
            return "";
        }
        return words.toString();
    }

    /** TVs write 5.1 as "5.1", "5-1" or "05-01". */
    private static String tidy(String number) {
        StringBuilder tidy = new StringBuilder();
        for (String part : (number == null ? "" : number).split("[^0-9]+")) {
            if (part.isEmpty()) continue;
            if (tidy.length() > 0) tidy.append('.');
            tidy.append(part.replaceFirst("^0+(?=.)", ""));
        }
        return tidy.toString();
    }
}
