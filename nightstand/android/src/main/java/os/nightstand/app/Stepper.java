package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

/** Minus, the value, plus. Each tap moves by one step and reports at once. */
@SuppressLint("ViewConstructor")
final class Stepper extends LinearLayout {
  private final int min, max, step;
  private final String unit;
  private final IntConsumer onChange;
  private final View minus, plus, readout;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private int value;

  Stepper(Context c, String label, int value, int min, int max, int step, String unit, IntConsumer onChange) {
    super(c);
    this.min = min;
    this.max = max;
    this.step = step;
    this.unit = unit;
    this.onChange = onChange;
    setOrientation(HORIZONTAL);
    float s = SettingsRow.s(c);
    minus = new SettingsRow.Cell(c, null, "", SettingsRow.Cell.SECONDARY, "Decrease " + label, () -> move(-1));
    plus = new SettingsRow.Cell(c, null, Icons.ADD, SettingsRow.Cell.SECONDARY, "Increase " + label, () -> move(1));
    readout = new View(c) {
      @Override protected void onDraw(Canvas canvas) {
        Look.type(paint, getContext(), 23 * s, 600).setColor(Look.FG);
        String text = text();
        canvas.drawText(text, (getWidth() - paint.measureText(text)) / 2, getHeight() / 2f + 8 * s, paint);
      }
    };
    addView(minus);
    addView(readout, new LayoutParams(Math.round(104 * s), Math.round(64 * s)));
    addView(plus);
    set(value);
  }

  private String text() {
    return value + (unit.isEmpty() ? "" : " " + unit);
  }

  int value() {
    return value;
  }

  private void set(int v) {
    value = Math.max(min, Math.min(max, v));
    minus.setEnabled(value > min);
    plus.setEnabled(value < max);
    readout.setContentDescription(text());
    readout.invalidate();
    minus.invalidate();
    plus.invalidate();
  }

  private void move(int direction) {
    int before = value;
    set(value + direction * step);
    if (value != before) onChange.accept(value);
  }
}
