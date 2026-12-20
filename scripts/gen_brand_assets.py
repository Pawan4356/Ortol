#!/usr/bin/env python3
"""
Generate every Ortol icon from the artwork in branding/.

Usage:
  python3 scripts/gen_brand_assets.py

Inputs:
  branding/ortol-icon.png         full-colour app icon (1024x1024, transparent rounded corners)

Outputs:
  branding/ortol-flat.svg                                   flat two-ring glyph (single colour)
  Android:
    res/drawable-nodpi/ic_launcher_foreground.webp          adaptive icon + splash foreground
    res/mipmap-xhdpi/tv_banner.png                          Android TV banner
    res/drawable-nodpi/ortol_logo.webp                      full-colour logo (onboarding welcome)
    res/drawable/ic_launcher_monochrome.xml                 themed icon (Android 13+)
    res/drawable/ic_launcher_glyph.xml                      tintable glyph for widget placeholders
    res/drawable/ic_notification.xml                        status bar icon
  Shared:
    composeResources/drawable/logo.png                      in-app logo (white glyph, tinted at runtime)
  Desktop:
    resources/logo.svg                                      flat glyph
    resources/logo.png, logo_dark.png                       window, tray and Linux icon
    resources/logo.ico                                      Windows icon
    resources/logo.icns                                     macOS icon (kept for completeness)

The flat glyph is two interlocking rings, drawn as arcs so each ring passes over the other once,
like the chain in the 3D artwork.
"""

import math
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
BRANDING = ROOT / "branding"
ANDROID_RES = ROOT / "androidApp" / "src" / "main" / "res"
SHARED_DRAWABLE = ROOT / "shared" / "src" / "commonMain" / "composeResources" / "drawable"
DESKTOP_RES = ROOT / "desktopApp" / "src" / "desktopMain" / "resources"

ICON_BACKGROUND = (15, 19, 38)  # Matches the artwork's backdrop; keep in sync with ortol_icon_background.

# Glyph geometry in a 1024 space, traced from the artwork: two equal rings, the right one lower.
LEFT = (390.0, 500.0)
RIGHT = (630.0, 540.0)
RADIUS = 158.0
STROKE = 78.0
GAP_MARGIN = 20.0  # Clear space on each side of the ring that passes over.


def _ring_gaps():
    """Returns (left_gap_center, right_gap_center, gap_half_angle) in degrees, y pointing down."""
    dx, dy = RIGHT[0] - LEFT[0], RIGHT[1] - LEFT[1]
    d = math.hypot(dx, dy)
    base = math.degrees(math.atan2(dy, dx))
    spread = math.degrees(math.acos(d / (2 * RADIUS)))
    upper = (LEFT[0] + RADIUS * math.cos(math.radians(base - spread)), LEFT[1] + RADIUS * math.sin(math.radians(base - spread)))
    # The left ring is cut where it passes under the right ring (lower crossing),
    # and the right ring is cut where it passes under the left ring (upper crossing).
    left_gap = base + spread
    right_gap = math.degrees(math.atan2(upper[1] - RIGHT[1], upper[0] - RIGHT[0]))
    # Angle between the two radii at a crossing gives the crossing angle of the strokes.
    cos_theta = 1 - d * d / (2 * RADIUS * RADIUS)
    crossing = math.pi - math.acos(cos_theta)
    gap_length = (STROKE + 2 * GAP_MARGIN) / max(math.sin(crossing), 0.3)
    half = math.degrees(gap_length / 2 / RADIUS)
    return left_gap, right_gap, half


def _arc_points(center, start_deg, sweep_deg):
    cx, cy = center
    a0 = math.radians(start_deg)
    a1 = math.radians(start_deg + sweep_deg)
    p0 = (cx + RADIUS * math.cos(a0), cy + RADIUS * math.sin(a0))
    p1 = (cx + RADIUS * math.cos(a1), cy + RADIUS * math.sin(a1))
    return p0, p1


def glyph_arcs():
    """Two arcs (center, start, sweep), each ring missing the segment where the other passes over it."""
    left_gap, right_gap, half = _ring_gaps()
    sweep = 360 - 2 * half
    return [(LEFT, left_gap + half, sweep), (RIGHT, right_gap + half, sweep)]


def glyph_bounds():
    pad = RADIUS + STROKE / 2
    return (LEFT[0] - pad, min(LEFT[1], RIGHT[1]) - pad, RIGHT[0] + pad, max(LEFT[1], RIGHT[1]) + pad)


def svg_path_data(transform):
    """SVG/Android path data for both arcs, mapped through transform(x, y)."""
    parts = []
    scale = transform(1, 0)[0] - transform(0, 0)[0]
    for center, start, sweep in glyph_arcs():
        p0, p1 = _arc_points(center, start, sweep)
        x0, y0 = transform(*p0)
        x1, y1 = transform(*p1)
        r = RADIUS * scale
        large = 1 if sweep > 180 else 0
        parts.append(f"M{x0:.2f},{y0:.2f}A{r:.2f},{r:.2f} 0 {large} 1 {x1:.2f},{y1:.2f}")
    return "".join(parts)


def fit_transform(viewport, content_fraction):
    """Maps glyph space into a square viewport so the glyph's width fills content_fraction of it."""
    x0, y0, x1, y1 = glyph_bounds()
    scale = viewport * content_fraction / (x1 - x0)
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    return (lambda x, y: (viewport / 2 + (x - cx) * scale, viewport / 2 + (y - cy) * scale)), scale


def write_flat_svg(path, color="#FFFFFF"):
    transform, scale = fit_transform(1000, 0.9)
    path.write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 1000" width="1000" height="1000">\n'
        f'    <path d="{svg_path_data(transform)}" fill="none" stroke="{color}" '
        f'stroke-width="{STROKE * scale:.2f}" stroke-linecap="butt"/>\n'
        "</svg>\n"
    )


def write_vector_drawable(path, viewport, content_fraction, color, comment):
    transform, scale = fit_transform(viewport, content_fraction)
    size = f"{viewport}dp"
    path.write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f"<!-- {comment} Generated by scripts/gen_brand_assets.py. -->\n"
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        f'    android:width="{size}"\n'
        f'    android:height="{size}"\n'
        f'    android:viewportWidth="{viewport}"\n'
        f'    android:viewportHeight="{viewport}">\n'
        "    <path\n"
        f'        android:pathData="{svg_path_data(transform)}"\n'
        f'        android:strokeColor="{color}"\n'
        f'        android:strokeWidth="{STROKE * scale:.3f}"\n'
        '        android:strokeLineCap="butt" />\n'
        "</vector>\n"
    )


def render_flat_png(size, color=(255, 255, 255, 255), content_fraction=0.9):
    """Anti-aliased raster of the glyph, drawn at 4x and downsampled."""
    big = size * 4
    image = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    transform, scale = fit_transform(big, content_fraction)
    r = RADIUS * scale
    width = round(STROKE * scale)
    for center, start, sweep in glyph_arcs():
        cx, cy = transform(*center)
        # PIL draws the stroke inside the bounding box, so grow the box by half the width.
        box = [cx - r - width / 2, cy - r - width / 2, cx + r + width / 2, cy + r + width / 2]
        draw.arc(box, start=start, end=start + sweep, fill=color, width=width)
    return image.resize((size, size), Image.LANCZOS)


def square_artwork(source):
    """The artwork with its transparent rounded corners filled by the backdrop colour."""
    backdrop = Image.new("RGBA", source.size, ICON_BACKGROUND + (255,))
    return Image.alpha_composite(backdrop, source)


def write_adaptive_foreground(source):
    # 108dp layer at xxxhdpi. The artwork covers 82dp so the glyph stays inside the 66dp safe circle.
    canvas_px = 432
    art_px = round(canvas_px * 82 / 108)
    art = square_artwork(source).resize((art_px, art_px), Image.LANCZOS)
    # Fade the artwork's edge into the plain background layer so no seam shows under any mask.
    feather = Image.new("L", (art_px, art_px), 0)
    fd = ImageDraw.Draw(feather)
    steps = round(art_px * 0.14)
    for i in range(steps):
        fd.rectangle([i, i, art_px - 1 - i, art_px - 1 - i], fill=round(255 * (i + 1) / steps))
    art.putalpha(feather)
    canvas = Image.new("RGBA", (canvas_px, canvas_px), (0, 0, 0, 0))
    offset = (canvas_px - art_px) // 2
    canvas.alpha_composite(art, (offset, offset))
    out = ANDROID_RES / "drawable-nodpi" / "ic_launcher_foreground.webp"
    canvas.save(out, "WEBP", lossless=True)
    return out


def main():
    source = Image.open(BRANDING / "ortol-icon.png").convert("RGBA")
    outputs = []

    write_flat_svg(BRANDING / "ortol-flat.svg")
    outputs.append(BRANDING / "ortol-flat.svg")

    outputs.append(write_adaptive_foreground(source))
    # Android TV launcher banner, 320x180: the artwork on its own backdrop.
    banner = Image.new("RGBA", (320, 180), ICON_BACKGROUND + (255,))
    art = square_artwork(source).resize((180, 180), Image.LANCZOS)
    fade = Image.new("L", (180, 180), 255)
    fd = ImageDraw.Draw(fade)
    for i in range(40):
        fd.line([(i, 0), (i, 179)], fill=round(255 * i / 40))
        fd.line([(179 - i, 0), (179 - i, 179)], fill=round(255 * i / 40))
    art.putalpha(fade)
    banner.alpha_composite(art, (70, 0))
    banner.convert("RGB").save(ANDROID_RES / "mipmap-xhdpi" / "tv_banner.png")
    outputs.append(ANDROID_RES / "mipmap-xhdpi" / "tv_banner.png")
    logo = ANDROID_RES / "drawable-nodpi" / "ortol_logo.webp"
    source.resize((512, 512), Image.LANCZOS).save(logo, "WEBP", quality=92)
    outputs.append(logo)
    write_vector_drawable(
        ANDROID_RES / "drawable" / "ic_launcher_monochrome.xml",
        108,
        0.56,
        "#FFFFFFFF",
        "Themed launcher icon; the launcher tints it.",
    )
    write_vector_drawable(
        ANDROID_RES / "drawable" / "ic_launcher_glyph.xml",
        108,
        0.56,
        "@color/ic_launcher_glyph",
        "Tintable logo glyph for widget placeholders.",
    )
    outputs.append(ANDROID_RES / "drawable" / "ic_launcher_glyph.xml")
    write_vector_drawable(
        ANDROID_RES / "drawable" / "ic_notification.xml",
        24,
        0.92,
        "#FFFFFFFF",
        "Status bar icon; Android tints it.",
    )
    outputs += [ANDROID_RES / "drawable" / "ic_launcher_monochrome.xml", ANDROID_RES / "drawable" / "ic_notification.xml"]

    render_flat_png(512).save(SHARED_DRAWABLE / "logo.png")
    outputs.append(SHARED_DRAWABLE / "logo.png")

    write_flat_svg(DESKTOP_RES / "logo.svg")
    full = source.resize((512, 512), Image.LANCZOS)
    full.save(DESKTOP_RES / "logo.png")
    full.save(DESKTOP_RES / "logo_dark.png")
    source.resize((256, 256), Image.LANCZOS).save(
        DESKTOP_RES / "logo.ico", format="ICO", sizes=[(s, s) for s in (16, 24, 32, 48, 64, 128, 256)]
    )
    source.save(DESKTOP_RES / "logo.icns", format="ICNS")
    outputs += [DESKTOP_RES / n for n in ("logo.svg", "logo.png", "logo_dark.png", "logo.ico", "logo.icns")]

    for path in outputs:
        print(f"  {path.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
