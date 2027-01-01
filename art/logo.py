"""The app's logo, a music note with a guitar pick for its head, and the launcher icon made of it.

    pip install shapely pillow
    python art/logo.py    # from the top folder, writes the icon to app/src/main/res

headstocks.py takes the same shapes for the emblem on the guitars, so run it again after a change.
"""

import os

from PIL import Image, ImageDraw
from shapely import affinity
from shapely.geometry import LineString, Polygon
from shapely.ops import unary_union

BACKGROUND, NOTE, PICK = "#1F2327", "#FFF3E6", "#F2A93B"
ICON = 108  # an adaptive icon, of which a launcher shows about the middle 72
MARK = 50  # the height of the logo in it
LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def curve(a, b, c, d, steps=40):
    points = []
    for step in range(steps + 1):
        t = step / steps
        u = 1 - t
        points.append(tuple(
            u**3 * a[k] + 3 * u * u * t * b[k] + 3 * u * t * t * c[k] + t**3 * d[k]
            for k in (0, 1)))
    return points


def logo(x, y, height):
    """The note's stem and its pick, as polygons around [x], [y] with y pointing down."""
    half = (curve((0, -50), (6.2, -50), (9.9, -47), (13, -42))
            + curve((13, -42), (19.2, -32.5), (26, -23), (26, -13.5))
            + curve((26, -13.5), (26, -3), (12.5, 0), (0, 0)))
    pick = Polygon(half + [(-px, py) for px, py in reversed(half)]).buffer(0)
    pick = affinity.translate(affinity.rotate(pick, 196, origin=(0, -25)), 36, 90)
    stem = LineString([(59, 10), (59, 66)]).buffer(4.8, quad_segs=32)
    flag = LineString(curve((59, 10), (61, 32), (88, 32), (82, 56))).buffer(4.8, quad_segs=32)
    note = unary_union([stem, flag]).difference(pick.buffer(3))

    left, top, right, bottom = unary_union([note, pick]).bounds
    scale = height / (bottom - top)
    move = [scale, 0, 0, scale, x - scale * (left + right) / 2, y - scale * (top + bottom) / 2]
    return affinity.affine_transform(note, move), affinity.affine_transform(pick, move)


def vector(shapes):
    """An Android vector drawable of (polygon, color) pairs."""
    paths = ""
    for shape, color in shapes:
        points = shape.simplify(0.01).exterior.coords[:-1]
        data = "M" + " ".join(f"{x:.2f},{y:.2f}" for x, y in points) + "Z"
        paths += f"""
    <path
        android:fillColor="{color}"
        android:pathData="{data}" />"""
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Made by art/logo.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{ICON}dp"
    android:height="{ICON}dp"
    android:viewportWidth="{ICON}"
    android:viewportHeight="{ICON}">{paths}
</vector>
"""


def picture(size, circle):
    """The icon as a picture, for places that do not take an adaptive one."""
    big = size * 8
    image = Image.new("RGBA", (big, big))
    draw = ImageDraw.Draw(image)
    edge = big / 24
    frame = (edge, edge, big - edge, big - edge)
    draw.rounded_rectangle(frame, big / 2 if circle else big / 5, BACKGROUND)
    note, pick = logo(big / 2, big / 2, big * 0.62)
    draw.polygon(note.exterior.coords, NOTE)
    draw.polygon(pick.exterior.coords, PICK)
    return image.resize((size, size), Image.Resampling.LANCZOS)


if __name__ == "__main__":
    res = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/res")
    note, pick = logo(ICON / 2, ICON / 2, MARK)
    square = Polygon([(0, 0), (ICON, 0), (ICON, ICON), (0, ICON)])
    for name, shapes in (("background", [(square, BACKGROUND)]),
                         ("foreground", [(note, NOTE), (pick, PICK)])):
        path = os.path.join(res, f"drawable/ic_launcher_{name}.xml")
        with open(path, "w", encoding="utf-8", newline="\n") as file:
            file.write(vector(shapes))
    for density, size in LEGACY.items():
        for name, circle in (("ic_launcher", False), ("ic_launcher_round", True)):
            picture(size, circle).save(
                os.path.join(res, f"mipmap-{density}/{name}.webp"), lossless=True)
