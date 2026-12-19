"""Skipjack Tuner's launcher icon: one set of shapes written out as Android vector drawables
(adaptive icon: background, foreground, monochrome) and as SVG for previews and a PNG master.

  python3 tools/icon.py OUTDIR [ANDROID_RES_DIR]

OUTDIR gets the SVGs (background, foreground, monochrome, and icon.svg, the two layers together);
ANDROID_RES_DIR gets drawable/ic_launcher_{background,foreground,monochrome}.xml. Standard library only.
"""
import math
import sys
from pathlib import Path


def circle(cx, cy, r):
    return f"M{cx - r:.2f},{cy:.2f} a{r:.2f},{r:.2f} 0 1,0 {2 * r:.2f},0 a{r:.2f},{r:.2f} 0 1,0 {-2 * r:.2f},0 Z"


def lin(x1, y1, x2, y2, *stops):
    return dict(kind="linear", x1=x1, y1=y1, x2=x2, y2=y2, stops=stops)


def rad(cx, cy, r, *stops):
    return dict(kind="radial", cx=cx, cy=cy, r=r, stops=stops)


def P(d, fill=None, stroke=None, sw=1.0, alpha=1.0, even_odd=False):
    return dict(d=d, fill=fill, stroke=stroke, sw=sw, alpha=alpha, even_odd=even_odd)


def bez(p0, p1, p2, p3, t):
    u = 1 - t
    return tuple(u ** 3 * a + 3 * u * u * t * b + 3 * u * t * t * c + t ** 3 * d for a, b, c, d in zip(p0, p1, p2, p3))


def teeth(p0, p1, p2, p3, ts, length, width, down):
    """Small triangles along a cubic, pointing down (into the mouth from the upper jaw) or up."""
    out = []
    for t in ts:
        x, y = bez(p0, p1, p2, p3, t)
        x2, y2 = bez(p0, p1, p2, p3, min(t + 0.01, 1))
        tx, ty = x2 - x, y2 - y
        n = math.hypot(tx, ty)
        tx, ty = tx / n, ty / n
        nx, ny = -ty, tx
        if (ny < 0) == down:
            nx, ny = -nx, -ny
        a = (x - tx * width / 2, y - ty * width / 2)
        b = (x + tx * width / 2, y + ty * width / 2)
        c = (x + nx * length, y + ny * length)
        out.append(f"M{a[0]:.2f},{a[1]:.2f} L{b[0]:.2f},{b[1]:.2f} L{c[0]:.2f},{c[1]:.2f} Z")
    return " ".join(out)


# ---- the shapes, on the adaptive icon's 108-unit canvas (the middle 72 show; the middle 66 always do)

HEAD = ("M-2,23 C18,21 44,25.5 60,32 C70,36 79,40 85.5,44 Q80.5,52 83.5,59.5 "
        "C82.8,61.6 81.2,62.9 79,63.8 C70,67.5 60,71.5 53,79 C48,85 45,92 43,110 L-2,110 Z")
# The mouth's upper edge, shared by the upper jawbone and the open mouth.
UPPER = ((55, 60.5), (65, 54.2), (76, 47.8), (85.5, 44))
LOWER = ((55, 60.5), (65, 61.8), (76, 61.2), (83.5, 59.5))  # the lower lip, corner to tip
MOUTH = ("M55,60.5 C65,54.2 76,47.8 85.5,44 Q80.5,52 83.5,59.5 C76,61.2 65,61.8 55,60.5 Z")
JAWBONE = ("M85.5,44 C76,46.5 62,49.2 50,51.6 C45.5,52.4 42.8,54.2 43.2,56.2 "
           "C43.6,58 46,58.6 49,58.8 L55,60.5 C65,54.2 76,47.8 85.5,44 Z")
EYE = (43.0, 43.5)

BACKGROUND = [
    P("M0,0 H108 V108 H0 Z", lin(30, 0, 78, 108, (0, "#7FD4D8"), (1, "#2F9CA5"))),
    P("M0,0 H108 V108 H0 Z", rad(92, 8, 70, (0, "#FFFFFF", 0.22), (1, "#FFFFFF", 0.0))),
]

ex, ey = EYE
FOREGROUND = [
    # Dark blue back over a silver belly, banded across the line of the back.
    P(HEAD, lin(50, 28.5, 36.4, 70.3,
                (0.00, "#0B1F40"), (0.10, "#163A70"), (0.19, "#2A64A8"), (0.26, "#3F8BC0"),
                (0.33, "#84B1CF"), (0.41, "#C3D6E1"), (0.52, "#E2EBF0"), (0.72, "#F5F8FA"), (1.00, "#BCCAD4"))),
    # Light along the back.
    P("M24,23.6 C38,24.4 50,27.5 60,31.8", stroke=("#6FA3DA", 0.55), sw=1.1),
    P("M64,34.8 C72,37.8 78,40.6 83,43.4", stroke=("#6FA3DA", 0.4), sw=0.9),
    # The gill cover's edge, and the cheek plate under the eye.
    P("M9,36 C6,52 9,70 19,82 C25,89 32,94 38,98", stroke=("#6F879B", 0.45), sw=0.8),
    P("M22,34 C20,42 20.5,54 24,61 C27,66 33,67.5 40,66 C43,65.2 45,63 46,60.5", stroke=("#2C3E53", 0.55), sw=0.8),
    # Silver streaks on the cheek.
    P("M26,50 C32,49.4 38,50.6 42.5,53", stroke=("#FFFFFF", 0.55), sw=1.3),
    P("M25,56 C31,55.6 36,56.6 40,58.5", stroke=("#FFFFFF", 0.4), sw=1.1),
    # The open mouth: darkest deep inside, with a few teeth.
    P(MOUTH, rad(87, 51, 32, (0, "#C8674B"), (0.6, "#9E3E2A"), (1, "#5A1810"))),
    P(teeth(*UPPER, [0.42, 0.52, 0.62, 0.72, 0.82, 0.91], 1.15, 0.8, down=True), ("#F4EFE6", 0.95)),
    P(teeth(*LOWER, [0.40, 0.52, 0.64, 0.76, 0.88], 1.0, 0.75, down=False), ("#F4EFE6", 0.9)),
    # The upper jawbone, outlined.
    P(JAWBONE, lin(60, 47, 60, 60, (0, "#F6F9FB"), (1, "#BFCED8")), stroke="#22313F", sw=0.8),
    # The lower jaw's edge and a light on the lip.
    P("M83.2,60.4 C77,63.8 67,65.6 55,65.2", stroke=("#8BA0B1", 0.8), sw=0.7),
    P("M57.5,61.0 C65,62.1 75,61.7 83,59.9", stroke=("#FFFFFF", 0.6), sw=0.7),
    # The eye: pale rim, dark socket, gold iris, pupil looking ahead, a glint.
    P(circle(ex, ey, 7.0), ("#E9F0F4", 0.85)),
    P(circle(ex, ey, 6.0), "#1E2B3A"),
    P(circle(ex, ey, 4.95), rad(ex - 0.7, ey - 0.6, 5.4, (0, "#FBF1B8"), (0.55, "#E6C960"), (1, "#A8822A"))),
    P(circle(ex + 1.0, ey - 0.2, 2.6), "#0D1116"),
    P(circle(ex - 0.9, ey - 1.8, 1.1), ("#FFFFFF", 0.95)),
    P(circle(ex + 2.4, ey + 1.5, 0.5), ("#FFFFFF", 0.6)),
]

# One colour, for themed icons: the head with the eye and mouth cut out (and the pupil left in).
MONOCHROME = [
    P(" ".join([HEAD, circle(ex, ey, 6.0), circle(ex + 1.0, ey - 0.2, 2.6), MOUTH]), "#FFFFFF", even_odd=True),
]


# ---- output

def color(c):
    return (c, 1.0) if isinstance(c, str) else c


def svg(layers, size=108):
    defs, body = [], []
    for i, p in enumerate(layers):
        attrs = [f'd="{p["d"]}"']
        f = p["fill"]
        if isinstance(f, dict):
            gid = f"g{i}"
            stops = "".join(
                f'<stop offset="{s[0]}" stop-color="{s[1]}" stop-opacity="{s[2] if len(s) > 2 else 1}"/>' for s in f["stops"])
            if f["kind"] == "linear":
                defs.append(f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{f["x1"]}" y1="{f["y1"]}" '
                            f'x2="{f["x2"]}" y2="{f["y2"]}">{stops}</linearGradient>')
            else:
                defs.append(f'<radialGradient id="{gid}" gradientUnits="userSpaceOnUse" cx="{f["cx"]}" cy="{f["cy"]}" '
                            f'r="{f["r"]}">{stops}</radialGradient>')
            attrs.append(f'fill="url(#{gid})"')
        elif f is None:
            attrs.append('fill="none"')
        else:
            c, a = color(f)
            attrs.append(f'fill="{c}" fill-opacity="{a}"')
        if p["stroke"]:
            c, a = color(p["stroke"])
            attrs.append(f'stroke="{c}" stroke-opacity="{a}" stroke-width="{p["sw"]}" stroke-linecap="round" stroke-linejoin="round"')
        if p["even_odd"]:
            attrs.append('fill-rule="evenodd"')
        body.append(f'<path {" ".join(attrs)}/>')
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 108 108">'
            f'<defs>{"".join(defs)}</defs>{"".join(body)}</svg>')


def argb(c, a=1.0):
    return f"#{round(a * 255):02X}{c[1:].upper()}"


def vector(layers):
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           '<!-- Generated by tools/icon.py: edit the shapes there, not here. -->',
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
           '    xmlns:aapt="http://schemas.android.com/aapt"',
           '    android:width="108dp" android:height="108dp"',
           '    android:viewportWidth="108" android:viewportHeight="108">']
    for p in layers:
        attrs = [f'android:pathData="{p["d"]}"']
        f = p["fill"]
        if f is not None and not isinstance(f, dict):
            attrs.append(f'android:fillColor="{argb(*color(f))}"')
        if p["stroke"]:
            attrs += [f'android:strokeColor="{argb(*color(p["stroke"]))}"', f'android:strokeWidth="{p["sw"]}"',
                      'android:strokeLineCap="round"', 'android:strokeLineJoin="round"']
        if p["even_odd"]:
            attrs.append('android:fillType="evenOdd"')
        sep = "\n        "
        if isinstance(f, dict):
            items = "".join(
                f'\n                <item android:offset="{s[0]}" android:color="{argb(s[1], s[2] if len(s) > 2 else 1)}"/>'
                for s in f["stops"])
            geo = (f'android:startX="{f["x1"]}" android:startY="{f["y1"]}" android:endX="{f["x2"]}" android:endY="{f["y2"]}"'
                   if f["kind"] == "linear" else
                   f'android:centerX="{f["cx"]}" android:centerY="{f["cy"]}" android:gradientRadius="{f["r"]}"')
            out.append(f'    <path{sep}{sep.join(attrs)}>\n        <aapt:attr name="android:fillColor">\n'
                       f'            <gradient android:type="{f["kind"]}" {geo}>{items}\n            </gradient>\n'
                       f'        </aapt:attr>\n    </path>')
        else:
            out.append(f'    <path{sep}{sep.join(attrs)} />')
    out.append('</vector>\n')
    return "\n".join(out)


if __name__ == "__main__":
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    (out / "background.svg").write_text(svg(BACKGROUND))
    (out / "foreground.svg").write_text(svg(FOREGROUND))
    (out / "monochrome.svg").write_text(svg(MONOCHROME))
    (out / "icon.svg").write_text(svg(BACKGROUND + FOREGROUND))
    if len(sys.argv) > 2:
        res = Path(sys.argv[2]) / "drawable"
        res.mkdir(parents=True, exist_ok=True)
        (res / "ic_launcher_background.xml").write_text(vector(BACKGROUND))
        (res / "ic_launcher_foreground.xml").write_text(vector(FOREGROUND))
        (res / "ic_launcher_monochrome.xml").write_text(vector(MONOCHROME))
