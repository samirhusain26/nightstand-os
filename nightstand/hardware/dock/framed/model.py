"""Fixed, top-loading screen bezel for the 2015 Moto G. Dimensions are mm.

Build both upright STLs with this script. The removable tray lid is shared
with managed/rear-cover.stl. A break-away prop carries the upper window edge,
so both parts print without slicer support at 0.2 mm layers.
"""
import importlib.util
import math
import sys
from pathlib import Path
from tempfile import TemporaryDirectory

import trimesh

HERE = Path(__file__).resolve().parent
CAD_ROOT = HERE.parent
sys.path.insert(0, str(CAD_ROOT))
import model as stock


def load_cad(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


managed = load_cad("managed_cable_dock", CAD_ROOT/"managed/model.py")
# Use an isolated copy of the seat parameters. The two preceding versions
# retain their original clearances when imported in the same process.
snug = load_cad("snug_seat", CAD_ROOT/"model.py")
snug.END_GAP = 0.28
snug.BACK_GAP = 0.55
snug.FACE_GAP = 0.40
managed.handset_seat = snug.build_dock

SCREEN_W, SCREEN_H = 110.7, 62.3
SCREEN_X, SCREEN_HC = 1.45, 36.2
WINDOW_MARGIN = 0.90
FACE_DEPTH, GLASS_CLEARANCE = -5.45, 0.65
FRAME_THICKNESS = -GLASS_CLEARANCE - FACE_DEPTH
# Slicer layer height. The upper rail and its prop meet on layer lines.
LAYER = 0.2


def cut_window():
    """Flare the opening toward the viewer while keeping the throat close to the glass."""
    rings = []
    for t, extra in [(-1.0, 4.0), (0, 3.0), (FRAME_THICKNESS-.35, 0.0),
                     (FRAME_THICKNESS+1, 0.0)]:
        halfwidth = SCREEN_W/2 + WINDOW_MARGIN + extra
        halfheight = SCREEN_H/2 + WINDOW_MARGIN + extra
        outline = stock.contour(halfwidth, -halfheight, halfheight, .55+extra)
        rings.append((t, [(x+SCREEN_X, h+SCREEN_HC) for x,h in outline]))
    return stock.ring_volume(rings)


def end_lands():
    """Locate the straight part of each handset end below the USB port."""
    inner = stock.WIDTH/2 + snug.END_GAP
    sections = []
    for height, lead in [(-12, 0), (17.5, 0), (21.5, .85)]:
        left, right = inner + lead, 74.9
        profile = stock.contour((right-left)/2, 2.0, 7.7, 1.2)
        sections.append((height, [(x+(left+right)/2, depth) for x, depth in profile]))
    land = stock.ring_volume(sections)
    return land + land.mirror((1, 0, 0))


def fixed_frame():
    # The lower skirt intersects the base along its width. The thicker top
    # rail and the two folded-back ends stiffen the free upper span.
    sections = []
    for depth, inset in [(0, .65), (.75, 0), (FRAME_THICKNESS, 0)]:
        outline = stock.contour(87.4-inset, -10+inset, 76.8-inset, 8-inset)
        sections.append((depth, outline))
    slab = stock.ring_volume(sections) - cut_window()
    face = slab.transform(((1,0,0,0), (0,0,1,FACE_DEPTH), (0,1,0,0)))

    flute = managed.rounded_section(61, 70.7, 19, 84, 3.2)
    relief = managed.prism(flute, 0, 4).transform(
        ((1,0,0,0), (0,0,1,-2.4), (0,1,0,0)))
    face -= relief + relief.mirror((1,0,0))

    # Extend the side returns above the old elbow shrouds. Their depth
    # tapers toward the top; the phone and pre-attached plug enter from above.
    # The first section starts inside the shroud wall, so the inner edge
    # grows out at 45 degrees and prints without support.
    profiles = []
    for h, half, rear in [(40.5, .725, 15), (42, 1.45, 15), (53, 1.45, 11),
                          (64, 1.45, 7.5), (68, 1.45, 5), (72, 1.45, -.9)]:
        profile = stock.contour(half, -3.1, rear, .65)
        profiles.append((h, [(x+86.45-half, d) for x,d in profile]))
    rib = stock.ring_volume(profiles)
    return face + rib + rib.mirror((1,0,0))


def bed(depth, height):
    """Handset depth and height as bed y and z; the same move as stock.position()."""
    lean = math.radians(stock.LEAN)
    return (depth*math.cos(lean) + height*math.sin(lean) + stock.ORIGIN_Y,
            height*math.cos(lean) - depth*math.sin(lean) + stock.SEAT_Z)


def rail_start():
    """Rear edge of the upper window lip, and the layer line the rail starts on."""
    y, z = bed(FACE_DEPTH+FRAME_THICKNESS, SCREEN_HC+SCREEN_H/2+WINDOW_MARGIN)
    # One full layer above the lip is the first slice wide enough for a bead.
    return y, z, LAYER*math.ceil((z+LAYER)/LAYER)


def rail_prop():
    """Break-away wall that carries the upper window rail while it prints.

    It stands on the base behind the backrest and leans forward to stop one
    layer below the rail, so the project needs no slicer support. Push it
    back through the window to snap its feet.
    """
    skin, floor = 0.9, managed.FLOOR_Z
    lip_y, _, start = rail_start()
    land, neck = start-LAYER, start-LAYER-1.7
    nose, rear = lip_y-.95, lip_y+.4
    # Clear the top of the backrest (handset height 23.5, 3.2 mm thick) by 0.4 mm.
    back_y, back_z = bed(stock.rear_depth(23.5)+snug.BACK_GAP+3.2, 23.5)
    front, knee = back_y+.4, back_z+1.5

    def slab(points, x0, x1):
        section = stock.cad.CrossSection([points])
        return managed.prism(section, x0, x1).transform(((0,0,1,0), (1,0,0,0), (0,1,0,0)))

    half = SCREEN_W/2 + WINDOW_MARGIN - .5
    wall = slab([(front, floor+.6), (front+skin, floor+.6), (front+skin, knee),
                 (rear, neck), (rear, land), (nose, land),
                 (nose, neck+rear-skin-nose), (rear-skin, neck), (front, knee)],
                SCREEN_X-half, SCREEN_X+half)
    # Seven ribs brace the wall. Each rib and a short tab under the skin
    # are the only places where the prop is fused to the base.
    rib = [(front+skin/2, floor-.2), (front+skin+3, floor-.2), (front+skin+3, knee),
           (rear-skin/2, neck), (front+skin/2, knee)]
    for x in (-54, -36, -18, 0, 18, 36, 54):
        x += SCREEN_X
        wall += slab(rib, x-.45, x+.45) + stock.box(x-2, x+2, front, front+skin, floor-.2, floor+.7)
    return wall


def dock_body():
    base = managed.build_managed_dock()
    # Embed the root of the frame in the foot, preserving the level print bed.
    additions = stock.position(fixed_frame() + end_lands())
    # Square the underside of the upper lip to the layer line above the prop.
    lip_y, lip_z, start = rail_start()
    half = SCREEN_W/2 + WINDOW_MARGIN - .3
    lip = stock.box(SCREEN_X-half, SCREEN_X+half, lip_y-1.2, lip_y+.2, lip_z-.3, start)
    dock = base + (additions ^ stock.box(-89,89,-24,40,2.0,100)) - lip
    prop = rail_prop()
    # The prop may touch the finished dock only at its feet.
    assert (dock ^ prop ^ stock.box(-90,90,-30,60,managed.FLOOR_Z+.1,100)).is_empty()
    return dock + prop


def fit_sample(dock):
    # Keep the complete bezel, both stops, the curved backrest and charging
    # shrouds. Trim only the rear tray in world Y and retain a level heel.
    tray = managed.tray_walls() ^ stock.box(-90,90,19.8,60,managed.FLOOR_Z,20)
    return (dock - tray) ^ stock.box(-90,90,-22,27,0,100)


def export(shape, path):
    data = shape.simplify(.001).to_mesh()
    mesh = trimesh.Trimesh(data.vert_properties[:,:3], data.tri_verts)
    # Coincident boolean vertices can round to a single STL float. Drop
    # collapsed triangles, then check the serialized topology below.
    mesh.update_faces(mesh.nondegenerate_faces(height=1e-9) & mesh.unique_faces())
    mesh.remove_unreferenced_vertices()
    mesh.export(path)
    checked = trimesh.load_mesh(path)
    if not checked.is_volume or checked.body_count != 1 or abs(checked.bounds[0,2])>.001:
        raise ValueError(f"Invalid print solid: {path.name}")
    print(f"{path.name}: {checked.extents.round(2)} mm; {len(checked.faces)} faces")


if __name__ == "__main__":
    dock = dock_body()
    # Validate both exports before replacing either usable print file.
    with TemporaryDirectory(dir=HERE) as staging_dir:
        staging = Path(staging_dir)
        export(dock, staging/"dock.stl")
        export(fit_sample(dock), staging/"fit-sample.stl")
        for path in staging.iterdir():
            path.replace(HERE/path.name)
