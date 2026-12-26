package in.mohan.gpscamera;

import android.content.*;
import android.graphics.*;
import android.location.Location;
import android.text.*;
import android.text.format.DateFormat;
import java.util.*;

final class Mark {
  static final int GOLD = 0xffffd044;
  final long time;
  final StreetMap.Patch map;
  final Location loc;
  final String title, address, coords, details, clock, label;
  final boolean enabled, right, small, dark, altDate;
  final int lines;
  final MapStamp panel;

  Mark(
      SharedPreferences p,
      Location gps,
      String town,
      String street,
      float bearing,
      StreetMap.Patch inset,
      float magnetic,
      Weather.Conditions weather) {
    map = inset;
    time = System.currentTimeMillis();
    loc = gps;
    enabled = p.getBoolean("stamp", true);
    right = p.getBoolean("right", false);
    small = p.getBoolean("small", false);
    dark = p.getBoolean("card", false);
    altDate = p.getBoolean("isoDate", false);
    label = p.getString("label", "").trim();
    boolean hasTitle = !label.isEmpty();
    title = hasTitle ? label : town;
    String where = hasTitle ? Geo.join(town, street) : street;
    address = p.getBoolean("full", false) ? where : hasTitle ? town : "";
    coords =
        gps != null && p.getBoolean("coordinates", true)
            ? coord(gps.getLatitude(), true, p.getBoolean("dms", false))
                + "   "
                + coord(gps.getLongitude(), false, p.getBoolean("dms", false))
            : "";
    panel =
        gps != null
                && (p.getBoolean("map", false)
                    || p.getBoolean("plus", false)
                    || p.getBoolean("field", false)
                    || p.getBoolean("weather", false)
                    || !p.getString("stampNote", "").trim().isEmpty())
            ? new MapStamp(p, gps, town, street, coords, time, inset, bearing, magnetic, weather)
            : null;
    List<String> pieces = new ArrayList<>();
    if (gps != null) {
      if (p.getBoolean("accuracy", false) && gps.hasAccuracy())
        pieces.add("±" + Math.round(gps.getAccuracy()) + " m");
      if (p.getBoolean("alt", false) && gps.hasAltitude())
        pieces.add("Alt " + Math.round(gps.getAltitude()) + " m");
      if (p.getBoolean("speed", false) && gps.hasSpeed())
        pieces.add(Math.round(gps.getSpeed() * 3.6f) + " km/h");
      if (p.getBoolean("bearing", false) && !Float.isNaN(bearing))
        pieces.add(
            (Math.round(bearing) % 360)
                + "° "
                + new String[] {"N", "NE", "E", "SE", "S", "SW", "W", "NW"}
                    [Math.round(bearing / 45) % 8]);
    }
    details = String.join("   ·   ", pieces);
    clock =
        p.getBoolean("date", true)
            ? DateFormat.format(
                    altDate ? "yyyy-MM-dd   HH:mm:ss" : "dd MMM yyyy   ·   HH:mm:ss", time)
                .toString()
            : "";
    int n = 0;
    for (String line : new String[] {title, address, coords, details, clock})
      if (!line.isEmpty()) n++;
    lines = n;
  }

  static String coord(double value, boolean lat, boolean dms) {
    String side = lat ? (value < 0 ? "S" : "N") : (value < 0 ? "W" : "E");
    double v = Math.abs(value);
    if (!dms) return String.format(Locale.US, "%.6f° %s", v, side);
    int cs = (int) Math.round(v * 360000);
    return String.format(
        Locale.US, "%d°%02d′%05.2f″ %s", cs / 360000, (cs / 6000) % 60, (cs % 6000) / 100., side);
  }

  boolean visible() {
    return enabled && (panel != null ? panel.visible() : lines > 0);
  }

  float unit(float w, float h) {
    return Math.min(w, h * 1.34f) / 360f * (small ? .81f : 1);
  }

  int band(float w, float h) {
    return panel != null
        ? panel.band(w, h)
        : Math.min((int) h, (int) Math.ceil((lines * 18 + 62) * unit(w, h)));
  }

  // The same typography and placement are used on the preview, JPEG and video texture.
  void draw(Canvas c, float w, float h) {
    if (!visible()) return;
    if (panel != null) {
      panel.draw(c, w, h);
      return;
    }
    float u = unit(w, h);
    c.save();
    c.translate(0, h);
    c.scale(u, u);
    float span = w / u, start = -(lines * 18 + 14);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    if (lines == 0) {
      c.restore();
      return;
    }
    if (!dark) {
      p.setShader(
          new LinearGradient(
              0,
              start - 36,
              0,
              0,
              new int[] {0, 0x57000000, 0x99000000},
              null,
              Shader.TileMode.CLAMP));
      c.drawRect(0, start - 36, span, 0, p);
      p.setShader(null);
    }
    String[] data = {title, address, coords, details, clock};
    TextPaint txt = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    txt.setShadowLayer(2.5f, 0, .75f, 0x99000000);
    boolean first = true;
    float max = 0;
    for (int i = 0; i < 5; i++) {
      if (data[i].isEmpty()) continue;
      style(txt, i, first);
      float space = span - (dark ? 55 : 36) - (first && loc != null ? 18 : 0);
      data[i] = TextUtils.ellipsize(data[i], txt, space, TextUtils.TruncateAt.END).toString();
      max = Math.max(max, txt.measureText(data[i]) + (first && loc != null ? 18 : 0));
      first = false;
    }
    float x = right ? span - max - (dark ? 25 : 16) : (dark ? 25 : 16), y = start + 12;
    if (dark) {
      p.setColor(0xa615171a);
      c.drawRoundRect(x - 11, start - 10, x + max + 11, -9, 10, 10, p);
    }
    first = true;
    for (int i = 0; i < 5; i++) {
      if (data[i].isEmpty()) continue;
      style(txt, i, first);
      float off = 0;
      if (first && loc != null) {
        p.setColor(GOLD);
        p.setStyle(Paint.Style.FILL);
        Path pin = new Path();
        pin.setFillType(Path.FillType.EVEN_ODD);
        pin.moveTo(6.4f, 1);
        pin.cubicTo(5, -.6f, 0, -4.9f, 0, -9);
        pin.cubicTo(0, -17.6f, 12.8f, -17.6f, 12.8f, -9);
        pin.cubicTo(12.8f, -5, 8, -.6f, 6.4f, 1);
        pin.close();
        pin.addCircle(6.4f, -9, 2.4f, Path.Direction.CW);
        pin.offset(x, y + 1);
        c.drawPath(pin, p);
        off = 18;
      }
      c.drawText(data[i], x + off, y, txt);
      first = false;
      y += 18;
    }
    c.restore();
  }

  static void style(TextPaint t, int index, boolean first) {
    t.setColor(first ? Color.WHITE : 0xfff4f4f4);
    t.setTypeface(Typeface.create(first ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
    t.setTextSize(first ? (index == 0 ? 16 : 14) : (index == 2 ? 13 : 12));
  }
}
