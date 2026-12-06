#!/usr/bin/env python3
"""Generate Namaz Time launcher icons.

Why this exists: the launcher icon PNG files are binary, so they are not
stored in the git repo (they are generated here instead). The GitHub
Actions build runs this script before `flutter build`, so a fresh checkout
always has the icons it needs.

Design: deep teal (#0f766e, the app seed colour) rounded square with a
white crescent moon and a small star, drawn with PIL primitives so it
renders identically on every runner without needing a font file.
"""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
TEAL = (15, 118, 110, 255)
WHITE = (255, 255, 255, 255)


def make_icon(size: int) -> Image.Image:
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    radius = max(2, size // 5)
    draw.rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=TEAL)
    # Crescent: white disc with a teal disc cut out of its right side.
    cx, cy = size * 0.46, size * 0.50
    r = size * 0.30
    draw.ellipse([cx - r, cy - r, cx + r, cy + r], fill=WHITE)
    ox, oy = cx + r * 0.55, cy - r * 0.18
    draw.ellipse([ox - r, oy - r, ox + r, oy + r], fill=TEAL)
    # Small four-point star at the upper right of the crescent.
    sx, sy = size * 0.72, size * 0.30
    sr = size * 0.075
    draw.polygon(
        [
            (sx, sy - sr),
            (sx + sr * 0.28, sy - sr * 0.28),
            (sx + sr, sy),
            (sx + sr * 0.28, sy + sr * 0.28),
            (sx, sy + sr),
            (sx - sr * 0.28, sy + sr * 0.28),
            (sx - sr, sy),
            (sx - sr * 0.28, sy - sr * 0.28),
        ],
        fill=WHITE,
    )
    return img


def save(img: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, format="PNG")
    print(f"wrote {path.relative_to(ROOT)} {img.size}")


def main() -> None:
    targets: list[tuple[int, Path]] = []

    # Android launcher icons.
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
