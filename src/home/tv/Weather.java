package home.tv;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

/** The temperature outside, from open-meteo.com, which is free and needs no account. It is sent the ZIP code's rough location, nothing else. */
final class Weather {
    private static final long EVERY_MS = 15 * 60 * 1000, RETRY_MS = 2 * 60 * 1000, STALE_MS = 2 * 60 * 60 * 1000;

    // The last answer and which place it was for. Only for the main thread.
    private static String place = "", temperature = "";
    private static long fetched;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable whenChanged;
    private final Runnable timer = new Runnable() {
        @Override public void run() { load(); }
    };
    private String wanted = "";

    Weather(Runnable whenChanged) {
        this.whenChanged = whenChanged;
    }

    /** place is what find() gave. Does nothing if it is empty. */
    void start(String place) {
        wanted = place;
        if (!place.isEmpty()) load();
    }

    void stop() {
        wanted = "";
        handler.removeCallbacks(timer);
    }

    /** Such as "41°", or empty if it isn't known. */
    String now() {
        boolean fresh = place.equals(wanted) && Math.abs(System.currentTimeMillis() - fetched) < STALE_MS;
        return !wanted.isEmpty() && fresh ? temperature : "";
    }

    private void load() {
        handler.removeCallbacks(timer);
        final String asked = wanted;
        new Thread(new Runnable() {
            @Override public void run() {
                String found = null;
                try {
                    found = fetch(asked);
                } catch (Exception ignored) {
                    // Tried again below. Until then the last one stays, if it isn't too old.
                }
                final String answer = found;
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (!asked.equals(wanted)) return;
                        if (answer != null) {
                            place = asked;
                            temperature = answer;
                            fetched = System.currentTimeMillis();
                        }
                        whenChanged.run();
                        handler.removeCallbacks(timer);
                        handler.postDelayed(timer, answer == null ? RETRY_MS : EVERY_MS);
                    }
                });
            }
        }, "weather").start();
    }

    private static String fetch(String place) throws IOException, JSONException {
        String[] at = place.split(",");
        JSONObject answer = new JSONObject(Web.get("https://api.open-meteo.com/v1/forecast?latitude=" + at[0] + "&longitude=" + at[1]
                + "&current=temperature_2m&temperature_unit=fahrenheit"));
        return Math.round(answer.getJSONObject("current").getDouble("temperature_2m")) + "°";
    }

    /** Looks up a US ZIP code. Gives its "latitude,longitude" and its name, or null if there is no such place. */
    static String[] find(String zip) throws IOException, JSONException {
        JSONArray results = new JSONObject(Web.get("https://geocoding-api.open-meteo.com/v1/search?count=10&countryCode=US&name=" + zip))
                .optJSONArray("results");
        for (int i = 0; results != null && i < results.length(); i++) {
            JSONObject one = results.getJSONObject(i);
            if (!"US".equals(one.optString("country_code"))) continue;
            return new String[] {one.getDouble("latitude") + "," + one.getDouble("longitude"), one.optString("name")};
        }
        return null;
    }
}
