package in.mohan.gpscamera;

/** Web Mercator, with a wrap at the date line. A world is 256 * 2^zoom pixels across. */
final class MapMath {
  static final double LIMIT = 85.0511287798066;

  static double world(int zoom) {
    return 256.0 * (1 << zoom);
  }

  static double x(double lon, int zoom) {
    return (lon + 180) / 360 * world(zoom);
  }

  static double y(double lat, int zoom) {
    double r = Math.toRadians(Math.max(-LIMIT, Math.min(LIMIT, lat)));
    return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * world(zoom);
  }

  static double nearby(double x, double anchor, int zoom) {
    double width = world(zoom);
    return x + Math.rint((anchor - x) / width) * width;
  }

  static double metres(double latitude, int zoom) {
    return 40075016.68557849 * Math.cos(Math.toRadians(latitude)) / world(zoom);
  }

  static int zoom(int target, boolean satellite, double latitude, float accuracy) {
    int z = Math.min(satellite ? 14 : 18, Math.max(12, target));
    // Keep the accuracy circle in the viewport even for a weak fix.
    while (z > 4 && accuracy > 90 * metres(latitude, z)) z--;
    return z;
  }

  /** Full 10-character Open Location Code from five base-20 pairs, computed offline. */
  static String code(double latitude, double longitude) {
    String alphabet = "23456789CFGHJMPQRVWX";
    if (!Double.isFinite(latitude) || !Double.isFinite(longitude)) return "";
    latitude = Math.max(-90, Math.min(90, latitude));
    longitude = longitude % 360;
    if (longitude < -180) longitude += 360;
    if (longitude >= 180) longitude -= 360;
    int lat = (int) Math.floor((latitude + 90) * 8000 + 1e-8);
    int lon = (int) Math.floor((longitude + 180) * 8000 + 1e-8);
    lat = Math.min(180 * 8000 - 1, lat);
    lon %= 360 * 8000;
    StringBuilder result = new StringBuilder(11);
    for (int factor = 160000; factor >= 1; factor /= 20) {
      if (factor == 1) result.append('+');
      result.append(alphabet.charAt(lat / factor % 20)).append(alphabet.charAt(lon / factor % 20));
    }
    return result.toString();
  }
}
