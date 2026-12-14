package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** A title, a few wrapped lines and Done on a glass sheet (service notice, departure detail). */
@SuppressLint("ViewConstructor")
final class NoticeSheet extends Sheet {
  private final String title, message;
  private final RectF done = new RectF();
  private final List<String> lines = new ArrayList<>();
  private float wrappedFor = -1;

  private NoticeSheet(Context c, String title, String message) {
    super(c, 0, () -> {});
    this.title = title;
    this.message = message;
    setContentDescription(title + ". " + message.replace('\n', ' '));
  }

  static NoticeSheet show(View from, String title, String message) {
    NoticeSheet sheet = Sheet.show(from, new NoticeSheet(from.getContext(), title, message));
    sheet.requestFocus();
    return sheet;
  }

  /** The text the sheet shows, for tests. */
  String message() {
    return message;
  }

  private void wrap(float width, float size) {
    if (wrappedFor == width) return;
    wrappedFor = width;
    lines.clear();
    Look.type(paint, getContext(), size, 500);
    for (String paragraph : message.split("\n")) {
      StringBuilder line = new StringBuilder();
      for (String word : paragraph.split(" ")) {
        String next = line.length() == 0 ? word : line + " " + word;
        if (line.length() > 0 && paint.measureText(next) > width) {
          lines.add(line.toString());
          line.setLength(0);
          next = word;
        }
        line.replace(0, line.length(), next);
      }
      lines.add(line.toString());
    }
  }

  @Override
  void place(RectF panel, float w, float h, float s) {
    float pw = Math.min(w - 96 * s, 760 * s), pad = 36 * s, line = 34 * s;
    wrap(pw - 2 * pad, 24 * s);
    float fixed = pad + 30 * s + 20 * s + 24 * s + Buttons.H * s + pad;
    int fit = (int) Math.max(1, (h - 96 * s - fixed) / line);
    while (lines.size() > fit) lines.remove(lines.size() - 1); // shortcut: long text is cut, not scrolled; upgrade if a notice ever needs more than a screen
    float ph = fixed + lines.size() * line;
    panel.set((w - pw) / 2, h - 48 * s - ph, (w + pw) / 2, h - 48 * s);
    float bw = 200 * s;
    done.set(panel.right - pad - bw, panel.bottom - pad - Buttons.H * s, panel.right - pad, panel.bottom - pad);
  }

  @Override
  void drawContent(Canvas c, float s) {
    float pad = 36 * s, x = panel.left + pad, y = panel.top + pad + 30 * s;
    text(c, Look.fit(Look.type(paint, getContext(), 30 * s, 700), title, panel.width() - 2 * pad), x, y, 30 * s, 700, Look.FG);
    y += 20 * s + 24 * s;
    for (String line : lines) {
      text(c, line, x, y, 24 * s, 500, Look.MUTED);
      y += 34 * s;
    }
    int save = press.begin(c, done);
    Buttons.draw(c, done, "Done", true, s);
    press.end(c, done, done.height() / 2, save);
  }

  @Override
  RectF target(float x, float y) {
    return Press.hitRect(done, Press.MIN * getHeight() / 800f).contains(x, y) ? done : null;
  }

  @Override
  void tap(float x, float y) {
    if (target(x, y) != null) close();
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent e) {
    if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
    if (e.getAction() == KeyEvent.ACTION_UP) close();
    return true;
  }
}
