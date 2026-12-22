#!/usr/bin/env python3
"""Draws StreamMux's art over the names upstream uses. python3 -I streammux/brand.py <streammux-mark.webp>"""
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
SHARED = ROOT / "streammux/composeResources/drawable"
ANDROID = ROOT / "androidApp/src/streammux/res"
MARK = Image.open(sys.argv[1]).convert("RGBA")
MARK = MARK.crop(MARK.getbbox())
FONT = "/usr/share/fonts/google-noto/NotoSansMono-Black.ttf"
WHITE, VIOLET, BLACK = (244, 244, 246, 255), (120, 103, 255, 255), (5, 5, 6, 255)


def fit(image, width, height):
    scale = min(width / image.width, height / image.height)
    return image.resize((round(image.width * scale), round(image.height * scale)), Image.LANCZOS)


def lettering(height):
    font = ImageFont.truetype(FONT, 400)
    step = font.getlength("M") * .97
    art = Image.new("RGBA", (round(step * 9 + 100), 600))
    draw = ImageDraw.Draw(art)
    for i, letter in enumerate("STREAMMUX"):
        draw.text((40 + i * step, 40), letter, font=font, fill=WHITE if i < 6 else VIOLET)
    art = art.crop(art.getbbox())
    return art.resize((round(art.width * height / art.height), height), Image.LANCZOS)


def on(canvas, art):
    canvas.alpha_composite(art, ((canvas.width - art.width) // 2, (canvas.height - art.height) // 2))
    return canvas


def clear(size, inner):
    return on(Image.new("RGBA", (size, size)), fit(MARK, inner, inner))


def solid(size, inner, round_=False):
    art = on(Image.new("RGBA", (size, size), BLACK), fit(MARK, inner, inner))
    if round_:
        mask = Image.new("L", (size * 4, size * 4))
        ImageDraw.Draw(mask).ellipse((0, 0, size * 4 - 1, size * 4 - 1), fill=255)
        art.putalpha(mask.resize((size, size), Image.LANCZOS))
    return art


def silhouette(image, tint=(255, 255, 255)):
    art = Image.new("RGBA", image.size, tint + (0,))
    art.putalpha(image.getchannel("A"))
    return art


def save(image, folder, name):
    path = folder / name
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, **({"quality": 95, "method": 6} if path.suffix == ".webp" else {}))


mark, word = fit(MARK, 300, 300), lettering(132)
lockup = Image.new("RGBA", (mark.width + 48 + word.width, 344))
lockup.alpha_composite(mark, (0, (344 - mark.height) // 2))
lockup.alpha_composite(word, (mark.width + 48, (344 - word.height) // 2))
save(lockup, SHARED, "app_logo_wordmark.png")
save(lockup, SHARED, "app_logo_wordmark_original.png")
save(clear(588, 390), SHARED, "launch_symbol.png")
save(solid(256, 176), SHARED, "app_icon_original.png")

save(clear(770, 390), ANDROID, "drawable-nodpi/ic_splash_logo.webp")
save(silhouette(clear(96, 84)), ANDROID, "drawable-nodpi/smx_notification.png")
for density, scale in (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)):
    layer, legacy = round(108 * scale), round(48 * scale)
    save(clear(layer, layer * .5), ANDROID, f"mipmap-{density}/ic_launcher_foreground.webp")
    save(silhouette(clear(layer, layer * .5)), ANDROID, f"mipmap-{density}/ic_launcher_monochrome.webp")
    save(solid(legacy, legacy * .68), ANDROID, f"mipmap-{density}/ic_launcher.webp")
    save(solid(legacy, legacy * .62, True), ANDROID, f"mipmap-{density}/ic_launcher_round.webp")
