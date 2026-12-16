#!/usr/bin/env python3
"""Generate Namaz Time launcher icons.

Why this exists: the launcher icon PNG files are binary, so they are not
stored in the git repo (they are generated here instead). The GitHub
Actions build runs this script before `flutter build`, so a fresh checkout
always has the icons it needs. Android 8+ uses the adaptive icon in
res/mipmap-anydpi-v26 (vector layers); these PNGs are the legacy fallback.

Design: deep teal-to-emerald diagonal gradient, a gold crescent moon with
a four-point star, and a soft glow behind the crescent. Drawn with PIL
primitives at 4x and downscaled so edges stay smooth at every size.
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
SS = 4  # supersampling factor


def _lerp(a: tuple, b: tuple, t: float) -> tuple:
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def make_icon(size: int) -> Image.Image:
    s = size * SS
    # Diagonal gradient background: deep teal -> emerald.
    top = (8, 74, 68)       # #084a44
    bottom = (16, 140, 120)  # #108c78
    img = Image.new("RGB", (s, s))
    px = img.load()
    for y in range(s):
        for x in range(0, s, SS):
            c = _lerp(top, bottom, (x + y) / (2 * s))
            for dx in range(SS):
                if x + dx < s:
                    px[x + dx, y] = c
    img = img.convert("RGBA")

    # Soft glow behind the crescent.
    glow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    cx, cy, r = s * 0.46, s * 0.50, s * 0.34
    gd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(94, 234, 212, 90))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(s * 0.06)))

    # Crescent: gold disc with a gradient-matched disc cut out. The cut
    # disc is drawn on a mask so the gradient shows through cleanly.
    mask = Image.new("L", (s, s), 0)
    md = ImageDraw.Draw(mask)
    cr = s * 0.30
    md.ellipse([cx - cr, cy - cr, cx + cr, cy + cr], fill=255)
    ox, oy = cx + cr * 0.58, cy - cr * 0.20
    md.ellipse([ox - cr, oy - cr, ox + cr, oy + cr], fill=0)
    gold = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    gp = gold.load()
    gold_top, gold_bottom = (253, 224, 130), (217, 164, 65)  # pale -> deep gold
    for y in range(s):
        c = _lerp(gold_top, gold_bottom, y / s) + (255,)
        for x in range(0, s, SS):
            for dx in range(SS):
                if x + dx < s:
                    gp[x + dx, y] = c
    img.paste(gold, (0, 0), mask)

    draw = ImageDraw.Draw(img)
    # Four-point star at the upper right of the crescent.
    sx, sy, sr = s * 0.72, s * 0.29, s * 0.085
    draw.polygon(
        [
            (sx, sy - sr),
            (sx + sr * 0.26, sy - sr * 0.26),
            (sx + sr, sy),
            (sx + sr * 0.26, sy + sr * 0.26),
            (sx, sy + sr),
            (sx - sr * 0.26, sy + sr * 0.26),
            (sx - sr, sy),
            (sx - sr * 0.26, sy - sr * 0.26),
        ],
        fill=(255, 243, 199, 255),
    )
    # Thin gold arc accent along the bottom, like a horizon.
    inset = s * 0.10
    draw.arc(
        [inset, s * 0.30, s - inset, s * 1.10],
        start=25,
        end=155,
        fill=(217, 164, 65, 160),
        width=max(2, s // 90),
    )

    # Rounded-corner mask (legacy launchers that do not mask themselves).
    corner = Image.new("L", (s, s), 0)
    ImageDraw.Draw(corner).rounded_rectangle(
        [0, 0, s - 1, s - 1], radius=s // 5, fill=255
    )
    img.putalpha(corner)
    return img.resize((size, size), Image.LANCZOS)


def save(img: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, format="PNG")
    print(f"wrote {path.relative_to(ROOT)} {img.size}")


def main() -> None:
    targets: list[tuple[int, Path]] = []

    # Android launcher icons (legacy fallback; adaptive icon on API 26+).
    android = ROOT / "android/app/src/main/res"
    for folder, px in [
        ("mipmap-mdpi", 48),
        ("mipmap-hdpi", 72),
        ("mipmap-xhdpi", 96),
        ("mipmap-xxhdpi", 144),
        ("mipmap-xxxhdpi", 192),
    ]:
        targets.append((px, android / folder / "ic_launcher.png"))

    for px, path in targets:
        save(make_icon(px), path)

    print(f"Done: generated {len(targets)} icon files.")


if __name__ == "__main__":
    main()
