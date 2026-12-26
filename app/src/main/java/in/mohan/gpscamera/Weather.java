package in.mohan.gpscamera;

import android.location.Location;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Current Open-Meteo estimates. Coarse area only, no user account, no background polling. */
final class Weather {
  private static final long MINUTE = 60000L;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final ExecutorService work = Executors.newSingleThreadExecutor();
  private Conditions last;
  private int epoch;
  private long attempt;
  private boolean busy;
  Runnable changed;

  static final class Conditions {
    final int temperature, humidity, wind, code;
    final long time;
    final double lat, lon;

    Conditions(JSONObject doc, double a, double b) throws JSONException {
      JSONObject val = doc.getJSONObject("current");
      temperature = (int) Math.round(val.getDouble("temperature_2m"));
      humidity = val.getInt("relative_humidity_2m");
      wind = (int) Math.round(val.getDouble("wind_speed_10m"));
      code = val.getInt("weather_code");
      time = val.getLong("time") * 1000L;
      lat = a;
      lon = b;
    }

    boolean local(Location p) {
      float[] distance = new float[1];
      Location.distanceBetween(lat, lon, p.getLatitude(), p.getLongitude(), distance);
      long age = System.currentTimeMillis() - time;
      return age > -20 * MINUTE && age < 55 * MINUTE && distance[0] < 5000;
    }
  }

  Conditions get(Location p) {
    if (p == null || work.isShutdown()) return null;
    long now = SystemClock.elapsedRealtime();
    boolean usable = last != null && last.local(p);
    long interval = usable ? 15 * MINUTE : 2 * MINUTE;
    if (!busy && (attempt == 0 || now - attempt > interval)) {
      busy = true;
      attempt = now;
      int id = epoch;
      double a = Math.rint(p.getLatitude() * 100) / 100,
          b = Math.rint(p.getLongitude() * 100) / 100;
      work.execute(
          () -> {
            Conditions r = null;
            try {
              r = load(a, b);
            } catch (Exception ignored) {
            }
            Conditions next = r;
            ui.post(
                () -> {
                  if (epoch != id) return;
                  busy = false;
                  if (next != null) last = next;
                  if (changed != null) changed.run();
                });
          });
    }
    return usable ? last : null;
  }

  private static Conditions load(double a, double b) throws Exception {
    String query =
        String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code&timeformat=unixtime",
            a,
            b);
    HttpURLConnection http = (HttpURLConnection) new URL(query).openConnection();
    http.setRequestProperty(
        "User-Agent", "GPSCamera/1.3 (Android; https://github.com/raimohan/gps-camera)");
    http.setConnectTimeout(5000);
    http.setReadTimeout(6000);
    try {
      if (http.getResponseCode() != 200) throw new IOException("Weather unavailable");
      StringBuilder json = new StringBuilder();
      try (Reader r = new InputStreamReader(http.getInputStream(), "UTF-8")) {
        char[] chars = new char[1024];
        int n;
        while ((n = r.read(chars)) != -1) {
          if (json.length() + n > 32768) throw new IOException("Weather response too large");
          json.append(chars, 0, n);
        }
      }
      return new Conditions(new JSONObject(json.toString()), a, b);
    } finally {
      http.disconnect();
    }
  }

  void suspend() {
    epoch++;
    busy = false;
  }

  void clear() {
    suspend();
    last = null;
    attempt = 0;
  }

  void release() {
    clear();
    changed = null;
    work.shutdownNow();
  }
}
