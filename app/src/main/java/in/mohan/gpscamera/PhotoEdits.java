package in.mohan.gpscamera;

import android.content.*;
import android.graphics.*;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;

/** Normalized edits. Both the live preview and JPEG export use the same transform. */
final class PhotoEdits implements Serializable {
  private static final long serialVersionUID = 1L;
  static final String[] LOOKS = {"Original", "Vivid", "Golden", "Cool", "Mono", "Noir"};
  int turns, look, brightness, contrast, saturation, warmth;
  float left = 0, top = 0, right = 1, bottom = 1, ratio = 0;
  boolean mirror, keepGps;

  PhotoEdits(boolean gps) {
    keepGps = gps;
  }

  PhotoEdits(PhotoEdits o) {
    turns = o.turns;
    look = o.look;
    brightness = o.brightness;
    contrast = o.contrast;
    saturation = o.saturation;
    warmth = o.warmth;
    left = o.left;
    right = o.right;
    top = o.top;
    bottom = o.bottom;
    ratio = o.ratio;
    mirror = o.mirror;
    keepGps = o.keepGps;
  }

  boolean same(PhotoEdits o) {
    return left == o.left
        && top == o.top
        && right == o.right
        && bottom == o.bottom
        && turns == o.turns
        && look == o.look
        && brightness == o.brightness
        && contrast == o.contrast
        && saturation == o.saturation
        && warmth == o.warmth
        && mirror == o.mirror
        && keepGps == o.keepGps;
  }

  int width(Bitmap b) {
    return turns % 2 == 0 ? b.getWidth() : b.getHeight();
  }

  int height(Bitmap b) {
    return turns % 2 == 0 ? b.getHeight() : b.getWidth();
  }

  RectF crop() {
    return new RectF(left, top, right, bottom);
  }

  void set(RectF r) {
    left = r.left;
    right = r.right;
    top = r.top;
    bottom = r.bottom;
  }

  void rotate() {
    turns = (turns + (mirror ? 3 : 1)) % 4;
    set(new RectF(1 - bottom, left, 1 - top, right));
    if (ratio > 0) ratio = 1f / ratio;
  }

  void flip() {
    mirror = !mirror;
    set(new RectF(1 - right, top, 1 - left, bottom));
  }

  void preset(Bitmap bitmap, float wOverH) {
    ratio = wOverH;
    if (wOverH == 0) {
      set(new RectF(0, 0, 1, 1));
      return;
    }
    float a = wOverH * height(bitmap) / width(bitmap);
    float w = Math.min(1, a), h = Math.min(1, 1 / a);
    set(new RectF((1 - w) * .5f, (1 - h) * .5f, (1 + w) * .5f, (1 + h) * .5f));
  }

  int value(int index) {
    return index == 0 ? brightness : index == 1 ? contrast : index == 2 ? saturation : warmth;
  }

  void value(int index, int n) {
    switch (index) {
      case 0:
        brightness = n;
        break;
      case 1:
        contrast = n;
        break;
      case 2:
        saturation = n;
        break;
      default:
        warmth = n;
    }
  }

  ColorMatrixColorFilter filter() {
    if (look == 0 && brightness == 0 && contrast == 0 && saturation == 0 && warmth == 0)
      return null;
    float bright = brightness * 1.38f,
        gain = 1 + contrast * .009f,
        sat = 1 + saturation / 100f,
        temp = warmth * .54f;
    switch (look) {
      case 1:
        sat *= 1.42f;
        gain *= 1.12f;
        break;
      case 2:
        temp += 20;
        bright += 6;
        sat *= 1.06f;
        break;
      case 3:
        temp -= 18;
        gain *= 1.06f;
        break;
      case 4:
        sat = 0;
        break;
      case 5:
        sat = 0;
        gain *= 1.48f;
        bright -= 12;
        break;
    }
    float offset = 128 * (1 - gain) + bright;
    ColorMatrix m = new ColorMatrix();
    m.setSaturation(sat);
    m.postConcat(
        new ColorMatrix(
            new float[] {
              gain,
              0,
              0,
              0,
              offset + temp,
              0,
              gain,
              0,
              0,
              offset + temp * .13f,
              0,
              0,
              gain,
              0,
              offset - temp,
              0,
              0,
              0,
              1,
              0
            }));
    return new ColorMatrixColorFilter(m);
  }

  void draw(Canvas c, Bitmap b, RectF dest, boolean entire, Paint paint) {
    float w = width(b), h = height(b);
    float l = entire ? 0 : left,
        t = entire ? 0 : top,
        dx = entire ? 1 : right - left,
        dy = entire ? 1 : bottom - top;
    c.save();
    c.clipRect(dest);
    c.translate(dest.left, dest.top);
    c.scale(dest.width() / (w * dx), dest.height() / (h * dy));
    c.translate((.5f - l) * w, (.5f - t) * h);
    if (mirror) c.scale(-1, 1);
    c.rotate(90 * turns);
    c.translate(-b.getWidth() * .5f, -b.getHeight() * .5f);
    c.drawBitmap(b, null, new Rect(0, 0, b.getWidth(), b.getHeight()), paint);
    c.restore();
  }

  static Bitmap read(ContentResolver r, Uri uri, int longest, long limit, boolean[] reduced)
      throws IOException {
    return ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(r, uri),
        (decoder, info, src) -> {
          int w = info.getSize().getWidth(), h = info.getSize().getHeight();
          double factor =
              Math.min(
                  1,
                  Math.min(longest / (double) Math.max(w, h), Math.sqrt(limit / ((double) w * h))));
          if (factor < 1) {
            decoder.setTargetSize(
                Math.max(1, (int) Math.round(w * factor)),
                Math.max(1, (int) Math.round(h * factor)));
            if (reduced != null) reduced[0] = true;
          }
          decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
          decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
        });
  }

  static Bitmap preview(ContentResolver r, Uri uri) throws IOException {
    return read(r, uri, 3072, Math.min(7200000, Runtime.getRuntime().maxMemory() / 32), null);
  }

  private void writeTags(ContentResolver r, Uri from, Uri out) throws IOException {
    ExifInterface original;
    try (InputStream in = r.openInputStream(from)) {
      if (in == null) return;
      original = new ExifInterface(in);
    } catch (IOException | RuntimeException unsupported) {
      return;
    }
    try (ParcelFileDescriptor fd = r.openFileDescriptor(out, "rw")) {
      if (fd == null) throw new IOException("Missing copy");
      ExifInterface tags = new ExifInterface(fd.getFileDescriptor());
      for (String k :
          new String[] {
            "DateTimeOriginal",
            "OffsetTimeOriginal",
            "DateTimeDigitized",
            "Make",
            "Model",
            "FNumber",
            "ExposureTime",
            "ISOSpeedRatings",
            "FocalLength",
            "LensModel",
            "Flash",
            "WhiteBalance"
          }) {
        String value = original.getAttribute(k);
        if (value != null) tags.setAttribute(k, value);
      }
      if (keepGps) {
        for (String k :
            new String[] {
              "GPSLatitude",
              "GPSLatitudeRef",
              "GPSLongitude",
              "GPSLongitudeRef",
              "GPSAltitude",
              "GPSAltitudeRef",
              "GPSTimeStamp",
              "GPSDateStamp",
              "GPSImgDirection",
              "GPSImgDirectionRef"
            }) {
          String value = original.getAttribute(k);
          if (value != null) tags.setAttribute(k, value);
        }
      }
      // ImageDecoder applied the source orientation before the user rotated or cropped.
      tags.setAttribute(ExifInterface.TAG_ORIENTATION, "1");
      tags.setAttribute(ExifInterface.TAG_SOFTWARE, "GPS Camera 1.3");
      tags.saveAttributes();
    }
  }

  Store.Result export(Context app, Album.Item source) throws IOException {
    long now = System.currentTimeMillis();
    Store.Item item =
        new Store.Item(
            app, false, "EDIT_" + Store.base(now) + ".jpg", source.time > 0 ? source.time : now);
    boolean published = false;
    try {
      boolean[] reduced = {false};
      long heap = Runtime.getRuntime().maxMemory();
      long budget =
          Math.max(
              2000000,
              Math.min(
                  65000000, (long) (heap * .60 / (4 * (1 + (right - left) * (bottom - top))))));
      for (int attempt = 0; attempt < 3; attempt++) {
        Bitmap input = null, output = null;
        try {
          input = read(item.resolver, source.uri, Integer.MAX_VALUE, budget, reduced);
          int w = Math.max(1, Math.round((right - left) * width(input)));
          int h = Math.max(1, Math.round((bottom - top) * height(input)));
          output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
          Canvas canvas = new Canvas(output);
          canvas.drawColor(Color.WHITE);
          Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
          p.setColorFilter(filter());
          draw(canvas, input, new RectF(0, 0, w, h), false, p);
          input.recycle();
          input = null;
          try (OutputStream stream = item.resolver.openOutputStream(item.uri, "wt")) {
            if (stream == null || !output.compress(Bitmap.CompressFormat.JPEG, 97, stream))
              throw new IOException("Cannot write JPEG");
          }
          break;
        } catch (OutOfMemoryError unavailable) {
          if (attempt == 2) throw unavailable;
          budget /= 2;
          reduced[0] = true;
        } finally {
          if (input != null) input.recycle();
          if (output != null) output.recycle();
        }
      }
      writeTags(item.resolver, source.uri, item.uri);
      item.finish();
      published = true;
      Store.Result result = new Store.Result();
      result.uri = item.uri;
      result.message = reduced[0] ? "Copy saved at reduced resolution" : "Copy saved";
      return result;
    } finally {
      if (!published) item.discard();
    }
  }
}
