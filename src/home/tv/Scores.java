package home.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** NFL and MLB games that are on or start soon, from the feed behind ESPN's own scoreboard. It is unofficial and could change. */
final class Scores {
    static final String NFL = "NFL", MLB = "MLB";
    private static final String FEED = "https://site.api.espn.com/apis/site/v2/sports/";

    /** Networks that come in over an antenna. */
    static final List<String> ANTENNA = Arrays.asList("CBS", "FOX", "NBC", "ABC");
    /** Two games this close together are in the same time slot. */
    private static final long SLOT_MS = 2 * 60 * 60 * 1000;
    /** How long before its start a game shows up. */
    private static final long SOON_MS = 3 * 60 * 60 * 1000;

    static final class Team {
        String name = "", shortName = "", score = "";
    }

    static final class Game {
        String id, league, state = "", clock = "";
        long start;
        /** False while the league has only set the day. */
        boolean timeKnown = true;
        final Team away = new Team(), home = new Team();
        final List<String> networks = new ArrayList<String>();
        /** The antenna network this could be on, or null. */
        String antenna;
        /** Whether the game is, may be, or is not on the local station. Only matters when antenna is set. */
        int local = YES;

        static final int YES = 0, MAYBE = 1, NO = 2;

        boolean isOn() {
            return state.equals("in");
        }

        /** Stays true for a while after the listed time, because games start late. */
        boolean startsSoon(long now) {
            return state.equals("pre") && timeKnown && Math.abs(start - now) <= SOON_MS;
        }

        boolean has(Set<String> teams) {
            return teams.contains(home.name) || teams.contains(away.name);
        }
    }

    private Scores() {}

    /** All of today's or this week's games in one league, live or not. */
    static List<Game> fetch(String league) throws IOException, JSONException {
        String path = league.equals(NFL) ? "football/nfl" : "baseball/mlb";
        HttpURLConnection connection = (HttpURLConnection) new URL(FEED + path + "/scoreboard").openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(15000);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("answered " + connection.getResponseCode());
            InputStream in = connection.getInputStream();
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            byte[] buffer = new byte[32 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) text.write(buffer, 0, n);
            return parse(league, text.toString("UTF-8"));
        } finally {
            connection.disconnect();
        }
    }

    static List<Game> parse(String league, String json) throws JSONException {
        List<Game> games = new ArrayList<Game>();
        JSONArray events = new JSONObject(json).optJSONArray("events");
        for (int i = 0; events != null && i < events.length(); i++) {
            JSONObject event = events.getJSONObject(i);
            JSONArray competitions = event.optJSONArray("competitions");
            if (competitions == null || competitions.length() == 0) continue;
            JSONObject competition = competitions.getJSONObject(0);
            Game game = new Game();
            game.id = event.optString("id");
            game.league = league;
            game.start = time(event.optString("date"));
            JSONObject status = event.optJSONObject("status");
            JSONObject type = status == null ? null : status.optJSONObject("type");
            if (type != null) {
                game.state = type.optString("state");
                game.clock = type.optString("shortDetail");
                if (game.state.equals("pre")) {
                    game.timeKnown = game.start > 0 && !game.clock.equals("TBD") && competition.optBoolean("timeValid", true);
                    // The feed gives Eastern time. This is in the TV's time zone.
                    game.clock = new SimpleDateFormat("h:mm a", Locale.US).format(new Date(game.start));
                }
            }
            JSONArray teams = competition.optJSONArray("competitors");
            for (int t = 0; teams != null && t < teams.length(); t++) {
                JSONObject side = teams.getJSONObject(t);
                Team team = "home".equals(side.optString("homeAway")) ? game.home : game.away;
                team.score = game.state.equals("pre") ? "" : side.optString("score"); // The feed says 0 before the start.
                JSONObject about = side.optJSONObject("team");
                if (about != null) {
                    team.name = about.optString("displayName");
                    team.shortName = about.optString("shortDisplayName", team.name);
                }
            }
            JSONArray broadcasts = competition.optJSONArray("broadcasts");
            for (int b = 0; broadcasts != null && b < broadcasts.length(); b++) {
                JSONArray names = broadcasts.getJSONObject(b).optJSONArray("names");
                for (int n = 0; names != null && n < names.length(); n++) {
                    String name = names.getString(n);
                    if (name.equalsIgnoreCase("FOX")) name = "FOX"; // The feed writes "Fox".
                    if (!game.networks.contains(name)) game.networks.add(name);
                    if (game.antenna == null && ANTENNA.contains(name)) game.antenna = name;
                }
            }
            games.add(game);
        }
        return games;
    }

    /**
     * CBS and FOX show different Sunday afternoon games in different cities, and the feed doesn't say which.
     * The local team's game is always on. If the local team plays on that network in the same slot, the
     * other games are not. A game with its slot to itself goes everywhere. Anything else is a maybe.
     */
    static void markLocal(List<Game> nfl, String localTeam) {
        for (Game game : nfl) {
            if (game.antenna == null || game.antenna.equals("NBC") || game.antenna.equals("ABC")) continue;
            if (plays(game, localTeam)) continue;
            for (Game other : nfl) {
                if (other == game || !game.antenna.equals(other.antenna)
                        || Math.abs(other.start - game.start) >= SLOT_MS) continue;
                game.local = Math.max(game.local, plays(other, localTeam) ? Game.NO : Game.MAYBE);
            }
        }
    }

    private static boolean plays(Game game, String team) {
        return !team.isEmpty() && (game.home.name.equals(team) || game.away.name.equals(team));
    }

    /** Games that are on or start within three hours. Favorites first, then games that are on, then by start time. */
    static List<Game> current(List<Game> all, final Set<String> favorites, boolean onlyFavorites, long now) {
        List<Game> current = new ArrayList<Game>();
        for (Game game : all) {
            if ((game.isOn() || game.startsSoon(now)) && (!onlyFavorites || game.has(favorites))) current.add(game);
        }
        Collections.sort(current, new Comparator<Game>() { // Keeps the feed's order otherwise.
            @Override public int compare(Game a, Game b) {
                if (a.has(favorites) != b.has(favorites)) return a.has(favorites) ? -1 : 1;
                if (a.isOn() != b.isOn()) return a.isOn() ? -1 : 1;
                return a.isOn() ? 0 : Long.compare(a.start, b.start);
            }
        });
        return current;
    }

    private static long time(String text) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        try {
            return format.parse(text).getTime();
        } catch (ParseException e) {
            return 0;
        }
    }

    /** Made-up games for trying the layout. */
    static List<Game> samples() {
        String[][] rows = {
            {NFL, "Bears", "17", "Lions", "20", "4:12 - 3rd", "FOX"}, {NFL, "Jets", "7", "Bills", "24", "Halftime", "CBS"},
            {NFL, "Rams", "3", "49ers", "10", "11:05 - 2nd", "Prime Video"}, {MLB, "Cubs", "4", "Brewers", "2", "Top 7th", ""},
            {MLB, "Mets", "", "Phillies", "", "7:10 PM", "TBS"}};
        List<Game> games = new ArrayList<Game>();
        for (String[] r : rows) {
            Game g = new Game();
            g.id = "sample" + games.size();
            g.league = r[0];
            g.away.name = g.away.shortName = r[1];
            g.away.score = r[2];
            g.home.name = g.home.shortName = r[3];
            g.home.score = r[4];
            g.state = r[2].isEmpty() ? "pre" : "in";
            g.start = System.currentTimeMillis();
            g.clock = r[5];
            if (!r[6].isEmpty()) g.networks.add(r[6]);
            if (ANTENNA.contains(r[6])) g.antenna = r[6];
            if (games.isEmpty()) g.local = Game.MAYBE;
            games.add(g);
        }
        return games;
    }

    static final String[] NFL_TEAMS = {
        "Arizona Cardinals", "Atlanta Falcons", "Baltimore Ravens", "Buffalo Bills", "Carolina Panthers", "Chicago Bears",
        "Cincinnati Bengals", "Cleveland Browns", "Dallas Cowboys", "Denver Broncos", "Detroit Lions", "Green Bay Packers",
        "Houston Texans", "Indianapolis Colts", "Jacksonville Jaguars", "Kansas City Chiefs", "Las Vegas Raiders",
        "Los Angeles Chargers", "Los Angeles Rams", "Miami Dolphins", "Minnesota Vikings", "New England Patriots",
        "New Orleans Saints", "New York Giants", "New York Jets", "Philadelphia Eagles", "Pittsburgh Steelers",
        "San Francisco 49ers", "Seattle Seahawks", "Tampa Bay Buccaneers", "Tennessee Titans", "Washington Commanders"};
    static final String[] MLB_TEAMS = {
        "Arizona Diamondbacks", "Athletics", "Atlanta Braves", "Baltimore Orioles", "Boston Red Sox", "Chicago Cubs",
        "Chicago White Sox", "Cincinnati Reds", "Cleveland Guardians", "Colorado Rockies", "Detroit Tigers",
        "Houston Astros", "Kansas City Royals", "Los Angeles Angels", "Los Angeles Dodgers", "Miami Marlins",
        "Milwaukee Brewers", "Minnesota Twins", "New York Mets", "New York Yankees", "Philadelphia Phillies",
        "Pittsburgh Pirates", "San Diego Padres", "San Francisco Giants", "Seattle Mariners", "St. Louis Cardinals",
        "Tampa Bay Rays", "Texas Rangers", "Toronto Blue Jays", "Washington Nationals"};
}
