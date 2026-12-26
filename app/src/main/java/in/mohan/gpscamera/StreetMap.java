package in.mohan.gpscamera;

import android.content.Context;
import android.graphics.*;
import android.location.Location;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Only the tiles intersecting the requested viewport are fetched. No background tracking. */
final class StreetMap {
  private static final int TILE = 256;
  private static final long TTL = 8L * 24 * 60 * 60 * 1000;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final File folder;
  private final AtomicBoolean loading = new AtomicBoolean();
  private volatile boolean enabled;
  private volatile int epoch;
  private long previous;
  private volatile Patch last;
  private volatile boolean failed;
  private int previousMode = -1;
  private final Handler main = new Handler(Looper.getMainLooper());
  Runnable changed;

  StreetMap(Context app) {
    folder = new File(app.getCacheDir(), "street");
  }

  static final class Patch {
    final Bitmap image;
    final int left, top, zoom;
    final boolean satellite;

    Patch(Bitmap b, int l, int t, int z, boolean sat) {
      image = b;
      left = l;
      top = t;
      zoom = z;
      satellite = sat;
    }

    float u(Location p) {
      return (float) (MapMath.nearby(MapMath.x(p.getLongitude(), zoom), left + 256, zoom) - left);
    }

    float v(Location p) {
      return (float) (MapMath.y(p.getLatitude(), zoom) - top);
    }

    boolean covers(Location p, int pad) {
      return u(p) >= pad
          && u(p) <= image.getWidth() - pad
          && v(p) >= pad
          && v(p) <= image.getHeight() - pad;
    }

    private float origin(float point, float length) {
      return Math.max(0, Math.min(length - TILE, point - TILE * .5f));
    }

    float pinX(Location p) {
      return u(p) - origin(u(p), image.getWidth());
    }

    float pinY(Location p) {
      return v(p) - origin(v(p), image.getHeight());
    }

    /** The image and pin use one transform. The pin's point, never its head, marks the fix. */
    void draw(Canvas c, Location p, RectF dst, float radius, boolean large) {
      c.save();
      Path edge = new Path();
      edge.addRoundRect(dst, radius, radius, Path.Direction.CW);
      c.clipPath(edge);
      float k = Math.max(dst.width(), dst.height()) / TILE;
      c.translate(dst.left, dst.top);
      c.scale(k, k);
      Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
      float width = dst.width() / k, height = dst.height() / k;
      float x0 = Math.max(0, Math.min(image.getWidth() - width, u(p) - width * .5f));
      float y0 = Math.max(0, Math.min(image.getHeight() - height, v(p) - height * .5f));
      c.drawBitmap(
          image, null, new RectF(-x0, -y0, image.getWidth() - x0, image.getHeight() - y0), ink);
      float x = u(p) - x0, y = v(p) - y0;
      if (p.hasAccuracy()) {
        float r = (float) (p.getAccuracy() / MapMath.metres(p.getLatitude(), zoom));
        if (r > 0) {
          ink.setColor(0x402679ee);
          c.drawCircle(x, y, r, ink);
          ink.setStyle(Paint.Style.STROKE);
          ink.setStrokeWidth(large ? 1 : 2);
          ink.setColor(0xab1e6ddd);
          c.drawCircle(x, y, r, ink);
        }
      }
      c.translate(x, y);
      ink.setStyle(Paint.Style.FILL);
      float size = large ? .83f : 1.6f * Math.min(width, height) / TILE;
      c.scale(size, size);
      ink.setColor(0x60000000);
      c.drawOval(-7, -2.1f, 7, 2.1f, ink);
      Path pin = new Path();
      pin.moveTo(0, 0);
      pin.cubicTo(-3, -6, -14, -15, -14, -24);
      pin.cubicTo(-14, -43, 14, -43, 14, -24);
      pin.cubicTo(14, -15, 3, -6, 0, 0);
      pin.close();
      ink.setStyle(Paint.Style.STROKE);
      ink.setStrokeJoin(Paint.Join.ROUND);
      ink.setColor(Color.WHITE);
      ink.setStrokeWidth(3.6f);
      c.drawPath(pin, ink);
      ink.setStyle(Paint.Style.FILL);
      ink.setColor(0xffed3734);
      c.drawPath(pin, ink);
      ink.setColor(0xff9c181b);
      c.drawCircle(0, -24, 5.7f, ink);
      ink.setColor(Color.WHITE);
      c.drawCircle(0, -24, 4.6f, ink);
      c.restore();
    }

    String credit() {
      return satellite
          ? "Sentinel-2 cloudless by EOX IT Services GmbH"
          : "© OpenStreetMap contributors";
    }

    String source() {
      return satellite
          ? "Contains modified Copernicus Sentinel data 2016"
          : "openstreetmap.org/copyright";
    }
  }

  static boolean usable(Location here) {
    return here != null
        && Double.isFinite(here.getLatitude())
        && Double.isFinite(here.getLongitude())
        && Math.abs(here.getLatitude()) <= MapMath.LIMIT
        && Math.abs(here.getLongitude()) <= 180
        && (!here.hasAccuracy() || here.getAccuracy() <= 250);
  }

  Patch visible(Location here, boolean sat, int requested) {
    if (!usable(here) || io.isShutdown()) return null;
    enabled = true;
    int z = MapMath.zoom(requested, sat, here.getLatitude(), here.getAccuracy());
    int mode = z + (sat ? 100 : 0);
    Patch patch = last;
    boolean match = patch != null && patch.zoom == z && patch.satellite == sat;
    if (!match || !patch.covers(here, 128)) {
      long elapsed = SystemClock.elapsedRealtime();
      int tiles = 1 << z;
      int firstX = (int) Math.floor((MapMath.x(here.getLongitude(), z) - 128) / TILE);
      int firstY =
          Math.max(
              0,
              Math.min(
                  tiles - 2, (int) Math.floor((MapMath.y(here.getLatitude(), z) - 128) / TILE)));
      if ((previous == 0 || mode != previousMode || elapsed - previous > (failed ? 45000 : 7000))
          && loading.compareAndSet(false, true)) {
        previous = elapsed;
        previousMode = mode;
        int id = epoch;
        io.execute(
            () -> {
              try {
                if (!folder.exists()) folder.mkdirs();
                Bitmap b = Bitmap.createBitmap(2 * TILE, 2 * TILE, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                for (int j = 0; j < 2; j++)
                  for (int i = 0; i < 2; i++) {
                    if (id != epoch || !enabled) return;
                    Bitmap tile = read(Math.floorMod(firstX + i, tiles), firstY + j, z, sat);
                    c.drawBitmap(
                        tile,
                        null,
                        new Rect(i * TILE, j * TILE, (i + 1) * TILE, (j + 1) * TILE),
                        null);
                    tile.recycle();
                  }
                if (id == epoch && enabled) {
                  last = new Patch(b, firstX * TILE, firstY * TILE, z, sat);
                  failed = false;
                }
              } catch (Exception | OutOfMemoryError e) {
                if (id == epoch) failed = true;
              } finally {
                loading.set(false);
                main.post(
                    () -> {
                      if (enabled && changed != null) changed.run();
                    });
              }
            });
      }
    }
    // Never retain a stale pin, or draw a marker clipped by the edge.
    return match && patch.covers(here, 67) ? patch : null;
  }

  boolean isLoading() {
    return loading.get();
  }

  String status() {
    if (loading.get()) return "Loading map…";
    if (failed) return "Map unavailable · check connection";
    return "Needs a recent fix within 250 m";
  }

  void retry() {
    previous = 0;
    failed = false;
  }

  private Bitmap read(int x, int y, int z, boolean satellite) throws IOException {
    File cache =
        new File(
            folder,
            (satellite ? "eox_" : "") + z + "_" + x + "_" + y + (satellite ? ".jpg" : ".png"));
    if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < TTL) {
      Bitmap pic = BitmapFactory.decodeFile(cache.getAbsolutePath());
      if (pic != null && pic.getWidth() == TILE && pic.getHeight() == TILE) return pic;
    }
    String street = "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png";
    String space =
        "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/"
            + z
            + "/"
            + y
            + "/"
            + x
            + ".jpg";
    URL url = new URL(satellite ? space : street);
    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
    conn.setRequestProperty(
        "User-Agent", "GPSCamera/1.3 (Android; https://github.com/raimohan/gps-camera)");
    conn.setConnectTimeout(5000);
    conn.setReadTimeout(7000);
    conn.setUseCaches(true);
    try {
      if (conn.getResponseCode() != 200) throw new IOException("Map unavailable");
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (InputStream stream = conn.getInputStream()) {
        byte[] buf = new byte[8192];
        int n;
        while ((n = stream.read(buf)) != -1) {
          if (bytes.size() + n > 800000) throw new IOException();
          bytes.write(buf, 0, n);
        }
      }
      byte[] raw = bytes.toByteArray();
      BitmapFactory.Options o = new BitmapFactory.Options();
      o.inJustDecodeBounds = true;
      BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
      if (o.outWidth != TILE || o.outHeight != TILE) throw new IOException();
      Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
      if (b == null) throw new IOException();
      try (OutputStream out = new FileOutputStream(cache)) {
        out.write(raw);
      }
      return b;
    } finally {
      conn.disconnect();
    }
  }

  void suspend() {
    enabled = false;
    epoch++;
    previous = 0;
  }

  void clear() {
    suspend();
    last = null;
    failed = false;
    io.execute(
        () -> {
          File[] tiles = folder.listFiles();
          if (tiles != null) for (File f : tiles) f.delete();
        });
  }

  void release() {
    suspend();
    changed = null;
    main.removeCallbacksAndMessages(null);
    io.shutdownNow();
  }
}
