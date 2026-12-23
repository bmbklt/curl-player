#!/usr/bin/env python3
"""Draws the Curl Player launcher icons ("Курл плеер", same style as the TV banner).

Writes into app/src/lingo/res (added to the debug and release builds in app/lingo.gradle),
overriding upstream's mpv_launcher_icon:
  mipmap-*/mpv_launcher_icon.png        legacy square icon (Android 7 and older launchers)
  mipmap-*/lingo_icon_foreground.png    adaptive icon foreground (Android 8+)
  mipmap-*/lingo_icon_monochrome.png    themed icon (Android 13+)

Run from anywhere: python3 app/src/lingo/make_icons.py  (needs Pillow and macOS fonts)
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

RES = Path(__file__).resolve().parent / "res"
FONT = "/System/Library/Fonts/HelveticaNeue.ttc"
BOLD = 1
BACKGROUND = (13, 21, 32)
GRADIENT = ((62, 208, 255), (54, 201, 150))  # cyan -> green, as on the banner
WHITE = (240, 244, 248)

# density -> scale (mdpi = 1)
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def font(size):
    return ImageFont.truetype(FONT, size, index=BOLD)


def draw_words(canvas, top, bottom, monochrome=False):
    """'Курл' (gradient) over 'плеер' (white), centred between top and bottom."""
    width = canvas.width
    height = bottom - top
    big = font(int(height * 0.50))
    small = font(int(height * 0.34))
    draw = ImageDraw.Draw(canvas)
    big_box = draw.textbbox((0, 0), "Курл", font=big)
    small_box = draw.textbbox((0, 0), "плеер", font=small)
    gap = height * 0.06
    total = (big_box[3] - big_box[1]) + gap + (small_box[3] - small_box[1])
    y = top + (height - total) / 2
    big_x = (width - (big_box[2] - big_box[0])) / 2 - big_box[0]
    small_x = (width - (small_box[2] - small_box[0])) / 2 - small_box[0]

    mask = Image.new("L", canvas.size, 0)
    ImageDraw.Draw(mask).text((big_x, y - big_box[1]), "Курл", font=big, fill=255)
    if monochrome:
        fill = Image.new("RGBA", canvas.size, (255, 255, 255, 255))
    else:
        fill = Image.new("RGBA", canvas.size)
        fill_draw = ImageDraw.Draw(fill)
        for x in range(canvas.width):
            t = x / max(1, canvas.width - 1)
            colour = tuple(int(a + (b - a) * t) for a, b in zip(*GRADIENT))
            fill_draw.line([(x, 0), (x, canvas.height)], fill=colour + (255,))
    canvas.paste(fill, (0, 0), mask)

    small_y = y + (big_box[3] - big_box[1]) + gap - small_box[1]
    draw.text((small_x, small_y), "плеер", font=small, fill=(255, 255, 255, 255) if monochrome else WHITE + (255,))


def adaptive_layer(px, monochrome=False):
    """108dp layer; the text stays inside the 66dp safe circle in the middle."""
    layer = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    inner = px * 66 / 108
    margin = (px - inner) / 2
    # Two lines of text fit the circle best a little narrower than its full height.
    draw_words(layer, margin + inner * 0.16, px - margin - inner * 0.16, monochrome)
    return layer


def legacy_icon(px):
    """Rounded square for launchers without adaptive icons."""
    scale = 4  # draw large, then shrink for smooth edges
    big = px * scale
    icon = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    ImageDraw.Draw(icon).rounded_rectangle([0, 0, big - 1, big - 1], radius=big * 0.18,
                                           fill=BACKGROUND + (255,))
    draw_words(icon, big * 0.18, big * 0.82)
    return icon.resize((px, px), Image.LANCZOS)


def main():
    for density, scale in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        legacy_icon(int(48 * scale)).save(folder / "mpv_launcher_icon.png")
        adaptive_layer(int(108 * scale)).save(folder / "lingo_icon_foreground.png")
        adaptive_layer(int(108 * scale), monochrome=True).save(folder / "lingo_icon_monochrome.png")
    print("icons written to", RES)


if __name__ == "__main__":
    main()
