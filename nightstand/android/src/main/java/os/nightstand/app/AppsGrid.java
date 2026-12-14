package os.nightstand.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Every launchable app as a glass tile with its icon and name: the Echo's app drawer. */
@SuppressLint("ViewConstructor")
final class AppsGrid extends LinearLayout {
  static final int COLUMNS = 5;

  /** An app the grid shows. */
  static final class App {
    final String name, pkg, activity;
    final Drawable icon;

    App(String name, String pkg, String activity, Drawable icon) {
      this.name = name;
      this.pkg = pkg;
      this.activity = activity;
      this.icon = icon;
    }
  }

  AppsGrid(Context c) {
    this(c, launchable(c));
  }

  AppsGrid(Context c, List<App> apps) {
    super(c);
    setOrientation(VERTICAL);
    float s = SettingsRow.s(c);
    int gap = Math.round(16 * s);
    LinearLayout row = null;
    for (int i = 0; i < apps.size(); i++) {
      if (i % COLUMNS == 0) {
        row = new LinearLayout(c);
        LayoutParams p = new LayoutParams(-1, Math.round(168 * s));
        p.bottomMargin = gap;
        addView(row, p);
      }
      LayoutParams p = new LayoutParams(0, -1, 1);
      if (i % COLUMNS < COLUMNS - 1) p.rightMargin = gap;
      row.addView(new Tile(c, apps.get(i)), p);
    }
    for (int i = apps.size(); row != null && i % COLUMNS != 0; i++) row.addView(new View(c), new LayoutParams(0, -1, 1));
  }

  /** Launcher activities except this board, by name. */
  static List<App> launchable(Context c) {
    PackageManager pm = c.getPackageManager();
    Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    List<App> apps = new ArrayList<>();
    // shortcut: icons load on the main thread; the Echo has a few dozen apps. Move off-thread if it stalls.
    for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
      if (r.activityInfo == null || c.getPackageName().equals(r.activityInfo.packageName)) continue;
      apps.add(new App(String.valueOf(r.loadLabel(pm)), r.activityInfo.packageName, r.activityInfo.name, r.loadIcon(pm)));
    }
    Collections.sort(apps, (a, b) -> a.name.toLowerCase(Locale.US).compareTo(b.name.toLowerCase(Locale.US)));
    return apps;
  }

  private static final class Tile extends View {
    private final App app;
    private final Press press = new Press(this);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF r = new RectF(), whole = new RectF();
    private final int[] at = new int[2];

    Tile(Context c, App app) {
      super(c);
      this.app = app;
      setContentDescription(app.name);
      setFocusable(true);
      setOnClickListener(v -> {
        try {
          getContext().startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
              .setClassName(app.pkg, app.activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException gone) {
          Snackbar.show(this, app.name + " can't open right now");
        }
      });
    }

    @Override
    protected void onDraw(Canvas c) {
      float s = SettingsRow.s(getContext()), size = 72 * s;
      whole.set(0, 0, getWidth(), getHeight());
      int save = press.begin(c, whole);
      SettingsRow.Group.glass(this, c, r, at);
      if (app.icon != null) {
        int left = Math.round((getWidth() - size) / 2), top = Math.round(24 * s);
        app.icon.setBounds(left, top, left + Math.round(size), top + Math.round(size));
        app.icon.draw(c);
      }
      Look.type(paint, getContext(), 19 * s, 500).setColor(Look.FG);
      String name = Look.fit(paint, app.name, getWidth() - 24 * s);
      c.drawText(name, (getWidth() - paint.measureText(name)) / 2, getHeight() - 28 * s, paint);
      press.end(c, whole, Glass.RADIUS * s, save);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) press.down(new RectF(0, 0, getWidth(), getHeight()));
      else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) press.up();
      return super.onTouchEvent(e);
    }
  }
}
