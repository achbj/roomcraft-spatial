#!/usr/bin/env python3
"""Generate crisp 1024x1024 background + transparent foreground layers for RoomCraft Spatial's 3D icon."""

from __future__ import annotations

import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

OUT_DIR = Path(__file__).resolve().parent.parent / "icon_src"
OUT_DIR.mkdir(parents=True, exist_ok=True)
SIZE = 1024


def make_background() -> Path:
    img = Image.new("RGBA", (SIZE, SIZE), (14, 21, 34, 255))
    draw = ImageDraw.Draw(img)

    # Rich architectural twilight-slate to deep teal radial/vertical gradient
    for y in range(SIZE):
        t = y / (SIZE - 1)
        r = int(14 + 24 * t)
        g = int(26 + 38 * (1 - abs(t - 0.45) * 1.4))
        b = int(46 + 44 * (1 - t * 0.65))
        draw.line([(0, y), (SIZE, y)], fill=(r, g, b, 255))

    # Subtle architectural perspective grid on lower third
    horizon = 650
    grid_color = (46, 178, 198, 52)
    cx = SIZE // 2
    for i in range(-8, 9):
        draw.line([(cx + i * 42, horizon), (cx + i * 165, SIZE)], fill=grid_color, width=3)
    for step in range(1, 8):
        yy = horizon + int((SIZE - horizon) * ((step / 7.0) ** 1.55))
        draw.line([(0, yy), (SIZE, yy)], fill=grid_color, width=3)

    # Soft warm ambient glow behind center studio
    glow = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((190, 170, 834, 790), fill=(32, 165, 192, 68))
    gd.ellipse((290, 270, 734, 700), fill=(214, 152, 82, 46))
    glow = glow.filter(ImageFilter.GaussianBlur(72))
    img = Image.alpha_composite(img, glow)

    path = OUT_DIR / "icon_bg.png"
    img.save(path, "PNG")
    return path


def make_foreground() -> Path:
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    cx, cy = SIZE // 2, 530

    # Isometric 3D architectural room cube wireframe + walnut desk + emerald AI beacon
    def iso(x: float, y: float, z: float) -> tuple[float, float]:
        px = cx + (x - z) * 0.866
        py = cy + (x + z) * 0.50 - y
        return (px, py)

    # Floor slab of isometric room (sleek slate with cyan ergonomic frame)
    floor_poly = [iso(-220, -40, -220), iso(220, -40, -220), iso(220, -40, 220), iso(-220, -40, 220)]
    draw.polygon(floor_poly, fill=(24, 36, 52, 238), outline=(54, 212, 228, 255))
    draw.line(floor_poly + [floor_poly[0]], fill=(54, 212, 228, 255), width=12)

    # Inner emerald ergonomic clearance zone
    zone_poly = [iso(-145, -36, -145), iso(145, -36, -145), iso(145, -36, 145), iso(-145, -36, 145)]
    draw.line(zone_poly + [zone_poly[0]], fill=(44, 214, 148, 235), width=7)

    # Left & right subtle spatial walls
    wall_l = [iso(-220, -40, -220), iso(-220, 175, -220), iso(-220, 175, 220), iso(-220, -40, 220)]
    wall_r = [iso(-220, -40, -220), iso(220, -40, -220), iso(220, 175, -220), iso(-220, 175, -220)]
    draw.polygon(wall_l, fill=(32, 48, 68, 175), outline=(92, 198, 224, 190))
    draw.polygon(wall_r, fill=(40, 58, 82, 185), outline=(92, 198, 224, 190))

    # Walnut standing desk inside the isometric room
    desk_top = [iso(-115, 58, -110), iso(115, 58, -110), iso(115, 58, 25), iso(-115, 58, 25)]
    desk_front = [iso(-115, 58, 25), iso(115, 58, 25), iso(115, 36, 25), iso(-115, 36, 25)]
    desk_side = [iso(115, 58, -110), iso(115, 58, 25), iso(115, 36, 25), iso(115, 36, -110)]
    # Legs
    for lx in (-92, 92):
        draw.line([iso(lx, -36, -42), iso(lx, 42, -42)], fill=(20, 24, 30, 255), width=16)
    draw.polygon(desk_front, fill=(138, 86, 48, 255))
    draw.polygon(desk_side, fill=(116, 70, 38, 255))
    draw.polygon(desk_top, fill=(186, 124, 72, 255), outline=(228, 172, 114, 255))

    # Ultrawide monitor on desk
    mon_face = [iso(-78, 148, -74), iso(78, 148, -74), iso(78, 82, -74), iso(-78, 82, -74)]
    draw.polygon(mon_face, fill=(24, 108, 148, 255), outline=(142, 232, 248, 255))
    draw.line(mon_face + [mon_face[0]], fill=(28, 34, 44, 255), width=10)

    # Floating glowing emerald-mint 3D AI Spatial Audit diamond beacon above the studio
    b_top = iso(0, 315, -35)
    b_mid_l = iso(-62, 235, -35)
    b_mid_r = iso(62, 235, -35)
    b_mid_f = iso(0, 235, 25)
    b_bot = iso(0, 162, -35)
    draw.polygon([b_top, b_mid_l, b_mid_f], fill=(64, 238, 172, 255))
    draw.polygon([b_top, b_mid_f, b_mid_r], fill=(34, 198, 142, 255))
    draw.polygon([b_bot, b_mid_l, b_mid_f], fill=(24, 166, 118, 255))
    draw.polygon([b_bot, b_mid_f, b_mid_r], fill=(18, 134, 96, 255))
    draw.line([b_top, b_mid_l, b_bot, b_mid_r, b_top], fill=(224, 255, 242, 240), width=6)

    path = OUT_DIR / "icon_fg.png"
    img.save(path, "PNG")
    return path


if __name__ == "__main__":
    bg = make_background()
    fg = make_foreground()
    print(f"Generated:\n  BG: {bg}\n  FG: {fg}")
