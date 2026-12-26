package in.mohan.gpscamera;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Size;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

final class Album {
  private final MainActivity a;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private int generation;
  private Uri recent;

  static final class Item {
    final Uri uri;
    final boolean video;
    final long time, added;
    final String name;
    final boolean imported;

    Item(Uri uri, boolean video, long time, long added, String name, boolean imported) {
      this.uri = uri;
      this.video = video;
      this.time = time;
      this.added = added;
      this.name = name;
      this.imported = imported;
    }

    boolean edited() {
      return name.startsWith("EDIT_");
    }
  }

  Album(MainActivity context) {
    a = context;
  }

  void release() {
    generation++;
    io.shutdownNow();
    main.removeCallbacksAndMessages(null);
  }

  static ArrayList<Item> items(ContentResolver resolver, boolean one) {
    ArrayList<Item> list = new ArrayList<>();
    boolean unreadable = false;
    for (boolean video : new boolean[] {false, true}) {
      Uri root =
          video
              ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
              : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
      try (Cursor c =
          resolver.query(
              root,
              new String[] {"_id", "datetaken", "date_added", "_display_name"},
              "(relative_path=? OR relative_path=?) AND is_pending=0",
              new String[] {"DCIM/GPS Camera/", "DCIM/GPS Camera"},
              "date_added DESC, _id DESC")) {
        if (c == null) {
          unreadable = true;
          continue;
        }
        while (c.moveToNext()) {
          long time = c.getLong(1), added = c.getLong(2) * 1000;
          list.add(
              new Item(
                  ContentUris.withAppendedId(root, c.getLong(0)),
                  video,
                  time > 0 ? time : added,
                  added,
                  c.isNull(3) ? "" : c.getString(3),
                  false));
          if (one) break;
        }
      } catch (RuntimeException e) {
        unreadable = true;
      }
    }
    if (unreadable && list.isEmpty()) throw new IllegalStateException("Gallery unavailable");
    list.sort(
        (l, r) -> {
          int order = Long.compare(r.added, l.added);
          return order == 0
              ? Long.compare(ContentUris.parseId(r.uri), ContentUris.parseId(l.uri))
              : order;
        });
    return list;
  }

  void latest(ImageView thumb, View fallback) {
    update(null, thumb, fallback);
  }

  void update(Uri requested, ImageView thumb, View fallback) {
    int seq = ++generation;
    io.execute(
        () -> {
          Uri uri = requested;
          if (uri == null)
            try {
              List<Item> list = items(a.getContentResolver(), true);
              if (!list.isEmpty()) uri = list.get(0).uri;
            } catch (Exception ignored) {
            }
          final Uri source = uri;
          Bitmap b = null;
          if (source != null)
            try {
              b = a.getContentResolver().loadThumbnail(source, new Size(224, 224), null);
            } catch (Exception | OutOfMemoryError ignored) {
            }
          final Bitmap image = b;
          main.post(
              () -> {
                if (a.isDestroyed() || seq != generation) return;
                recent = source;
                if (image == null) thumb.setImageDrawable(null);
                else thumb.setImageBitmap(image);
                thumb.setVisibility(a.busy() || image == null ? View.GONE : View.VISIBLE);
                fallback.setVisibility(a.busy() || image != null ? View.GONE : View.VISIBLE);
                if (image != null) {
                  thumb.setScaleX(.85f);
                  thumb.setScaleY(.85f);
                  thumb.animate().scaleX(1).scaleY(1).setDuration(160).start();
                }
              });
        });
  }

  void show() {
    open(null);
  }

  void preview() {
    open(recent);
  }

  private void open(Uri target) {
    if (a.busy() || !a.foreground || a.isFinishing()) return;
    Intent request = new Intent(a, GalleryActivity.class);
    if (target != null) request.putExtra("preview", target.toString());
    a.startActivity(request);
  }

  void map(double lat, double lon) {
    map(a, lat, lon);
  }

  static void map(Activity a, double lat, double lon) {
    String p = String.format(Locale.US, "%.6f,%.6f", lat, lon);
    try {
      a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + p + "?q=" + p)));
    } catch (Exception ignored) {
      try {
        a.startActivity(
            new Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=" + p)));
      } catch (Exception noViewer) {
        Toast.makeText(a, "No map app available", Toast.LENGTH_SHORT).show();
      }
    }
  }
}
