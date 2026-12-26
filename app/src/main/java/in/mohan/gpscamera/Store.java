package in.mohan.gpscamera;

import android.content.*;
import android.graphics.*;
import android.location.Location;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

final class Store {
  static String base(long time) {
    return new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date(time));
  }

  static class Item {
    final Uri uri;
    final ContentResolver resolver;

    Item(Context c, boolean video, String name, long time) throws IOException {
      resolver = c.getContentResolver();
      ContentValues v = new ContentValues();
      v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
      v.put(MediaStore.MediaColumns.MIME_TYPE, video ? "video/mp4" : "image/jpeg");
      v.put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/GPS Camera/");
      v.put(MediaStore.MediaColumns.DATE_TAKEN, time);
      v.put(MediaStore.MediaColumns.IS_PENDING, 1);
      uri =
          resolver.insert(
              video
                  ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                  : MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
              v);
      if (uri == null) throw new IOException("Unable to create media");
    }

    void finish() throws IOException {
      ContentValues v = new ContentValues();
      v.put(MediaStore.MediaColumns.IS_PENDING, 0);
      if (resolver.update(uri, v, null, null) == 0) throw new IOException("Cannot publish file");
    }

    void discard() {
      try {
        resolver.delete(uri, null, null);
      } catch (Exception ignored) {
      }
    }
  }

  static final class Shot {
    final Mark mark;
    final int rotation;
    final float ratio;
    final boolean metadata, copy;

    Shot(Mark m, int degrees, float aspect, SharedPreferences p) {
      mark = m;
      rotation = degrees;
      ratio = aspect;
      metadata = p.getBoolean("metadata", true);
      copy = p.getBoolean("original", false);
    }
  }

  static class Result {
    Uri uri;
    String message;
  }

  static Result save(Context c, byte[] data, Shot shot) throws Exception {
    Result result = new Result();
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
      throw new IOException("Invalid camera image");
    boolean crop = Math.abs((float) bounds.outWidth / bounds.outHeight - shot.ratio) > .015f;
    boolean edit = crop || shot.mark.visible();
    String stem = "IMG_" + base(shot.mark.time);
    if (shot.copy && edit) {
      try {
        write(c, data, null, shot, stem + "_original.jpg");
      } catch (Exception e) {
        result.message = "Could not save the extra original";
      }
    }
    Bitmap photo = null;
    try {
      if (edit) {
        long limit = Runtime.getRuntime().maxMemory();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true;
        o.inSampleSize = 1;
        long peak = (long) bounds.outWidth * bounds.outHeight * (crop ? 8 : 4);
        while (peak / o.inSampleSize / o.inSampleSize > limit * .70) {
          o.inSampleSize *= 2;
          result.message = "Reduced resolution to fit memory";
        }
        photo = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (photo == null) throw new IOException("JPEG could not be opened");
        int w = photo.getWidth(), h = photo.getHeight();
        if (crop) {
          int cw = Math.min(w, Math.round(h * shot.ratio)),
              ch = Math.min(h, Math.round(w / shot.ratio));
          Bitmap dst = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
          new Canvas(dst).drawBitmap(photo, -(w - cw) / 2f, -(h - ch) / 2f, null);
          photo.recycle();
          photo = dst;
          w = cw;
          h = ch;
        }
        if (shot.mark.visible()) {
          Canvas canvas = new Canvas(photo);
          boolean turn = shot.rotation % 180 != 0;
          int x = turn ? h : w, y = turn ? w : h;
          canvas.translate(w * .5f, h * .5f);
          canvas.rotate(-shot.rotation);
          canvas.translate(-x * .5f, -y * .5f);
          shot.mark.draw(canvas, x, y);
        }
      }
      result.uri = write(c, data, photo, shot, stem + ".jpg");
    } catch (OutOfMemoryError e) {
      if (photo != null) photo.recycle();
      photo = null;
      result.uri = write(c, data, null, shot, stem + ".jpg");
      result.message = "Low memory · original saved without stamp";
    } finally {
      if (photo != null) photo.recycle();
    }
    return result;
  }

  static String rational(double x) {
    long ms = Math.round(Math.abs(x) * 36000000L);
    return ms / 36000000L + "/1," + ms / 600000L % 60 + "/1," + ms % 600000L + "/10000";
  }

  static Uri write(Context c, byte[] bytes, Bitmap b, Shot s, String name) throws Exception {
    Item item = new Item(c, false, name, s.mark.time);
    boolean done = false;
    try {
      try (OutputStream stream = item.resolver.openOutputStream(item.uri, "w")) {
        if (stream == null) throw new IOException();
        if (b != null) {
          if (!b.compress(Bitmap.CompressFormat.JPEG, 97, stream)) throw new IOException();
        } else stream.write(bytes);
      }
      try (ParcelFileDescriptor fd = item.resolver.openFileDescriptor(item.uri, "rw")) {
        ExifInterface ex = new ExifInterface(fd.getFileDescriptor());
        int orient = new int[] {1, 6, 3, 8}[s.rotation / 90];
        ex.setAttribute(ExifInterface.TAG_ORIENTATION, Integer.toString(orient));
        String when =
            new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(new Date(s.mark.time));
        ex.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, when);
        ex.setAttribute(ExifInterface.TAG_DATETIME, when);
        ex.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER);
        ex.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL);
        if (b != null) {
          try {
            ExifInterface original = new ExifInterface(new ByteArrayInputStream(bytes));
            for (String tag :
                new String[] {
                  "ExposureTime",
                  "FNumber",
                  "ISOSpeedRatings",
                  "FocalLength",
                  "Flash",
                  "WhiteBalance",
                  "ExposureProgram",
                  "LensModel"
                }) {
              String val = original.getAttribute(tag);
              if (val != null) ex.setAttribute(tag, val);
            }
          } catch (Exception ignored) {
          }
        }
        Location l = s.mark.loc;
        if (s.metadata && l != null) {
          ex.setAttribute("GPSLatitude", rational(l.getLatitude()));
          ex.setAttribute("GPSLatitudeRef", l.getLatitude() >= 0 ? "N" : "S");
          ex.setAttribute("GPSLongitude", rational(l.getLongitude()));
          ex.setAttribute("GPSLongitudeRef", l.getLongitude() >= 0 ? "E" : "W");
          if (l.hasAltitude()) {
            ex.setAttribute("GPSAltitude", Math.round(Math.abs(l.getAltitude()) * 100) + "/100");
            ex.setAttribute("GPSAltitudeRef", l.getAltitude() < 0 ? "1" : "0");
          }
        }
        ex.saveAttributes();
      }
      item.finish();
      done = true;
      return item.uri;
    } finally {
      if (!done) item.discard();
    }
  }

  // Only runs while the user is actually recording and has enabled track export.
  static class Track {
    private final StringBuilder data = new StringBuilder();
    private long previous;

    void add(Location l) {
      if (l == null || l.getElapsedRealtimeNanos() == previous) return;
      previous = l.getElapsedRealtimeNanos();
      data.append("<trkpt lat=\"")
          .append(l.getLatitude())
          .append("\" lon=\"")
          .append(l.getLongitude())
          .append("\">");
      if (l.hasAltitude()) data.append("<ele>").append(l.getAltitude()).append("</ele>");
      data.append("<time>")
          .append(java.time.Instant.ofEpochMilli(l.getTime()))
          .append("</time></trkpt>\n");
    }

    boolean publish(Context context, String name) {
      if (data.length() == 0) return false;
      ContentResolver r = context.getContentResolver();
      ContentValues v = new ContentValues();
      v.put("relative_path", "Download/GPS Camera/");
      v.put("_display_name", name + ".gpx");
      v.put("mime_type", "application/gpx+xml");
      v.put("is_pending", 1);
      Uri u = null;
      try {
        u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        try (Writer out = new OutputStreamWriter(r.openOutputStream(u), "UTF-8")) {
          out.write(
              "<?xml version=\"1.0\"?><gpx version=\"1.1\" creator=\"GPS Camera\""
                  + " xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><trkseg>\n");
          out.write(data.toString());
          out.write("</trkseg></trk></gpx>");
        }
        v.clear();
        v.put("is_pending", 0);
        r.update(u, v, null, null);
        return true;
      } catch (Exception e) {
        if (u != null)
          try {
            r.delete(u, null, null);
          } catch (Exception ignored) {
          }
        return false;
      }
    }
  }
}
