package in.mohan.gpscamera;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.location.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;

final class Geo implements LocationListener, SensorEventListener {
  private final Context app;
  private final LocationManager manager;
  private final SensorManager sensors;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final SharedPreferences prefs;
  private Location last, named, attempted;
  private long checked;
  private int generation;
  private boolean running, looking;
  private String town = "", street = "";
  private float heading = Float.NaN, field = Float.NaN;
  final Weather weather = new Weather();
  private final float[] rotation = new float[9], remap = new float[9], angles = new float[3];
  float roll = Float.NaN;
  int orientation;
  final StreetMap maps;
  Runnable update;

  Geo(Context c, SharedPreferences p) {
    app = c.getApplicationContext();
    prefs = p;
    maps = new StreetMap(app);
    maps.changed =
        weather.changed =
            () -> {
              if (running && update != null) update.run();
            };
    manager = app.getSystemService(LocationManager.class);
    sensors = app.getSystemService(SensorManager.class);
  }

  boolean allowed() {
    return app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        || app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED;
  }

  boolean enabled() {
    return manager != null && manager.isLocationEnabled();
  }

  boolean active() {
    return prefs.getBoolean("gps", true) && allowed();
  }

  void start() {
    stop();
    running = true;
    Sensor s = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
    if (!active() || !enabled()) return;
    watchField();
    for (String provider : new String[] {"gps", "network", "fused"}) {
      try {
        if (!manager.getAllProviders().contains(provider)) continue;
        manager.requestLocationUpdates(provider, 1000, 0, this, Looper.getMainLooper());
        Location l = manager.getLastKnownLocation(provider);
        if (l != null && age(l) < 15000) onLocationChanged(l);
      } catch (Exception ignored) {
      }
    }
  }

  void watchField() {
    Sensor magnetic = sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
    if (magnetic == null) return;
    sensors.unregisterListener(this, magnetic);
    field = Float.NaN;
    if (running && active() && prefs.getBoolean("field", false))
      sensors.registerListener(this, magnetic, SensorManager.SENSOR_DELAY_NORMAL);
  }

  void stop() {
    generation++;
    looking = false;
    running = false;
    maps.suspend();
    weather.suspend();
    field = Float.NaN;
    sensors.unregisterListener(this);
    if (manager != null)
      try {
        manager.removeUpdates(this);
      } catch (Exception ignored) {
      }
    last = null;
    heading = roll = Float.NaN;
    attempted = null;
  }

  void release() {
    stop();
    worker.shutdownNow();
    maps.release();
    weather.release();
  }

  static long age(Location l) {
    return (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1000000L;
  }

  @Override
  public void onLocationChanged(Location l) {
    if (!running
        || !active()
        || age(l) > 30000
        || age(l) < -1500
        || !Double.isFinite(l.getLatitude())
        || !Double.isFinite(l.getLongitude())
        || Math.abs(l.getLatitude()) > 90
        || Math.abs(l.getLongitude()) > 180) return;
    if (last != null
        && age(last) < 8000
        && (age(l) > age(last) + 3000
            || (last.hasAccuracy()
                && l.hasAccuracy()
                && l.getAccuracy() > last.getAccuracy() * 1.5f + 5))) return;
    last = new Location(l);
    if (update != null) update.run();
    if (!prefs.getBoolean("address", true)
        || !Geocoder.isPresent()
        || looking
        || (l.hasAccuracy() && l.getAccuracy() > 250)
        || (named != null && named.distanceTo(l) < 35)
        || (attempted != null && SystemClock.elapsedRealtime() - checked < 20000)) return;
    int id = generation;
    attempted = new Location(l);
    checked = SystemClock.elapsedRealtime();
    looking = true;
    worker.execute(
        () -> {
          Address a = null;
          try {
            List<Address> result =
                new Geocoder(app, Locale.getDefault())
                    .getFromLocation(l.getLatitude(), l.getLongitude(), 1);
            if (result != null && !result.isEmpty()) a = result.get(0);
          } catch (Exception ignored) {
          }
          final Address found = a;
          main.post(
              () -> {
                if (id != generation) return;
                looking = false;
                if (found == null || !running || !active()) return;
                named = new Location(l);
                town =
                    join(
                        found.getLocality() != null ? found.getLocality() : found.getSubAdminArea(),
                        found.getAdminArea(),
                        found.getCountryName());
                if (town.isEmpty()) town = join(found.getSubLocality(), found.getCountryName());
                street =
                    join(
                        found.getSubThoroughfare(),
                        found.getThoroughfare(),
                        found.getSubLocality(),
                        found.getPostalCode());
                if (street.isEmpty() && found.getMaxAddressLineIndex() >= 0)
                  street = join(found.getAddressLine(0));
                if (update != null) update.run();
              });
        });
  }

  static String join(String... parts) {
    LinkedHashSet<String> set = new LinkedHashSet<>();
    for (String s : parts) if (s != null && !s.trim().isEmpty()) set.add(s.trim());
    return String.join(", ", set);
  }

  @Override
  public void onProviderDisabled(String s) {
    if (!enabled()) last = null;
  }

  @Override
  public void onProviderEnabled(String s) {}

  @Override
  public void onStatusChanged(String s, int v, Bundle b) {}

  @Override
  public void onAccuracyChanged(Sensor sensor, int accuracy) {}

  @Override
  public void onSensorChanged(SensorEvent e) {
    if (e.sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) {
      float x = e.values[0], y = e.values[1], z = e.values[2];
      field = (float) Math.sqrt(x * x + y * y + z * z);
      return;
    }
    SensorManager.getRotationMatrixFromVector(rotation, e.values);
    SensorManager.remapCoordinateSystem(
        rotation, SensorManager.AXIS_X, SensorManager.AXIS_MINUS_Z, remap);
    SensorManager.getOrientation(remap, angles);
    heading =
        Math.abs(rotation[8]) > .98f ? Float.NaN : (float) (Math.toDegrees(angles[0]) + 360) % 360;
    double r = Math.toDegrees(Math.atan2(-rotation[6], rotation[7]));
    roll = (float) (r - 90 * Math.round(r / 90));
  }

  Location fresh() {
    return active() && last != null && age(last) < 30000 && enabled() ? new Location(last) : null;
  }

  Mark snapshot(boolean showMap) {
    Location loc = fresh();
    boolean use =
        loc != null
            && named != null
            && named.distanceTo(loc) < 55
            && (!loc.hasAccuracy() || loc.getAccuracy() <= 250)
            && prefs.getBoolean("address", true);
    boolean visible = running && showMap && prefs.getBoolean("stamp", true);
    StreetMap.Patch patch =
        visible && prefs.getBoolean("map", false)
            ? maps.visible(loc, prefs.getBoolean("satellite", false), prefs.getInt("mapZoom", 17))
            : null;
    Weather.Conditions w = visible && prefs.getBoolean("weather", false) ? weather.get(loc) : null;
    return new Mark(prefs, loc, use ? town : "", use ? street : "", heading, patch, field, w);
  }
}
