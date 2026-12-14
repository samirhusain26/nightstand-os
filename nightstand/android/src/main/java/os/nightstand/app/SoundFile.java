package os.nightstand.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * A bundled recording (res/raw, Ogg Vorbis, mono) decoded a block at a time, for SleepSounds.Loop.
 * Used by one thread. Anything it cannot read throws, and the caller reports "can't play".
 */
final class SoundFile implements SleepSounds.Feed {
  /** Longer than this is refused: six minutes of 32 kHz mono is 23 MB once decoded. */
  static final int MAX_SECONDS = 360;
  // Empty 10 ms polls in a row: mid-file the decoder has stopped answering; after the last packet it has finished.
  private static final int STALLED = 300, DRAINED = 20;
  private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
  private final int rate, frames;
  private MediaExtractor extractor;
  private MediaCodec codec;
  private boolean fed, ended;
  private int held = -1;

  private SoundFile(MediaExtractor extractor, MediaCodec codec, int rate, int frames) {
    this.extractor = extractor;
    this.codec = codec;
    this.rate = rate;
    this.frames = frames;
  }

  /** Opens res/raw/{name}; throws when it is missing or is not one mono audio track of a sensible length. */
  static SoundFile open(Context c, String name) throws IOException {
    int id = c.getResources().getIdentifier(name, "raw", c.getPackageName());
    if (id == 0) throw new FileNotFoundException(name);
    MediaExtractor extractor = new MediaExtractor();
    MediaCodec codec = null;
    try {
      try (AssetFileDescriptor fd = c.getResources().openRawResourceFd(id)) {
        extractor.setDataSource(fd);
      }
      if (extractor.getTrackCount() != 1) throw new IOException(name + " is not a single recording");
      MediaFormat format = extractor.getTrackFormat(0);
      String mime = format.getString(MediaFormat.KEY_MIME);
      int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
      long frames = Math.round(format.getLong(MediaFormat.KEY_DURATION, 0) * (double) rate / 1_000_000);
      if (mime == null || !mime.startsWith("audio/") || format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) != 1
          || frames <= 0 || frames > (long) MAX_SECONDS * rate)
        throw new IOException(name + " is not a mono recording of at most " + MAX_SECONDS + " s");
      extractor.selectTrack(0);
      codec = MediaCodec.createDecoderByType(mime);
      codec.configure(format, null, null, 0);
      codec.start();
      return new SoundFile(extractor, codec, rate, (int) frames);
    } catch (IOException | RuntimeException unreadable) {
      if (codec != null) codec.release();
      extractor.release();
      throw unreadable;
    }
  }

  @Override public int rate() {
    return rate;
  }

  @Override public int frames() {
    return frames;
  }

  @Override public ShortBuffer more() {
    if (held >= 0) codec.releaseOutputBuffer(held, false);
    held = -1;
    for (int idle = 0; !ended; ) {
      if (!fed) {
        int in = codec.dequeueInputBuffer(10_000);
        if (in >= 0) {
          int size = extractor.readSampleData(codec.getInputBuffer(in), 0);
          fed = size < 0;
          codec.queueInputBuffer(in, 0, Math.max(0, size), fed ? 0 : extractor.getSampleTime(),
              fed ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
          if (!fed) extractor.advance();
        }
      }
      int out = codec.dequeueOutputBuffer(info, 10_000);
      if (out < 0) {
        if (out != MediaCodec.INFO_TRY_AGAIN_LATER || ++idle <= (fed ? DRAINED : STALLED)) continue;
        if (!fed) throw new IllegalStateException("decoder stalled");
        break; // the whole file went in and nothing more comes out: that was the end
      }
      idle = 0;
      ended = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
      if (info.size > 0) {
        held = out; // getOutputBuffer has already set the buffer's position and limit to the decoded samples
        return codec.getOutputBuffer(out).order(ByteOrder.nativeOrder()).asShortBuffer();
      }
      codec.releaseOutputBuffer(out, false);
    }
    ended = true;
    return null;
  }

  @Override public void close() {
    if (codec == null) return;
    try {
      codec.stop();
    } catch (RuntimeException alreadyStopped) { /* nothing more to stop */ }
    codec.release();
    extractor.release();
    codec = null;
    extractor = null;
  }
}
