#!/usr/bin/env python3
"""Creates the banner opening the README of a plugin: the logo of its technology, '+', the logo of JeKa.

All the banners have the same size (720 x 240) and a white background, so that dark logos show in GitHub's dark mode.
Usage, from the repo root (pip install pillow cairosvg):
  python3 .github/plugin-banners/banner.py <kbean name> <logo.svg|logo.png>
  python3 .github/plugin-banners/banner.py <kbean name> --text "Name"     # no logo available
Writes docs/images/plugins/<kbean name>.png.
"""
import io
import sys
from pathlib import Path

import cairosvg
from PIL import Image, ImageChops, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
W, H = 720, 240


def trim(image):
    """Puts the image on white and removes its margins."""
    flat = Image.new("RGBA", image.size, "white")
    flat.alpha_composite(image.convert("RGBA"))
    white = Image.new("RGB", image.size, "white")
    ink = ImageChops.difference(flat.convert("RGB"), white).convert("L").point(lambda v: 255 if v > 12 else 0)
    return flat.crop(ink.getbbox())


def load(path):
    if str(path).lower().endswith(".svg"):
        return trim(Image.open(io.BytesIO(cairosvg.svg2png(url=str(path), output_width=1200))))
    return trim(Image.open(path))


def fit(image, width, height):
    k = min(width / image.width, height / image.height)
    return image.resize((round(image.width * k), round(image.height * k)), Image.LANCZOS)


def text(name):
    try:
        font = ImageFont.truetype("DejaVuSans-Bold.ttf", 64)
    except OSError:
        font = ImageFont.load_default(64)
    image = Image.new("RGBA", (900, 300), "white")
    ImageDraw.Draw(image).multiline_text((10, 10), name.replace("\\n", "\n"), font=font, fill="#33303f", align="center",
                                         spacing=6)
    image = trim(image)
    return fit(image, 330, 150) if image.width > 330 else image


def banner(logo):
    big = Image.new("RGBA", (W * 2, H * 2), (0, 0, 0, 0))
    ImageDraw.Draw(big).rounded_rectangle((2, 2, W * 2 - 3, H * 2 - 3), radius=64, fill="white", outline="#e3ddf7", width=4)
    image = big.resize((W, H), Image.LANCZOS)
    draw = ImageDraw.Draw(image)
    image.paste(logo, (215 - logo.width // 2, (H - logo.height) // 2))
    draw.rounded_rectangle((430, H // 2 - 4, 470, H // 2 + 3), 3, fill="#b9b2cf")
    draw.rounded_rectangle((446, H // 2 - 20, 453, H // 2 + 20), 3, fill="#b9b2cf")
    knight = fit(load(ROOT / "docs/images/logo-plain-gradient.svg"), 200, 164)
    image.paste(knight, (585 - knight.width // 2, (H - knight.height) // 2))
    return image


if __name__ == "__main__":
    if len(sys.argv) not in (3, 4):
        sys.exit(__doc__)
    logo = text(sys.argv[3]) if sys.argv[2] == "--text" else fit(load(sys.argv[2]), 330, 150)
    target = ROOT / "docs/images/plugins" / f"{sys.argv[1]}.png"
    target.parent.mkdir(parents=True, exist_ok=True)
    banner(logo).save(target)
    print(target)
