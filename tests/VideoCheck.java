package in.mohan.gpscamera;

import java.util.Arrays;

public final class VideoCheck {
  private static void check(boolean ok) {
    if (!ok) throw new AssertionError();
  }

  public static void main(String[] args) {
    check(VideoMath.duration(3579L * 60_000 + 8000) == 0);
    check(VideoMath.position(6454 * 60_000, 7500, 1200) == 1200);
    check(VideoMath.position(-1, 5700, 6100) == 5700);
    check(VideoMath.position(3599, 3500, 2100) == 3500);
    check(VideoMath.duration(Long.MAX_VALUE) == 0);
    check(VideoMath.time(3753000).equals("1:02:33"));
    check(VideoMath.time(7599).equals("0:07"));
    check(VideoMath.time(0).equals("0:00"));
    check(Arrays.equals(VideoMath.fit(1920, 1080, 1080, 1920), new int[] {608, 1080}));
    check(Arrays.equals(VideoMath.fit(1080, 1920, 1920, 1080), new int[] {1080, 608}));
    VideoMath.FrameClock clock = new VideoMath.FrameClock();
    long source = 387240000000000L;
    long now = 92000000000L;
    check(clock.map(source, now) == now);
    check(clock.map(source, now + 300000L) == -1);
    check(clock.map(source + 16666667L, now + 18500000L) == now + 16666667L);
    check(clock.map(1000000L, now + 34000000L) == now + 34000000L);
    check(clock.map(Long.MAX_VALUE, now + 53000000L) == now + 53000000L);
    check(clock.map(0L, now + 65000000L) == now + 65000000L);
    int[][] sizes = {
      {3840, 2160},
      {1920, 1080},
      {1080, 1920},
      {1080, 1080},
      {1440, 1080},
      {640, 480},
      {720, 1520},
      {1280, 576},
      {720, 1280}
    };
    for (int[] in : sizes)
      for (int[] out : sizes) {
        float[] uv = VideoMath.crop(in[0], in[1], out[0], out[1]);
        check(uv[0] == 0 || uv[1] == 0);
        for (float n : uv) check(n >= 0 && n <= 1);
        double ratio = (uv[2] - uv[0]) * in[0] / ((uv[5] - uv[1]) * in[1]);
        check(Math.abs(ratio - (double) out[0] / out[1]) < .00001);
        int[] fit = VideoMath.fit(out[0], out[1], in[0], in[1]);
        check(fit[0] <= out[0] && fit[1] <= out[1] && (fit[0] == out[0] || fit[1] == out[1]));
      }
    System.out.println("PASS timeline, timestamps, rotation and 81 crop/display combinations");
  }
}
