package home.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** NFL and MLB games that are on, start soon or ended today, from the feed behind ESPN's own scoreboard. It is unofficial and could change. */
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
        /** Played to the end. False for a game that was called off. */
        boolean completed;
        final Team away = new Team(), home = new Team();
        final List<String> networks = new ArrayList<String>();
        /** The antenna network this could be on, or null. */
        String antenna;
        /** Whether the local station shows it. Only matters when antenna is set. */
        boolean local = true;

        boolean isOn() {
            return state.equals("in");
        }

        boolean isOver() {
            return state.equals("post") && completed;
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
        return parse(league, Web.get(FEED + path + "/scoreboard"));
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
                game.completed = type.optBoolean("completed");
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
     * CBS and FOX show different Sunday afternoon games in different cities, and the feed doesn't say which. Of the
     * games that share a network and a time slot, the local station has the local team's, or else the one the person
     * picked, or else the one in the TV's guide. If none of those is known, all of them count as not local.
     */
    static void markLocal(List<Game> nfl, String localTeam, Set<String> picked, Set<String> inGuide) {
        for (Game game : nfl) {
            if (game.antenna == null) continue;
            List<Game> rivals = rivals(game, nfl);
            game.local = plays(game, localTeam) || rivals.isEmpty() && !isRegional(game);
            if (game.local) continue;
            Game shown = null;
            for (Game rival : rivals) if (plays(rival, localTeam)) shown = rival;
            rivals.add(game);
            for (Game one : rivals) if (shown == null && picked.contains(one.id)) shown = one;
            for (Game one : rivals) if (shown == null && inGuide.contains(one.id)) shown = one;
            game.local = shown == game;
        }
    }

    /** The other games on the same network in the same time slot. */
    static List<Game> rivals(Game game, List<Game> nfl) {
        List<Game> rivals = new ArrayList<Game>();
        if (!isSplit(game)) return rivals;
        for (Game other : nfl) {
            if (other != game && game.antenna.equals(other.antenna) && Math.abs(other.start - game.start) < SLOT_MS) rivals.add(other);
        }
        return rivals;
    }

    /** Whether the network may show different games in different cities. */
    private static boolean isSplit(Game game) {
        return "CBS".equals(game.antenna) || "FOX".equals(game.antenna);
    }

    /**
     * The network with one game per city that Sunday starts its late one at 4:05 Eastern, the one with two at 4:25.
     * So a game at 4:05 is only for some cities, even with no other game beside it.
     */
    private static boolean isRegional(Game game) {
        Calendar start = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
        start.setTimeInMillis(game.start);
        return isSplit(game) && start.get(Calendar.HOUR_OF_DAY) == 16 && start.get(Calendar.MINUTE) == 5;
    }

    /** Whether only the TV's guide or the person can tell if the local station has this game. */
    static boolean isUnsure(Game game, List<Game> nfl, String localTeam) {
        if (game.antenna == null || plays(game, localTeam)) return false;
        List<Game> rivals = rivals(game, nfl);
        for (Game rival : rivals) if (plays(rival, localTeam)) return false;
        return !rivals.isEmpty() || isRegional(game);
    }

    /** Whether the guide's words for a program name both teams, such as "Colts at Titans" or "Indianapolis at Tennessee". */
    static boolean names(String program, Game game) {
        String text = program.toLowerCase(Locale.US);
        return names(text, game.home) && names(text, game.away);
    }

    private static boolean names(String text, Team team) {
        String nick = team.shortName.toLowerCase(Locale.US), full = team.name.toLowerCase(Locale.US);
        if (nick.isEmpty()) return false;
        String city = full.endsWith(nick) ? full.substring(0, full.length() - nick.length()).trim() : "";
        return text.contains(nick) || (!city.isEmpty() && text.contains(city));
    }

    private static boolean plays(Game game, String team) {
        return !team.isEmpty() && (game.home.name.equals(team) || game.away.name.equals(team));
    }

    /** Names a day. It lasts until 4 in the morning, so a late game's score doesn't vanish at midnight. */
    static long day(long time) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(time);
        calendar.add(Calendar.HOUR_OF_DAY, -4);
        return calendar.get(Calendar.YEAR) * 1000L + calendar.get(Calendar.DAY_OF_YEAR);
    }

    /**
     * Games that are on, start within three hours or were played today, without the removed ones. Games that are
     * over go last. Otherwise favorites first, then games that are on, then by start time.
     */
    static List<Game> current(List<Game> all, final Set<String> favorites, boolean onlyFavorites, Set<String> removed, long now) {
        List<Game> current = new ArrayList<Game>();
        for (Game game : all) {
            boolean today = game.isOn() || game.startsSoon(now) || (game.isOver() && day(game.start) == day(now));
            if (today && !removed.contains(game.id) && (!onlyFavorites || game.has(favorites))) current.add(game);
        }
        Collections.sort(current, new Comparator<Game>() { // Keeps the feed's order otherwise.
            @Override public int compare(Game a, Game b) {
                if (a.isOver() != b.isOver()) return a.isOver() ? 1 : -1;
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
    static List<Game> samples(String league) {
        String[][] rows = {
            {NFL, "Bears", "17", "Lions", "20", "4:12 - 3rd", "FOX"}, {NFL, "Jets", "7", "Bills", "24", "Halftime", "CBS"},
            {NFL, "Rams", "3", "49ers", "10", "11:05 - 2nd", "Prime Video"}, {MLB, "Cubs", "4", "Brewers", "2", "Top 7th", ""},
            {NFL, "Colts", "0", "Titans", "6", "9:30 - 1st", "FOX"},
            {MLB, "Mets", "", "Phillies", "", "7:10 PM", "TBS"},
            {MLB, "Reds", "5", "Pirates", "3", "Final", ""}};
        List<Game> games = new ArrayList<Game>();
        for (int i = 0; i < rows.length; i++) {
            String[] r = rows[i];
            if (!r[0].equals(league)) continue;
            Game g = new Game();
            g.id = "sample" + i;
            g.league = r[0];
            g.away.name = g.away.shortName = r[1];
            g.away.score = r[2];
            g.home.name = g.home.shortName = r[3];
            g.home.score = r[4];
            g.completed = r[5].equals("Final");
            g.state = r[2].isEmpty() ? "pre" : g.completed ? "post" : "in";
            g.start = System.currentTimeMillis();
            g.clock = r[5];
            if (!r[6].isEmpty()) g.networks.add(r[6]);
            if (ANTENNA.contains(r[6])) g.antenna = r[6];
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
