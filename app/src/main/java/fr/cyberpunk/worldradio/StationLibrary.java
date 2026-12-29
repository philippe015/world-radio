package fr.cyberpunk.worldradio;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

// All access is on the main thread, including MediaPlayer callbacks.
final class StationLibrary {
    private static final String FAVORITES = "favorites", RECENT = "recent";
    private final SharedPreferences prefs;
    private final LinkedHashMap<String, RadioStation> favorites;

    StationLibrary(Context context) {
        prefs = context.getSharedPreferences("station_library", Context.MODE_PRIVATE);
        favorites = read(FAVORITES);
    }

    boolean contains(RadioStation station) { return favorites.containsKey(station.url); }
    List<RadioStation> favorites() { return new ArrayList<>(favorites.values()); }
    List<RadioStation> recent() { return new ArrayList<>(read(RECENT).values()); }
    void clearRecent() { prefs.edit().remove(RECENT).apply(); }

    void toggle(RadioStation station) {
        if (favorites.remove(station.url) == null) favorites.put(station.url, station);
        save(FAVORITES, favorites);
    }

    void played(RadioStation station) {
        LinkedHashMap<String, RadioStation> entries = new LinkedHashMap<>();
        entries.put(station.url, station);
        for (RadioStation old : recent()) {
            if (entries.size() >= 30) break;
            if (!old.url.equals(station.url)) entries.put(old.url, old);
        }
        save(RECENT, entries);
    }

    private LinkedHashMap<String, RadioStation> read(String key) {
        LinkedHashMap<String, RadioStation> result = new LinkedHashMap<>();
        try {
            JSONArray rows = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String url = row.optString("url"), name = row.optString("name");
                if (url.isEmpty() || name.isEmpty()) continue;
                result.put(url, new RadioStation(name, url, row.optString("country"),
                        row.optString("tags"), row.optString("favicon"),
                        row.optInt("bitrate"), row.optString("codec")));
            }
        } catch (JSONException ignored) { /* Unreadable list starts empty. */ }
        return result;
    }

    private void save(String key, LinkedHashMap<String, RadioStation> entries) {
        JSONArray rows = new JSONArray();
        for (RadioStation s : entries.values()) {
            try {
                rows.put(new JSONObject().put("name", s.name).put("url", s.url)
                        .put("country", s.country).put("tags", s.tags)
                        .put("favicon", s.favicon).put("bitrate", s.bitrate).put("codec", s.codec));
            } catch (JSONException invalid) { throw new IllegalStateException(invalid); }
        }
        prefs.edit().putString(key, rows.toString()).apply();
    }
}
