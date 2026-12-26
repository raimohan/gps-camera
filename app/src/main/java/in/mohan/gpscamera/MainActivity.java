package in.mohan.gpscamera;

import static in.mohan.gpscamera.Design.*;
import static in.mohan.gpscamera.Engine.*;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.camera2.*;
import android.location.Location;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.util.*;
import android.view.*;
import android.widget.*;
import in.mohan.gpscamera.Design.Icon;
import java.util.*;

public final class MainActivity extends Activity
    implements Engine.Events, TextureView.SurfaceTextureListener {
  SharedPreferences prefs;
  final Handler ui = new Handler(Looper.getMainLooper());
  Engine engine;
  Options options = new Options();
  Lens lens;
  List<Lens> lenses = Collections.emptyList();
  Size preview, picture;
  Lens.Movie format;
  Geo geo;
  Album album;
  int mode = PHOTO,
      state = CLOSED,
      rotation,
      cutTop,
      cutBottom,
      stageY,
      stageH,
      buttonY,
      barY,
      zoomY;
  long startTime, pausedAt;
  String cameraId = "";
  boolean foreground, requested, opening, scaling;
  int timer, burstCount;
  boolean bursting;
  CountDownTimer countdown;
  OrientationEventListener observer;

  FrameLayout root, stage;
  TextureView view;
  Guide guide;
  Impression imprint;
  View bottomFade, topFade, blink, reticle;
  Icon flash, later, settings, swap, albumIcon, audio;
  ImageView thumb;
  LinearLayout gpsBar, top, zoomBar, modeBar, manual, strip;
  Icon marker;
  Shutter shutter;
  TextView gpsText, ratioText, delayText, quality, notice, count, clock, lock, error, request;
  TextView[] modes = new TextView[3], pro = new TextView[5];
  TextView[] zooms;
  float[] factors;

  private int d(float n) {
    return Design.dp(this, n);
  }

  boolean pref(String key, boolean def) {
    return prefs.getBoolean(key, def);
  }

  void bool(String key, boolean val) {
    prefs.edit().putBoolean(key, val).apply();
  }

  boolean can(String permission) {
    return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
  }

  boolean busy() {
    return state >= STARTING && state <= STOPPING;
  }

  boolean hasVideoStamp() {
    return pref("stamp", true) && pref("videoStamp", true);
  }

  @Override
  public void onCreate(Bundle b) {
    super.onCreate(b);
    prefs = getSharedPreferences("gps-camera", MODE_PRIVATE);
    timer = prefs.getInt("timer", 0);
    cameraId = prefs.getString("lens", "");
    options.stabilize = pref("stabilize", true);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    immersive();
    engine = new Engine(this, prefs, this);
    geo = new Geo(this, prefs);
    geo.update = this::refreshGPS;
    album = new Album(this);
    makeView();
    observer =
        new OrientationEventListener(this) {
          public void onOrientationChanged(int angle) {
            if (angle == ORIENTATION_UNKNOWN) return;
            int snap = (angle + 45) / 90 * 90 % 360;
            if (Math.abs(((angle - snap + 540) % 360) - 180) > 34 || snap == rotation) return;
            rotation = snap;
            geo.orientation = rotation;
            int turn = snap > 180 ? snap - 360 : snap;
            imprint.orientation(snap);
            if (busy()) refreshGPS();
            for (View v :
                new View[] {swap, flash, settings, ratioText, albumIcon, thumb, audio, later})
              v.animate().rotation(-turn).setDuration(220).start();
          }
        };
  }

  private void immersive() {
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    if (Build.VERSION.SDK_INT >= 30) {
      WindowInsetsController c = getWindow().getInsetsController();
      if (c != null) {
        c.hide(WindowInsets.Type.systemBars());
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
      }
    }
  }

  @Override
  public void onWindowFocusChanged(boolean on) {
    super.onWindowFocusChanged(on);
    if (on) immersive();
  }

  @Override
  protected void onResume() {
    super.onResume();
    foreground = true;
    immersive();
    if (observer.canDetectOrientation()) observer.enable();
    if (can(Manifest.permission.CAMERA)) {
      activate();
      askLocationOnce();
    } else if (!requested && !pref("asked", false)) {
      requested = true;
      bool("asked", true);
      requestPermissions(new String[] {Manifest.permission.CAMERA}, 1);
    } else showAccess();
    album.latest(thumb, albumIcon);
    ui.removeCallbacks(tick);
    ui.post(tick);
    ui.removeCallbacks(tilt);
    ui.post(tilt);
  }

  private void activate() {
    request.setVisibility(View.GONE);
    error.setVisibility(View.GONE);
    geo.start();
    refreshGPS();
    open();
  }

  private void askLocationOnce() {
    if (!geo.allowed() && pref("gps", true) && !pref("locAsked", false) && !requested) {
      ui.postDelayed(
          () -> {
            if (foreground && !requested && !pref("locAsked", false)) askLocation();
          },
          650);
    }
  }

  private void askLocation() {
    if (!geo.allowed()) {
      bool("locAsked", true);
      requested = true;
      requestPermissions(
          new String[] {
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION
          },
          2);
    } else if (!geo.enabled()) startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
    else {
      geo.start();
      refreshGPS();
    }
  }

  private void askAudio() {
    requested = true;
    bool("micAsked", true);
    requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 3);
  }

  private void showAccess() {
    error.setText("Camera access is off");
    error.setVisibility(View.VISIBLE);
    request.setText("Allow camera");
    request.setVisibility(View.VISIBLE);
  }

  private void permissions() {
    startActivity(
        new Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:" + getPackageName())));
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
    super.onRequestPermissionsResult(code, names, grants);
    requested = false;
    if (code == 1 && !can(Manifest.permission.CAMERA)) showAccess();
    if (code == 2 && !geo.allowed()) {
      bool("gps", false);
      message("Location off · tap GPS to enable it");
    }
    if (code == 3) {
      bool("mic", can(Manifest.permission.RECORD_AUDIO));
      if (!pref("mic", true)) message("Recording without sound");
    }
    if (foreground && can(Manifest.permission.CAMERA)) {
      activate();
      askLocationOnce();
    }
  }

  @Override
  protected void onPause() {
    foreground = false;
    endBurst();
    observer.disable();
    cancelTimer();
    geo.stop();
    engine.suspend();
    opening = false;
    ui.removeCallbacks(tick);
    ui.removeCallbacks(tilt);
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    ui.removeCallbacksAndMessages(null);
    geo.release();
    engine.release();
    album.release();
    super.onDestroy();
  }

  @Override
  public void onBackPressed() {
    if (countdown != null) cancelTimer();
    else if (busy()) engine.stopVideo();
    else if (mode != PHOTO) select(PHOTO);
    else super.onBackPressed();
  }

  @Override
  public boolean onKeyDown(int key, KeyEvent e) {
    if ((key == KeyEvent.KEYCODE_VOLUME_UP
            || key == KeyEvent.KEYCODE_VOLUME_DOWN
            || key == KeyEvent.KEYCODE_CAMERA)
        && pref("volume", true)) {
      if (e.getRepeatCount() == 0) capture();
      return true;
    }
    return super.onKeyDown(key, e);
  }

  @Override
  public boolean onKeyUp(int key, KeyEvent e) {
    if ((key == KeyEvent.KEYCODE_VOLUME_UP
            || key == KeyEvent.KEYCODE_VOLUME_DOWN
            || key == KeyEvent.KEYCODE_CAMERA)
        && pref("volume", true)) return true;
    return super.onKeyUp(key, e);
  }

  public void onSurfaceTextureAvailable(SurfaceTexture tex, int w, int h) {
    open();
  }

  public void onSurfaceTextureSizeChanged(SurfaceTexture tex, int w, int h) {}

  public boolean onSurfaceTextureDestroyed(SurfaceTexture tex) {
    engine.releaseSurface(tex);
    opening = false;
    return false;
  }

  public void onSurfaceTextureUpdated(SurfaceTexture tex) {}

  void open() {
    if (!foreground || !can(Manifest.permission.CAMERA) || !view.isAvailable() || busy() || opening)
      return;
    cancelTimer();
    options.locked = false;
    lock.setVisibility(View.GONE);
    reticle.setVisibility(View.GONE);
    opening = true;
    error.setVisibility(View.GONE);
    request.setVisibility(View.GONE);
    state = OPENING;
    shutter.setAlpha(.55f);
    engine.open(view.getSurfaceTexture(), cameraId, mode, options);
  }

  @Override
  public void setup(Lens current, List<Lens> list, Size size, Size still, Lens.Movie movie) {
    lens = current;
    lenses = list;
    preview = size;
    picture = still;
    format = movie;
    cameraId = current.id;
    prefs.edit().putString("lens", cameraId).apply();
    buildZoom();
    refreshControls();
    layout();
  }

  @Override
  public void state(int next, String reason) {
    if (isDestroyed()) return;
    int old = state;
    state = next;
    if (next == READY || next == ERROR) opening = false;
    if (next == RECORDING) {
      if (old == PAUSED) startTime += SystemClock.elapsedRealtime() - pausedAt;
      else startTime = SystemClock.elapsedRealtime();
    } else if (next == PAUSED) pausedAt = SystemClock.elapsedRealtime();
    if (next == ERROR && foreground) {
      error.setText(reason);
      request.setText("Retry");
      error.setVisibility(View.VISIBLE);
      request.setVisibility(View.VISIBLE);
    }
    refreshControls();
    layout();
  }

  @Override
  public void saved(Store.Result result) {
    if (isDestroyed()) return;
    album.update(result.uri, thumb, albumIcon);
    if (result.message != null) message(result.message);
  }

  @Override
  public void snapped() {
    if (!foreground || isDestroyed()) return;
    if (bursting) {
      count.setVisibility(View.VISIBLE);
      count.setText(String.valueOf(++burstCount));
    }
    blink.animate().cancel();
    blink.setAlpha(.52f);
    blink.animate().alpha(0f).setDuration(140).start();
    shutter.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
  }

  @Override
  public void message(String s) {
    if (isDestroyed()) return;
    notice.animate().cancel();
    notice.setText(s);
    notice.setVisibility(View.VISIBLE);
    notice.setAlpha(1);
    notice
        .animate()
        .alpha(0f)
        .setStartDelay(2350)
        .setDuration(230)
        .withEndAction(() -> notice.setVisibility(View.GONE))
        .start();
  }

  private void select(int change) {
    if (change < 0 || change > 2 || mode == change || busy() || opening || !foreground || bursting)
      return;
    boolean keepCamera = mode != VIDEO && change != VIDEO && state == READY;
    if (change == VIDEO && lens != null && format == null) {
      message("No compatible video settings for this lens");
      return;
    }

    mode = change;
    options.flash = 0;
    options.locked = false;
    options.ev = 0;
    options.scene = 0;
    cancelTimer();
    lock.setVisibility(View.GONE);
    reticle.setVisibility(View.GONE);
    refreshControls();
    layout();
    if (keepCamera) engine.photoMode(change, options);
    else open();
    if (change == VIDEO
        && lapse() == 1
        && !pref("micAsked", false)
        && !can(Manifest.permission.RECORD_AUDIO)
        && pref("mic", true)) askAudio();
  }

  void changeLens(Lens next) {
    if (busy() || opening || lens == next) return;
    cameraId = next.id;
    options = new Options();
    options.stabilize = pref("stabilize", true);
    swap.animate().rotationBy(180).setDuration(245).start();
    open();
  }

  private void flip() {
    if (busy()) {
      engine.pauseVideo();
      return;
    }
    if (lens == null) return;
    for (Lens l : lenses)
      if (l.front != lens.front) {
        changeLens(l);
        return;
      }
    if (lenses.size() > 1) changeLens(lenses.get((lenses.indexOf(lens) + 1) % lenses.size()));
    else message("Only one camera available");
  }

  int degrees() {
    return (lens.rotation + (lens.front ? -rotation : rotation) + 360) % 360;
  }

  private final Runnable series =
      new Runnable() {
        public void run() {
          if (!bursting || !shutter.isPressed() || !foreground || state != READY || mode == VIDEO) {
            endBurst();
            return;
          }
          if (pref("strict", false) && geo.fresh() == null) {
            endBurst();
            message("Waiting for GPS");
            return;
          }
          now();
          ui.postDelayed(this, 260);
        }
      };

  private void endBurst() {
    ui.removeCallbacks(series);
    if (bursting) {
      bursting = false;
      count.setVisibility(View.GONE);
    }
  }

  private void capture() {
    if (countdown != null) {
      cancelTimer();
      return;
    }
    if (state == RECORDING || state == PAUSED) {
      engine.stopVideo();
      return;
    }
    if (state != READY || lens == null || opening) return;
    if (pref("strict", false) && geo.fresh() == null) {
      message("Waiting for GPS · tap GPS for options");
      return;
    }
    if (timer == 0 || mode == VIDEO) {
      now();
      return;
    }
    count.setVisibility(View.VISIBLE);
    countdown =
        new CountDownTimer(timer * 1000L, 250) {
          public void onTick(long left) {
            count.setText(String.valueOf((left + 999) / 1000));
          }

          public void onFinish() {
            countdown = null;
            count.setVisibility(View.GONE);
            now();
          }
        }.start();
  }

  private void cancelTimer() {
    if (countdown != null) countdown.cancel();
    countdown = null;
    count.setVisibility(View.GONE);
  }

  private void now() {
    Mark m = geo.snapshot(mode != VIDEO || hasVideoStamp());
    if (pref("strict", false) && m.loc == null) {
      message("No current GPS fix");
      return;
    }
    if (pref("map", false)
        && m.enabled
        && pref("requireMap", false)
        && (mode != VIDEO || hasVideoStamp())
        && m.map == null) {
      endBurst();
      message(
          m.loc == null
              ? "Waiting for GPS · tap GPS for options"
              : "Map required · " + geo.maps.status());
      return;
    }
    if (pref("gps", true) && geo.allowed() && m.loc == null)
      message("No fix yet · saving without GPS");
    else if (pref("map", false)
        && m.loc != null
        && m.enabled
        && (mode != VIDEO || hasVideoStamp())
        && m.map == null) message("Saving without map · " + geo.maps.status());
    if (mode != VIDEO) engine.shoot(new Store.Shot(m, degrees(), aspect(), prefs), bursting);
    else if (format != null) engine.startVideo(m, degrees(), aspect(), hasMic(), hasVideoStamp());
  }

  int lapse() {
    return prefs.getInt("lapse", 1);
  }

  boolean hasMic() {
    return lapse() == 1 && pref("mic", true) && can(Manifest.permission.RECORD_AUDIO);
  }

  private final Runnable tick =
      new Runnable() {
        public void run() {
          if (!foreground) return;
          refreshGPS();
          ui.postDelayed(this, 1000 - System.currentTimeMillis() % 1000);
        }
      };
  private final Runnable tilt =
      new Runnable() {
        public void run() {
          if (!foreground) return;
          if (guide.level
              && !Float.isNaN(geo.roll)
              && (Math.abs(guide.roll - geo.roll) > .35f || Float.isNaN(guide.roll))) {
            guide.roll = geo.roll;
            guide.invalidate();
          }
          ui.postDelayed(this, guide.level ? 55 : 500);
        }
      };

  void refreshGPS() {
    if (!foreground) return;
    Mark m = geo.snapshot(mode != VIDEO || hasVideoStamp());
    Location l = m.loc;
    String text =
        l != null && l.hasAccuracy()
            ? "±" + Math.max(1, Math.round(l.getAccuracy())) + " m"
            : geo.active() ? "GPS" : "Off";
    boolean mapPending =
        l != null
            && m.enabled
            && pref("map", false)
            && m.map == null
            && (mode != VIDEO || hasVideoStamp());
    if (mapPending) text = geo.maps.isLoading() ? "Map…" : "No map";
    if (!gpsText.getText().toString().equals(text)) gpsText.setText(text);
    marker.set(
        geo.active() ? "gps" : "off",
        l == null ? geo.active() ? GOLD : MUTED : mapPending ? GOLD : 0xff68ddab);
    gpsBar.setContentDescription("Location and stamp, " + (l == null ? "no fix" : text));
    imprint.mark = mode == VIDEO && !hasVideoStamp() ? null : m;
    imprint.invalidate();
    if (busy()) {
      if (lens != null) engine.tick(m, degrees());
      long elapsed = (state == PAUSED ? pausedAt : SystemClock.elapsedRealtime()) - startTime;
      long seconds = (state == RECORDING || state == PAUSED) ? Math.max(0, elapsed / 1000) : 0;
      clock.setText(
          state == STARTING
              ? "Starting…"
              : state == STOPPING
                  ? "Saving…"
                  : state == PAUSED
                      ? "Paused"
                      : String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60));
    }
  }

  String keyRatio() {
    return mode == VIDEO ? "videoRatio" : "ratio";
  }

  String ratio() {
    if (mode == VIDEO && !pref("videoStamp", true)) return "Native";
    return prefs.getString(keyRatio(), mode == VIDEO ? "Native" : "3:4");
  }

  float aspect() {
    switch (ratio()) {
      case "1:1":
        return 1;
      case "9:16":
        return 16f / 9;
      case "Full":
        return Math.max(1, root.getHeight() / (float) Math.max(1, root.getWidth()));
      case "Native":
        return mode == VIDEO && format != null
            ? Lens.aspect(format.size)
            : picture != null ? Lens.aspect(picture) : 4f / 3;
      default:
        return 4f / 3;
    }
  }

  private String displayRatio() {
    if (!ratio().equals("Native")) return ratio();
    if (Math.abs(aspect() - 16f / 9) < .03f) return "9:16";
    if (Math.abs(aspect() - 4f / 3) < .03f) return "3:4";
    return "Max";
  }

  private <T extends View> T add(T v) {
    root.addView(v);
    return v;
  }

  private LinearLayout row() {
    LinearLayout r = new LinearLayout(this);
    r.setGravity(Gravity.CENTER);
    return r;
  }

  private void weight(LinearLayout box, View v) {
    box.addView(v, new LinearLayout.LayoutParams(0, -1, 1));
  }

  private TextView badge(String s, int size, int color) {
    TextView t = label(this, s, size, color, true);
    t.setBackground(round(0xb01d1e21, d(24)));
    t.setPadding(d(12), 0, d(12), 0);
    return t;
  }

  private void makeView() {
    root = new FrameLayout(this);
    root.setBackgroundColor(0xff000000);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          DisplayCutout cut = insets.getDisplayCutout();
          cutTop = cut == null ? 0 : cut.getSafeInsetTop();
          cutBottom =
              Math.max(d(12), Math.min(d(25), insets.getMandatorySystemGestureInsets().bottom));
          root.post(this::layout);
          return insets;
        });
    stage = add(new FrameLayout(this));
    stage.setClipChildren(true);
    stage.setBackgroundColor(0xff111214);
    view = new TextureView(this);
    view.setSurfaceTextureListener(this);
    stage.addView(view);
    guide = new Guide(this);
    stage.addView(guide, -1, -1);
    touch();
    blink = new View(this);
    blink.setBackgroundColor(Color.WHITE);
    blink.setAlpha(0);
    stage.addView(blink, -1, -1);
    topFade = add(new View(this));
    topFade.setBackground(
        new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xb0000000, 0}));
    bottomFade = add(new View(this));
    bottomFade.setBackground(
        new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0, 0x77000000, 0xe0000000}));
    imprint = add(new Impression(this));
    reticle = add(new View(this));
    GradientDrawable ring = round(0, d(12));
    ring.setStroke(d(1.6f), GOLD);
    reticle.setBackground(ring);
    reticle.setVisibility(View.GONE);
    top = add(row());
    flash = new Icon(this, "flashOff", "Flash");
    click(flash, this::flashMenu);
    weight(top, flash);
    FrameLayout slot = new FrameLayout(this);
    weight(top, slot);
    later = new Icon(this, "timer", "Self timer");
    slot.addView(later, -1, -1);
    delayText = label(this, "", 13, GOLD, true);
    slot.addView(delayText, -1, -1);
    click(
        slot,
        () -> {
          if (mode == VIDEO) qualityMenu();
          else timerMenu();
        });
    quality = label(this, "FHD 30", 12, WHITE, true);
    quality.setMaxLines(1);
    slot.addView(quality, -1, -1);
    FrameLayout gpsBox = new FrameLayout(this);
    gpsBar = row();
    gpsBar.setBackground(round(0xe62a2b2e, d(18)));
    gpsBar.setPadding(d(10), 0, d(11), 0);
    marker = new Icon(this, "gps", "GPS status");
    marker.size = 17;
    gpsBar.addView(marker, d(19), -1);
    gpsText = label(this, "GPS", 13, WHITE, true);
    gpsText.setPadding(d(5), 0, 0, 0);
    gpsBar.addView(gpsText, -2, -1);
    gpsBox.addView(gpsBar, new FrameLayout.LayoutParams(-2, d(32), Gravity.CENTER));
    click(gpsBox, this::gpsMenu);
    gpsBox.setContentDescription("Location and stamp");
    top.addView(gpsBox, new LinearLayout.LayoutParams(0, -1, 1.5f));
    ratioText = label(this, "3:4", 15, WHITE, true);
    ratioText.setContentDescription("Aspect ratio");
    click(ratioText, this::ratioMenu);
    weight(top, ratioText);
    settings = new Icon(this, "tune", "Settings");
    settings.size = 22;
    click(settings, this::settings);
    weight(top, settings);
    clock = add(badge("00:00", 15, WHITE));
    clock.setBackground(round(0xffd7323f, d(17)));
    lock = add(badge("AE / AF LOCK", 12, GOLD));
    lock.setVisibility(View.GONE);
    click(
        lock,
        () -> {
          options.locked = false;
          lock.setVisibility(View.GONE);
          engine.update(options);
          engine.focus(.5f, .5f, false);
        });
    strip = add(row());
    zoomBar = row();
    zoomBar.setBackground(round(0x9b17181a, d(30)));
    strip.addView(zoomBar, -2, -1);
    audio = add(new Icon(this, "mic", "Microphone"));
    audio.size = 20;
    audio.setBackground(round(0x99222225, d(24)));
    click(
        audio,
        () -> {
          if (lapse() > 1) {
            lapseMenu();
            return;
          }
          if (!can(Manifest.permission.RECORD_AUDIO)) {
            if (pref("micAsked", false)
                && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
              permissions();
            else askAudio();
          } else {
            bool("mic", !hasMic());
            refreshControls();
          }
        });
    manual = add(row());
    manual.setBackground(round(0xbd111214, d(14)));
    for (int i = 0; i < 5; i++) {
      final int j = i;
      pro[i] = label(this, "", 12, WHITE, true);
      pro[i].setLineSpacing(d(3), 1);
      click(pro[i], () -> proMenu(j));
      weight(manual, pro[i]);
    }
    modeBar = add(row());
    for (int i = 0; i < 3; i++) {
      final int m = i;
      TextView v = label(this, new String[] {"VIDEO", "PHOTO", "PRO"}[i], 13, WHITE, true);
      v.setLetterSpacing(.075f);
      v.setShadowLayer(5, 0, 1, 0x99000000);
      click(v, () -> select(m));
      weight(modeBar, v);
      modes[i] = v;
    }
    albumIcon = add(new Icon(this, "album", "Gallery"));
    albumIcon.setBackground(round(0xff222326, d(27)));
    albumIcon.size = 23;
    thumb = add(new ImageView(this));
    thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
    thumb.setBackground(round(PANEL, d(14)));
    thumb.setClipToOutline(true);
    thumb.setContentDescription("Recent photos and videos");
    thumb.setVisibility(View.GONE);
    click(thumb, album::preview);
    thumb.setOnLongClickListener(
        v -> {
          album.show();
          return true;
        });
    click(albumIcon, () -> album.show());
    shutter = add(new Shutter(this));
    click(shutter, this::capture);
    shutter.setOnLongClickListener(
        v -> {
          if (mode == VIDEO || state != READY || countdown != null) return false;
          burstCount = 0;
          bursting = true;
          series.run();
          return true;
        });
    swap = add(new Icon(this, "switch", "Switch camera"));
    swap.size = 26;
    swap.setBackground(round(0xe627282a, d(28)));
    click(swap, this::flip);
    swap.setOnLongClickListener(
        v -> {
          if (!busy()) lensesMenu();
          return true;
        });
    count = add(label(this, "3", 70, WHITE, true));
    count.setShadowLayer(8, 0, 2, 0x95000000);
    count.setVisibility(View.GONE);
    notice = add(badge("", 13, WHITE));
    notice.setVisibility(View.GONE);
    error = add(label(this, "", 16, WHITE, true));
    error.setVisibility(View.GONE);
    request = add(badge("Retry", 15, Color.BLACK));
    request.setBackground(round(GOLD, d(28)));
    request.setVisibility(View.GONE);
    click(
        request,
        () -> {
          if (can(Manifest.permission.CAMERA)) open();
          else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            requested = true;
            requestPermissions(new String[] {Manifest.permission.CAMERA}, 1);
          } else permissions();
        });
    root.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          if (r - l != or - ol || b - t != ob - ot) root.post(this::layout);
        });
    refreshControls();
    setContentView(root);
    root.post(this::layout);
  }

  void place(View v, int x, int y, int w, int h) {
    FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
    if (p != null && x == p.leftMargin && y == p.topMargin && w == p.width && h == p.height) return;
    FrameLayout.LayoutParams q = new FrameLayout.LayoutParams(w, h, Gravity.TOP | Gravity.LEFT);
    q.leftMargin = x;
    q.topMargin = y;
    v.setLayoutParams(q);
  }

  private void layout() {
    int w = root.getWidth(), h = root.getHeight();
    if (w == 0 || h == 0) return;
    int safe = Math.max(d(8), cutTop), pad = Math.max(d(14), cutBottom);
    int column = Math.min(w, Math.min(d(530), Math.round(h * .72f)));
    int topH = d(52), end = safe + topH;
    barY = safe;
    buttonY = h - pad - d(59);
    int modesY = buttonY - d(93);
    zoomY = modesY - d(44);
    if (h / d(1f) < 530 && h < d(670)) {
      buttonY = h - pad - d(44);
      modesY = buttonY - d(84);
      zoomY = modesY - d(39);
    }
    int frameWidth = column, frameHeight = Math.round(frameWidth * aspect());
    if (frameHeight > h) {
      frameHeight = h;
      frameWidth = Math.round(frameHeight / aspect());
    }
    int reserve = zoomY - end;
    int x = (w - frameWidth) / 2;
    int y =
        frameHeight <= reserve
            ? end + (reserve - frameHeight) / 2
            : Math.max(0, Math.min(end, h - frameHeight));
    if (ratio().equals("Full")) y = 0;
    stageY = y;
    stageH = frameHeight;
    place(stage, x, y, frameWidth, frameHeight);
    float imageRatio = preview == null ? 4f / 3 : Lens.aspect(preview);
    if (lens != null && lens.rotation % 180 == 0) imageRatio = 1f / imageRatio;
    int fw = Math.max(frameWidth, Math.round(frameHeight / imageRatio));
    int fh = Math.max(frameHeight, Math.round(frameWidth * imageRatio));
    place(view, (frameWidth - fw) / 2, (frameHeight - fh) / 2, fw, fh);
    int margin = (w - column) / 2;
    place(top, margin + d(5), safe, column - d(10), topH);
    place(topFade, 0, 0, w, end + d(48));
    topFade.setVisibility(y < end ? View.VISIBLE : View.GONE);
    place(bottomFade, 0, zoomY - d(32), w, h - zoomY + d(32));
    bottomFade.setVisibility(y + frameHeight > zoomY ? View.VISIBLE : View.GONE);
    int markEnd = Math.min(y + frameHeight, zoomY - (mode == PRO ? d(64) : d(4)));
    int markH = Math.max(d(52), markEnd - y);
    place(imprint, x, y, frameWidth, markH);
    place(manual, margin + d(13), zoomY - d(59), column - d(26), d(51));
    place(strip, margin, zoomY, column, d(37));
    place(audio, margin + column - d(54), zoomY, d(37), d(37));
    int rail = Math.min(column - d(28), d(264));
    place(modeBar, (w - rail) / 2, modesY, rail, d(42));
    int side = Math.min(column / 3, d(119)), diameter = d(h > d(680) ? 82 : 74);
    place(shutter, (w - diameter) / 2, buttonY - diameter / 2, diameter, diameter);
    place(albumIcon, w / 2 - side - d(26), buttonY - d(26), d(52), d(52));
    place(thumb, w / 2 - side - d(24), buttonY - d(24), d(48), d(48));
    place(swap, w / 2 + side - d(26), buttonY - d(26), d(52), d(52));
    place(clock, w / 2 - d(51), safe + d(10), d(102), d(33));
    place(lock, w / 2 - d(56), end + d(9), d(112), d(30));
    place(count, x, y + frameHeight / 2 - d(62), frameWidth, d(124));
    place(notice, margin + d(26), end + d(30), column - d(52), d(46));
    place(error, margin + d(23), h / 2 - d(100), column - d(46), d(72));
    place(request, w / 2 - d(82), h / 2 - d(14), d(164), d(48));
  }

  private void visible(View v, boolean show) {
    v.setVisibility(show ? View.VISIBLE : View.GONE);
  }

  void refreshControls() {
    boolean rec = busy(), movie = mode == VIDEO;
    visible(top, !rec);
    visible(clock, rec);
    visible(modeBar, !rec);
    visible(manual, mode == PRO);
    visible(audio, movie && !rec);
    if (rec) {
      thumb.setVisibility(View.GONE);
      albumIcon.setVisibility(View.GONE);
    } else {
      visible(thumb, thumb.getDrawable() != null);
      visible(albumIcon, thumb.getDrawable() == null);
    }
    if (!rec && !swap.key.equals("switch")) swap.setRotation(0);
    swap.set(rec ? state == PAUSED ? "play" : "pause" : "switch", WHITE);
    swap.setContentDescription(rec ? state == PAUSED ? "Resume" : "Pause" : "Switch camera");
    if (rec) swap.setRotation(0);
    shutter.show(movie, rec);
    shutter.setAlpha(state == READY || state == RECORDING || state == PAUSED ? 1f : .55f);
    visible(later, !movie && timer == 0);
    visible(delayText, !movie && timer != 0);
    visible(quality, movie);
    delayText.setText(timer + " s");
    quality.setText(lapse() > 1 ? lapse() + "× TL" : format == null ? "Video" : format.compact());
    flash.set(
        new String[] {"flashOff", "auto", "flash", "torch"}[options.flash],
        options.flash == 0 ? WHITE : GOLD);
    flash.setAlpha(lens != null && !lens.flash ? .38f : 1);
    ratioText.setText(displayRatio());
    audio.set(hasMic() ? "mic" : "mute", hasMic() ? WHITE : GOLD);
    for (int i = 0; i < 3; i++) {
      modes[i].setTextColor(i == mode ? GOLD : WHITE);
      modes[i].setSelected(i == mode);
    }
    guide.grid = pref("grid", false);
    guide.level = pref("level", false);
    guide.invalidate();
    pro[0].setText("ISO\n" + (options.iso == 0 ? "Auto" : options.iso));
    pro[1].setText("S\n" + speed(options.shutter));
    pro[2].setText("EV\n" + evLabel(options.ev));
    pro[3].setText("AF\n" + (options.focus < 0 ? "Auto" : Math.round(options.focus * 100) + "%"));
    pro[4].setText("WB\n" + wb(options.wb));
    refreshGPS();
  }

  private void buildZoom() {
    zoomBar.removeAllViews();
    ArrayList<Float> items = new ArrayList<>();
    if (lens.minZoom < .99f) items.add(lens.minZoom);
    items.add(1f);
    for (float n : new float[] {2, 3, 5}) if (n <= lens.maxZoom && items.size() < 4) items.add(n);
    if (lens.maxZoom > 1 && lens.maxZoom < 2) items.add(lens.maxZoom);
    factors = new float[items.size()];
    zooms = new TextView[items.size()];
    for (int i = 0; i < factors.length; i++) {
      float n = items.get(i);
      factors[i] = n;
      TextView z = label(this, "", 13, WHITE, true);
      z.setContentDescription("Zoom " + n + " times");
      click(z, () -> zoom(n));
      z.setOnLongClickListener(
          v -> {
            zoomMenu();
            return true;
          });
      zoomBar.addView(z, d(43), d(37));
      zooms[i] = z;
    }
    zoomText();
  }

  private void zoomText() {
    int best = 0;
    for (int i = 1; i < factors.length; i++)
      if (Math.abs(options.zoom - factors[i]) < Math.abs(options.zoom - factors[best])) best = i;
    for (int i = 0; i < factors.length; i++) {
      float v = i == best ? options.zoom : factors[i];
      String s =
          v == Math.round(v)
              ? Integer.toString(Math.round(v))
              : String.format(Locale.US, "%.1f", v);
      zooms[i].setText(s + (i == best ? "×" : ""));
      zooms[i].setTextColor(i == best ? GOLD : WHITE);
      zooms[i].setBackground(i == best ? round(0xea333437, d(24)) : null);
    }
  }

  void zoom(float amount) {
    if (lens == null) return;
    options.zoom = Math.min(lens.maxZoom, Math.max(lens.minZoom, amount));
    zoomText();
    engine.update(options);
  }

  private void touch() {
    ScaleGestureDetector scale =
        new ScaleGestureDetector(
            this,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
              public boolean onScaleBegin(ScaleGestureDetector d) {
                scaling = true;
                return true;
              }

              public boolean onScale(ScaleGestureDetector d) {
                zoom(options.zoom * d.getScaleFactor());
                return true;
              }
            });
    GestureDetector swipe =
        new GestureDetector(
            this,
            new GestureDetector.SimpleOnGestureListener() {
              int start;

              public boolean onDown(MotionEvent e) {
                scaling = false;
                start = options.ev;
                return true;
              }

              public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!scaling) target(e, false);
                return true;
              }

              public boolean onDoubleTap(MotionEvent e) {
                if (!busy()) flip();
                return true;
              }

              public void onLongPress(MotionEvent e) {
                if (!scaling) target(e, true);
              }

              public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (!scaling
                    && a != null
                    && Math.abs(vx) > Math.abs(vy)
                    && Math.abs(b.getX() - a.getX()) > d(42)) select(mode + (vx < 0 ? 1 : -1));
                return true;
              }

              public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (a == null
                    || scaling
                    || lens == null
                    || options.locked
                    || lens.ev.getUpper() == 0) return false;
                float move = a.getY() - b.getY();
                if (Math.abs(move) > Math.abs(a.getX() - b.getX()) * 1.8
                    && Math.abs(move) > d(18)) {
                  int ev =
                      lens.ev.clamp(start + Math.round(move / (d(72) * Math.max(.1f, lens.step))));
                  if (options.ev != ev) {
                    options.ev = ev;
                    engine.update(options);
                    pro[2].setText("EV\n" + evLabel(ev));
                    message("Exposure  " + evLabel(ev));
                  }
                }
                return true;
              }
            });
    stage.setOnTouchListener(
        (v, e) -> {
          scale.onTouchEvent(e);
          swipe.onTouchEvent(e);
          return true;
        });
    stage.setClickable(true);
  }

  private void target(MotionEvent e, boolean hold) {
    if (lens == null || view.getWidth() == 0) return;
    options.locked = hold;
    visible(lock, hold);
    engine.focus(
        (e.getX() - view.getLeft()) / view.getWidth(),
        (e.getY() - view.getTop()) / view.getHeight(),
        hold);
    int size = d(63);
    place(
        reticle,
        stage.getLeft() + (int) e.getX() - size / 2,
        stageY + (int) e.getY() - size / 2,
        size,
        size);
    reticle.setVisibility(View.VISIBLE);
    reticle.animate().cancel();
    reticle.setAlpha(1);
    reticle.setScaleX(1.24f);
    reticle.setScaleY(1.24f);
    reticle
        .animate()
        .scaleX(1)
        .scaleY(1)
        .setStartDelay(0)
        .setDuration(175)
        .withEndAction(
            () -> {
              if (!options.locked)
                reticle.animate().alpha(0).setStartDelay(1100).setDuration(280).start();
            })
        .start();
  }

  private Sheet sheet(String title) {
    return new Sheet(this, title, prefs);
  }

  private void flashMenu() {
    if (lens == null || !lens.flash) {
      message("Flash unavailable on this lens");
      return;
    }
    Sheet s = sheet("Flash");
    for (int i : new int[] {0, 1, 2, 3}) {
      if (mode == VIDEO && (i == 1 || i == 2)) continue;
      if (i == 1 && mode == PRO && (options.iso != 0 || options.shutter != 0)) continue;
      s.choice(
          new String[] {"Off", "Auto", "On", "Torch"}[i],
          "",
          options.flash == i,
          () -> {
            options.flash = i;
            controls();
          });
    }
    s.show();
  }

  private void timerMenu() {
    Sheet s = sheet("Self timer");
    for (int v : new int[] {0, 3, 5, 10})
      s.choice(
          v == 0 ? "Off" : v + " seconds",
          null,
          v == timer,
          () -> {
            timer = v;
            prefs.edit().putInt("timer", v).apply();
            refreshControls();
          });
    s.show();
  }

  private void ratioMenu() {
    if (mode == VIDEO && !pref("videoStamp", true)) {
      message("Direct video uses the camera’s native ratio");
      return;
    }
    Sheet s = sheet("Aspect ratio");
    String[] list =
        mode == VIDEO
            ? new String[] {"Native", "3:4", "1:1", "Full"}
            : new String[] {"3:4", "9:16", "1:1", "Full", "Native"};
    for (String value : list) {
      String label =
          value.equals("Native")
              ? mode == VIDEO ? "Native video" : "Full sensor ratio"
              : value.equals("Full") ? "Full screen" : value;
      s.choice(
          label,
          value.equals("Native") ? "No crop" : null,
          ratio().equals(value),
          () -> {
            prefs.edit().putString(keyRatio(), value).apply();
            refreshControls();
            layout();
          });
    }
    if (mode == VIDEO)
      s.note("Cropped video uses a smaller output frame. Native keeps the selected resolution.");
    s.show();
  }

  private void zoomMenu() {
    if (lens == null || busy() || lens.maxZoom <= lens.minZoom) return;
    Sheet s = sheet("Zoom");
    float min = lens.minZoom, delta = lens.maxZoom - min;
    s.slider(
        200,
        Math.round((options.zoom - min) / delta * 200),
        i -> String.format(Locale.US, "%.1f×", min + delta * i / 200),
        i -> zoom(min + delta * i / 200));
    s.choice("Reset to 1×", null, false, () -> zoom(1));
    s.show();
  }

  private void lensesMenu() {
    if (lens == null) return;
    Sheet s = sheet("Camera");
    for (Lens l : lenses)
      s.choice(l.description(), "Camera " + l.id, l == lens, () -> changeLens(l));
    s.show();
  }

  private void lapseMenu() {
    Sheet s = sheet("Video speed");
    for (int n : new int[] {1, 2, 5, 10, 30, 60}) {
      s.choice(
          n == 1 ? "Normal video" : n + "× time-lapse",
          n == 1 ? "Use the microphone setting" : "No audio",
          lapse() == n,
          () -> {
            prefs.edit().putInt("lapse", n).apply();
            refreshControls();
          });
    }
    s.note(
        "Time-lapse compresses a long recording into a short silent clip. Record for at least one"
            + " full playback second.");
    s.show();
  }

  private void qualityMenu() {
    if (lens == null) return;
    Sheet s = sheet("Video quality");
    s.link("Video speed", lapse() == 1 ? "Normal" : lapse() + "× time-lapse", this::lapseMenu);
    if (format == null) s.note("No compatible recording setting on this lens.");
    for (Lens.Movie f : lens.formats) {
      s.choice(
          f.label(),
          f.size.getWidth()
              + " × "
              + f.size.getHeight()
              + (f.codec == android.media.MediaRecorder.VideoEncoder.HEVC ? "   HEVC" : "   H.264"),
          f == format,
          () -> {
            prefs.edit().putString("movie." + lens.id, f.key()).apply();
            format = f;
            prefs.edit().putString("videoRatio", "Native").apply();
            if (mode == VIDEO) open();
          });
    }
    s.note(
        "Frame rates are targets. Light, temperature and combined camera streams affect"
            + " recording.");
    s.show();
  }

  private void sizeMenu() {
    if (lens == null) return;
    Sheet s = sheet("Photo resolution");
    for (Size size : lens.photos) {
      s.choice(
          Lens.mp(size),
          size.getWidth() + " × " + size.getHeight(),
          size.equals(picture),
          () -> {
            prefs.edit().putString("photo." + lens.id, size.toString()).apply();
            picture = size;
            if (mode != VIDEO) open();
          });
    }
    s.note(
        "Sizes are before cropping. Very large stamped photos may be reduced to fit available"
            + " memory.");
    s.show();
  }

  void controls() {
    engine.update(options);
    refreshControls();
  }

  private String speed(long n) {
    if (n <= 0) return "Auto";
    return n >= 1000000000L ? (n / 1000000000L) + " s" : "1/" + Math.round(1e9 / n);
  }

  private String evLabel(int ev) {
    return String.format(Locale.US, "%+.1f", lens == null ? 0f : ev * lens.step);
  }

  private String wb(int v) {
    switch (v) {
      case 2:
        return "Bulb";
      case 3:
        return "Fluor.";
      case 4:
        return "Warm";
      case 5:
        return "Day";
      case 6:
        return "Cloud";
      case 7:
        return "Dusk";
      case 8:
        return "Shade";
      default:
        return "Auto";
    }
  }

  private void proMenu(int which) {
    if (lens == null) return;
    Sheet s =
        sheet(
            new String[] {"ISO", "Shutter speed", "Exposure", "Manual focus", "White balance"}
                [which]);
    if (which <= 1 && !lens.manual) {
      message("Manual exposure unavailable on this camera");
      return;
    }
    switch (which) {
      case 0:
        s.choice(
            "Auto",
            "Also resets shutter speed",
            options.iso == 0,
            () -> {
              options.iso = 0;
              options.shutter = 0;
              controls();
            });
        LinkedHashSet<Integer> choices = new LinkedHashSet<>();
        choices.add(lens.iso.getLower());
        for (int i : new int[] {50, 100, 200, 400, 800, 1600, 3200, 6400, 12800})
          if (lens.iso.contains(i)) choices.add(i);
        choices.add(lens.iso.getUpper());
        for (int i : choices)
          s.choice(
              "ISO " + i,
              null,
              options.iso == i,
              () -> {
                options.iso = i;
                if (options.shutter == 0) options.shutter = lens.shutter.clamp(10000000L);
                controls();
              });
        break;
      case 1:
        s.choice(
            "Auto",
            "Also resets ISO",
            options.shutter == 0,
            () -> {
              options.iso = 0;
              options.shutter = 0;
              controls();
            });
        for (int denominator :
            new int[] {
              8000, 4000, 2000, 1000, 500, 250, 125, 100, 60, 50, 30, 15, 8, 4, 2, 1, -2, -4
            }) {
          long n = denominator < 0 ? -1000000000L * denominator : 1000000000L / denominator;
          if (lens.shutter.contains(n))
            s.choice(
                speed(n),
                null,
                n == options.shutter,
                () -> {
                  options.shutter = n;
                  if (options.iso == 0) options.iso = lens.iso.clamp(200);
                  controls();
                });
        }
        break;
      case 2:
        if (lens.ev.getUpper() == 0) {
          message("Exposure adjustment unavailable");
          return;
        }
        if (options.iso > 0 || options.shutter > 0)
          s.note("Adjusting EV switches ISO and shutter speed to auto.");
        int low = lens.ev.getLower();
        s.slider(
            lens.ev.getUpper() - low,
            options.ev - low,
            v -> evLabel(v + low),
            v -> {
              options.ev = v + low;
              options.iso = 0;
              options.shutter = 0;
              controls();
            });
        s.choice(
            "Reset exposure",
            null,
            false,
            () -> {
              options.ev = 0;
              controls();
            });
        break;
      case 3:
        if (lens.focus == 0) {
          message("Manual focus unavailable on this lens");
          return;
        }
        s.slider(
            100,
            Math.max(0, Math.round(options.focus * 100)),
            v -> v == 0 ? "Infinity" : v == 100 ? "Near" : v + "%",
            v -> {
              options.focus = v / 100f;
              controls();
            });
        s.choice(
            "Autofocus",
            null,
            options.focus < 0,
            () -> {
              options.focus = -1;
              controls();
            });
        break;
      case 4:
        for (int v : new int[] {1, 2, 3, 4, 5, 6, 7, 8})
          if (Lens.has(lens.awb, v))
            s.choice(
                new String[] {
                      "",
                      "Auto",
                      "Incandescent",
                      "Fluorescent",
                      "Warm fluorescent",
                      "Daylight",
                      "Cloudy",
                      "Twilight",
                      "Shade"
                    }
                    [v],
                null,
                options.wb == v,
                () -> {
                  options.wb = v;
                  controls();
                });
    }
    s.show();
  }

  private void scenes() {
    Sheet s = sheet("Scene");
    for (int v : new int[] {0, 18, 5, 3, 4, 13, 10}) {
      if (v != 0 && !Lens.has(lens.scene, v)) continue;
      String name =
          v == 0
              ? "Auto"
              : v == 18
                  ? "HDR"
                  : v == 5
                      ? "Night"
                      : v == 3 ? "Portrait" : v == 4 ? "Landscape" : v == 13 ? "Sports" : "Sunset";
      s.choice(
          name,
          "",
          options.scene == v,
          () -> {
            options.scene = v;
            controls();
          });
    }
    s.show();
  }

  private void enableGPS() {
    bool("gps", true);
    if (!geo.allowed()
        && pref("locAsked", false)
        && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION))
      permissions();
    else askLocation();
  }

  private void gpsMenu() {
    Sheet s = sheet("Location & stamp");
    Location l = geo.fresh();
    if (l == null)
      s.link(
          !geo.active()
              ? "Enable location"
              : !geo.enabled() ? "Turn on phone location" : "Waiting for location",
          !geo.active()
              ? "Use GPS while the camera is open"
              : !geo.enabled()
                  ? "Open location settings"
                  : "Try an open area with a clear view of the sky",
          this::enableGPS);
    else {
      String coordinate = String.format(Locale.US, "%.6f, %.6f", l.getLatitude(), l.getLongitude());
      s.link(
          coordinate,
          "View map here"
              + (l.hasAccuracy()
                  ? "   ·   ±" + Math.max(1, Math.round(l.getAccuracy())) + " m"
                  : ""),
          () -> PlaceView.open(this, l));
    }
    if (geo.active())
      s.toggle(
          "Use location",
          "Only while the camera is open",
          "gps",
          true,
          () -> {
            if (pref("gps", true)) enableGPS();
            else {
              bool("strict", false);
              bool("requireMap", false);
              geo.start();
              refreshGPS();
            }
          });
    s.toggle(
        "Map stamp",
        "Show a red pin and nearby streets or satellite imagery. Shares the map area and IP with"
            + " OpenStreetMap or EOX.",
        "map",
        false,
        () -> {
          if (!pref("map", false)) {
            geo.maps.clear();
            bool("requireMap", false);
          } else {
            bool("stamp", true);
            geo.maps.retry();
          }
          refreshGPS();
          s.dismiss();
          gpsMenu();
        });
    if (pref("map", false)) {
      if (l != null && !StreetMap.usable(l))
        s.note("A map needs a fix within 250 m. Allow precise location and try again outdoors.");
      s.link(
          "Map style & zoom",
          pref("satellite", false)
              ? "Satellite  ·  2016"
              : "Street  ·  zoom " + prefs.getInt("mapZoom", 17),
          this::mapMenu);
      s.toggle(
          "Require map",
          "Wait for a map before a stamped photo or the start of a stamped video",
          "requireMap",
          false,
          null);
    }
    s.toggle(
        "Visible stamp", "Print selected details on the image", "stamp", true, this::refreshGPS);
    s.link("Customize stamp", "Note, address, Plus Code and sensors", this::stampMenu);
    s.toggle(
        "Weather",
        "Temperature, humidity and wind from Open-Meteo. Sends rounded coordinates. Free for"
            + " noncommercial use.",
        "weather",
        false,
        () -> {
          if (!pref("weather", false)) geo.weather.clear();
          refreshGPS();
        });
    s.toggle(
        "GPS in file details",
        "Embed coordinates even if the stamp is hidden",
        "metadata",
        true,
        null);
    if (geo.active()) {
      s.toggle(
          "Require a GPS fix",
          "Block capture while location is unavailable",
          "strict",
          false,
          null);
      s.toggle(
          "Look up place names",
          "Android’s address service may use the internet",
          "address",
          true,
          () -> {
            geo.start();
            refreshGPS();
          });
    }
    s.link("Data sources", "Map and weather credits", this::credits);
    s.note(
        "When location is off, no coordinates are saved. Shared files can reveal your location"
            + " through visible text and metadata.");
    s.show();
  }

  private void credits() {
    Sheet s = sheet("Data sources");
    s.note("Street map © OpenStreetMap contributors · ODbL. Tiles from tile.openstreetmap.org.");
    s.link(
        "OpenStreetMap",
        "openstreetmap.org/copyright",
        () -> web("https://www.openstreetmap.org/copyright"));
    s.note(
        "Sentinel-2 cloudless by EOX IT Services GmbH (Contains modified Copernicus Sentinel data"
            + " 2016). The app crops tiles and adds a location marker.");
    s.link(
        "Satellite imagery",
        "EOX · 2016 mosaic · CC BY 4.0",
        () -> web("https://cloudless.eox.at/"));
    s.link(
        "Weather by Open-Meteo",
        "Local model estimates rounded for display · CC BY 4.0",
        () -> web("https://open-meteo.com/"));
    s.link(
        "CC BY 4.0",
        "Attribution licence",
        () -> web("https://creativecommons.org/licenses/by/4.0/"));
    s.show();
  }

  private void web(String url) {
    try {
      startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    } catch (Exception noBrowser) {
      message(url);
    }
  }

  private void mapMenu() {
    Sheet s = sheet("Map style & zoom");
    boolean sat = pref("satellite", false);
    int zoom = prefs.getInt("mapZoom", 17);
    s.section("STREET  ·  OPENSTREETMAP");
    int[] levels = {14, 16, 17, 18};
    String[] labels = {"Town", "Neighbourhood", "Street", "Close up"};
    for (int i = 0; i < levels.length; i++) {
      int z = levels[i];
      s.choice(
          labels[i],
          "Zoom " + z,
          !sat && zoom == z,
          () -> {
            prefs.edit().putBoolean("satellite", false).putInt("mapZoom", z).apply();
            geo.maps.retry();
            refreshGPS();
          });
    }
    s.section("SATELLITE  ·  EOX");
    s.choice(
        "Satellite 2016",
        "Sentinel-2 cloudless · 10 m imagery. Older landmarks and roads may differ.",
        sat,
        () -> {
          bool("satellite", true);
          geo.maps.retry();
          refreshGPS();
        });
    s.note(
        "The tip of the pin is the phone’s reported position. The blue circle shows the accuracy"
            + " estimate. The map can zoom out for a less precise fix.");
    s.link(
        "Refresh map",
        "Retry if your connection has returned",
        () -> {
          geo.maps.retry();
          refreshGPS();
        });
    s.show();
  }

  private void stampMenu() {
    Sheet s = sheet("Customize stamp");
    s.link(
        "Custom label",
        prefs.getString("label", "").isEmpty() ? "Use place name" : prefs.getString("label", ""),
        () -> {
          Sheet input = sheet("Custom label");
          input.custom(
              prefs.getString("label", ""),
              text -> {
                prefs.edit().putString("label", text).apply();
                refreshGPS();
              });
          input.show();
        });
    s.link(
        "Note",
        prefs.getString("stampNote", "").isEmpty()
            ? "Optional line on a location stamp"
            : prefs.getString("stampNote", ""),
        () -> {
          Sheet text = sheet("Stamp note");
          text.editText(
              prefs.getString("stampNote", ""),
              "Short note",
              "Save note",
              "Leave blank to remove the note",
              note -> {
                prefs.edit().putString("stampNote", note).apply();
                refreshGPS();
              });
          text.show();
        });
    s.section("DETAILS");
    s.toggle(
        "Plus Code",
        "Full location code calculated offline",
        "plus",
        pref("map", false),
        this::refreshGPS);
    s.toggle(
        "Magnetic field",
        "Field strength in µT when a sensor is available",
        "field",
        false,
        () -> {
          geo.watchField();
          refreshGPS();
        });
    String[] names = {
      "Coordinates",
      "Full address",
      "Date and time",
      "GPS accuracy",
      "Altitude",
      "Speed",
      "Compass heading"
    };
    String[] keys = {"coordinates", "full", "date", "accuracy", "alt", "speed", "bearing"};
    for (int i = 0; i < keys.length; i++)
      s.toggle(
          names[i],
          i == 1
              ? "When available from Android"
              : i == 6 ? "Magnetic heading of the rear camera" : null,
          keys[i],
          i == 0 || i == 2 || (pref("map", false) && (i == 1 || i == 3 || i == 4 || i == 6)),
          this::refreshGPS);
    s.section("STYLE");
    s.toggle("Compact text", null, "small", false, this::refreshGPS);
    s.toggle("Dark background", "For the text-only style", "card", false, this::refreshGPS);
    s.toggle("Place on the right", null, "right", false, this::refreshGPS);
    s.toggle(
        "Degrees, minutes, seconds",
        "Instead of decimal coordinates",
        "dms",
        false,
        this::refreshGPS);
    s.toggle("Year first", "YYYY-MM-DD", "isoDate", false, this::refreshGPS);
    s.show();
  }

  private void settings() {
    Sheet s = sheet("Camera settings");
    s.link(
        "Location & stamp",
        pref("stamp", true) ? "Customize visible details" : "Visible stamp off",
        this::gpsMenu);
    if (lens != null) {
      s.link("Camera", lens.description(), this::lensesMenu);
      s.link(
          "Photo resolution",
          Lens.mp(picture) + "  ·  " + picture.getWidth() + " × " + picture.getHeight(),
          this::sizeMenu);
      if (mode == PHOTO && lens.scene != null && lens.scene.length > 1)
        s.link("Scene", "Hardware photo modes", this::scenes);
      if (format != null) s.link("Video quality", format.label(), this::qualityMenu);
      if (format != null)
        s.link("Video speed", lapse() == 1 ? "Normal" : lapse() + "× time-lapse", this::lapseMenu);
      if (lens.eis || lens.ois)
        s.toggle(
            "Stabilization",
            "Use available optical or video stabilization",
            "stabilize",
            true,
            () -> {
              options.stabilize = pref("stabilize", true);
              controls();
            });
    }
    s.section("VIEWFINDER");
    s.toggle("Grid", null, "grid", false, this::refreshControls);
    s.toggle("Horizon level", null, "level", false, this::refreshControls);
    s.toggle("Volume keys as shutter", null, "volume", true, null);
    s.section("SAVING");
    s.toggle(
        "Keep original photo", "Also save an uncropped, unstamped copy", "original", false, null);
    s.toggle(
        "Direct video",
        "Skip the overlay and crop for faster recording",
        "direct",
        false,
        () -> {
          bool("videoStamp", !pref("direct", false));
          refreshControls();
          layout();
        });
    s.note("Direct mode can still save GPS in file details.");
    s.toggle("Save route with video", "Export GPX to Downloads/GPS Camera", "track", false, null);
    s.link(
        "Camera gestures",
        "Focus, zoom and quick controls",
        () -> {
          Sheet help = sheet("Camera gestures");
          help.note(
              "Tap to focus. Hold to lock metering and focus. Tap again to release. Swipe up or"
                  + " down to adjust exposure.");
          help.note("Hold the shutter in Photo or Pro for a continuous burst. Release to stop.");
          help.note(
              "Pinch to zoom, or hold a zoom value for a slider. Swipe across the preview to change"
                  + " modes.");
          help.note(
              "Double tap to flip cameras. Hold the flip button to see every lens the phone"
                  + " exposes.");
          help.note(
              "Turn your phone sideways before capturing a landscape shot. Video orientation locks"
                  + " when recording starts.");
          help.note(
              "Tap the thumbnail to preview your latest shot, or hold it to open the gallery.");
          help.show();
        });
    s.note("GPS Camera  1.3   ·   DCIM/GPS Camera");
    s.show();
  }
}
