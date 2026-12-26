package in.mohan.gpscamera;

import java.nio.file.*;
import java.util.*;

public final class MapCheck {
  static void near(double actual, double expected, double margin) {
    if (Math.abs(actual - expected) > margin) throw new AssertionError(actual + " != " + expected);
  }

  public static void main(String[] args) throws Exception {
    int count = 0;
    if (args.length != 0)
      for (String ln : Files.readAllLines(Paths.get(args[0]))) {
        if (ln.startsWith("#") || ln.trim().isEmpty()) continue;
        String[] r = ln.split(",");
        if (!"10".equals(r[4])) continue;
        String code = MapMath.code(Double.parseDouble(r[0]), Double.parseDouble(r[1]));
        if (!code.equals(r[5])) throw new AssertionError(ln + " got " + code);
        count++;
      }
    if (!"8FVC2222+22".equals(MapMath.code(47.0000625, 8.0000625))) throw new AssertionError();
    Random rand = new Random(3454);
    int tested = 0;
    for (int z = 4; z <= 18; z++) {
      double circle = MapMath.world(z);
      near(MapMath.x(0, z), circle * .5, 1e-7);
      near(MapMath.y(0, z), circle * .5, 1e-7);
      near(MapMath.nearby(circle - 3, 3, z), -3, 1e-8);
      near(MapMath.nearby(3, circle - 3, z), circle + 3, 1e-8);
      for (int i = 0; i < 200; i++) {
        double lat = rand.nextDouble() * 170 - 85, lon = rand.nextDouble() * 360 - 180;
        double u = MapMath.x(lon, z) / circle, v = MapMath.y(lat, z) / circle;
        near(u * 360 - 180, lon, 1e-9);
        near(Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * v)))), lat, 1e-9);
        int adaptive = MapMath.zoom(18, false, lat, 250);
        if (250 / MapMath.metres(lat, adaptive) > 90) throw new AssertionError();
        tested++;
      }
    }
    System.out.println("PASS " + tested + " coordinate round trips and " + count + " OLC vectors");
    System.out.println("Jaipur test location " + MapMath.code(26.923936, 75.82669));
  }
}
