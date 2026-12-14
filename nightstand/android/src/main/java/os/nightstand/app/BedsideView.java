package os.nightstand.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.function.IntConsumer;

/**
 * Night: plain black, a dim clock in the Night colour and the next alarm, with sleepy eyes that
 * fade out. A tap peeks at Home; a press and hold opens the night light. Holding a volume button
 * starts the last sleep sound (SideButtons, from MainActivity).
 */
final class BedsideView extends FrameLayout {
  private final MascotView mascot;
  private final Face face;
  private final GestureDetector gestures;
  private String time = "", line = "";

  BedsideView(Context context) {
    this(context, target -> {});
  }

  BedsideView(Context context, IntConsumer navigate) {
    super(context);
    gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
      @Override public boolean onDown(MotionEvent e) {
        return true;
      }

      @Override public boolean onSingleTapUp(MotionEvent e) {
        navigate.accept(ScreenHost.PEEK);
        return true;
      }

      @Override public void onLongPress(MotionEvent e) {
        navigate.accept(ScreenHost.NIGHT_LIGHT);
      }
    });
    setBackgroundColor(0xff000000);
    face = new Face(context);
    addView(face, new LayoutParams(-1, -1));
    mascot = new MascotView(context);
    mascot.setTappable(false);
    mascot.setMode(MascotView.MODE_NIGHT);
    addView(mascot, new LayoutParams(-1, 0));
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    LayoutParams p = (LayoutParams) mascot.getLayoutParams();
    p.height = Math.round(h * .42f);
    mascot.setLayoutParams(p);
  }

  void setReducedMotion(boolean reduced) {
    mascot.setReducedMotion(reduced);
  }

  /** "1:17" and a small second line such as the next alarm; redraws only on change. */
  void update(String time, String line) {
    if (time.equals(this.time) && line.equals(this.line)) return;
    this.time = time;
    this.line = line;
    setContentDescription("Bedside clock " + time + (line.isEmpty() ? "" : ". " + line));
    face.invalidate();
  }

  // Nothing reaches the pages underneath.
  @Override
  public boolean onInterceptTouchEvent(MotionEvent e) {
    return true;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    gestures.onTouchEvent(e);
    return true;
  }

  private final class Face extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    Face(Context c) {
      super(c);
      paint.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), s = h / 800f;
      Look.type(paint, getContext(), 240 * s, 300);
      int night = BoardSettings.nightColor(getContext()) & 0xffffff;
      paint.setColor((Math.round(.55f * 255) << 24) | night);
      c.drawText(time, w / 2, .66f * h, paint);
      if (line.isEmpty()) return;
      Look.type(paint, getContext(), 30 * s, 500);
      paint.setColor((Math.round(.38f * 255) << 24) | night);
      c.drawText(line, w / 2, .76f * h, paint);
    }
  }
}
