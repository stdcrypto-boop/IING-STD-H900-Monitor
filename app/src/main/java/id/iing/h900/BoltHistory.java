package id.iing.h900;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;

import java.text.DateFormat;
import java.util.Date;

final class BoltHistory {
    private static final int LIMIT = 100;

    static synchronized void record(Context context, String status) {
        SharedPreferences prefs = BoltPassword.preferences(context);
        JSONArray previous;
        try {
            previous = new JSONArray(prefs.getString("history", "[]"));
        } catch (JSONException invalid) {
            previous = new JSONArray();
        }
        JSONArray recent = new JSONArray();
        for (int i = Math.max(0, previous.length() - LIMIT + 1); i < previous.length(); i++) {
            recent.put(previous.optString(i));
        }
        String time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(new Date());
        recent.put(time + " — " + status);
        prefs.edit().putString("status", status).putString("history", recent.toString()).apply();
    }
}
