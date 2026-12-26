package in.mohan.gpscamera;

import static in.mohan.gpscamera.Design.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.*;
import android.view.*;
import android.widget.*;
import in.mohan.gpscamera.Album.Item;
import in.mohan.gpscamera.Design.Icon;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Private activity. Camera and GPS stop while the gallery, editor or playback is visible. */
public final class GalleryActivity extends Activity {
  final Handler ui = new Handler(Looper.getMainLooper());
  private final ExecutorService files = Executors.newSingleThreadExecutor();
  private final ThreadPoolExecutor thumbnails =
      new ThreadPoolExecutor(2, 2, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
  private final LruCache<Uri, Bitmap> small =
      new LruCache<Uri, Bitmap>(14 * 1024) {
        protected int sizeOf(Uri key, Bitmap bitmap) {
          return Math.max(1, bitmap.getAllocationByteCount() / 1024);
        }
      };
  private ContentResolver resolver;
  FrameLayout root;
  final ArrayList<Item> all = new ArrayList<>(), visible = new ArrayList<>();
  private volatile int viewId;
  private int filter, gridPosition, gridOffset;
  private boolean fromGrid, active;
  private String requested;
  private PhotoEdits restored;
  private int editPage;
  private Item imported;
  Item current;
  private Bitmap photo;
  private Metadata details;
  private MoviePlayer player;
  PhotoEditor editor;
  PhotoCanvas preview;
  GridView grid;
  LinearLayout header, footer;
  private boolean moreVisible = true;
  private static final int PICK = 202;

  private int d(int n) {
    return Design.dp(this, n);
  }

  private boolean alive(int id) {
    return id == viewId && !isFinishing() && !isDestroyed();
  }

  private void notice(String text) {
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
  }

  @Override
  public void onCreate(Bundle saved) {
    super.onCreate(saved);
    resolver = getContentResolver();
    root = new FrameLayout(this);
    root.setBackgroundColor(Color.BLACK);
    Window window = getWindow();
    window.setStatusBarColor(Color.BLACK);
    window.setNavigationBarColor(Color.BLACK);
    if (Build.VERSION.SDK_INT >= 30) {
      window.setDecorFitsSystemWindows(false);
    } else
      window
          .getDecorView()
          .setSystemUiVisibility(
              View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                  | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                  | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          // Keep the same safe margins through immersive camera -> gallery animations.
          Insets safe;
          if (Build.VERSION.SDK_INT >= 30) {
            safe =
                insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          } else {
            DisplayCutout cut = insets.getDisplayCutout();
            safe =
                Insets.of(
                    Math.max(insets.getStableInsetLeft(), cut == null ? 0 : cut.getSafeInsetLeft()),
                    Math.max(insets.getStableInsetTop(), cut == null ? 0 : cut.getSafeInsetTop()),
                    Math.max(
                        insets.getStableInsetRight(), cut == null ? 0 : cut.getSafeInsetRight()),
                    Math.max(
                        insets.getStableInsetBottom(), cut == null ? 0 : cut.getSafeInsetBottom()));
          }
          Insets gestures = insets.getMandatorySystemGestureInsets();
          int top = Math.max(safe.top, insets.getSystemWindowInsetTop());
          int bottom =
              Math.max(Math.max(safe.bottom, gestures.bottom), insets.getSystemWindowInsetBottom());
          v.setPadding(safe.left, top, safe.right, bottom);
          return insets;
        });
    setContentView(root);
    // Android 11 needs the decor view to exist before requesting its controller.
    if (Build.VERSION.SDK_INT >= 30) {
      WindowInsetsController bars = window.getInsetsController();
      if (bars != null) {
        bars.setSystemBarsAppearance(
            0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        bars.show(WindowInsets.Type.systemBars());
      }
    }
    root.requestApplyInsets();
    if (Build.VERSION.SDK_INT >= 33)
      getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(
              android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
    if (saved != null) {
      requested = saved.getString("selected");
      filter = saved.getInt("filter");
      fromGrid = saved.getBoolean("grid");
      gridPosition = saved.getInt("position");
      gridOffset = saved.getInt("offset");
      restored = (PhotoEdits) saved.getSerializable("edit");
      editPage = saved.getInt("page");
      String uri = saved.getString("imported");
      if (uri != null) imported = new Item(Uri.parse(uri), false, 0, 0, "Selected photo", true);
    } else requested = getIntent().getStringExtra("preview");
    TextView opening = label(this, "Opening…", 15, MUTED, false);
    root.addView(opening, -1, -1);
    readLibrary(requested, true);
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    rememberPosition();
    out.putString("selected", current == null ? requested : current.uri.toString());
    out.putBoolean("grid", fromGrid);
    out.putInt("filter", filter);
    out.putInt("position", gridPosition);
    out.putInt("offset", gridOffset);
    if (editor != null) {
      out.putSerializable("edit", editor.state);
      out.putInt("page", editor.page);
    }
    if (imported != null) out.putString("imported", imported.uri.toString());
  }

  @Override
  protected void onResume() {
    super.onResume();
    active = true;
  }

  @Override
  protected void onPause() {
    active = false;
    if (player != null) player.pause();
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    viewId++;
    releasePlayer();
    ui.removeCallbacksAndMessages(null);
    small.evictAll();
    thumbnails.shutdownNow();
    files.shutdown();
    super.onDestroy();
  }

  @Override
  public void onBackPressed() {
    goBack();
  }

  private void goBack() {
    if (editor != null) {
      editor.cancel();
      return;
    }
    if (current != null && !moreVisible) {
      chrome(true);
      return;
    }
    if (current != null && fromGrid) {
      gallery();
      return;
    }
    finish();
  }

  private void rememberPosition() {
    if (grid != null) {
      gridPosition = grid.getFirstVisiblePosition();
      gridOffset = grid.getChildCount() > 0 ? grid.getChildAt(0).getTop() : 0;
    }
  }

  private void releasePlayer() {
    if (player != null) {
      player.close();
      player = null;
    }
  }

  private void clear() {
    rememberPosition();
    releasePlayer();
    viewId++;
    thumbnails.getQueue().clear();
    root.removeAllViews();
    preview = null;
    grid = null;
    header = footer = null;
    editor = null;
    moreVisible = true;
  }

  private LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER);
    return l;
  }

  private void weight(LinearLayout r, View v) {
    r.addView(v, new LinearLayout.LayoutParams(0, -1, 1));
  }

  private Icon icon(String name, String label, Runnable fn) {
    Icon i = new Icon(this, name, label);
    click(i, fn);
    return i;
  }

  LinearLayout tool(String name, String labelText, Runnable fn) {
    LinearLayout choice = column();
    choice.setGravity(Gravity.CENTER);
    Icon ic = new Icon(this, name, labelText);
    ic.size = 22;
    ic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    choice.addView(ic, d(36), d(30));
    TextView text = label(this, labelText, 12, WHITE, true);
    text.setSingleLine(true);
    choice.addView(text, -1, d(20));
    choice.setContentDescription(labelText);
    click(choice, fn);
    return choice;
  }

  private String date(Item item, String pattern) {
    return item.time == 0
        ? ""
        : new SimpleDateFormat(pattern, Locale.getDefault()).format(new Date(item.time));
  }

  private void readLibrary(String target, boolean first) {
    int id = viewId;
    files.execute(
        () -> {
          List<Item> rows;
          try {
            rows = Album.items(resolver, false);
          } catch (Exception e) {
            ui.post(
                () -> {
                  if (alive(id)) {
                    requested = null;
                    gallery();
                    notice("Couldn’t load gallery. Reopen to retry.");
                  }
                });
            return;
          }
          ui.post(
              () -> {
                if (!alive(id)) return;
                requested = null;
                all.clear();
                all.addAll(rows);
                applyFilter();
                if (target != null) {
                  if (imported != null && imported.uri.toString().equals(target)) {
                    viewer(imported, 0);
                    return;
                  }
                  for (Item i : visible)
                    if (target.equals(i.uri.toString())) {
                      viewer(i, 0);
                      return;
                    }
                  if (first && !visible.isEmpty()) {
                    viewer(visible.get(0), 0);
                    return;
                  }
                }
                gallery();
              });
        });
  }

  private void applyFilter() {
    visible.clear();
    for (Item item : all)
      if (filter == 0
          || filter == 1 && !item.video
          || filter == 2 && item.video
          || filter == 3 && item.edited()) visible.add(item);
  }

  private void gallery() {
    clear();
    current = null;
    details = null;
    photo = null;
    fromGrid = false;
    LinearLayout body = column();
    root.addView(body, -1, -1);
    LinearLayout head = row();
    head.setPadding(d(6), 0, d(8), 0);
    head.addView(icon("back", "Back to camera", this::finish), d(48), d(48));
    TextView title = label(this, "GPS Camera", 20, WHITE, true);
    title.setGravity(Gravity.CENTER_VERTICAL);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    title.setPadding(d(5), 0, 0, 0);
    weight(head, title);
    TextView add = label(this, "Open photo", 14, GOLD, true);
    add.setPadding(d(10), 0, d(10), 0);
    click(add, this::openPhoto);
    head.addView(add, -2, d(48));
    body.addView(head, -1, d(58));
    if (!all.isEmpty()) {
      LinearLayout tabs = row();
      tabs.setPadding(d(10), d(3), d(10), d(11));
      for (int i = 0; i < 4; i++) {
        int n = i;
        TextView tag =
            label(
                this,
                new String[] {"All", "Photos", "Videos", "Edits"}[i],
                13,
                i == filter ? GOLD : MUTED,
                true);
        if (i == filter) tag.setBackground(round(0xff28292c, d(23)));
        click(
            tag,
            () -> {
              if (filter == n) return;
              filter = n;
              grid = null;
              gridPosition = gridOffset = 0;
              applyFilter();
              gallery();
            });
        weight(tabs, tag);
      }
      body.addView(tabs, -1, d(50));
    }
    if (visible.isEmpty()) {
      LinearLayout empty = column();
      empty.setGravity(Gravity.CENTER);
      empty.setPadding(d(28), 0, d(28), d(42));
      Icon art = new Icon(this, filter == 3 ? "edit" : "album", "Gallery");
      art.size = 38;
      art.color = GOLD;
      art.setBackground(round(0xff202124, d(38)));
      empty.addView(art, d(72), d(72));
      empty.addView(
          label(
              this,
              new String[] {"No captures yet", "No photos yet", "No videos yet", "No edits yet"}
                  [filter],
              20,
              WHITE,
              true),
          -1,
          d(54));
      TextView copy =
          label(
              this,
              filter == 3
                  ? "Open a photo, tap Edit and save a copy."
                  : "Your captures will appear here.",
              14,
              MUTED,
              false);
      copy.setLineSpacing(0, 1.2f);
      empty.addView(copy, -1, -2);
      TextView back = label(this, "Back to camera", 14, Color.BLACK, true);
      back.setPadding(d(19), 0, d(19), 0);
      back.setBackground(round(GOLD, d(22)));
      click(back, this::finish);
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, d(43));
      p.topMargin = d(26);
      empty.addView(back, p);
      body.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
      return;
    }
    grid = new GridView(this);
    grid.setNumColumns(3);
    grid.setVerticalSpacing(d(2));
    grid.setHorizontalSpacing(d(2));
    grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
    grid.setVerticalScrollBarEnabled(false);
    body.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
    grid.setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return visible.size();
          }

          public Item getItem(int pos) {
            return visible.get(pos);
          }

          public long getItemId(int pos) {
            return pos;
          }

          public View getView(int pos, View recycled, ViewGroup parent) {
            Item item = getItem(pos);
            FrameLayout cell = (FrameLayout) recycled;
            if (cell == null) {
              cell =
                  new FrameLayout(GalleryActivity.this) {
                    @Override
                    protected void onMeasure(int w, int h) {
                      super.onMeasure(
                          w,
                          MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w), MeasureSpec.EXACTLY));
                    }
                  };
              cell.setBackgroundColor(PANEL);
              ImageView pic = new ImageView(GalleryActivity.this);
              pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
              cell.addView(pic, -1, -1);
              Icon mark = new Icon(GalleryActivity.this, "play", "");
              mark.size = 15;
              mark.setBackground(round(0xb0000000, d(20)));
              FrameLayout.LayoutParams p =
                  new FrameLayout.LayoutParams(d(28), d(28), Gravity.RIGHT | Gravity.BOTTOM);
              p.setMargins(0, 0, d(6), d(6));
              cell.addView(mark, p);
            }
            cell.setContentDescription(
                (item.video ? "Video " : item.edited() ? "Edited photo " : "Photo ")
                    + date(item, "d MMM yyyy, HH:mm"));
            loadThumbnail((ImageView) cell.getChildAt(0), item);
            Icon mark = (Icon) cell.getChildAt(1);
            mark.set(item.video ? "play" : "edit", WHITE);
            mark.setVisibility(item.video || item.edited() ? View.VISIBLE : View.GONE);
            return cell;
          }
        });
    grid.setOnItemClickListener(
        (p, v, i, id) -> {
          fromGrid = true;
          viewer(visible.get(i), 0);
        });
    grid.setOnItemLongClickListener((p, v, i, id) -> quickActions(visible.get(i)));
    if (gridPosition > 0 || gridOffset != 0)
      grid.setSelectionFromTop(Math.min(gridPosition, visible.size() - 1), gridOffset);
  }

  private boolean quickActions(Item item) {
    if (item.imported || editor != null) return false;
    if (player != null) player.pause();
    boolean inGrid = grid != null;
    Sheet sheet =
        new Sheet(
            this,
            item.video ? "Video actions" : "Photo actions",
            getSharedPreferences("gps-camera", MODE_PRIVATE));
    sheet.note(date(item, "d MMMM yyyy · HH:mm"));
    if (current != item || item.video)
      sheet.action(
          item.video ? "play" : "grid",
          item.video ? "Play" : "Preview",
          WHITE,
          () -> {
            if (inGrid) fromGrid = true;
            if (current != item) viewer(item, 0);
            if (item.video && player != null) player.toggle();
          });
    if (!item.video)
      sheet.action(
          "edit",
          "Edit",
          WHITE,
          () -> {
            if (inGrid) fromGrid = true;
            if (current == item && photo != null) beginEdit();
            else viewer(item, 0, true);
          });
    sheet.action("share", "Share", WHITE, () -> share(item));
    sheet.action(
        "info",
        "Details",
        WHITE,
        () -> {
          if (item == current && details != null) {
            info(item, details);
            return;
          }
          int token = viewId;
          files.execute(
              () -> {
                Metadata data = Metadata.read(resolver, item);
                ui.post(
                    () -> {
                      if (alive(token)) info(item, data);
                    });
              });
        });
    sheet.action("bin", "Delete", 0xffff6966, () -> remove(item));
    sheet.show();
    return true;
  }

  private void loadThumbnail(ImageView v, Item item) {
    if (item.uri.equals(v.getTag())) return;
    v.setTag(item.uri);
    Bitmap hit = small.get(item.uri);
    v.setImageBitmap(hit);
    if (hit != null || thumbnails.isShutdown()) return;
    int token = viewId;
    thumbnails.execute(
        () -> {
          try {
            Bitmap image = resolver.loadThumbnail(item.uri, new Size(352, 352), null);
            small.put(item.uri, image);
            ui.post(
                () -> {
                  if (alive(token) && item.uri.equals(v.getTag())) v.setImageBitmap(image);
                });
          } catch (Exception | OutOfMemoryError ignored) {
          }
        });
  }

  private void openPhoto() {
    // A system picker is requested only by this explicit import button.
    try {
      Intent choose =
          Build.VERSION.SDK_INT >= 33
              ? new Intent(MediaStore.ACTION_PICK_IMAGES)
              : new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
      choose.setType("image/*");
      choose.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      startActivityForResult(choose, PICK);
    } catch (ActivityNotFoundException ex) {
      notice("No photo picker is available");
    }
  }

  @Override
  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    if (code == PICK && result == RESULT_OK && data != null && data.getData() != null) {
      Uri u = data.getData();
      if (!"content".equals(u.getScheme())) return;
      imported = new Item(u, false, 0, 0, "Selected photo", true);
      fromGrid = true;
      viewer(imported, 0);
    }
  }

  private void chrome(boolean visible) {
    moreVisible = visible;
    if (header != null) header.setVisibility(visible ? View.VISIBLE : View.GONE);
    if (footer != null) footer.setVisibility(visible ? View.VISIBLE : View.GONE);
  }

  void viewer(Item item, int movement) {
    viewer(item, movement, false);
  }

  private void viewer(Item item, int movement, boolean editAfterLoad) {
    boolean same = current != null && current.uri.equals(item.uri);
    clear();
    current = item;
    if (!same) {
      photo = null;
      details = null;
    }
    int token = viewId;
    LinearLayout body = column();
    root.addView(body, -1, -1);
    header = row();
    header.setPadding(d(6), 0, d(6), 0);
    header.addView(
        icon("back", fromGrid ? "Back to gallery" : "Back to camera", this::goBack), d(48), d(48));
    LinearLayout titles = column();
    titles.setGravity(Gravity.CENTER);
    titles.addView(
        label(this, item.imported ? "Selected photo" : date(item, "d MMMM yyyy"), 16, WHITE, true),
        -1,
        d(23));
    if (!item.imported)
      titles.addView(
          label(
              this, date(item, "HH:mm") + (item.edited() ? "   ·   Edited" : ""), 12, MUTED, false),
          -1,
          d(19));
    weight(header, titles);
    header.addView(icon("grid", "Gallery", this::gallery), d(48), d(48));
    body.addView(header, -1, d(60));
    FrameLayout center = new FrameLayout(this);
    center.setBackgroundColor(Color.BLACK);
    body.addView(center, new LinearLayout.LayoutParams(-1, 0, 1));
    if (movement != 0) {
      center.setTranslationX(movement * d(34));
      center.setAlpha(.6f);
      center.animate().alpha(1).translationX(0).setDuration(175).start();
    }
    footer = column();
    body.addView(footer, -1, -2);
    if (!item.imported && visible.size() > 1) filmstrip(item);
    LinearLayout actions = row();
    actions.setPadding(d(10), d(6), d(10), d(10));
    footer.addView(actions, -1, d(82));
    if (!item.video) weight(actions, tool("edit", "Edit", this::beginEdit));
    if (!item.imported) weight(actions, tool("share", "Share", this::share));
    weight(actions, tool("info", "Details", this::info));
    if (!item.imported) weight(actions, tool("bin", "Delete", this::remove));
    if (item.video) {
      player = new MoviePlayer(item, center);
      if (details != null) player.metadata(details);
    } else if (photo != null) {
      showImage(center);
      if (editAfterLoad) {
        beginEdit();
        return;
      }
    } else {
      ImageView initial = new ImageView(this);
      initial.setScaleType(ImageView.ScaleType.FIT_CENTER);
      initial.setImageBitmap(small.get(item.uri));
      center.addView(initial, -1, -1);
      ProgressBar loading = new ProgressBar(this);
      center.addView(loading, new FrameLayout.LayoutParams(d(30), d(30), Gravity.CENTER));
    }
    if (details == null || !item.video && photo == null) {
      files.execute(
          () -> {
            if (token != viewId) return;
            Bitmap b = null;
            if (!item.video)
              try {
                b = PhotoEdits.preview(resolver, item.uri);
              } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
              }
            final Bitmap decoded = b;
            Metadata data = Metadata.read(resolver, item);
            ui.post(
                () -> {
                  if (!alive(token)) return;
                  details = data;
                  if (item.video) {
                    if (player != null) player.metadata(data);
                    return;
                  }
                  if (decoded == null) {
                    center.removeAllViews();
                    center.addView(
                        label(this, "Couldn’t open this photo", 15, MUTED, false), -1, -1);
                    return;
                  }
                  photo = decoded;
                  showImage(center);
                  if (restored != null || editAfterLoad) beginEdit();
                });
          });
    }
  }

  private void showImage(FrameLayout center) {
    center.removeAllViews();
    preview = new PhotoCanvas(this, photo);
    preview.tap = () -> chrome(!moreVisible);
    preview.swipe = this::step;
    if (!current.imported) preview.setOnLongClickListener(v -> quickActions(current));
    center.addView(preview, -1, -1);
  }

  private void step(int by) {
    if (current == null || current.imported || editor != null) return;
    int i = visible.indexOf(current) + by;
    if (i >= 0 && i < visible.size()) viewer(visible.get(i), by);
  }

  private void filmstrip(Item item) {
    int at = visible.indexOf(item);
    if (at < 0) return;
    int count =
        Math.min(7, Math.max(3, (getResources().getDisplayMetrics().widthPixels - d(14)) / d(44)));
    int start = Math.max(0, Math.min(at - count / 2, visible.size() - count));
    LinearLayout tray = row();
    footer.addView(tray, -1, d(59));
    for (int i = start; i < Math.min(visible.size(), start + count); i++) {
      final int offset = i - at;
      Item next = visible.get(i);
      boolean chosen = offset == 0;
      FrameLayout frame = new FrameLayout(this);
      frame.setPadding(d(2), d(2), d(2), d(2));
      if (chosen) frame.setBackground(round(GOLD, d(9)));
      ImageView thumb = new ImageView(this);
      thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
      thumb.setClipToOutline(true);
      thumb.setBackground(round(PANEL, d(7)));
      frame.addView(thumb, -1, -1);
      thumb.setAlpha(chosen ? 1 : .72f);
      frame.setContentDescription((next.video ? "Video " : "Photo ") + (i + 1));
      loadThumbnail(thumb, next);
      if (next.video) {
        Icon video = new Icon(this, "play", "Video");
        video.size = 14;
        video.setBackground(round(0x99000000, d(12)));
        frame.addView(video, new FrameLayout.LayoutParams(d(21), d(21), Gravity.CENTER));
      }
      if (!chosen) click(frame, () -> step(offset));
      frame.setOnLongClickListener(v -> quickActions(next));
      LinearLayout.LayoutParams params =
          new LinearLayout.LayoutParams(d(chosen ? 43 : 39), d(chosen ? 51 : 44));
      params.leftMargin = params.rightMargin = d(2);
      tray.addView(frame, params);
    }
  }

  void beginEdit() {
    if (current == null || current.video || editor != null) return;
    if (photo == null) {
      notice("Wait for the photo to load");
      return;
    }
    clear();
    editor =
        new PhotoEditor(
            this,
            current,
            photo,
            details != null && details.coords != null,
            restored,
            restored == null ? 0 : editPage);
    restored = null;
    root.addView(editor, -1, -1);
  }

  void cancelEdit() {
    viewer(current, 0);
  }

  void export(PhotoEditor source, PhotoEdits adjustments) {
    int token = viewId;
    files.execute(
        () -> {
          try {
            Store.Result result = adjustments.export(getApplicationContext(), source.source);
            ui.post(
                () -> {
                  if (!alive(token)) return;
                  filter = 0;
                  gridPosition = gridOffset = 0;
                  notice(result.message);
                  // Show the exact new copy as soon as MediaStore has committed it.
                  Item saved =
                      new Item(
                          result.uri,
                          false,
                          source.source.time > 0 ? source.source.time : System.currentTimeMillis(),
                          System.currentTimeMillis(),
                          "EDIT_" + result.uri.getLastPathSegment() + ".jpg",
                          false);
                  all.add(0, saved);
                  applyFilter();
                  viewer(saved, 0);
                });
          } catch (Exception | OutOfMemoryError failure) {
            ui.post(
                () -> {
                  if (alive(token)) {
                    source.failed();
                    notice("Couldn’t save the copy. Check available storage.");
                  }
                });
          }
        });
  }

  private void share() {
    share(current);
  }

  private void share(Item item) {
    if (item == null || item.imported) return;
    if (player != null) player.pause();
    Intent action =
        new Intent(Intent.ACTION_SEND)
            .setType(item.video ? "video/mp4" : "image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, item.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    action.setClipData(ClipData.newRawUri("Media", item.uri));
    try {
      startActivity(Intent.createChooser(action, "Share"));
    } catch (Exception e) {
      notice("No sharing options available");
    }
  }

  private void remove() {
    remove(current);
  }

  private void remove(Item item) {
    if (item == null || item.imported) return;
    if (player != null) player.pause();
    int token = viewId;
    new AlertDialog.Builder(this)
        .setTitle(item.video ? "Delete video?" : "Delete photo?")
        .setMessage(item.name + "\n\nThis permanently removes the selected file from your phone.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Delete",
            (d, w) -> {
              if (!alive(token)) return;
              files.execute(
                  () -> {
                    boolean deleted = false;
                    try {
                      deleted = resolver.delete(item.uri, null, null) > 0;
                    } catch (RuntimeException ignored) {
                    }
                    boolean ok = deleted;
                    ui.post(
                        () -> {
                          if (!alive(token)) return;
                          if (!ok) {
                            notice("Unable to delete this file");
                            return;
                          }
                          small.remove(item.uri);
                          all.removeIf(entry -> entry.uri.equals(item.uri));
                          applyFilter();
                          if (visible.isEmpty()) {
                            filter = 0;
                            applyFilter();
                          }
                          if (current != null && visible.contains(current)) viewer(current, 0);
                          else gallery();
                        });
                  });
            })
        .show();
  }

  private void info() {
    if (details == null) {
      notice("Reading file details…");
      return;
    }
    info(current, details);
  }

  private void info(Item item, Metadata data) {
    if (player != null) player.pause();
    StringBuilder text = new StringBuilder();
    if (!item.imported)
      text.append("DCIM/GPS Camera/")
          .append(data.name == null ? item.name : data.name)
          .append("\n\n");
    if (data.w > 0) text.append(data.w).append(" × ").append(data.h).append(" px\n");
    if (data.bytes > 0)
      text.append(android.text.format.Formatter.formatShortFileSize(this, data.bytes)).append("\n");
    if (data.duration > 0)
      text.append("Duration  ").append(VideoMath.time(data.duration)).append("\n");
    if (data.coords != null)
      text.append(String.format(Locale.US, "\n%.6f°, %.6f°", data.coords[0], data.coords[1]));
    else text.append("\nNo GPS coordinates available in file details.");
    AlertDialog.Builder box =
        new AlertDialog.Builder(this)
            .setTitle(item.video ? "Video details" : "Photo details")
            .setMessage(text.toString().trim())
            .setPositiveButton("Done", null);
    if (data.coords != null)
      box.setNeutralButton(
          "View map",
          (d, b) -> {
            android.location.Location pin = new android.location.Location("saved");
            pin.setLatitude(data.coords[0]);
            pin.setLongitude(data.coords[1]);
            PlaceView.open(this, pin);
          });
    box.show();
  }

  static final class Metadata {
    int w, h, duration;
    long bytes;
    String name;
    double[] coords;

    private static double degrees(String rational, float fallback) {
      if (rational == null) return fallback;
      try {
        String[] dms = rational.split(",");
        double value = 0;
        for (int i = 0; i < 3; i++) {
          String[] parts = dms[i].trim().split("/");
          value += Double.parseDouble(parts[0]) / Double.parseDouble(parts[1]) / Math.pow(60, i);
        }
        return Double.isFinite(value) ? Math.copySign(value, fallback) : fallback;
      } catch (RuntimeException invalid) {
        return fallback;
      }
    }

    static Metadata read(ContentResolver resolver, Item item) {
      Metadata d = new Metadata();
      try (android.database.Cursor c =
          resolver.query(item.uri, new String[] {"_display_name", "_size"}, null, null, null)) {
        if (c != null && c.moveToFirst()) {
          d.name = c.getString(0);
          d.bytes = c.getLong(1);
        }
      } catch (Exception ignored) {
      }
      try (ParcelFileDescriptor file = resolver.openFileDescriptor(item.uri, "r")) {
        if (file == null) return d;
        if (item.video) {
          MediaMetadataRetriever m = new MediaMetadataRetriever();
          try {
            m.setDataSource(file.getFileDescriptor());
            d.w = number(m, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            d.h = number(m, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            d.duration =
                VideoMath.duration(number(m, MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (number(m, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0) d.swap();
            String location = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION);
            if (location != null) {
              java.util.regex.Matcher hit =
                  java.util.regex.Pattern.compile("([+-][0-9.]+)([+-][0-9.]+)").matcher(location);
              if (hit.find())
                d.coords =
                    new double[] {
                      Double.parseDouble(hit.group(1)), Double.parseDouble(hit.group(2))
                    };
            }
          } finally {
            m.release();
          }
        } else {
          ExifInterface ex = new ExifInterface(file.getFileDescriptor());
          d.w = ex.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0);
          d.h = ex.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0);
          if (ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) >= 5) d.swap();
          float[] location = new float[2];
          if (ex.getLatLong(location))
            d.coords =
                new double[] {
                  degrees(ex.getAttribute("GPSLatitude"), location[0]),
                  degrees(ex.getAttribute("GPSLongitude"), location[1])
                };
        }
      } catch (Exception ignored) {
      }
      if (item.video && d.duration == 0) d.duration = trackLength(resolver, item.uri);
      if (d.coords != null
          && (!Double.isFinite(d.coords[0])
              || !Double.isFinite(d.coords[1])
              || Math.abs(d.coords[0]) > 90
              || Math.abs(d.coords[1]) > 180)) d.coords = null;
      return d;
    }

    // A damaged container duration need not prevent the actual video track being playable.
    // Work off the UI thread and never scan through an entire recording.
    private static int trackLength(ContentResolver resolver, Uri uri) {
      MediaExtractor extractor = new MediaExtractor();
      try (ParcelFileDescriptor fd = resolver.openFileDescriptor(uri, "r")) {
        if (fd == null) return 0;
        extractor.setDataSource(fd.getFileDescriptor());
        for (int i = 0; i < extractor.getTrackCount(); i++) {
          MediaFormat fmt = extractor.getTrackFormat(i);
          String mime = fmt.getString(MediaFormat.KEY_MIME);
          if (mime == null || !mime.startsWith("video/")) continue;
          if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
            int length = VideoMath.duration(fmt.getLong(MediaFormat.KEY_DURATION) / 1000L);
            if (length > 0) return length;
          }
          extractor.selectTrack(i);
          long first = extractor.getSampleTime();
          if (first < 0) break;
          extractor.seekTo(first + VideoMath.MAX_MS * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
          long end = first;
          for (int n = 0; n < 360 && extractor.getSampleTime() >= 0; n++) {
            end = Math.max(end, extractor.getSampleTime());
            if (!extractor.advance()) return VideoMath.duration((end - first) / 1000L);
          }
          break;
        }
      } catch (IOException | RuntimeException ignored) {
      } finally {
        extractor.release();
      }
      return 0;
    }

    void swap() {
      int old = w;
      w = h;
      h = old;
    }

    static int number(MediaMetadataRetriever r, int key) {
      try {
        return Integer.parseInt(r.extractMetadata(key));
      } catch (Exception ignored) {
        return 0;
      }
    }
  }

  // Size the decoder surface from the display dimensions including MP4 rotation.
  static final class AspectVideoView extends VideoView {
    private int mediaW, mediaH;

    AspectVideoView(Context context) {
      super(context);
    }

    void aspect(int w, int h) {
      if (w <= 0 || h <= 0 || (mediaW == w && mediaH == h)) return;
      mediaW = w;
      mediaH = h;
      requestLayout();
    }

    @Override
    protected void onMeasure(int w, int h) {
      int[] size = VideoMath.fit(MeasureSpec.getSize(w), MeasureSpec.getSize(h), mediaW, mediaH);
      setMeasuredDimension(size[0], size[1]);
    }
  }

  /** Uses the platform decoder within this window. Never hands a clip to an external viewer. */
  final class MoviePlayer {
    final AspectVideoView video;
    final Icon play;
    final SeekBar seek;
    final TextView elapsed, length;
    int duration, fileDuration, position;
    long lastRefresh;
    boolean fileSizeKnown;
    boolean prepared, dragging, waiting, closed, done;
    final Runnable refresh =
        new Runnable() {
          public void run() {
            if (closed || !prepared) return;
            if (!dragging) {
              long now = SystemClock.elapsedRealtime();
              long estimate = position + (video.isPlaying() ? Math.max(0, now - lastRefresh) : 0);
              position = VideoMath.position(video.getCurrentPosition(), duration, estimate);
              lastRefresh = now;
              seek.setProgress(duration > 0 ? position : 0);
              elapsed.setText(VideoMath.time(position));
            }
            play.set(video.isPlaying() ? "pause" : "play", WHITE);
            if (video.isPlaying()) ui.postDelayed(this, 300);
          }
        };

    MoviePlayer(Item item, FrameLayout frame) {
      LinearLayout container = column();
      frame.addView(container, -1, -1);
      FrameLayout area = new FrameLayout(GalleryActivity.this);
      container.addView(area, new LinearLayout.LayoutParams(-1, 0, 1));
      video = new AspectVideoView(GalleryActivity.this);
      area.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
      LinearLayout bar = row();
      bar.setPadding(d(4), 0, d(13), 0);
      container.addView(bar, -1, d(48));
      play = icon("play", "Play or pause video", this::toggle);
      bar.addView(play, d(47), -1);
      elapsed = label(GalleryActivity.this, "0:00", 12, WHITE, false);
      bar.addView(elapsed, -2, -1);
      seek = new SeekBar(GalleryActivity.this);
      seek.setContentDescription("Video position");
      seek.setEnabled(false);
      weight(bar, seek);
      length = label(GalleryActivity.this, "--:--", 12, MUTED, false);
      bar.addView(length, -2, -1);
      area.setOnClickListener(v -> toggle());
      video.setOnClickListener(v -> toggle());
      video.setOnPreparedListener(
          m -> {
            if (closed) return;
            prepared = true;
            if (!fileSizeKnown) video.aspect(m.getVideoWidth(), m.getVideoHeight());
            setLength();
            if (waiting && active) toggle();
            else video.seekTo(1);
          });
      seek.setOnSeekBarChangeListener(
          new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar v, int value, boolean user) {
              if (user) elapsed.setText(VideoMath.time(value));
            }

            public void onStartTrackingTouch(SeekBar v) {
              dragging = true;
            }

            public void onStopTrackingTouch(SeekBar v) {
              dragging = false;
              if (closed || !prepared || duration <= 0) return;
              done = false;
              position = Math.min(duration, v.getProgress());
              lastRefresh = SystemClock.elapsedRealtime();
              video.seekTo(position);
            }
          });
      video.setOnCompletionListener(
          m -> {
            if (closed) return;
            done = true;
            ui.removeCallbacks(refresh);
            play.set("play", WHITE);
            if (duration > 0) {
              seek.setProgress(duration);
              elapsed.setText(length.getText());
            }
          });
      video.setOnErrorListener(
          (m, what, extra) -> {
            if (!closed) {
              prepared = false;
              waiting = false;
              seek.setEnabled(false);
              ui.removeCallbacks(refresh);
              play.setEnabled(false);
              area.addView(
                  label(GalleryActivity.this, "This video can’t be played here.", 14, WHITE, false),
                  -1,
                  -1);
            }
            return true;
          });
      video.setVideoURI(item.uri);
    }

    void metadata(Metadata data) {
      if (closed) return;
      fileSizeKnown = data.w > 0 && data.h > 0;
      if (fileSizeKnown) video.aspect(data.w, data.h);
      fileDuration = data.duration;
      setLength();
    }

    private void setLength() {
      duration =
          fileDuration > 0 ? fileDuration : prepared ? VideoMath.duration(video.getDuration()) : 0;
      seek.setMax(Math.max(1, duration));
      seek.setEnabled(prepared && duration > 0);
      length.setText(duration > 0 ? VideoMath.time(duration) : "--:--");
      if (duration > 0 && (done || position > duration)) {
        position = duration;
        seek.setProgress(position);
        elapsed.setText(VideoMath.time(position));
      }
    }

    void toggle() {
      if (closed) return;
      if (!prepared) {
        waiting = !waiting;
        return;
      }
      if (video.isPlaying()) {
        pause();
        return;
      }
      if (done) {
        position = 0;
        seek.setProgress(0);
        elapsed.setText("0:00");
        video.seekTo(0);
        done = false;
      }
      waiting = false;
      lastRefresh = SystemClock.elapsedRealtime();
      video.start();
      play.set("pause", WHITE);
      ui.removeCallbacks(refresh);
      ui.postDelayed(refresh, 320);
    }

    void pause() {
      waiting = false;
      if (prepared && video.isPlaying()) video.pause();
      ui.removeCallbacks(refresh);
      play.set("play", WHITE);
    }

    void close() {
      closed = true;
      ui.removeCallbacks(refresh);
      video.stopPlayback();
    }
  }
}
