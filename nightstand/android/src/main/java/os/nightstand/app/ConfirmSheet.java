package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.View;

/** A question with Cancel and a confirm button on a glass sheet (the board's own dialog). */
@SuppressLint("ViewConstructor")
final class ConfirmSheet extends Sheet {
  private final String title, confirm;
  private final RectF cancelButton = new RectF(), confirmButton = new RectF();
  private Runnable onConfirm;

  private ConfirmSheet(Context c, String title, String confirm, Runnable onConfirm) {
    super(c, 0, () -> {});
    this.title = title;
    this.confirm = confirm;
    this.onConfirm = onConfirm;
    setContentDescription(title + ". Cancel or " + confirm + ".");
  }

  /** onConfirm runs once, after the sheet has closed; Cancel, a tap outside or Back just close it. */
  static ConfirmSheet show(View from, String title, String confirmLabel, Runnable onConfirm) {
    ConfirmSheet sheet = Sheet.show(from, new ConfirmSheet(from.getContext(), title, confirmLabel, onConfirm));
    sheet.requestFocus();
    return sheet;
  }

  /** Tests and keyboard: the confirm button. */
  void confirm() {
    Runnable run = onConfirm;
    onConfirm = null;
    close();
    if (run != null) run.run();
  }

  @Override
  void place(RectF panel, float w, float h, float s) {
    float pw = 640 * s, ph = 220 * s;
    panel.set((w - pw) / 2, h - 40 * s - ph, (w + pw) / 2, h - 40 * s);
    float bw = 200 * s, bh = Buttons.H * s, y = panel.bottom - 32 * s - bh;
    confirmButton.set(panel.right - 32 * s - bw, y, panel.right - 32 * s, y + bh);
    cancelButton.set(confirmButton.left - 16 * s - bw, y, confirmButton.left - 16 * s, y + bh);
  }

  @Override
  void drawContent(Canvas c, float s) {
    text(c, Look.fit(Look.type(paint, getContext(), 28 * s, 600), title, panel.width() - 64 * s),
        panel.left + 32 * s, panel.top + 64 * s, 28 * s, 600, Look.FG);
    for (RectF b : new RectF[] {cancelButton, confirmButton}) {
      int save = press.begin(c, b);
      Buttons.draw(c, b, b == confirmButton ? confirm : "Cancel", b == confirmButton, s);
      press.end(c, b, b.height() / 2, save);
    }
  }

  @Override
  RectF target(float x, float y) {
    float min = Press.MIN * getHeight() / 800f;
    return Press.hitRect(confirmButton, min).contains(x, y) ? confirmButton
        : Press.hitRect(cancelButton, min).contains(x, y) ? cancelButton : null;
  }

  @Override
  void tap(float x, float y) {
    RectF hit = target(x, y);
    if (hit == confirmButton) confirm();
    else if (hit == cancelButton) close();
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent e) {
    if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
    if (e.getAction() == KeyEvent.ACTION_UP) close();
    return true;
  }
}
