package in.mohan.gpscamera;

import android.content.*;
import android.media.*;
import android.os.*;
import android.util.Log;
import android.view.Surface;
import java.io.*;

final class Recorder {
  final Context app;
  private Store.Item file;
  private ParcelFileDescriptor descriptor;
  private MediaRecorder recorder;
  private VideoPipe pipe;
  Surface output;
  private Surface encoder;
  boolean started, paused;
  private Store.Track track;
  private String stem;

  Recorder(Context c) {
    app = c;
  }

  void prepare(
      Lens.Movie f,
      boolean sound,
      Mark mark,
      int degrees,
      float aspect,
      SharedPreferences prefs,
      boolean burn,
      Runnable fail)
      throws Exception {
    int sw = f.size.getWidth(), sh = f.size.getHeight();
    int w = sw, h = sh;
    if (Math.abs(Lens.aspect(f.size) - aspect) > .016f) {
      if (aspect < sw / (float) sh) w = Math.round(sh * aspect / 8f) * 8;
      else h = Math.round(sw / aspect / 8f) * 8;
    }
    int codec = Lens.encoder(w, h, f.fps);
    if (codec == 0) throw new IllegalArgumentException("Video crop not supported");
    stem = "VID_" + Store.base(mark.time);
    file = new Store.Item(app, true, stem + ".mp4", mark.time);
    descriptor = file.resolver.openFileDescriptor(file.uri, "rw");
    recorder = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(app) : new MediaRecorder();
    if (sound) recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
    recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
    recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
    recorder.setOutputFile(descriptor.getFileDescriptor());
    recorder.setVideoSize(w, h);
    recorder.setVideoFrameRate(f.fps);
    int speed = prefs.getInt("lapse", 1);
    if (speed > 1) recorder.setCaptureRate(f.fps / (double) speed);
    long rate =
        Math.round(
            w * (double) h * f.fps * (codec == MediaRecorder.VideoEncoder.H264 ? .18 : .125));
    recorder.setVideoEncodingBitRate((int) Math.max(2500000, Math.min(rate, 155000000)));
    recorder.setVideoEncoder(codec);
    recorder.setOrientationHint(degrees);
    if (sound) {
      recorder.setAudioEncodingBitRate(128000);
      recorder.setAudioSamplingRate(48000);
      recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
    }
    if (mark.loc != null && prefs.getBoolean("metadata", true))
      recorder.setLocation((float) mark.loc.getLatitude(), (float) mark.loc.getLongitude());
    if (prefs.getBoolean("track", false) && prefs.getBoolean("gps", true)) {
      track = new Store.Track();
      track.add(mark.loc);
    }
    recorder.setOnErrorListener((r, what, extra) -> fail.run());
    recorder.setOnInfoListener(
        (r, what, extra) -> {
          if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED
              || what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) fail.run();
        });
    recorder.prepare();
    encoder = recorder.getSurface();
    if (burn || sw != w || sh != h) {
      pipe = new VideoPipe(w, h, sw, sh, degrees, encoder, burn ? mark : null, fail);
      output = pipe.source;
    } else output = encoder;
    stamping = burn;
  }

  private boolean stamping;

  void start() {
    recorder.start();
    started = true;
    if (pipe != null) pipe.start();
  }

  void tick(Mark mark, int orientation) {
    if (!started || paused) return;
    if (pipe != null && stamping) pipe.update(mark, orientation);
    if (track != null) track.add(mark.loc);
  }

  void pause() {
    if (!paused) recorder.pause();
    else recorder.resume();
    paused = !paused;
  }

  Store.Result finish() {
    Store.Result result = new Store.Result();
    boolean ok = false;
    if (pipe != null) pipe.freeze();
    if (started) {
      try {
        recorder.stop();
        ok = true;
      } catch (Exception e) {
        Log.w("GPSCamera", "Recording could not finish", e);
      }
    }
    if (pipe != null) pipe.close();
    if (encoder != null) encoder.release();
    if (recorder != null)
      try {
        recorder.release();
      } catch (Exception ignored) {
      }
    if (descriptor != null)
      try {
        descriptor.close();
      } catch (Exception ignored) {
      }
    if (file == null) return result;
    if (ok) {
      try {
        file.finish();
        result.uri = file.uri;
        if (track != null)
          result.message =
              track.publish(app, stem) ? "Route saved in Downloads" : "No route exported";
      } catch (Exception e) {
        file.discard();
      }
    } else file.discard();
    return result;
  }
}
