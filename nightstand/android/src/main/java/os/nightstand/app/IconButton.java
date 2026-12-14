package os.nightstand.app;

import android.graphics.Canvas;
import android.graphics.RectF;

/** The round glass icon button: 64 px, the icon at 30 px in its centre. */
final class IconButton {
  static final float SIZE = 64f, ICON = 30f;

  private IconButton() {}

  /** r is the button; press may be null. s = view height / 800. */
  static void draw(Canvas c, RectF r, String icon, PhotoBackdrop backdrop, boolean veiled, float s, Press press) {
    int save = press == null ? c.save() : press.begin(c, r);
    Glass.draw(c, r, Glass.PILL, backdrop, veiled, s);
    float size = ICON * s;
    Icons.draw(c, icon, r.centerX() - size / 2, r.centerY() - size / 2, size, Look.FG);
    if (press == null) c.restoreToCount(save);
    else press.end(c, r, r.height() / 2, save);
  }
}
