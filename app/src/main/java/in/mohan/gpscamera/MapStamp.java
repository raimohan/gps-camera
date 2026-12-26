package in.mohan.gpscamera;

import android.content.SharedPreferences;
import android.graphics.*;
import android.location.Location;
import android.text.*;
import android.text.format.DateFormat;
import java.util.*;

/** Immutable data for the map style. No network or sensor calls on the rendering path. */
final class MapStamp {
  private static final int GOLD = 0xffffd044;
  private final Location point;
  private final StreetMap.Patch patch;
  private final String name, street, coords, plus, accuracy, date, note;
  private final boolean right, small;
  private final ArrayList<String> facts = new ArrayList<>();
  private final ArrayList<Integer> icons = new ArrayList<>();
  private final Weather.Conditions weather;
  private static final int TEMP = 1, WIND = 2, RH = 3, ELEV = 4, HEADING = 5, SPEED = 6, FIELD = 7;

  MapStamp(
      SharedPreferences p,
      Location loc,
      String place,
      String road,
      String coordinate,
      long time,
      StreetMap.Patch image,
      float bearing,
      float magnetic,
      Weather.Conditions wx) {
    point = loc;
    patch = image;
    weather = wx;
    right = p.getBoolean("right", false);
    small = p.getBoolean("small", false);
    boolean map = p.getBoolean("map", false);
    String custom = p.getString("label", "").trim();
    name = custom.isEmpty() ? place : custom;
    String address = p.getBoolean("full", map) ? road : "";
    street = custom.isEmpty() ? address : Geo.join(address, place);
    coords = coordinate;
    accuracy =
        loc.hasAccuracy() && p.getBoolean("accuracy", map)
            ? "±" + Math.max(1, Math.round(loc.getAccuracy())) + " m"
            : "";
    plus = p.getBoolean("plus", map) ? MapMath.code(loc.getLatitude(), loc.getLongitude()) : "";
    note = p.getString("stampNote", "").trim();
    date =
        p.getBoolean("date", true)
            ? DateFormat.format(
                    p.getBoolean("isoDate", false)
                        ? "yyyy-MM-dd    HH:mm:ss"
                        : "EEE, dd MMM yyyy    HH:mm:ss",
                    time)
                .toString()
            : "";
    if (wx != null) {
      add(TEMP, wx.temperature + "°C");
      add(WIND, wx.wind + " km/h");
      add(RH, wx.humidity + "%");
    }
    if (p.getBoolean("alt", map) && loc.hasAltitude())
      add(ELEV, Math.round(loc.getAltitude()) + " m");
    if (p.getBoolean("bearing", map) && Float.isFinite(bearing))
      add(
          HEADING,
          (Math.round(bearing) % 360)
              + "° "
              + new String[] {"N", "NE", "E", "SE", "S", "SW", "W", "NW"}
                  [Math.round(bearing / 45) % 8]);
    if (p.getBoolean("speed", false) && loc.hasSpeed())
      add(SPEED, Math.round(loc.getSpeed() * 3.6f) + " km/h");
    if (p.getBoolean("field", false) && Float.isFinite(magnetic))
      add(FIELD, Math.round(magnetic) + " µT");
  }

  private void add(int kind, String value) {
    icons.add(kind);
    facts.add(value);
  }

  boolean visible() {
    return patch != null
        || !name.isEmpty()
        || !street.isEmpty()
        || !coords.isEmpty()
        || !plus.isEmpty()
        || !accuracy.isEmpty()
        || !date.isEmpty()
        || !note.isEmpty()
        || !facts.isEmpty();
  }

  private float scale(float w, float h) {
    return Math.min(w / 480f, h / 476f) * (small ? .84f : 1f);
  }

  int band(float w, float h) {
    return Math.min((int) h, (int) Math.ceil(251 * scale(w, h)) + 2);
  }

  private static void font(TextPaint t, float size, boolean strong, int color) {
    t.setTextSize(size);
    t.setTypeface(Typeface.create(strong ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
    t.setColor(color);
  }

  private static String fit(String s, TextPaint t, float space) {
    return TextUtils.ellipsize(s, t, Math.max(1, space), TextUtils.TruncateAt.END).toString();
  }

  private static void line(Canvas c, TextPaint t, String value, float x, float y, float width) {
    c.drawText(fit(value, t, width), x, y, t);
  }

  private static String[] wrap(String value, TextPaint t, float width) {
    if (value.isEmpty()) return new String[0];
    if (t.measureText(value) <= width) return new String[] {value};
    int stop = Math.max(1, t.breakText(value, true, width, null));
    int split = value.lastIndexOf(" ", stop);
    if (split > stop / 2) stop = split;
    return new String[] {
      value.substring(0, stop).trim(), fit(value.substring(stop).trim(), t, width)
    };
  }

  void draw(Canvas c, float w, float h) {
    float u = scale(w, h);
    if (u <= 0 || !visible()) return;
    // Use a single bounded block on wide captures.
    float full = w / u, span = Math.min(682, full) - 20;
    float photo = patch == null ? 0 : Math.min(151, span * .245f);
    float textArea = span - (photo > 0 ? photo + 6 : 0);
    float left = photo > 0 && !right ? photo + 6 : 0;
    float inner = textArea - 25;
    TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    font(t, 14.9f, false, Color.WHITE);
    String[] address = wrap(street, t, inner);
    int count =
        (name.isEmpty() ? 0 : 1)
            + address.length
            + (coords.isEmpty() ? 0 : 1)
            + (plus.isEmpty() && accuracy.isEmpty() ? 0 : 1)
            + (date.isEmpty() ? 0 : 1)
            + (note.isEmpty() ? 0 : 1);
    int n = facts.size(), columns = n == 0 ? 1 : Math.max(1, Math.min(n, (int) (inner / 74)));
    int rows = (n + columns - 1) / columns;
    float attribution = patch != null || weather != null ? 15 : 0;
    float content = count * 19 + (name.isEmpty() ? 0 : 4) + (n == 0 ? 0 : rows * 23 + 6);
    float body = Math.max(photo, content + 19);
    if (count == 0 && n == 0 && patch != null) {
      textArea = 0;
      left = 0;
      span = photo;
    }
    float total = body + attribution;
    c.save();
    c.translate(0, h);
    c.scale(u, u);
    c.translate(right ? full - 10 - span : 10, -total - 10);
    if (textArea > 0) {
      p.setColor(0xc5111417);
      c.drawRoundRect(left, 0, left + textArea, body, 10, 10, p);
    }
    if (patch != null) {
      float x = right ? span - photo : 0;
      // Fill the left pane using a uniform scale. Keep the point centred on both axes.
      patch.draw(c, point, new RectF(x, 0, x + photo, body), 10, false);
    }
    float x = left + 12, y = (body - content) / 2;
    if (!name.isEmpty()) {
      font(t, 18.4f, true, Color.WHITE);
      line(c, t, name, x, y + 16, inner);
      y += 23;
    }
    font(t, 14.9f, false, 0xfff6f6f6);
    for (String line : address) {
      c.drawText(line, x, y + 14, t);
      y += 19;
    }
    if (!coords.isEmpty()) {
      font(t, 15.2f, true, Color.WHITE);
      t.setTextScaleX(Math.min(1, inner / Math.max(1, t.measureText(coords))));
      c.drawText(coords, x, y + 14, t);
      t.setTextScaleX(1);
      y += 19;
    }
    if (!plus.isEmpty() || !accuracy.isEmpty()) {
      font(t, 14, true, 0xfff4f4f4);
      if (!plus.isEmpty())
        line(c, t, "Plus Code   " + plus, x, y + 14, inner - (accuracy.isEmpty() ? 0 : 70));
      if (!accuracy.isEmpty()) {
        font(t, 14, true, GOLD);
        c.drawText(accuracy, plus.isEmpty() ? x : x + inner - t.measureText(accuracy), y + 14, t);
      }
      y += 19;
    }
    if (!date.isEmpty()) {
      font(t, 14.4f, false, 0xfff2f2f2);
      line(c, t, date, x, y + 14, inner);
      y += 19;
    }
    if (!note.isEmpty()) {
      font(t, 14.4f, false, 0xfff2f2f2);
      line(c, t, note, x, y + 14, inner);
      y += 19;
    }
    if (n != 0) {
      p.setColor(0x46ffffff);
      p.setStrokeWidth(.9f);
      if (count > 0) c.drawLine(x, y + 4, x + inner, y + 4, p);
      y += 6;
      for (int row = 0, index = 0; row < rows; row++) {
        int across = (int) Math.ceil((n - index) / (float) (rows - row));
        float step = inner / across;
        for (int j = 0; j < across; j++, index++) {
          float at = x + j * step;
          icon(c, p, icons.get(index), at + 8, y + 12);
          font(t, 13.8f, true, Color.WHITE);
          String v = facts.get(index);
          t.setTextScaleX(Math.min(1, (step - 21) / Math.max(t.measureText(v), 1)));
          c.drawText(v, at + 19, y + 17, t);
          t.setTextScaleX(1);
        }
        y += 23;
      }
    }
    if (attribution > 0) {
      String credit = patch == null ? "" : patch.credit() + "  ·  " + patch.source();
      if (weather != null) credit += (credit.isEmpty() ? "" : "   ·   ") + "Weather by Open-Meteo";
      float length = Math.max(span, Math.min(460, full - 20));
      float x0 = right ? span - length : 0;
      font(t, 10.6f, false, 0xfff0f0f0);
      float estimated = t.measureText(credit);
      float size = Math.min(1, (length - 12) / Math.max(1, estimated));
      t.setTextScaleX(size);
      p.setColor(0xc0101215);
      p.setStyle(Paint.Style.FILL);
      c.drawRoundRect(x0, body + 1, x0 + Math.min(length, estimated + 12), body + 16, 4, 4, p);
      c.drawText(credit, x0 + 6, body + 12.4f, t);
    }
    c.restore();
  }

  private void icon(Canvas c, Paint p, int kind, float x, float y) {
    c.save();
    c.translate(x, y);
    p.setColor(0xff72d5fa);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeJoin(Paint.Join.ROUND);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(1.65f);
    Path a = new Path();
    switch (kind) {
      case TEMP:
        if (weather.code <= 2) {
          p.setColor(GOLD);
          for (int j = 0; j < 8; j++) {
            c.drawLine(0, -6, 0, -7.6f, p);
            c.rotate(45);
          }
          p.setStyle(Paint.Style.FILL);
          c.drawCircle(0, 0, 4.2f, p);
        }
        if (weather.code >= 2) {
          p.setStyle(Paint.Style.FILL);
          p.setColor(0xffc7eaff);
          c.drawCircle(-4, 1, 3.1f, p);
          c.drawCircle(.4f, -.8f, 4.1f, p);
          c.drawCircle(4.5f, 1.3f, 2.9f, p);
          c.drawRect(-4, .5f, 4.5f, 4.15f, p);
          if (weather.code >= 51) {
            p.setColor(0xff69c9ff);
            for (int j = -1; j <= 1; j++) c.drawLine(4 * j, 6, 4 * j - 1, 7.5f, p);
          }
        }
        break;
      case RH:
        a.moveTo(0, -7);
        a.cubicTo(-3, -3, -5, 0, -5, 2);
        a.cubicTo(-5, 9, 5, 9, 5, 2);
        a.quadTo(5, -1, 0, -7);
        c.drawPath(a, p);
        c.drawArc(-2, 0, 2, 4, 15, 60, false, p);
        break;
      case WIND:
        a.moveTo(-6, -3);
        a.lineTo(0, -3);
        a.cubicTo(5, -3, 3, -9, 0, -6);
        a.moveTo(-7, 0);
        a.lineTo(4, 0);
        a.cubicTo(9, 0, 8, -6, 5, -4);
        a.moveTo(-5, 3);
        a.lineTo(1, 3);
        a.cubicTo(5, 3, 4, 9, 1, 6);
        c.drawPath(a, p);
        break;
      case HEADING:
        p.setColor(0xffffc754);
        c.drawCircle(0, 0, 6.9f, p);
        p.setStyle(Paint.Style.FILL);
        a.moveTo(3, -5);
        a.lineTo(1, 1);
        a.lineTo(-3, 5);
        a.lineTo(-1, -1);
        a.close();
        c.drawPath(a, p);
        break;
      case ELEV:
        p.setColor(0xff91e3cb);
        a.moveTo(-7, 5);
        a.lineTo(-1, -6);
        a.lineTo(2, -1);
        a.lineTo(4, -3);
        a.lineTo(8, 5);
        a.close();
        a.moveTo(-4, 0);
        a.lineTo(-1, 1);
        a.lineTo(1, -1);
        c.drawPath(a, p);
        break;
      case SPEED:
        c.drawArc(-6, -5, 6, 7, 150, 240, false, p);
        c.drawLine(0, 2, 4, -2, p);
        break;
      default:
        p.setColor(0xffffa790);
        a.moveTo(-5, -5);
        a.lineTo(-5, 1);
        a.cubicTo(-5, 8, 5, 8, 5, 1);
        a.lineTo(5, -5);
        c.drawPath(a, p);
        c.drawLine(-5, -2, -5, -5, p);
        c.drawLine(5, -2, 5, -5, p);
    }
    p.setStyle(Paint.Style.FILL);
    c.restore();
  }
}
