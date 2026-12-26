package in.mohan.gpscamera;

import static android.opengl.EGL14.*;
import static android.opengl.GLES20.*;

import android.graphics.*;
import android.opengl.*;
import android.os.*;
import android.util.Log;
import android.view.Surface;
import java.nio.*;
import java.util.concurrent.*;

/**
 * An external OES texture flows directly from Camera2 to the recorder's EGL surface. The small,
 * premultiplied stamp texture only changes once per second. No YUV readback.
 */
final class VideoPipe {
  private final HandlerThread thread =
      new HandlerThread("Video overlay", android.os.Process.THREAD_PRIORITY_DISPLAY);
  private final Handler gl;
  private EGLDisplay display = EGL_NO_DISPLAY;
  private EGLContext context = EGL_NO_CONTEXT;
  private EGLSurface target = EGL_NO_SURFACE;
  private int cameraProgram, stampProgram;
  private final int[] textures = new int[2];
  private SurfaceTexture input;
  Surface source;
  private final int width, height;
  private int turn, uploadedTurn = -1;
  private final float[] matrix = new float[16], identity = new float[16];
  private FloatBuffer overlay;
  private final FloatBuffer quad = buf(-1, -1, 1, -1, -1, 1, 1, 1);
  private final FloatBuffer cameraUV;
  private final FloatBuffer markUV = buf(0, 1, 1, 1, 0, 0, 1, 0);
  private Mark mark;
  private Mark uploaded;
  private Bitmap banner;
  private volatile boolean active, closed;
  private final Runnable failed;
  private final VideoMath.FrameClock clock = new VideoMath.FrameClock();

  static FloatBuffer buf(float... values) {
    FloatBuffer out =
        ByteBuffer.allocateDirect(values.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    out.put(values);
    out.position(0);
    return out;
  }

  VideoPipe(
      int w,
      int h,
      int sourceW,
      int sourceH,
      int orientation,
      Surface recorder,
      Mark start,
      Runnable failure)
      throws Exception {
    width = w;
    height = h;
    turn = orientation;
    mark = start;
    failed = failure;
    android.opengl.Matrix.setIdentityM(identity, 0);
    cameraUV = buf(VideoMath.crop(sourceW, sourceH, w, h));
    thread.start();
    gl = new Handler(thread.getLooper());
    FutureTask<Void> init =
        new FutureTask<>(
            () -> {
              create(recorder, sourceW, sourceH);
              return null;
            });
    gl.post(init);
    try {
      init.get(6, TimeUnit.SECONDS);
    } catch (Exception e) {
      close();
      throw e;
    }
  }

  private static void check(boolean ok) {
    if (!ok) throw new IllegalStateException("GPU initialization " + eglGetError());
  }

  private void create(Surface output, int inW, int inH) {
    display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    int[] version = new int[2];
    check(eglInitialize(display, version, 0, version, 1));
    int[] filter = {
      EGL_RED_SIZE,
      8,
      EGL_GREEN_SIZE,
      8,
      EGL_BLUE_SIZE,
      8,
      EGL_ALPHA_SIZE,
      8,
      EGL_RENDERABLE_TYPE,
      EGL_OPENGL_ES2_BIT,
      EGL_SURFACE_TYPE,
      EGL_WINDOW_BIT,
      0x3142,
      1,
      EGL_NONE
    };
    EGLConfig[] configs = new EGLConfig[1];
    int[] n = {0};
    check(eglChooseConfig(display, filter, 0, configs, 0, 1, n, 0) && n[0] > 0);
    context =
        eglCreateContext(
            display,
            configs[0],
            EGL_NO_CONTEXT,
            new int[] {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE},
            0);
    target = eglCreateWindowSurface(display, configs[0], output, new int[] {EGL_NONE}, 0);
    check(eglMakeCurrent(display, target, target, context));
    cameraProgram = program(true);
    stampProgram = program(false);
    glGenTextures(2, textures, 0);
    for (int i = 0; i < 2; i++) {
      int type = i == 0 ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GL_TEXTURE_2D;
      glBindTexture(type, textures[i]);
      glTexParameteri(type, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
      glTexParameteri(type, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
      glTexParameteri(type, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
      glTexParameteri(type, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }
    glViewport(0, 0, width, height);
    glEnableVertexAttribArray(0);
    glEnableVertexAttribArray(1);
    glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
    input = new SurfaceTexture(textures[0]);
    input.setDefaultBufferSize(inW, inH);
    source = new Surface(input);
    input.setOnFrameAvailableListener(this::frame, gl);
  }

  private int program(boolean external) {
    int p = glCreateProgram();
    int vertex =
        shader(
            GL_VERTEX_SHADER,
            "attribute vec2 pos; attribute vec2 uv; uniform mat4 tx; varying highp vec2 v; void"
                + " main(){gl_Position=vec4(pos,0.,1.);v=(tx*vec4(uv,0.,1.)).xy;}");
    int fragment =
        shader(
            GL_FRAGMENT_SHADER,
            (external ? "#extension GL_OES_EGL_image_external : require\n" : "")
                + "precision highp float; varying highp vec2 v; uniform "
                + (external ? "samplerExternalOES" : "sampler2D")
                + " tex; void main(){gl_FragColor=texture2D(tex,v);}");
    glAttachShader(p, vertex);
    glAttachShader(p, fragment);
    glBindAttribLocation(p, 0, "pos");
    glBindAttribLocation(p, 1, "uv");
    glLinkProgram(p);
    int[] ok = new int[1];
    glGetProgramiv(p, GL_LINK_STATUS, ok, 0);
    if (ok[0] == 0) throw new IllegalStateException(glGetProgramInfoLog(p));
    glDeleteShader(vertex);
    glDeleteShader(fragment);
    return p;
  }

  private int shader(int type, String source) {
    int shader = glCreateShader(type);
    glShaderSource(shader, source);
    glCompileShader(shader);
    int[] ok = new int[1];
    glGetShaderiv(shader, GL_COMPILE_STATUS, ok, 0);
    if (ok[0] == 0) throw new IllegalArgumentException(glGetShaderInfoLog(shader));
    return shader;
  }

  private void upload(Mark m) {
    int w = turn % 180 == 0 ? width : height, h = turn % 180 == 0 ? height : width;
    int tw = Math.min(1700, w);
    float th = tw * (float) h / w;
    int bh = m.band(tw, th);
    boolean create = banner == null || banner.getHeight() != bh || banner.getWidth() != tw;
    if (create) {
      if (banner != null) banner.recycle();
      banner = Bitmap.createBitmap(tw, bh, Bitmap.Config.ARGB_8888);
    }
    if (create || turn != uploadedTurn) {
      uploadedTurn = turn;
      float top = -1f + 2f * bh / th;
      float[] points = {-1, -1, 1, -1, -1, top, 1, top};
      for (int i = 0; i < 8; i += 2)
        for (int k = 0; k < turn / 90; k++) {
          float a = points[i];
          points[i] = -points[i + 1];
          points[i + 1] = a;
        }
      overlay = buf(points);
    }
    banner.eraseColor(0);
    Canvas c = new Canvas(banner);
    c.translate(0, bh - th);
    m.draw(c, tw, th);
    glBindTexture(GL_TEXTURE_2D, textures[1]);
    if (create) GLUtils.texImage2D(GL_TEXTURE_2D, 0, banner, 0);
    else GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, banner);
    uploaded = m;
  }

  private void draw(int p, FloatBuffer pos, FloatBuffer uv, float[] tx) {
    glUseProgram(p);
    glUniformMatrix4fv(glGetUniformLocation(p, "tx"), 1, false, tx, 0);
    glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, pos);
    glVertexAttribPointer(1, 2, GL_FLOAT, false, 0, uv);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
  }

  // SurfaceTexture may include a camera-to-display rotation or mirror. This recorder
  // writes sensor-space pixels and applies orientation exactly once in the MP4 header.
  // Retain the producer crop (including any half-texel inset) and the usual GL Y flip.
  static void sensorSpace(float[] m) {
    float ax = m[0], ay = m[1], bx = m[4], by = m[5];
    float left = m[12] + Math.min(0, ax) + Math.min(0, bx);
    float bottom = m[13] + Math.max(0, ay) + Math.max(0, by);
    m[0] = Math.abs(ax) + Math.abs(bx);
    m[1] = 0;
    m[4] = 0;
    m[5] = -Math.abs(ay) - Math.abs(by);
    m[12] = left;
    m[13] = bottom;
  }

  private void frame(SurfaceTexture texture) {
    if (closed) return;
    try {
      texture.updateTexImage();
      if (!active) return;
      long ns = clock.map(texture.getTimestamp(), System.nanoTime());
      if (ns < 0) return;
      texture.getTransformMatrix(matrix);
      sensorSpace(matrix);
      glDisable(GL_BLEND);
      draw(cameraProgram, quad, cameraUV, matrix);
      Mark m = mark;
      if (m != null && m.visible()) {
        if (uploaded != m || uploadedTurn != turn) upload(m);
        glEnable(GL_BLEND);
        draw(stampProgram, overlay, markUV, identity);
      }
      if (!EGLExt.eglPresentationTimeANDROID(display, target, ns))
        throw new IllegalStateException("Recorder rejected the frame timestamp");
      if (!eglSwapBuffers(display, target))
        throw new IllegalStateException("Recorder surface lost");
    } catch (RuntimeException | OutOfMemoryError e) {
      if (active && !closed) {
        active = false;
        Log.e("GPSCamera", "Video overlay failed", e);
        failed.run();
      }
    }
  }

  void update(Mark m, int orientation) {
    if (!closed)
      gl.post(
          () -> {
            mark = m;
            turn = orientation;
          });
  }

  void start() {
    active = true;
  }

  void freeze() {
    active = false;
  }

  void close() {
    closed = true;
    active = false;
    gl.post(
        () -> {
          if (source != null) source.release();
          if (input != null) input.release();
          if (banner != null) banner.recycle();
          if (display != EGL_NO_DISPLAY) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (target != EGL_NO_SURFACE) eglDestroySurface(display, target);
            if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context);
            eglReleaseThread();
            eglTerminate(display);
          }
          thread.quitSafely();
        });
    try {
      thread.join(1200);
    } catch (InterruptedException ignored) {
      Thread.currentThread().interrupt();
    }
  }
}
