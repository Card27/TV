package home.tv;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Keeps the scores fresh while the home screen or the screen saver is showing. Only for the main thread. */
final class ScoreFeed {
    /** After this long without an answer, old scores are worse than none. */
    private static final long STALE_MS = 15 * 60 * 1000;

    // Shared, so the screen saver starts with what the home screen already has.
    private static final Map<String, List<Scores.Game>> games = new HashMap<String, List<Scores.Game>>();
    private static final Map<String, Long> fetched = new HashMap<String, Long>();
    /** Why the last try failed, or empty. */
    static String problem = "";
    /** Shows made-up games, for trying the layout. */
    static boolean sample;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable whenChanged;
    private final Runnable timer = new Runnable() {
        @Override public void run() { load(); }
    };
    private Choices choices;
    private boolean running;

    ScoreFeed(Runnable whenChanged) {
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
        if (sample || !choices.showScores()) {
            whenChanged.run();
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                final Map<String, List<Scores.Game>> found = new HashMap<String, List<Scores.Game>>();
                String said = "";
                for (String league : new String[] {Scores.NFL, Scores.MLB}) {
                    try {
                        found.put(league, Scores.fetch(league));
                    } catch (Exception e) {
                        said = "Couldn't get " + league + " scores: " + e.getMessage();
                    }
                }
                final String newProblem = said;
                handler.post(new Runnable() {
                    @Override public void run() {
                        // A league that failed keeps its last scores for a while.
                        games.putAll(found);
                        for (String league : found.keySet()) fetched.put(league, System.currentTimeMillis());
                        problem = newProblem;
                        if (!running) return;
                        whenChanged.run();
                        handler.removeCallbacks(timer);
                        handler.postDelayed(timer, soon() ? 60 * 1000 : 5 * 60 * 1000);
                    }
                });
            }
        }, "scores").start();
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
        if (sample) {
            all.addAll(Scores.samples());
        } else {
            for (String league : new String[] {Scores.NFL, Scores.MLB}) {
                Long at = fetched.get(league);
                if (at == null || Math.abs(now - at) > STALE_MS) continue;
                List<Scores.Game> list = games.get(league);
                if (league.equals(Scores.NFL)) {
                    for (Scores.Game game : list) game.local = Scores.Game.YES;
                    Scores.markLocal(list, choices.localTeam());
                }
                all.addAll(list);
            }
        }
        return Scores.current(all, choices.favoriteTeams(), choices.onlyFavorites(), choices.removedGames(), now);
    }
}
