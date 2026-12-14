package os.nightstand.app;

import android.content.Context;
import android.text.InputType;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings' "Lights" section: find Govee lights on this Wi-Fi or add one by its address, name each and put it in a
 * room (rooms are typed here), Blink to tell them apart, and pick which lights each routine uses. Nothing is searched
 * for or asked until a row is tapped: opening the section only reads what is stored. Every page starts with "light".
 */
final class LightSettings {
  private static final String FOUND = "lights", ADDRESS = "light-address", LIGHT = "light:", NEW_ROOM = "light-room-new",
      ROOM = "light-room:", ROUTINE = "light-routine:";
  static final String[] ROUTINES = {Lights.SUNRISE, Lights.LAMP, Lights.WIND_DOWN, Lights.OFF};
  static final String[] ROUTINE_NAMES = {"Sunrise", "Night light and Read", "Wind-down", "Lights off"};
  private static final String[] ROUTINE_NOTES = {
      "These lights join the sunrise part-way, in deep red, and grow to warm white by the alarm's time. They stay on "
          + "after the alarm is stopped, and go back as they were if it is skipped or missed.",
      "These lights glow amber with the light screen's Night and turn warm white for Read. They go back as they were "
          + "when the light screen closes.",
      "These lights dim with the wind-down and switch off at its end. A light that is already off is left alone.",
      "These lights switch off at once at the end of the wind-down, without dimming first."};

  private final SettingsScreen screen;
  private List<GoveeLights.Light> found;
  private boolean searching;
  /** What Blink found on a light's page, by id: "Working" or "Not reachable". */
  private final Map<String, String> blinked = new LinkedHashMap<>();

  LightSettings(SettingsScreen screen) {
    this.screen = screen;
  }

  /** The bar's title for one of this class's pages; null for a page that is not one of them. */
  static String title(Context c, String sub) {
    if (sub == null) return null;
    if (FOUND.equals(sub)) return "Find lights";
    if (ADDRESS.equals(sub)) return "Add a light by address";
    if (NEW_ROOM.equals(sub)) return "Add a room";
    if (sub.startsWith(ROOM)) return sub.substring(ROOM.length());
    if (sub.startsWith(ROUTINE)) {
      for (int i = 0; i < ROUTINES.length; i++) if (sub.equals(ROUTINE + ROUTINES[i])) return ROUTINE_NAMES[i];
      return "Routine";
    }
    if (!sub.startsWith(LIGHT)) return null;
    GoveeLights.Light light = GoveeLights.of(c).light(sub.substring(LIGHT.length()));
    return light == null ? "Light" : name(light);
  }

  /** What a light is called on screen: its name, or its model and the end of its id until it has one. */
  static String name(GoveeLights.Light light) {
    if (!light.name.isEmpty()) return light.name;
    String id = light.id.length() > 5 ? light.id.substring(light.id.length() - 5) : light.id;
    return (light.sku.isEmpty() ? "Light" : light.sku + " light") + " " + id;
  }

  /** The Lights rows (sub null) or one of their pages; nothing for a page that belongs to someone else. */
  void rows(String sub) {
    if (sub == null) lights();
    else if (FOUND.equals(sub)) found();
    else if (ADDRESS.equals(sub)) address();
    else if (NEW_ROOM.equals(sub)) newRoom();
    else if (sub.startsWith(ROOM)) room(sub.substring(ROOM.length()));
    else if (sub.startsWith(ROUTINE)) routine(sub.substring(ROUTINE.length()));
    else if (sub.startsWith(LIGHT)) light(sub.substring(LIGHT.length()));
  }

  private Context context() {
    return screen.getContext();
  }

  private GoveeLights client() {
    return GoveeLights.of(context());
  }

  private void lights() {
    List<GoveeLights.Light> saved = client().saved();
    screen.caption("Lights");
    SettingsRow.Group list = screen.group();
    for (GoveeLights.Light light : saved)
      screen.row(list, name(light), light.room.isEmpty() ? "No room" : light.room, () -> screen.open(LIGHT + light.id));
    SettingsRow find = new SettingsRow(context(), SettingsRow.ACTION, "Find lights", null);
    find.setIcon(Icons.ADD);
    find.setOnClickListener(v -> search());
    list.addView(find);
    if (saved.isEmpty()) {
      screen.note("Govee lights on this Wi-Fi can join the sunrise, the light screen and the wind-down, and be switched "
          + "from the light screen's Rooms panel. First switch on LAN Control for each light in the Govee Home app.");
      return;
    }
    screen.caption("Rooms");
    SettingsRow.Group rooms = screen.group();
    for (String room : Lights.rooms(context())) {
      int n = 0;
      for (GoveeLights.Light light : saved) if (light.room.equals(room)) n++;
      screen.row(rooms, room, n + (n == 1 ? " light" : " lights"), () -> screen.open(ROOM + room));
    }
    SettingsRow add = new SettingsRow(context(), SettingsRow.ACTION, "Add a room", null);
    add.setIcon(Icons.ADD);
    add.setOnClickListener(v -> screen.open(NEW_ROOM));
    rooms.addView(add);
    screen.caption("Routines");
    SettingsRow.Group routines = screen.group();
    for (int i = 0; i < ROUTINES.length; i++) {
      String routine = ROUTINES[i];
      List<String> picked = Lights.picked(context(), routine);
      String value = picked.isEmpty() ? "None"
          : picked.size() == 1 ? name(client().light(picked.get(0))) : picked.size() + " lights";
      screen.row(routines, ROUTINE_NAMES[i], value, () -> screen.open(ROUTINE + routine));
    }
    screen.note("This Echo reaches the lights over this Wi-Fi only. Nothing leaves the house.");
  }

  /** One search of this Wi-Fi, about 8 s; a second tap while it runs only opens the results page. */
  private void search() {
    if (!searching) {
      searching = true;
      found = null;
      client().find(answer -> {
        searching = false;
        found = answer;
        if (screen.shows(SettingsScreen.LIGHTS, FOUND)) screen.redraw();
      });
    }
    screen.open(FOUND);
  }

  private void found() {
    if (searching) {
      screen.note("Looking for lights on this Wi-Fi… about 8 seconds.");
      return;
    }
    if (found != null && !found.isEmpty()) {
      screen.caption("Lights that answered");
      SettingsRow.Group list = screen.group();
      for (GoveeLights.Light light : found) {
        SettingsRow pick = new SettingsRow(context(), SettingsRow.SWITCH, name(light), null);
        pick.setOn(client().light(light.id) != null);
        pick.setOnClickListener(v -> {
          pick.setOn(!pick.isOn());
          if (pick.isOn()) client().remember(light);
          else client().forget(light.id);
        });
        list.addView(pick);
      }
      screen.note("Switch on the lights this Echo may control, then name them and give each a room: "
          + "Blink on a light's page tells them apart.");
    } else if (found != null) {
      screen.note("No light answered. In the Govee Home app, switch on LAN Control in each light's settings, and check "
          + "that the lights and this Echo are on the same Wi-Fi. Or add one by its address.");
    }
    LinearLayout buttons = screen.line();
    buttons.addView(new SettingsRow.Cell(context(), found == null ? "Search" : "Search again", null,
        SettingsRow.Cell.SECONDARY, null, this::search));
    buttons.addView(new SettingsRow.Cell(context(), "Add by address", null, SettingsRow.Cell.SECONDARY, null,
        () -> screen.open(ADDRESS)));
    screen.addToBody(buttons, 0);
  }

  private void address() {
    EditText input = screen.field("Light address, like 192.168.1.30", "");
    input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
    screen.addToBody(input, 16);
    Runnable add = () -> {
      String typed = input.getText().toString().trim();
      if (typed.isEmpty()) {
        Snackbar.show(screen, "Type the light's address");
        return;
      }
      client().add(typed, light -> {
        if (light == null) {
          Snackbar.show(screen, "No light answered at " + typed);
          return;
        }
        if (client().light(light.id) == null) client().remember(light);
        if (screen.shows(SettingsScreen.LIGHTS, ADDRESS)) screen.open(LIGHT + light.id);
      });
    };
    input.setOnEditorActionListener((v, action, event) -> {
      add.run();
      return true;
    });
    LinearLayout buttons = screen.line();
    buttons.addView(new SettingsRow.Cell(context(), "Add", null, SettingsRow.Cell.PRIMARY, null, add));
    screen.addToBody(buttons, 16);
    screen.note("For a Wi-Fi where the search does not reach the lights. Your router's list of devices shows each "
        + "light's address.");
    input.requestFocus();
  }

  private void light(String id) {
    GoveeLights.Light light = client().light(id);
    if (light == null) { // forgotten since this page was opened
      screen.back();
      return;
    }
    screen.caption("Name");
    EditText input = screen.field("A name, like Desk lamp", light.name);
    screen.addToBody(input, 12);
    Runnable save = () -> {
      GoveeLights.Light now = client().light(id); // its address as it is now
      if (now == null) return;
      client().remember(now.named(input.getText().toString().trim(), now.room));
      Snackbar.show(screen, "Saved");
      screen.redraw();
    };
    input.setOnEditorActionListener((v, action, event) -> {
      save.run();
      return true;
    });
    LinearLayout buttons = screen.line();
    buttons.addView(new SettingsRow.Cell(context(), "Save name", null, SettingsRow.Cell.SECONDARY, null, save));
    screen.addToBody(buttons, 16);

    screen.caption("Room");
    List<String> rooms = new ArrayList<>(Lights.rooms(context()));
    if (!light.room.isEmpty() && !rooms.contains(light.room)) rooms.add(light.room);
    rooms.add(0, "");
    LinearLayout strip = screen.line();
    HorizontalScrollView row = new HorizontalScrollView(context());
    row.setHorizontalScrollBarEnabled(false);
    row.addView(strip);
    for (String room : rooms) {
      SettingsRow.Cell chip = new SettingsRow.Cell(context(), room.isEmpty() ? "No room" : room, null,
          SettingsRow.Cell.CHIP, null, () -> {
            GoveeLights.Light now = client().light(id);
            if (now == null) return;
            client().remember(now.named(now.name, room));
            screen.redraw();
          });
      chip.setSelected(room.equals(light.room));
      strip.addView(chip);
    }
    screen.addToBody(row, 16);

    SettingsRow.Group about = screen.group();
    screen.action(about, "Blink", () -> {
      blinked.put(id, "Checking…");
      screen.redraw();
      Lights.blink(context(), id, answered -> {
        blinked.put(id, answered ? "Working" : "Not reachable");
        if (screen.shows(SettingsScreen.LIGHTS, LIGHT + id)) screen.redraw();
      });
    });
    if (blinked.containsKey(id)) screen.plain(about, "Status", blinked.get(id));
    screen.plain(about, "Model", light.sku.isEmpty() ? "Unknown" : light.sku);
    screen.plain(about, "Address", light.address.isEmpty() ? "Looking for it" : light.address);
    GoveeModels.Can can = GoveeModels.of(light.sku);
    if (!can.dim && !can.color && !can.white)
      screen.note("This model is not in the board's list of Govee models, so it is switched on and off only.");
    screen.action(screen.group(), "Forget this light", () -> {
      GoveeLights.Light asItIs = client().light(id);
      client().forget(id);
      blinked.remove(id);
      screen.back();
      if (asItIs != null) Snackbar.show(screen, "Forgot " + name(asItIs), "Undo", () -> {
        client().remember(asItIs);
        screen.redraw();
      });
    });
  }

  private void newRoom() {
    EditText input = screen.field("A room, like Bedroom", "");
    screen.addToBody(input, 16);
    Runnable add = () -> {
      String typed = input.getText().toString().trim();
      if (typed.isEmpty()) Snackbar.show(screen, "Type the room's name");
      else if (!Lights.addRoom(context(), typed)) Snackbar.show(screen, "That room is already there");
      else screen.back();
    };
    input.setOnEditorActionListener((v, action, event) -> {
      add.run();
      return true;
    });
    LinearLayout buttons = screen.line();
    buttons.addView(new SettingsRow.Cell(context(), "Add", null, SettingsRow.Cell.PRIMARY, null, add));
    screen.addToBody(buttons, 16);
    screen.note("Each room gets a tab on the light screen's Rooms panel.");
    input.requestFocus();
  }

  private void room(String name) {
    if (!Lights.rooms(context()).contains(name)) {
      screen.back();
      return;
    }
    List<String> ids = new ArrayList<>();
    SettingsRow.Group list = screen.group();
    for (GoveeLights.Light light : client().saved()) {
      if (!light.room.equals(name)) continue;
      ids.add(light.id);
      screen.plain(list, name(light), light.sku);
    }
    if (ids.isEmpty()) screen.plain(list, "No lights in this room yet", null);
    screen.note("Put a light in this room on the light's own page.");
    screen.action(screen.group(), "Remove this room", () -> {
      Lights.removeRoom(context(), name);
      screen.back();
      Snackbar.show(screen, "Removed " + name, "Undo", () -> {
        Lights.addRoom(context(), name);
        for (String id : ids) {
          GoveeLights.Light light = client().light(id);
          if (light != null) client().remember(light.named(light.name, name));
        }
        screen.redraw();
      });
    });
  }

  private void routine(String routine) {
    int index = -1;
    for (int i = 0; i < ROUTINES.length; i++) if (ROUTINES[i].equals(routine)) index = i;
    if (index < 0) {
      screen.back();
      return;
    }
    List<String> picked = Lights.picked(context(), routine);
    List<GoveeLights.Light> saved = client().saved();
    List<String> rooms = new ArrayList<>(Lights.rooms(context()));
    rooms.add("");
    for (GoveeLights.Light light : saved) if (!rooms.contains(light.room)) rooms.add(rooms.size() - 1, light.room);
    for (String room : rooms) {
      SettingsRow.Group group = null;
      for (GoveeLights.Light light : saved) {
        if (!light.room.equals(room)) continue;
        if (group == null) {
          screen.caption(room.isEmpty() ? "No room" : room);
          group = screen.group();
        }
        SettingsRow pick = new SettingsRow(context(), SettingsRow.SWITCH, name(light), null);
        pick.setOn(picked.contains(light.id));
        pick.setOnClickListener(v -> {
          pick.setOn(!pick.isOn());
          Lights.pick(context(), routine, light.id, pick.isOn());
        });
        group.addView(pick);
      }
    }
    screen.note(ROUTINE_NOTES[index]);
  }
}
