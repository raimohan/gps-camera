package in.mohan.gpscamera;

import static in.mohan.gpscamera.Design.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.location.Location;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Inspect one immutable location in the app, independently of the next GPS reading. */
final class PlaceView extends View {
  final Location point;
  final StreetMap map;
  final TextView credit;
  final Activity activity;
  boolean sat;
  int zoom;
  StreetMap.Patch patch;
  String status = "";
  boolean closed;
  final Runnable redraw = this::update;

  static void open(Activity owner, Location point) {
    SharedPreferences p = owner.getSharedPreferences("gps-camera", 0);
    Sheet sheet = new Sheet(owner, "Location", p);
    PlaceView view = new PlaceView(owner, point, p);
    sheet.add(view, 242);
    sheet.add(view.credit, 38);
    LinearLayout tools = new LinearLayout(owner);
    tools.setGravity(Gravity.CENTER);
    tools.setPadding(dp(owner, 14), 0, dp(owner, 14), 0);
    String[] titles = {"−", "Street", "Satellite", "+"};
    for (int i = 0; i < 4; i++) {
      int index = i;
      TextView b = label(owner, titles[i], (i == 0 || i == 3) ? 22 : 14, GOLD, true);
      b.setContentDescription(
          new String[] {"Zoom out", "Street map", "Satellite 2016", "Zoom in"}[i]);
      click(
          b,
          () -> {
            if (index == 0 || index == 3) {
              if (view.patch != null) view.zoom = view.patch.zoom;
              view.zoom =
                  Math.min(view.sat ? 14 : 18, Math.max(12, view.zoom + (index == 0 ? -1 : 1)));
            } else {
              view.sat = index == 2;
              view.zoom = view.sat ? 14 : 17;
            }
            view.removeCallbacks(view.redraw);
            view.postDelayed(view.redraw, 175);
          });
      tools.addView(b, new LinearLayout.LayoutParams(0, -1, (i == 0 || i == 3) ? .55f : 1));
    }
    sheet.add(tools, 46);
    String coords =
        String.format(Locale.US, "%.6f, %.6f", point.getLatitude(), point.getLongitude());
    String code = MapMath.code(point.getLatitude(), point.getLongitude());
    sheet.choice(
        coords,
        "Copy coordinates"
            + (point.hasAccuracy()
                ? "    ·    ±" + Math.max(1, Math.round(point.getAccuracy())) + " m"
                : ""),
        false,
        () -> copy(owner, "Coordinates", coords));
    sheet.choice(code, "Copy Plus Code", false, () -> copy(owner, "Plus Code", code));
    sheet.link(
        "Directions",
        "Open a maps app",
        () -> Album.map(owner, point.getLatitude(), point.getLongitude()));
    sheet.onClose(
        () -> {
          view.closed = true;
          view.removeCallbacks(view.redraw);
          view.map.release();
        });
    sheet.show();
    view.update();
  }

  private static void copy(Activity a, String name, String value) {
    a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(name, value));
    if (android.os.Build.VERSION.SDK_INT < 33)
      Toast.makeText(a, name + " copied", Toast.LENGTH_SHORT).show();
  }

  PlaceView(Activity a, Location l, SharedPreferences p) {
    super(a);
    point = new Location(l);
    activity = a;
    sat = p.getBoolean("satellite", false);
    zoom = sat ? 14 : p.getInt("mapZoom", 17);
    map = new StreetMap(a);
    credit = label(a, "", 11, MUTED, false);
    map.changed = this::update;
    setContentDescription("Position on map. Tap to retry.");
    setOnClickListener(
        v -> {
          if (patch == null) {
            map.retry();
            update();
          }
        });
  }

  void update() {
    if (closed || activity.isFinishing()) return;
    patch = map.visible(point, sat, zoom);
    status = patch == null ? map.status() : "";
    credit.setText(
        patch != null
            ? patch.credit() + "\n" + patch.source()
            : (sat ? "EOX Sentinel-2 · 2016" : "OpenStreetMap"));
    invalidate();
  }

  protected void onDraw(Canvas c) {
    int w = getWidth(), h = getHeight(), edge = Math.min(w, h);
    RectF r = new RectF((w - edge) / 2f, (h - edge) / 2f, (w + edge) / 2f, (h + edge) / 2f);
    if (patch != null) {
      patch.draw(c, point, r, dp(activity, 12), true);
      return;
    }
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setColor(0xff25272b);
    c.drawRoundRect(r, dp(activity, 12), dp(activity, 12), p);
    p.setTextSize(dp(activity, 13));
    p.setTextAlign(Paint.Align.CENTER);
    p.setColor(WHITE);
    c.drawText(status, w / 2f, h / 2f, p);
    if (!status.startsWith("Loading")) {
      p.setColor(GOLD);
      c.drawText("Tap to retry", w / 2f, h / 2f + dp(activity, 24), p);
    }
  }
}
