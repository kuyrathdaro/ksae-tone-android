"""Models the tuner's headstocks and pegs in Blender and renders them for the app.

    pip install bpy==5.2.6 shapely pillow  # Blender as a module, needs Python 3.13
    python art/headstocks.py OUT    # writes acoustic.png, electric.png and pegs.png to OUT

Add a scale and a sample count, such as "0.25 16", for a quick draft. Everything is measured in
the units of Headstock.kt: 320 wide, 420 high, y pointing down. Keep the places of the posts, pegs
and the nut the same in both files.
"""

import math
import os
import sys

import bpy
from PIL import Image
from shapely.geometry import Point, Polygon

from logo import PICK, logo

WIDTH, HEIGHT = 320, 420
PIXELS = 4  # per unit
PEG_FRAMES = 12  # over half a turn, after which a peg looks the same again
PEG_SIZE = (64, 52)
PEG_CENTER = (26, 26)  # of the button in its picture, which has the shaft on the right

ACOUSTIC_RIGHT = [  # half of the outline, from the tip to the nut, as cubic curves
    ((160, 36), (165, 49), (176, 50), (187, 53)),
    ((187, 53), (199, 56), (208, 63), (226, 58)),
    ((226, 58), (229, 92), (218, 128), (216, 176)),
    ((216, 176), (214, 222), (221, 258), (219, 284)),
    ((219, 284), (216, 312), (194, 314), (194, 341)),
]
ELECTRIC = [
    ((126, 341), (126, 322), (111, 322), (109, 303)),
    ((109, 303), (125, 220), (142, 135), (157, 58)),
    ((157, 58), (161, 38), (178, 34), (196, 31)),
    ((196, 31), (212, 28), (222, 22), (229, 10)),
    ((229, 10), (240, 30), (242, 58), (226, 80)),
    ((226, 80), (214, 96), (205, 106), (207, 128)),
    ((207, 128), (210, 158), (226, 184), (221, 228)),
    ((221, 228), (216, 274), (194, 300), (194, 341)),
]


def mirrored(half):
    other = [tuple((320 - x, y) for x, y in reversed(c)) for c in reversed(half)]
    return half + [((194, 341), (194, 341), (126, 341), (126, 341))] + other


def closed(curves):
    end, start = curves[-1][3], curves[0][0]
    return curves + [(end, end, start, start)]


def nut_x(index):
    return 134 + index * 10.4


def posts(kind):
    """The posts from the thickest to the thinnest string, and the side of their pegs."""
    if kind == "electric":
        return [(nut_x(i), 296 - 48 * i, -1) for i in range(6)]
    left = [(122, 264 - 80 * i, -1) for i in range(3)]
    return left + [(198, 264 - 80 * i, 1) for i in (2, 1, 0)]


# --- Blender helpers -------------------------------------------------------------------------


def at(x, y, z=0.0):
    return ((x - WIDTH / 2) / 10, (HEIGHT / 2 - y) / 10, z / 10)


def linear(color):
    """A color such as #F2A93B, as Blender wants it."""
    parts = (int(color[i:i + 2], 16) / 255 for i in (1, 3, 5))
    return tuple(c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in parts)


def material(name, color, metallic=0.0, roughness=0.4, coat=0.0, build=None):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    shader = m.node_tree.nodes["Principled BSDF"]
    shader.inputs["Base Color"].default_value = (*color, 1)
    shader.inputs["Metallic"].default_value = metallic
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Coat Weight"].default_value = coat
    shader.inputs["Coat Roughness"].default_value = 0.08
    if build:
        build(m.node_tree, shader)
    return m


def ramp(tree, source, stops):
    node = tree.nodes.new("ShaderNodeValToRGB")
    elements = node.color_ramp.elements
    while len(elements) < len(stops):
        elements.new(0.5)
    for element, (position, color) in zip(elements, stops):
        element.position = position
        element.color = (*color, 1)
    tree.links.new(source, node.inputs[0])
    return node.outputs[0]


def coordinates(tree, scale, rotation=0.0, kind="Object"):
    source = tree.nodes.new("ShaderNodeTexCoord")
    mapping = tree.nodes.new("ShaderNodeMapping")
    mapping.inputs["Scale"].default_value = scale
    mapping.inputs["Rotation"].default_value = (0, 0, rotation)
    tree.links.new(source.outputs[kind], mapping.inputs[0])
    return mapping.outputs[0]


def noise(tree, vector, scale, detail=6.0, distortion=0.0, roughness=0.6):
    node = tree.nodes.new("ShaderNodeTexNoise")
    node.inputs["Scale"].default_value = scale
    node.inputs["Detail"].default_value = detail
    node.inputs["Distortion"].default_value = distortion
    node.inputs["Roughness"].default_value = roughness
    tree.links.new(vector, node.inputs["Vector"])
    return node.outputs[0]


def mix(tree, factor, a, b, mode="MIX"):
    node = tree.nodes.new("ShaderNodeMix")
    node.data_type = "RGBA"
    node.blend_type = mode
    for value, slot in ((factor, 0), (a, 6), (b, 7)):
        if isinstance(value, (int, float)):
            node.inputs[slot].default_value = value
        elif isinstance(value, tuple):
            node.inputs[slot].default_value = (*value, 1)
        else:
            tree.links.new(value, node.inputs[slot])
    return node.outputs[2]


def bump(tree, shader, height, strength, distance=0.02):
    node = tree.nodes.new("ShaderNodeBump")
    node.inputs["Strength"].default_value = strength
    node.inputs["Distance"].default_value = distance
    tree.links.new(height, node.inputs["Height"])
    tree.links.new(node.outputs[0], shader.inputs["Normal"])


def wood(dark, middle, light, pores, rotation=0.0, flame=0.0, edge=None, burst=(0, 0, 0)):
    fibre = 0.6 if flame else 0.3

    def build(tree, shader):
        # Broad bands, fine fibres and short dark pores, all stretched along the neck.
        bands = noise(tree, coordinates(tree, (1, 0.07, 1), rotation), 1.3, 5, 1.2)
        color = ramp(tree, bands, [(0.3, dark), (0.5, middle), (0.68, light)])
        fibres = noise(tree, coordinates(tree, (9, 0.22, 1), rotation), 2.4, 8, 0.2, 0.7)
        color = mix(tree, 0.55, color, ramp(tree, fibres, [(0.3, (fibre,) * 3), (0.62, (1,) * 3)]),
                    "MULTIPLY")
        pore = noise(tree, coordinates(tree, (16, 0.8, 1), rotation), 2.2, 3)
        mask = ramp(tree, pore, [(0.30, (1, 1, 1)), (0.38, (0, 0, 0))])
        color = mix(tree, mix(tree, pores, (0, 0, 0), mask), color, dark)
        if flame:
            # The stripes across the grain that figured maple shows in the light.
            stripes = noise(tree, coordinates(tree, (0.16, 1.5, 1), rotation + 0.12), 1.1, 2, 0.8)
            shade = ramp(tree, stripes, [(0.38, (0.42, 0.25, 0.12)), (0.60, (1.0, 1.0, 1.0))])
            color = mix(tree, flame, color, shade, "MULTIPLY")
        if edge:
            picture = tree.nodes.new("ShaderNodeTexImage")
            picture.image = edge
            place = coordinates(tree, (10 / WIDTH, 10 / HEIGHT, 1))
            move = tree.nodes.new("ShaderNodeVectorMath")
            move.inputs[1].default_value = (0.5, 0.5, 0)
            tree.links.new(place, move.inputs[0])
            tree.links.new(move.outputs[0], picture.inputs[0])
            near = ramp(tree, picture.outputs[0], [(0.05, burst), (0.75, (1, 1, 1))])
            color = mix(tree, 1.0, color, near, "MULTIPLY")
        tree.links.new(color, shader.inputs["Base Color"])
        bump(tree, shader, fibres, 0.10)

    return build


def pearl(tree, shader):
    cells = noise(tree, coordinates(tree, (1, 1, 1)), 1.6, 3, 2.5)
    color = ramp(tree, cells, [
        (0.30, (0.45, 0.72, 0.70)), (0.45, (0.92, 0.90, 0.84)),
        (0.56, (0.86, 0.66, 0.72)), (0.70, (0.62, 0.80, 0.90)),
    ])
    tree.links.new(color, shader.inputs["Base Color"])


def winding(tree, shader):
    """Wire wound around the string, which runs along the y axis of its object."""
    wave = tree.nodes.new("ShaderNodeTexWave")
    wave.bands_direction = "Y"
    wave.inputs["Scale"].default_value = 2.9
    tree.links.new(coordinates(tree, (1, 1, 1)), wave.inputs["Vector"])
    base = tuple(shader.inputs["Base Color"].default_value)[:3]
    shade = ramp(tree, wave.outputs[1], [(0.1, tuple(c * 0.25 for c in base)), (0.6, base)])
    tree.links.new(shade, shader.inputs["Base Color"])
    bump(tree, shader, wave.outputs[1], 0.6, 0.03)


def area(curves, inset=0.0):
    """The shape of [curves], or a polygon, made smaller by [inset] on all sides."""
    if isinstance(curves, Polygon):
        return curves.buffer(-inset)
    points = []
    for a, b, c, d in curves:
        for step in range(40):
            t = step / 40
            u = 1 - t
            points.append(tuple(
                u**3 * a[k] + 3 * u * u * t * b[k] + 3 * u * t * t * c[k] + t**3 * d[k]
                for k in (0, 1)))
    shape = Polygon(points).buffer(0).buffer(-inset, join_style="mitre", mitre_limit=3)
    return shape if shape.geom_type == "Polygon" else max(shape.geoms, key=lambda g: g.area)


def outline(name, curves, z, thickness, bevel, mat, inset=0.0):
    """A plate with the shape of [curves], [thickness] high, with its top at [z]."""
    points = list(area(curves, inset + bevel).simplify(0.01).exterior.coords)[:-1]
    data = bpy.data.curves.new(name, "CURVE")
    data.dimensions = "2D"
    data.fill_mode = "BOTH"
    spline = data.splines.new("POLY")
    spline.points.add(len(points) - 1)
    for point, (x, y) in zip(spline.points, points):
        point.co = (*at(x, y), 1)
    spline.use_cyclic_u = True
    data.extrude = max(thickness / 20 - bevel / 10, 0.001)
    data.bevel_depth = bevel / 10
    data.bevel_resolution = 6
    thing = bpy.data.objects.new(name, data)
    thing.location.z = (z - thickness / 2) / 10
    data.materials.append(mat)
    bpy.context.collection.objects.link(thing)
    return thing


def edge_picture(curves):
    """A picture of the distance to the edge, for the wood to darken towards it."""
    shape = area(curves)
    width, height = WIDTH // 2, HEIGHT // 2
    image = bpy.data.images.new("edge", width, height, float_buffer=True)
    image.colorspace_settings.name = "Non-Color"
    values = []
    for row in range(height):
        for column in range(width):
            point = Point(column * 2 + 1, HEIGHT - row * 2 - 1)
            near = min(1.0, shape.exterior.distance(point) / 40) if shape.contains(point) else 0.0
            values += [near, near, near, 1.0]
    image.pixels = values
    return image


def button(radius_of, thickness, mat):
    """A cushion around the origin that is [radius_of] an angle wide and bulges on both sides."""
    rings, sectors = 40, 96
    points, faces = [], []
    for side in (1, -1):
        for ring in range(rings + 1):
            # Closer together at the rim, where the surface bends most.
            r = math.sin(ring / rings * math.pi / 2)
            rise = (1 - r**2.5) ** (1 / 2.5) if r < 1 else 0.0
            for sector in range(sectors):
                angle = 2 * math.pi * sector / sectors
                reach = radius_of(angle) * r / 10
                points.append((reach * math.cos(angle), reach * math.sin(angle),
                               side * rise * thickness / 20))
    for half in (0, 1):
        for ring in range(rings):
            for sector in range(sectors):
                start = half * (rings + 1) * sectors
                a = start + ring * sectors + sector
                b = start + ring * sectors + (sector + 1) % sectors
                face = (a, b, b + sectors, a + sectors)
                faces.append(face if half == 0 else face[::-1])
    mesh = bpy.data.meshes.new("button")
    mesh.from_pydata(points, [], faces)
    mesh.polygons.foreach_set("use_smooth", [True] * len(faces))
    mesh.materials.append(mat)
    thing = bpy.data.objects.new("button", mesh)
    bpy.context.collection.objects.link(thing)
    return thing


def finish(mat, bevel=0.0):
    thing = bpy.context.object
    thing.data.materials.append(mat)
    if bevel:
        modifier = thing.modifiers.new("bevel", "BEVEL")
        modifier.width = bevel / 10
        modifier.segments = 5
        modifier.limit_method = "ANGLE"
    bpy.ops.object.shade_smooth()
    return thing


def box(x0, y0, x1, y1, z0, z1, mat, bevel=0.0):
    middle = at((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2)
    bpy.ops.mesh.primitive_cube_add(size=1, location=middle)
    bpy.context.object.scale = ((x1 - x0) / 10, (y1 - y0) / 10, (z1 - z0) / 10)
    bpy.ops.object.transform_apply(location=False, rotation=False)
    return finish(mat, bevel)


def cylinder(start, end, radius, mat, bevel=0.0, sides=64, radius_end=None):
    import mathutils

    a, b = mathutils.Vector(at(*start)), mathutils.Vector(at(*end))
    bpy.ops.mesh.primitive_cone_add(
        vertices=sides, radius1=radius / 10, radius2=(radius_end or radius) / 10,
        depth=(b - a).length, location=(a + b) / 2)
    bpy.context.object.rotation_mode = "QUATERNION"
    bpy.context.object.rotation_quaternion = (b - a).to_track_quat("Z", "Y")
    return finish(mat, bevel)


def wire(name, points, radius, mat):
    """A string through [points], laid out along its own y axis for the winding."""
    import mathutils

    a, b = (mathutils.Vector(at(*p)) for p in points)
    bpy.ops.mesh.primitive_cylinder_add(vertices=24, radius=radius / 10, depth=(b - a).length)
    thing = bpy.context.object
    thing.name = name
    thing.rotation_euler = (math.pi / 2, 0, 0)
    bpy.ops.object.transform_apply(location=False, rotation=True)
    thing.rotation_mode = "QUATERNION"
    thing.rotation_quaternion = (b - a).to_track_quat("Y", "Z")
    thing.location = (a + b) / 2
    return finish(mat)


def coil(x, y, z, radius, thickness, mat):
    bpy.ops.mesh.primitive_torus_add(
        location=at(x, y, z), major_radius=radius / 10, minor_radius=thickness / 10,
        major_segments=64, minor_segments=12)
    return finish(mat)


# --- Scene -----------------------------------------------------------------------------------


def new_scene(width, height, scale, samples, brightness=1.0):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = samples
    scene.cycles.use_denoising = True
    scene.render.film_transparent = True
    scene.render.resolution_x = round(width * PIXELS * scale)
    scene.render.resolution_y = round(height * PIXELS * scale)
    scene.view_settings.view_transform = "Standard"
    scene.view_settings.look = "None"

    camera = bpy.data.objects.new("camera", bpy.data.cameras.new("camera"))
    camera.data.type = "ORTHO"
    camera.data.ortho_scale = max(width, height) / 10
    camera.location.z = 30
    scene.collection.objects.link(camera)
    scene.camera = camera

    # A room for the metal to reflect: bright above, a dark horizon, and a paler floor.
    world = bpy.data.worlds.new("room")
    scene.world = world
    world.use_nodes = True
    tree = world.node_tree
    split = tree.nodes.new("ShaderNodeSeparateXYZ")
    tree.links.new(tree.nodes.new("ShaderNodeTexCoord").outputs["Generated"], split.inputs[0])
    shifted = tree.nodes.new("ShaderNodeMath")
    shifted.operation = "MULTIPLY_ADD"
    shifted.inputs[1].default_value = shifted.inputs[2].default_value = 0.5
    tree.links.new(split.outputs[1], shifted.inputs[0])
    room = ramp(tree, shifted.outputs[0], [
        (0.00, (0.16, 0.17, 0.19)), (0.34, (0.52, 0.54, 0.58)), (0.45, (0.04, 0.04, 0.05)),
        (0.50, (0.12, 0.125, 0.14)),
        (0.55, (0.30, 0.32, 0.35)), (0.63, (1.00, 1.00, 1.00)), (0.80, (0.80, 0.83, 0.88)),
        (1.00, (0.30, 0.32, 0.36)),
    ])
    tree.links.new(room, tree.nodes["Background"].inputs[0])
    # The room is for reflections. It lights the wood only faintly, so that shadows stay deep.
    path = tree.nodes.new("ShaderNodeLightPath")
    strength = tree.nodes.new("ShaderNodeMath")
    strength.operation = "MULTIPLY_ADD"
    strength.inputs[1].default_value = -0.85
    strength.inputs[2].default_value = 1.25
    tree.links.new(path.outputs["Is Diffuse Ray"], strength.inputs[0])
    tree.links.new(strength.outputs[0], tree.nodes["Background"].inputs[1])

    def light(name, location, size, power):
        lamp = bpy.data.lights.new(name, "AREA")
        lamp.size, lamp.energy = size, power * brightness
        thing = bpy.data.objects.new(name, lamp)
        thing.location = location
        import mathutils
        thing.rotation_euler = (-mathutils.Vector(location)).to_track_quat("-Z", "Y").to_euler()
        scene.collection.objects.link(thing)

    light("key", (-20, 30, 26), 7, 17000)
    light("fill", (24, -6, 20), 14, 1500)
    return scene


def metals():
    return {
        "chrome": material("chrome", (0.86, 0.88, 0.90), 1, 0.09),
        "steel": material("steel", (0.78, 0.79, 0.80), 1, 0.22),
        "bronze": material("bronze", (0.80, 0.47, 0.22), 1, 0.28, build=winding),
        "nickel": material("nickel", (0.66, 0.66, 0.66), 1, 0.26, build=winding),
        "hole": material("hole", (0.01, 0.01, 0.01), 0, 0.6),
    }


def headstock(kind, path, scale, samples):
    scene = new_scene(WIDTH, HEIGHT, scale, samples)
    metal = metals()
    bone = material("bone", (0.80, 0.70, 0.50), 0, 0.35, 0.3)
    black = material("black", (0.012, 0.011, 0.012), 0, 0.25, 0.6)
    shell = material("shell", (0.9, 0.9, 0.9), 0.15, 0.18, 1.0, pearl)
    amber = material("amber", linear(PICK), 0, 0.25, 0.5)
    board = material("board", (0.1, 0.05, 0.03), 0, 0.5, 0.0, wood(
        (0.018, 0.009, 0.006), (0.055, 0.026, 0.016), (0.10, 0.050, 0.030), 0.7))

    if kind == "acoustic":
        shape = mirrored(ACOUSTIC_RIGHT)
        face = material("rosewood", (0.2, 0.06, 0.03), 0, 0.35, 0.5, wood(
            (0.040, 0.008, 0.004), (0.185, 0.040, 0.014), (0.360, 0.095, 0.030), 0.75,
            edge=edge_picture(shape), burst=(0.38, 0.30, 0.28)))
        outline("binding", shape, 0, 16, 1.2, bone)
        outline("line", shape, 0.25, 4, 0.2, black, 3.2)
        outline("face", shape, 0.5, 4, 0.3, face, 4.4)
    else:
        shape = ELECTRIC + [((194, 341), (194, 341), (126, 341), (126, 341))]
        face = material("maple", (0.7, 0.4, 0.15), 0, 0.30, 0.5, wood(
            (0.56, 0.250, 0.055), (0.74, 0.380, 0.095), (0.86, 0.500, 0.150), 0.12, 0.19, 0.6,
            edge_picture(shape), (0.42, 0.20, 0.10)))
        outline("body", shape, 0.5, 16, 3.2, face)

    # The neck, with a pale edge like the headstock's.
    box(122.5, 343, 197.5, 440, -14, 3.0, bone if kind == "acoustic" else face, 0.8)
    box(124.5, 343, 195.5, 440, -12, 3.4, board, 0.5)
    cylinder((122.5, 402, 3.2), (197.5, 402, 3.2), 2.2, metal["steel"])
    ivory = material("ivory", (0.95, 0.90, 0.76), 0, 0.3, 0.5)
    box(124, 334, 196, 345, -6, 6.5, ivory, 1.0)

    # The app's logo, with the note in mother-of-pearl and the pick in amber. The dark line around
    # them keeps the amber apart from the maple.
    def emblem(x, y, height):
        for shape, inlay in zip(logo(x, y, height), (shell, amber)):
            outline("emblem line", shape.buffer(0.8), 0.65, 1, 0.1, black)
            outline("emblem", shape, 0.75, 1, 0.1, inlay)

    if kind == "acoustic":
        emblem(160, 91, 38)
        cover = [
            ((160, 268), (164, 280), (175, 286), (175, 304)),
            ((175, 304), (175, 314), (172, 322), (172, 331)),
            ((172, 331), (172, 331), (148, 331), (148, 331)),
            ((148, 331), (148, 322), (145, 314), (145, 304)),
            ((145, 304), (145, 286), (156, 280), (160, 268)),
        ]
        outline("cover edge", cover, 1.3, 2, 0.3, bone)
        outline("cover", cover, 1.9, 2, 0.5, black, 0.9)
        for y in (287, 324):
            cylinder((160, y, 1.8), (160, y, 2.6), 2.1, metal["steel"], 0.4)
            box(158.4, y - 0.3, 161.6, y + 0.3, 2.2, 2.75, metal["hole"])
    else:
        emblem(214, 62, 24)
        # Holds the two thinnest strings down, as their posts are far from the nut.
        cylinder((181, 226, 1), (181, 226, 4.0), 5.2, metal["chrome"], 0.8)
        cylinder((181, 226, 4), (181, 226, 7.2), 2.6, metal["chrome"], 0.7)

    wound = metal["bronze"] if kind == "acoustic" else metal["nickel"]
    for index, (x, y, side) in enumerate(posts(kind)):
        radius = 0.62 + 0.185 * (5 - index)
        string = wound if index < 3 else metal["steel"]
        # A washer, a six-sided nut, and the post that the string winds around.
        cylinder((x, y, 0), (x, y, 1.4), 12, metal["chrome"], 0.6)
        cylinder((x, y, 1.2), (x, y, 3.4), 9.4, metal["chrome"], 0.7, 6)
        cylinder((x, y, 3), (x, y, 11), 5.0, metal["chrome"], 0.2)
        cylinder((x, y, 10.6), (x, y, 14.5), 5.6, metal["chrome"], 1.1, radius_end=5.0)
        cylinder((x, y, 14.4), (x, y, 14.7), 1.7, metal["hole"])
        inner = 5.0 + radius
        for turn in range(3):
            coil(x, y, 8.6 - turn * 2 * radius, inner, radius, string)
        nut = (nut_x(index), 339.5, 6.8 + radius)
        away = (160 + (nut[0] - 160) * 1.08, 440, 7.5 + radius)
        # The string comes from the side of the post that faces the middle.
        leave = (x + inner * (1 if side < 0 else -1), y, 8.6)
        wire("string", (leave, nut), radius, string)
        wire("string", (nut, away), radius, string)

    scene.render.filepath = path
    bpy.ops.render.render(write_still=True)


def peg(color, frame, path, scale, samples):
    width, height = PEG_SIZE
    scene = new_scene(width, height, scale, samples, brightness=1.3)
    metal = metals()
    colors = {
        "white": material("white", (0.90, 0.88, 0.83), 0, 0.16, 1.0),
        "chrome": metal["chrome"],
        "green": material("green", (0.010, 0.33, 0.12), 0, 0.16, 1.0),
    }

    def reach(angle):
        """Round at the fingers, almost straight at the shaft: two half ovals in one."""
        along, across = math.cos(angle), math.sin(angle)
        wide, power = (13, 4.5) if along > 0 else (16, 2.1)
        return (abs(along / wide) ** power + abs(across / 19) ** power) ** (-1 / power)

    x = WIDTH / 2 - width / 2 + PEG_CENTER[0]
    y = HEIGHT / 2 - height / 2 + PEG_CENTER[1]
    thing = button(reach, 14, colors[color])
    thing.location = at(x, y, 0)
    # Turns its front up, as the arrow does for positive angles.
    thing.rotation_euler.x = -math.pi * frame / PEG_FRAMES
    cylinder((x + 11, y, 0), (x + 36, y, 0), 3.1, metal["chrome"])
    cylinder((x + 13, y, 0), (x + 16.5, y, 0), 5.2, metal["chrome"], 0.8)
    cylinder((x + 18, y, 0), (x + 20, y, 0), 4.2, metal["chrome"], 0.5)
    scene.render.filepath = path
    bpy.ops.render.render(write_still=True)


def pegs(path, scale, samples):
    """All the pictures of one peg side by side: white ones turning, then chrome and green."""
    looks = [("white", frame) for frame in range(PEG_FRAMES)] + [("chrome", 0), ("green", 0)]
    sheet = None
    for index, (color, frame) in enumerate(looks):
        peg(color, frame, path, scale, samples)
        with Image.open(path) as picture:
            if sheet is None:
                sheet = Image.new("RGBA", (picture.width * len(looks), picture.height))
            sheet.paste(picture.convert("RGBA"), (picture.width * index, 0))
    sheet.save(path)


if __name__ == "__main__":
    folder = os.path.abspath(sys.argv[1])
    size = float(sys.argv[2]) if len(sys.argv) > 2 else 1.0
    quality = int(sys.argv[3]) if len(sys.argv) > 3 else 96
    headstock("acoustic", os.path.join(folder, "acoustic.png"), size, quality)
    headstock("electric", os.path.join(folder, "electric.png"), size, quality)
    pegs(os.path.join(folder, "pegs.png"), size, quality)
