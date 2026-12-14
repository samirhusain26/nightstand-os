package os.nightstand.app;

import android.media.audiofx.Visualizer;
import android.os.SystemClock;

/**
 * Loudness of the output mix (session 0) for the music bop. Never the microphone. When the
 * visualizer is unavailable, or silent for 3 s while music plays, a steady 2 Hz bop stands in.
 */
final class BeatSource {
  private static final long SILENCE_MS = 3000;
  private Visualizer visualizer;
  private volatile float level;
  private volatile long lastLoud;
  private boolean failed;

  void start() {
    stop();
    lastLoud = SystemClock.elapsedRealtime();
    try {
      visualizer = new Visualizer(0);
      visualizer.setEnabled(false);
      visualizer.setCaptureSize(Visualizer.getCaptureSizeRange()[0]);
      visualizer.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
      visualizer.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
        @Override public void onWaveFormDataCapture(Visualizer v, byte[] wave, int rate) {
          double sum = 0;
          for (byte b : wave) {
            double x = ((b & 0xff) - 128) / 128.0;
            sum += x * x;
          }
          float rms = (float) Math.sqrt(sum / Math.max(1, wave.length));
          level = level * .6f + Math.min(1f, rms * 2.5f) * .4f;
          if (rms > .02f) lastLoud = SystemClock.elapsedRealtime();
        }

        @Override public void onFftDataCapture(Visualizer v, byte[] fft, int rate) {}
      }, Visualizer.getMaxCaptureRate(), true, false);
      visualizer.setEnabled(true);
      failed = false;
    } catch (RuntimeException | LinkageError unavailable) {
      failed = true;
      visualizer = null;
    }
  }

  void stop() {
    if (visualizer != null) visualizer.release();
    visualizer = null;
    level = 0;
  }

  /** 0..1, smoothed; the fallback is a steady 2 Hz sine. */
  float level() {
    long now = SystemClock.elapsedRealtime();
    if (failed || now - lastLoud > SILENCE_MS)
      return .5f + .5f * (float) Math.sin(2 * Math.PI * 2 * (now % 1000) / 1000.0);
    return level;
  }

  boolean usingFallback() {
    return failed || SystemClock.elapsedRealtime() - lastLoud > SILENCE_MS;
  }
}
