package in.mohan.gpscamera;

import static android.hardware.camera2.CameraCharacteristics.*;

import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.Build;
import android.util.*;
import java.util.*;

final class Lens {
  final String id;
  final CameraCharacteristics cc;
  final boolean front, flash, manual, ois, eis, evLock, wbLock;
  final int rotation;
  final Rect active;
  final Range<Integer> ev, iso;
  final Range<Long> shutter;
  final float step, focus, minZoom, maxZoom, mm;
  final Size[] previews;
  final ArrayList<Size> photos = new ArrayList<>();
  final ArrayList<Movie> formats = new ArrayList<>();
  final int[] awb, af, scene;
  final int maxAF, maxAE;
  final StreamConfigurationMap config;

  static boolean has(int[] a, int n) {
    if (a != null) for (int i : a) if (i == n) return true;
    return false;
  }

  static long area(Size s) {
    return (long) s.getWidth() * s.getHeight();
  }

  static float aspect(Size s) {
    return (float) s.getWidth() / s.getHeight();
  }

  static String quality(Size size) {
    int w = size.getWidth(), h = size.getHeight();
    if (w == 7680 && h == 4320) return "8K";
    if (w == 3840 && h == 2160) return "4K";
    if (w == 1920 && h == 1080) return "1080p";
    if (w == 1280 && h == 720) return "720p";
    return w + "×" + h;
  }

  static String mp(Size size) {
    return String.format(Locale.US, area(size) > 2000000 ? "%.0f MP" : "%.1f MP", area(size) / 1e6);
  }

  static class Movie {
    Size size;
    int fps, codec;
    Range<Integer> range;

    Movie(Size s, int n, Range<Integer> r, int c) {
      size = s;
      fps = n;
      range = r;
      codec = c;
    }

    String key() {
      return size.toString() + "@" + fps;
    }

    String label() {
      return quality(size) + "  ·  " + fps + " fps";
    }

    String compact() {
      return (size.getWidth() == 1920 ? "FHD" : size.getWidth() == 1280 ? "HD" : quality(size))
          + " "
          + fps;
    }
  }

  static class Encoder {
    final MediaCodecInfo.VideoCapabilities caps;
    final int codec;

    Encoder(MediaCodecInfo.CodecCapabilities cap, int id) {
      caps = cap.getVideoCapabilities();
      codec = id;
    }
  }

  private static final List<Encoder> encoders = new ArrayList<>();

  private static synchronized void codecs() {
    if (!encoders.isEmpty()) return;
    for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
      if (!info.isEncoder()) continue;
      for (String type : info.getSupportedTypes()) {
        int codec =
            type.equals("video/avc")
                ? MediaRecorder.VideoEncoder.H264
                : type.equals("video/hevc") ? MediaRecorder.VideoEncoder.HEVC : 0;
        if (codec == 0) continue;
        try {
          MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
          if (has(caps.colorFormats, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface))
            encoders.add(new Encoder(caps, codec));
        } catch (Exception ignored) {
        }
      }
    }
    encoders.sort((a, b) -> Integer.compare(a.codec, b.codec));
  }

  static int encoder(int w, int h, int fps) {
    for (Encoder e : encoders)
      try {
        if (e.caps.areSizeAndRateSupported(w, h, fps)) return e.codec;
      } catch (Exception ignored) {
      }
    return 0;
  }

  Lens(CameraManager m, String ident) throws CameraAccessException {
    id = ident;
    cc = m.getCameraCharacteristics(id);
    config = cc.get(SCALER_STREAM_CONFIGURATION_MAP);
    if (config == null) throw new IllegalArgumentException();
    front = get(LENS_FACING, LENS_FACING_BACK) == LENS_FACING_FRONT;
    flash = get(FLASH_INFO_AVAILABLE, false);
    rotation = get(SENSOR_ORIENTATION, 90);
    ois = has(cc.get(LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION), 1);
    eis = has(cc.get(CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES), 1);
    evLock = get(CONTROL_AE_LOCK_AVAILABLE, false);
    wbLock = get(CONTROL_AWB_LOCK_AVAILABLE, false);
    active = cc.get(SENSOR_INFO_ACTIVE_ARRAY_SIZE);
    ev = get(CONTROL_AE_COMPENSATION_RANGE, new Range<>(0, 0));
    iso = cc.get(SENSOR_INFO_SENSITIVITY_RANGE);
    shutter = cc.get(SENSOR_INFO_EXPOSURE_TIME_RANGE);
    manual =
        iso != null
            && shutter != null
            && has(
                cc.get(REQUEST_AVAILABLE_CAPABILITIES),
                REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR);
    step = get(CONTROL_AE_COMPENSATION_STEP, new Rational(1, 3)).floatValue();
    awb = cc.get(CONTROL_AWB_AVAILABLE_MODES);
    af = cc.get(CONTROL_AF_AVAILABLE_MODES);
    scene = cc.get(CONTROL_AVAILABLE_SCENE_MODES);
    maxAF = get(CONTROL_MAX_REGIONS_AF, 0);
    maxAE = get(CONTROL_MAX_REGIONS_AE, 0);
    focus = has(af, 0) ? get(LENS_INFO_MINIMUM_FOCUS_DISTANCE, 0f) : 0;
    float[] focal = cc.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
    mm = focal != null && focal.length > 0 ? focal[0] : 0;
    Range<Float> zoom = Build.VERSION.SDK_INT >= 30 ? cc.get(CONTROL_ZOOM_RATIO_RANGE) : null;
    minZoom = zoom != null ? zoom.getLower() : 1;
    maxZoom = zoom != null ? zoom.getUpper() : get(SCALER_AVAILABLE_MAX_DIGITAL_ZOOM, 1f);
    previews = config.getOutputSizes(SurfaceTexture.class);
    Size[] pics = config.getOutputSizes(ImageFormat.JPEG);
    if (pics == null || previews == null || previews.length == 0)
      throw new IllegalArgumentException();
    for (Size s : pics) if (s.getWidth() >= s.getHeight()) photos.add(s);
    Size[] big = config.getHighResolutionOutputSizes(ImageFormat.JPEG);
    if (big != null) for (Size s : big) if (!photos.contains(s)) photos.add(s);
    photos.sort((a, b) -> Long.compare(area(b), area(a)));
    if (photos.isEmpty()) throw new IllegalArgumentException();
    codecs();
    Size[] sizes = config.getOutputSizes(MediaRecorder.class);
    if (sizes == null) return;
    Arrays.sort(sizes, (a, b) -> Long.compare(area(b), area(a)));
    for (Size s : sizes) {
      int w = s.getWidth(), h = s.getHeight();
      if (w < h || w < 640) continue;
      if ((Math.abs(aspect(s) - 16f / 9f) > .02 || h < 720)
          && !(w == 640 && h == 480)
          && !formats.isEmpty()) continue;
      if (h >= 720 && h < 2160 && h != 720 && h != 1080 && h != 1440 && !formats.isEmpty())
        continue;
      long t = 0;
      try {
        t = config.getOutputMinFrameDuration(MediaRecorder.class, s);
      } catch (Exception ignored) {
      }
      for (int fps : new int[] {30, 60, 24, 25, 50, 90, 120, 240, 15}) {
        if (t > 0 && 1e9 / t < fps * .975) continue;
        Range<Integer> range = select(fps);
        if (range == null) continue;
        int codec = encoder(w, h, fps);
        if (codec == 0) continue;
        formats.add(new Movie(s, fps, range, codec));
      }
    }
  }

  <T> T get(CameraCharacteristics.Key<T> k, T fallback) {
    T v = cc.get(k);
    return v == null ? fallback : v;
  }

  Range<Integer> select(int n) {
    Range<Integer>[] all = cc.get(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
    Range<Integer> best = null;
    if (all != null)
      for (Range<Integer> r : all) {
        if (r.getUpper() != n) continue;
        if (best == null || r.getLower() > best.getLower()) best = r;
      }
    return best;
  }

  Size picture(String key) {
    for (Size s : photos) if (key.equals(s.toString())) return s;
    // Default to the largest regular capture that is practical for the current heap.
    for (Size s : photos)
      if (area(s) <= Math.min(26000000L, Runtime.getRuntime().maxMemory() / 11)) return s;
    return photos.get(0);
  }

  Movie movie(String key) {
    if (formats.isEmpty()) return null;
    for (Movie f : formats) if (key.equals(f.key())) return f;
    for (Movie f : formats) if (f.size.getWidth() == 1920 && f.fps == 30) return f;
    for (Movie f : formats) if (f.size.getWidth() <= 1920 && f.fps == 30) return f;
    return formats.get(0);
  }

  Size preview(Size out, int fps) {
    Size choice = previews[0];
    double best = Double.MAX_VALUE;
    for (Size s : previews) {
      long ns = 0;
      try {
        ns = config.getOutputMinFrameDuration(SurfaceTexture.class, s);
      } catch (Exception ignored) {
      }
      double score =
          Math.abs(aspect(s) - aspect(out)) * 4000
              + Math.abs(s.getWidth() - Math.min(1440, out.getWidth())) * .1;
      if (s.getWidth() > 1920 || s.getHeight() > 1080) score += 1500;
      if (ns > 0 && 1e9 / ns < fps * .975) score += 6000;
      if (score < best) {
        best = score;
        choice = s;
      }
    }
    return choice;
  }

  String description() {
    return (front ? "Front" : "Rear")
        + "  ·  "
        + String.format(Locale.US, "%.1f mm", mm)
        + "  ·  "
        + mp(photos.get(0));
  }
}
