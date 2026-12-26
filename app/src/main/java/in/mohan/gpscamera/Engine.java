package in.mohan.gpscamera;

import static android.hardware.camera2.CaptureRequest.*;

import android.annotation.SuppressLint;
import android.content.*;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.*;
import android.util.*;
import android.view.Surface;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

final class Engine {
  static final int VIDEO = 0, PHOTO = 1, PRO = 2;
  static final int CLOSED = 0,
      OPENING = 1,
      READY = 2,
      STARTING = 3,
      RECORDING = 4,
      PAUSED = 5,
      STOPPING = 6,
      ERROR = 7;

  static class Options {
    int flash, ev, iso, wb = 1, scene;
    long shutter;
    boolean stabilize = true, locked;
    float focus = -1, zoom = 1;

    Options copy() {
      Options o = new Options();
      o.flash = flash;
      o.ev = ev;
      o.iso = iso;
      o.wb = wb;
      o.scene = scene;
      o.shutter = shutter;
      o.stabilize = stabilize;
      o.locked = locked;
      o.focus = focus;
      o.zoom = zoom;
      return o;
    }
  }

  interface Events {
    void state(int state, String reason);

    void setup(Lens lens, List<Lens> choices, Size size, Size still, Lens.Movie movie);

    void saved(Store.Result result);

    void message(String message);

    void snapped();
  }

  private final Events events;
  private final Context app;
  private final SharedPreferences prefs;
  private final HandlerThread thread =
      new HandlerThread("Camera controls", android.os.Process.THREAD_PRIORITY_DISPLAY);
  private final Handler cam, main = new Handler(Looper.getMainLooper());
  private final ExecutorService disk = Executors.newSingleThreadExecutor();
  private final AtomicInteger writing = new AtomicInteger();
  private final CameraManager manager;
  private final ArrayList<Lens> lenses = new ArrayList<>();
  private int serial, sessionId, mode, state, focusId;
  private boolean active;
  private Lens lens;
  private Size preview, picture;
  private Lens.Movie format;
  private CameraDevice camera;
  private CameraCaptureSession session;
  private SurfaceTexture texture;
  private Surface screen;
  private ImageReader reader;
  private Recorder record;
  private Options opts = new Options();
  private Store.Shot shot;
  private MeteringRectangle[] area;
  private boolean focusing;
  private volatile Options incoming;
  private final Runnable change =
      () -> {
        opts = incoming;
        apply();
      };

  Engine(Context context, SharedPreferences p, Events listener) {
    events = listener;
    prefs = p;
    app = context.getApplicationContext();
    manager = app.getSystemService(CameraManager.class);
    thread.start();
    cam = new Handler(thread.getLooper());
  }

  private void send(int next, String message) {
    state = next;
    main.post(() -> events.state(next, message));
  }

  private void tip(String message) {
    main.post(() -> events.message(message));
  }

  private void saved(Store.Result result) {
    main.post(() -> events.saved(result));
  }

  @SuppressLint("MissingPermission")
  void open(SurfaceTexture tex, String id, int requested, Options options) {
    Options controls = options.copy();
    cam.post(
        () -> {
          if (record != null) return;
          int token = ++serial;
          active = true;
          send(OPENING, null);
          try {
            if (lenses.isEmpty()) {
              for (String name : manager.getCameraIdList())
                try {
                  lenses.add(new Lens(manager, name));
                } catch (Exception e) {
                  Log.w("GPSCamera", "Skipped camera " + name, e);
                }
            }
            if (lenses.isEmpty()) throw new IllegalStateException("No camera found");
            Lens next = null;
            for (Lens c : lenses)
              if (c.id.equals(id)) {
                next = c;
                break;
              }
            if (next == null)
              for (Lens c : lenses)
                if (!c.front) {
                  next = c;
                  break;
                }
            if (next == null) next = lenses.get(0);
            boolean reuse = camera != null && lens == next && tex == texture;
            endSession(true);
            if (!reuse) closeCamera();
            opts = controls;
            mode = requested;
            texture = tex;
            lens = next;
            area = null;
            focusing = false;
            focusId++;
            picture = lens.picture(prefs.getString("photo." + lens.id, ""));
            format = lens.movie(prefs.getString("movie." + lens.id, ""));
            boolean movie = mode == VIDEO && format != null;
            preview = lens.preview(movie ? format.size : picture, movie ? format.fps : 30);
            texture.setDefaultBufferSize(preview.getWidth(), preview.getHeight());
            screen = new Surface(texture);
            List<Lens> list = new ArrayList<>(lenses);
            Lens selected = lens;
            Size size = preview, jpeg = picture;
            Lens.Movie option = format;
            main.post(() -> events.setup(selected, list, size, jpeg, option));
            if (reuse) configure(false);
            else
              manager.openCamera(
                  lens.id,
                  new CameraDevice.StateCallback() {
                    @Override
                    public void onOpened(CameraDevice d) {
                      if (!active || token != serial) {
                        d.close();
                        return;
                      }
                      camera = d;
                      configure(false);
                    }

                    private void lost(CameraDevice d, String reason) {
                      if (d == camera || (token == serial && camera == null)) {
                        d.close();
                        camera = null;
                        if (active) fail(reason);
                      } else d.close();
                    }

                    @Override
                    public void onDisconnected(CameraDevice d) {
                      lost(d, "Camera disconnected");
                    }

                    @Override
                    public void onError(CameraDevice d, int error) {
                      lost(
                          d,
                          error == 1 || error == 2
                              ? "Camera in use by another app"
                              : "Camera unavailable");
                    }
                  },
                  cam);
          } catch (Exception e) {
            Log.e("GPSCamera", "Opening camera", e);
            fail("Couldn’t open this camera");
          }
        });
  }

  private void configure(boolean recording) {
    if (camera == null || !active || screen == null) return;
    final int id = ++sessionId;
    try {
      List<Surface> out = new ArrayList<>();
      out.add(screen);
      if (recording) out.add(record.output);
      else if (mode != VIDEO) {
        reader =
            ImageReader.newInstance(picture.getWidth(), picture.getHeight(), ImageFormat.JPEG, 3);
        reader.setOnImageAvailableListener(this::image, cam);
        out.add(reader.getSurface());
      }
      camera.createCaptureSession(
          out,
          new CameraCaptureSession.StateCallback() {
            @Override
            public void onConfigured(CameraCaptureSession result) {
              if (!active || id != sessionId || camera == null) {
                result.close();
                return;
              }
              session = result;
              try {
                repeat();
                if (recording) {
                  record.start();
                  send(RECORDING, null);
                } else send(READY, null);
              } catch (Exception e) {
                Log.e("GPSCamera", "Camera startup", e);
                rejected(recording);
              }
            }

            @Override
            public void onConfigureFailed(CameraCaptureSession bad) {
              bad.close();
              if (id == sessionId && active) rejected(recording);
            }
          },
          cam);
    } catch (Exception e) {
      Log.e("GPSCamera", "Session creation", e);
      rejected(recording);
    }
  }

  private void rejected(boolean movie) {
    if (movie) stopClip("Try a lower quality or direct video");
    else fail("Camera rejected this size. Choose another resolution.");
  }

  void photoMode(int selected, Options options) {
    Options copy = options.copy();
    cam.post(
        () -> {
          if (mode == VIDEO || state != READY) return;
          mode = selected;
          opts = copy;
          area = null;
          focusing = false;
          focusId++;
          apply();
        });
  }

  void update(Options options) {
    incoming = options.copy();
    cam.removeCallbacks(change);
    cam.post(change);
  }

  private void apply() {
    if (session == null || camera == null) return;
    try {
      repeat();
    } catch (Exception e) {
      Log.w("GPSCamera", "Camera controls", e);
      tip("This control is unavailable");
    }
  }

  private void repeat() throws CameraAccessException {
    CaptureRequest.Builder b = request(false);
    session.setRepeatingRequest(b.build(), null, cam);
  }

  private Rect crop() {
    Rect r = lens.active;
    float zoom = Math.max(1, opts.zoom);
    int x = (int) (r.width() / zoom * .5f), y = (int) (r.height() / zoom * .5f);
    return new Rect(r.centerX() - x, r.centerY() - y, r.centerX() + x, r.centerY() + y);
  }

  private CaptureRequest.Builder request(boolean still) throws CameraAccessException {
    boolean movie = mode == VIDEO, isRec = record != null;
    int template =
        still
            ? CameraDevice.TEMPLATE_STILL_CAPTURE
            : isRec ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW;
    CaptureRequest.Builder b = camera.createCaptureRequest(template);
    b.addTarget(still ? reader.getSurface() : screen);
    if (isRec && !still) b.addTarget(record.output);
    b.set(CONTROL_MODE, CONTROL_MODE_AUTO);
    if (Build.VERSION.SDK_INT >= 30
        && lens.cc.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) != null)
      b.set(CONTROL_ZOOM_RATIO, Math.max(lens.minZoom, Math.min(opts.zoom, lens.maxZoom)));
    else if (lens.active != null && lens.maxZoom > 1) b.set(SCALER_CROP_REGION, crop());
    if (lens.ois)
      b.set(LENS_OPTICAL_STABILIZATION_MODE, opts.stabilize && !(movie && lens.eis) ? 1 : 0);
    if (movie && lens.eis) b.set(CONTROL_VIDEO_STABILIZATION_MODE, opts.stabilize ? 1 : 0);
    if (isRec && format != null) b.set(CONTROL_AE_TARGET_FPS_RANGE, format.range);
    boolean manual = mode == PRO && lens.manual && (opts.iso > 0 || opts.shutter > 0);
    if (manual) {
      b.set(CONTROL_AE_MODE, CONTROL_AE_MODE_OFF);
      b.set(SENSOR_SENSITIVITY, lens.iso.clamp(opts.iso > 0 ? opts.iso : 200));
      long exposure = lens.shutter.clamp(opts.shutter > 0 ? opts.shutter : 10000000L);
      b.set(SENSOR_EXPOSURE_TIME, still ? exposure : Math.min(exposure, 100000000L));
      Long max = lens.cc.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION);
      if (max != null)
        b.set(
            SENSOR_FRAME_DURATION,
            Math.min(max, Math.max(33333333L, still ? exposure : Math.min(exposure, 100000000L))));
    } else {
      int ae = CONTROL_AE_MODE_ON;
      if (!movie && lens.flash && opts.flash == 1) ae = CONTROL_AE_MODE_ON_AUTO_FLASH;
      if (!movie && lens.flash && opts.flash == 2) ae = CONTROL_AE_MODE_ON_ALWAYS_FLASH;
      if (!Lens.has(lens.cc.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES), ae))
        ae = CONTROL_AE_MODE_ON;
      b.set(CONTROL_AE_MODE, ae);
      b.set(CONTROL_AE_EXPOSURE_COMPENSATION, lens.ev.clamp(opts.ev));
      if (lens.evLock) b.set(CONTROL_AE_LOCK, opts.locked);
    }
    if (lens.flash) {
      if (opts.flash == 3) b.set(FLASH_MODE, FLASH_MODE_TORCH);
      else if (manual && still && opts.flash == 2) b.set(FLASH_MODE, FLASH_MODE_SINGLE);
      else if (opts.flash == 0) b.set(FLASH_MODE, FLASH_MODE_OFF);
    }
    if (mode == PRO && Lens.has(lens.awb, opts.wb)) b.set(CONTROL_AWB_MODE, opts.wb);
    if (mode == PHOTO && opts.scene != 0 && Lens.has(lens.scene, opts.scene)) {
      b.set(CONTROL_MODE, CONTROL_MODE_USE_SCENE_MODE);
      b.set(CONTROL_SCENE_MODE, opts.scene);
    }
    if (mode == PRO && opts.focus >= 0 && lens.focus > 0) {
      b.set(CONTROL_AF_MODE, CONTROL_AF_MODE_OFF);
      b.set(LENS_FOCUS_DISTANCE, opts.focus * lens.focus);
    } else {
      int af = movie ? CONTROL_AF_MODE_CONTINUOUS_VIDEO : CONTROL_AF_MODE_CONTINUOUS_PICTURE;
      if (focusing && Lens.has(lens.af, CONTROL_AF_MODE_AUTO)) af = CONTROL_AF_MODE_AUTO;
      if (Lens.has(lens.af, af)) b.set(CONTROL_AF_MODE, af);
      if (area != null && lens.maxAF > 0) b.set(CONTROL_AF_REGIONS, area);
    }
    if (area != null && lens.maxAE > 0) b.set(CONTROL_AE_REGIONS, area);
    if (still) {
      b.set(JPEG_QUALITY, (byte) 98);
      b.set(JPEG_ORIENTATION, 0);
    }
    return b;
  }

  void focus(float u, float v, boolean lock) {
    cam.post(
        () -> {
          if (camera == null || session == null || lens.active == null) return;
          try {
            Rect r =
                Build.VERSION.SDK_INT >= 30
                        && lens.cc.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) != null
                    ? lens.active
                    : crop();
            float x = lens.front ? 1 - u : u, y = v;
            float a = x, b = y;
            switch (lens.rotation) {
              case 90:
                a = y;
                b = 1 - x;
                break;
              case 180:
                a = 1 - x;
                b = 1 - y;
                break;
              case 270:
                a = 1 - y;
                b = x;
                break;
            }
            float ar = Lens.aspect(preview), sensor = r.width() / (float) r.height();
            if (sensor > ar) a = .5f + (a - .5f) * ar / sensor;
            else b = .5f + (b - .5f) * sensor / ar;
            int length = Math.max(4, Math.min(r.width(), r.height()) / 8);
            int left =
                Math.max(
                    r.left,
                    Math.min(r.right - length, r.left + Math.round(a * r.width()) - length / 2));
            int top =
                Math.max(
                    r.top,
                    Math.min(r.bottom - length, r.top + Math.round(b * r.height()) - length / 2));
            area = new MeteringRectangle[] {new MeteringRectangle(left, top, length, length, 950)};
            focusing = true;
            opts.locked = false;
            int seq = ++focusId;
            if (Lens.has(lens.af, CONTROL_AF_MODE_AUTO) && (mode != PRO || opts.focus < 0)) {
              CaptureRequest.Builder f = request(false);
              f.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_CANCEL);
              session.capture(f.build(), null, cam);
              f.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_START);
              session.capture(f.build(), null, cam);
            }
            repeat();
            cam.postDelayed(
                () -> {
                  if (seq != focusId) return;
                  opts.locked = lock;
                  if (!lock) {
                    area = null;
                    focusing = false;
                  }
                  apply();
                },
                lock ? 650 : 3600);
          } catch (Exception ignored) {
            area = null;
            focusing = false;
            apply();
          }
        });
  }

  void shoot(Store.Shot next, boolean burst) {
    cam.post(
        () -> {
          if (state != READY || reader == null || shot != null || writing.get() >= 2) {
            if (!burst) tip("Finishing previous photo");
            return;
          }
          shot = next;
          try {
            if (opts.flash == 1 || opts.flash == 2) {
              CaptureRequest.Builder pre = request(false);
              pre.set(CONTROL_AE_PRECAPTURE_TRIGGER, CONTROL_AE_PRECAPTURE_TRIGGER_START);
              session.capture(pre.build(), null, cam);
              cam.postDelayed(
                  () -> {
                    if (shot == next) expose(next);
                  },
                  420);
            } else expose(next);
          } catch (Exception e) {
            shot = null;
            tip("Couldn’t take this photo");
          }
        });
  }

  private void expose(Store.Shot next) {
    try {
      session.capture(
          request(true).build(),
          new CameraCaptureSession.CaptureCallback() {
            @Override
            public void onCaptureStarted(
                CameraCaptureSession session, CaptureRequest request, long timestamp, long frame) {
              main.post(events::snapped);
            }

            @Override
            public void onCaptureFailed(
                CameraCaptureSession s, CaptureRequest r, CaptureFailure e) {
              if (shot == next) {
                shot = null;
                tip("Capture failed. Try Photo mode.");
              }
            }
          },
          cam);
      cam.postDelayed(
          () -> {
            if (shot == next) {
              shot = null;
              tip("Camera took too long");
            }
          },
          24000);
    } catch (Exception e) {
      shot = null;
      tip("Camera busy. Try again.");
    }
  }

  private void image(ImageReader from) {
    try (Image img = from.acquireNextImage()) {
      if (img == null || shot == null || reader != from) return;
      Store.Shot current = shot;
      shot = null;
      java.nio.ByteBuffer bytes = img.getPlanes()[0].getBuffer();
      byte[] jpeg = new byte[bytes.remaining()];
      bytes.get(jpeg);
      writing.incrementAndGet();
      disk.execute(
          () -> {
            try {
              saved(Store.save(app, jpeg, current));
            } catch (Exception | OutOfMemoryError e) {
              Log.e("GPSCamera", "Photo save", e);
              tip("Couldn’t save photo. Check storage.");
            } finally {
              writing.decrementAndGet();
            }
          });
    } catch (Exception | OutOfMemoryError e) {
      shot = null;
      tip("Try a smaller photo size");
    }
  }

  void startVideo(Mark mark, int orientation, float ratio, boolean mic, boolean burn) {
    cam.post(
        () -> {
          if (state != READY || mode != VIDEO || record != null || format == null) {
            tip("No video mode available");
            return;
          }
          send(STARTING, null);
          endSession(false);
          Recorder next = new Recorder(app);
          record = next;
          try {
            next.prepare(
                format,
                mic,
                mark,
                orientation,
                ratio,
                prefs,
                burn,
                () ->
                    cam.post(
                        () -> {
                          if (record == next) stopClip("Recording interrupted");
                        }));
            configure(true);
          } catch (Exception | OutOfMemoryError e) {
            Log.e("GPSCamera", "Recording start", e);
            stopClip("Try a lower resolution or direct recording");
          }
        });
  }

  void tick(Mark mark, int orientation) {
    cam.post(
        () -> {
          if (record != null) record.tick(mark, orientation);
        });
  }

  void pauseVideo() {
    cam.post(
        () -> {
          if (record == null || !record.started) return;
          try {
            record.pause();
            send(record.paused ? PAUSED : RECORDING, null);
          } catch (Exception e) {
            tip("Pause unavailable");
          }
        });
  }

  void stopVideo() {
    cam.post(() -> stopClip(null));
  }

  private void stopClip(String message) {
    if (record == null) return;
    send(STOPPING, null);
    endSession(false);
    Recorder current = record;
    record = null;
    Store.Result r = current.finish();
    if (r.uri != null) saved(r);
    else if (message == null) message = "Recording too short or storage full";
    if (message != null) tip(message);
    if (active && camera != null) {
      send(OPENING, null);
      configure(false);
    }
  }

  private void endSession(boolean surface) {
    ++sessionId;
    shot = null;
    if (session != null) {
      try {
        session.stopRepeating();
      } catch (Exception ignored) {
      }
      session.close();
      session = null;
    }
    if (reader != null) {
      reader.close();
      reader = null;
    }
    if (surface && screen != null) {
      screen.release();
      screen = null;
    }
  }

  private void closeCamera() {
    if (camera != null) {
      camera.close();
      camera = null;
    }
  }

  private void fail(String reason) {
    shutdown();
    send(ERROR, reason);
  }

  private void shutdown() {
    active = false;
    ++serial;
    focusId++;
    if (record != null) stopClip(null);
    endSession(true);
    closeCamera();
    texture = null;
  }

  void suspend() {
    cam.post(
        () -> {
          shutdown();
          send(CLOSED, null);
        });
  }

  void releaseSurface(SurfaceTexture old) {
    if (!cam.post(
        () -> {
          if (texture == old) shutdown();
          old.release();
        })) old.release();
  }

  void release() {
    cam.post(
        () -> {
          shutdown();
          disk.shutdown();
          thread.quitSafely();
        });
  }
}
