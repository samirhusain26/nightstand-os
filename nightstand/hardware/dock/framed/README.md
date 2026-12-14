# One-piece dashboard dock for the bare Moto G3

Slide the phone in from above. The front, all four bezel edges and both side shrouds print as one body. The back of the phone stays accessible for lifting it out. The only loose part on the finished dock is the rear cable lid. The Uogw right-angle micro-USB extension (B0CLNQMP83) plugs into the right end of the phone, turns behind the screen and joins the charger under that lid. One lead leaves at the back center.

![Finished dock with the phone in](render-finished.png)

The renders show the exported dock geometry with a stand-in handset and a test screen from the subway board app.

## Quick start

1. Install [Bambu Studio](https://github.com/bambulab/BambuStudio/releases) and open [subway-dock-framed-a1-mini.3mf](subway-dock-framed-a1-mini.3mf).
2. Select your PLA. Leave supports off and the layer height at 0.20 mm.
3. Print plate 1, the fit sample. It takes about 2 hr 49 min.
4. Let it cool, then push the [break-away prop](#the-break-away-prop) back through the window until it snaps out.
5. Try the phone in the sample, following [Try plate 1](#try-plate-1).
6. When the sample fits, print plate 2, the dock and its lid. It takes about 3 hr 46 min. Remove its prop the same way.
7. Lay the cable in the tray and fit the lid.

## In this folder

| File | What it is |
| --- | --- |
| [subway-dock-framed-a1-mini.3mf](subway-dock-framed-a1-mini.3mf) | Bambu Studio project with both plates. Start here. |
| [fit-sample.stl](fit-sample.stl) | Plate 1. The dock without its cable tray, for checking the fit. |
| [dock.stl](dock.stl) | Plate 2. The finished dock. |
| [rear-cover.stl](../managed/rear-cover.stl) | Plate 2. The tray lid. It lives in the cable-managed dock’s folder and is already in the project. |
| [screen-alignment.png](screen-alignment.png) | Test image to show on the phone when checking the window. |
| [model.py](model.py) | Generator for both STLs. |
| `render-*.png`, `preview.png`, `print-support.png` | Pictures used on this page. |

## Print on the A1 mini

Open the [two-plate Bambu Studio project](subway-dock-framed-a1-mini.3mf). The [fit sample](fit-sample.stl) on plate 1 includes the entire fixed window, handset seat and charging-side shroud. Its shorter base leaves out the covered tray. Plate 2 contains the [finished body](dock.stl) and [rear lid](../managed/rear-cover.stl).

Bambu Studio 2.9.2.62 reopened and sliced both plates from the command line with zero plate warnings. Estimates include the break-away prop, which is about 10 g of each part.

| Plate | Parts | Estimated time | Generic PLA |
| --- | --- | ---: | ---: |
| 1 | Full-window fit sample | 2 hr 49 min | 78.97 g |
| 2 | Finished dock and lid | 3 hr 46 min | 118.26 g |

The project is the stock A1 mini 0.20 mm Standard profile with the 0.4 mm nozzle, textured PEI plate, Generic PLA and 15% grid infill. Its only changes are three walls and no brim. **Leave supports off and keep 0.20 mm layers.**

Print the sample and body upright on the flat sole, in the supplied orientation. The 175.6 mm wide base leaves only 2.2 mm on either side when centered on the A1 mini.

### The break-away prop

The top window rail spans a 112.5 mm opening, so its first layers need something to rest on. Both parts therefore print with a break-away prop: a thin ribbed wall that stands in the phone slot. It rises from the base behind the backrest and stops one layer below the rail. It touches the dock only at seven small feet. The window edge and the prop meet on layer lines, which is why the layer height matters.

![Dock as printed, seen from the front, with the prop behind the window](render-printed-front.png)

![Dock as printed, seen from behind, with the ribbed prop between the backrest and the cable tray](render-printed-rear.png)

The prop is tinted orange in these renders so that it stands out. It prints in the same filament as the dock.

![Side and top sections of the break-away prop](print-support.png)

Let the plate cool before lifting the part. Hold the base down, reach a thumb through the window and push the middle of the prop straight back until its feet snap. Lift it out through the back of the slot. If the feet resist, cut them from behind with flush cutters or a knife. Avoid pulling on the upper rail. The feet leave small marks on the base behind the backrest, where the phone covers them. Pare off anything that stands proud. On a flat desk, press each base corner in turn to check for lift. Sight along the upper window edge for bowing or a drooping center.

## Try plate 1

1. Hold the sample steady. Lower the bare phone with its stock back along the 12° incline, buttons up and charging port to the right. Try this first with the cable disconnected. It should seat under light finger pressure and slide back out by hand. If it binds, record where it first catches. If it rocks, check whether the movement comes from the phone or from a lifted base corner.
2. Display the [1280 × 720 alignment image](screen-alignment.png) fullscreen in landscape with the viewer controls hidden. Check all four white edges and corners from your normal viewing position. If one edge disappears, note which edge and roughly how much is hidden. Also try the dashboard’s settings target and the departure chime. The front covers the camera, sensors and speaker grilles, with shallow channels behind the speakers.
3. Lift out the phone, plug the Uogw elbow into it, and lower the two together with slack in the lead. Check that charging starts, the elbow disappears from the front, and the phone settles to the same height as before. The modeled plug envelope is an estimate. A photo from behind with the phone seated will help identify any contact.
4. After the sample passes, print plate 2. Lay the coupled extension and charger in the tray, drop the charger lead into the center outlet and fit the lid. For removal, lift the lid, free the slack and lift the handset along the incline.

![Mounted dashboard, rear lid and concealed cable route](preview.png)

## Adjust the fit

The [generator](model.py) uses **0.28 mm clearance at each end** and **0.55 mm behind the estimated curved back**. The window throat is **112.5 × 64.1 mm**, with a 3 mm flare on each edge toward the viewer. The nominal active display is 110.7 × 62.3 mm, and the throat sits 0.65 mm ahead of the nominal glass. The window center is offset **1.45 mm toward the charging port** based on handset photos. The finished footprint is 175.6 × 74.3 mm and the highest point is 85.6 mm. [Handset photos](https://www.fonearena.com/blog/150928/motorola-moto-g-3rd-gen-black-vs-white-photo-gallery.html) · [Published dimensions](https://www.ift.org.mx/sites/default/files/plantilla_1325.pdf)

For screen alignment, adjust only `SCREEN_X`, `SCREEN_HC` or `WINDOW_MARGIN`. For pocket fit, adjust `snug.END_GAP` or `snug.BACK_GAP`. Both print files contain the fixed bezel and the prop. After either change, regenerate both STLs from this folder:

```sh
uv run --no-project --with manifold3d --with numpy --with trimesh --with scipy python model.py
```

Run the command directly, with the exports in the workspace `AGENTS.md` where it needs them (no `dev-storage`, no external drive). The generator moves the prop with the window and stops with an error if the prop would touch the dock anywhere except its feet. Open the supplied 3MF in Bambu Studio and replace the fit-sample and body objects with their corresponding new STLs, preserving their plate positions and orientation. Save the calibrated project under a new name and re-slice both plates. In the layer preview, the prop should end one empty layer below the upper window edge. The lid is shared with the cable-managed design.

The exported solids were checked for a continuous top-loading path with the modeled handset and a 12 mm projecting elbow, including nominal side play. The nominal centered screen perimeter cleared the bevel head-on and at 30° in eight directions. Combined handset shifts within the pocket can reduce visibility at an angle. Verify all four edges on the fit sample from the intended viewing position. The lid clears the phone and tray on removal, and the illustrative cable route fits under the lid. In the sliced toolpaths of both plates, the upper window edge starts exactly one layer above the prop, and no other surface needs support. Actual fit, prop removal, corner lift and rail straightness still need a physical print.
