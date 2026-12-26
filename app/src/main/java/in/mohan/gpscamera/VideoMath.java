package in.mohan.gpscamera;

import java.util.Locale;

/** Units at the player boundary are milliseconds. The camera and EGL use nanoseconds. */
final class VideoMath {
  static final int MAX_MS = 24 * 60 * 60 * 1000;

  static int duration(long ms) {
    return ms > 0 && ms <= MAX_MS ? (int) ms : 0;
  }

  static int position(int reported, int total, long fallback) {
    int limit = total > 0 ? total : MAX_MS;
    long value = reported < 0 || reported > limit + 500 ? fallback : reported;
    return (int) Math.max(0, Math.min(limit, value));
  }

  static String time(int ms) {
    int s = duration(ms) / 1000;
    return s >= 3600
        ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
  }

  // Full sensor coordinates, before applying the MP4 orientation hint.
  static float[] crop(int inputW, int inputH, int outputW, int outputH) {
    double factor = (double) outputW * inputH / ((double) inputW * outputH);
    float x = (float) ((1.0 - Math.min(1.0, factor)) / 2);
    float y = (float) ((1.0 - Math.min(1.0, 1.0 / factor)) / 2);
    return new float[] {x, y, 1 - x, y, x, 1 - y, 1 - x, 1 - y};
  }

  static int[] fit(int boxW, int boxH, int videoW, int videoH) {
    if (boxW < 1 || boxH < 1 || videoW < 1 || videoH < 1) return new int[] {boxW, boxH};
    double scale = Math.min(boxW / (double) videoW, boxH / (double) videoH);
    return new int[] {
      Math.max(1, (int) Math.round(videoW * scale)), Math.max(1, (int) Math.round(videoH * scale))
    };
  }

  // Camera timestamps can include deep sleep or use a device-specific epoch. Keep the
  // frame intervals but anchor the stream to the recorder's monotonic clock.
  static final class FrameClock {
    private long firstSource, firstHost, lastSource, lastOutput;
    private boolean started;

    long map(long source, long now) {
      if (started && source > 0 && source == lastSource) return -1;
      long mapped = firstHost + (source - firstSource);
      if (!started
          || source <= 0
          || source < lastSource
          || lastSource <= 0
          || mapped < now - 500_000_000L
          || mapped > now + 500_000_000L) {
        firstSource = source;
        firstHost = mapped = now;
      }
      lastSource = source;
      started = true;
      return lastOutput = Math.max(lastOutput + 1000L, mapped);
    }
  }
}
