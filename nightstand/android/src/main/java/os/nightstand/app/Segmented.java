package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

/** One choice of a few: chips in a faint pill track; the chosen one is lit. */
@SuppressLint("ViewConstructor")
final class Segmented extends LinearLayout {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF track = new RectF();
  private int chosen;

  Segmented(Context c, String[] labels, int chosen, IntConsumer onChange) {
    super(c);
    setOrientation(HORIZONTAL);
    setWillNotDraw(false);
    paint.setColor(0x14FFFFFF);
    for (int i = 0; i < labels.length; i++) {
      final int index = i;
      addView(new SettingsRow.Cell(c, labels[i], null, SettingsRow.Cell.CHIP, null, () -> {
        if (index == this.chosen) return;
        choose(index);
        onChange.accept(index);
      }));
    }
    choose(chosen);
  }

  void choose(int index) {
    chosen = index;
    for (int i = 0; i < getChildCount(); i++) getChildAt(i).setSelected(i == index);
  }

  int chosen() {
    return chosen;
  }

  /** The index of value in values, or 0. */
  static int indexOf(Object[] values, Object value) {
    for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
    return 0;
  }

  @Override
  protected void onDraw(Canvas c) {
    float inset = 3 * SettingsRow.s(getContext());
    track.set(0, inset, getWidth(), getHeight() - inset);
    c.drawRoundRect(track, track.height() / 2, track.height() / 2, paint);
  }
}
