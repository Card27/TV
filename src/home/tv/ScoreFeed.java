package home.tv;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Keeps the scores fresh while the home screen or the screen saver is showing. Only for the main thread. */
final class ScoreFeed {
    /** After this long without an answer, old scores are worse than none. */
    private static final long STALE_MS = 15 * 60 * 1000;

    // Shared, so the screen saver starts with what the home screen already has.
    private static final Map<String, List<Scores.Game>> games = new HashMap<String, List<Scores.Game>>();
    private static final Map<String, Long> fetched = new HashMap<String, Long>();
    /** The games that the TV's guide lists on the local station. */
    private static final Set<String> inGuide = new HashSet<String>();
    private static final Set<String> distrusted = new HashSet<String>();
    /** Why the last try failed, or empty. */
    static String problem = "";
    /** Shows made-up games, for trying the layout. */
    static boolean sample;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable whenChanged;
    private final Runnable timer = new Runnable() {
        @Override public void run() { load(); }
    };
    private Choices choices;
    private boolean running;

    ScoreFeed(Context context, Runnable whenChanged) {
        this.context = context;
        this.whenChanged = whenChanged;
    }

    void start(Choices choices) {
        this.choices = choices;
        running = true;
        load();
    }

    void stop() {
        running = false;
        handler.removeCallbacks(timer);
    }

    /** Fetches now, then again in a minute if a game is on or about to start, or in five if not. */
    private void load() {
        handler.removeCallbacks(timer);
        if (!choices.showScores()) {
            whenChanged.run();
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                final Map<String, List<Scores.Game>> found = new HashMap<String, List<Scores.Game>>();
                String said = "";
                for (String league : new String[] {Scores.NFL, Scores.MLB}) {
                    try {
                        found.put(league, sample ? Scores.samples(league) : Scores.fetch(league));
                    } catch (Exception e) {
                        said = "Couldn't get " + league + " scores: " + e.getMessage();
                    }
                }
                final String newProblem = said;
                final Set<String> listed = found.containsKey(Scores.NFL) ? readGuide(found.get(Scores.NFL)) : new HashSet<String>();
                handler.post(new Runnable() {
                    @Override public void run() {
                        // A league that failed keeps its last scores for a while.
                        games.putAll(found);
                        for (String league : found.keySet()) fetched.put(league, System.currentTimeMillis());
                        inGuide.addAll(listed);
                        inGuide.removeAll(distrusted);
                        problem = newProblem;
                        if (!running) return;
                        whenChanged.run();
                        handler.removeCallbacks(timer);
                        // Right after waking up, the TV may not be online yet.
                        handler.postDelayed(timer, found.isEmpty() ? 15 * 1000 : soon() ? 60 * 1000 : 5 * 60 * 1000);
                    }
                });
            }
        }, "scores").start();
    }

    /** Looks up which of the games that only some cities get are on the local station. Not for the main thread. */
    private Set<String> readGuide(List<Scores.Game> nfl) {
        Set<String> listed = new HashSet<String>();
        if (context.checkCallingOrSelfPermission(Antenna.PERMISSION) != PackageManager.PERMISSION_GRANTED) return listed;
        Item input = null;
        Map<String, Antenna> stations = new HashMap<String, Antenna>();
        for (Scores.Game game : nfl) {
            if (game.isOver() || !Scores.isUnsure(game, nfl, choices.localTeam()) || choices.channel(game.antenna).isEmpty()) continue;
            if (input == null) input = Sources.antenna(sample ? Sources.sampleInputs() : Sources.inputs(context));
            if (input == null) return listed;
            if (!stations.containsKey(game.antenna)) {
                stations.put(game.antenna, Antenna.find(context, input.key, choices.channel(game.antenna)));
            }
            // Well into the game, so it isn't the show before it.
            String program = stations.get(game.antenna).program(context, game.start + 60 * 60 * 1000);
            if (Scores.names(program, game)) listed.add(game.id);
        }
        return listed;
    }

    /** Every NFL game in the feed. */
    static List<Scores.Game> nfl() {
        return games.containsKey(Scores.NFL) ? games.get(Scores.NFL) : new ArrayList<Scores.Game>();
    }

    /** The guide was wrong about a game. */
    static void distrustGuide(Scores.Game game) {
        inGuide.remove(game.id);
        distrusted.add(game.id);
    }

    private boolean soon() {
        long now = System.currentTimeMillis();
        for (Scores.Game game : current(choices)) {
            if (game.isOn() || (!game.isOver() && game.start - now < 5 * 60 * 1000)) return true;
        }
        return false;
    }

    /** The games to show to this profile, in order. */
    static List<Scores.Game> current(Choices choices) {
        if (!choices.showScores()) return new ArrayList<Scores.Game>();
        long now = System.currentTimeMillis();
        List<Scores.Game> all = new ArrayList<Scores.Game>();
        for (String league : new String[] {Scores.NFL, Scores.MLB}) {
            Long at = fetched.get(league);
            if (at == null || Math.abs(now - at) > STALE_MS) continue;
            List<Scores.Game> list = games.get(league);
            if (league.equals(Scores.NFL)) Scores.markLocal(list, choices.localTeam(), choices.pickedGames(), inGuide);
            all.addAll(list);
        }
        return Scores.current(all, choices.favoriteTeams(), choices.onlyFavorites(), choices.removedGames(), now);
    }
}
