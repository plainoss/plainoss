#!/usr/bin/env python3
"""Plain Tuner Play artwork: icon, feature graphic and captioned phone screenshots.

The screenshots are real renders of the app driven through its pitch engine by synthetic
strings (no fabricated UI). Render them first, then run this script on macOS:

    cd apps/guitar-tuner-mobile
    ./gradlew :sharedUi:jvmTest -Ptuner.storeShots=true --tests '*StoreScreenshot*'
    python3 ../../tools/store-artwork/tuner-cards.py

Output: apps/guitar-tuner-mobile/androidApp/src/main/play/listings/en-US/graphics/
"""
import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "apps/guitar-tuner-mobile"
SHOTS = APP / "sharedUi/build/store"
OUT = APP / "androidApp/src/main/play/listings/en-US/graphics"

BG = (14, 17, 20)
SURFACE = (24, 28, 33)
FG = (238, 241, 243)
MUTED = (139, 148, 157)
TUNED = (67, 222, 155)
FLAT = (242, 165, 65)
SHARP = (125, 168, 255)

FONT = "/System/Library/Fonts/SFNS.ttf"


def font(size: int, weight: str = "Bold") -> ImageFont.FreeTypeFont:
    f = ImageFont.truetype(FONT, size)
    try:
        f.set_variation_by_name(weight)
    except (OSError, ValueError):
        pass
    return f


def dial(draw: ImageDraw.ImageDraw, cx: float, cy: float, r: float, w: float, angle: float = 0, needle=TUNED, arc=(90, 98, 106)):
    """The app's mark: a gauge arc with the needle at [angle] degrees from upright."""
    box = [cx - r, cy - r, cx + r, cy + r]
    draw.arc(box, 205, 335, fill=arc, width=int(w))
    for end in (205, 335):
        a = math.radians(end)
        x, y = cx + r * math.cos(a), cy + r * math.sin(a)
        draw.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=arc)
    a = math.radians(angle - 90)
    tip = (cx + 1.15 * r * math.cos(a), cy + 1.15 * r * math.sin(a))
    draw.line([(cx, cy), tip], fill=needle, width=int(w * 1.3))
    for x, y, rad in ((tip[0], tip[1], w * 0.65), (cx, cy, w * 1.5)):
        draw.ellipse([x - rad, y - rad, x + rad, y + rad], fill=needle)


def supersampled(size, scale, paint):
    big = Image.new("RGB", (size[0] * scale, size[1] * scale), BG)
    paint(ImageDraw.Draw(big), scale)
    return big.resize(size, Image.LANCZOS)


def icon():
    def paint(d, s):
        dial(d, 256 * s, 330 * s, 150 * s, 20 * s)
    path = OUT / "icon/icon.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    supersampled((512, 512), 4, paint).save(path)


def feature():
    def paint(d, s):
        dial(d, 790 * s, 330 * s, 150 * s, 18 * s, angle=0)
        d.text((72 * s, 150 * s), "Plain Tuner", font=font(92 * s, "Heavy"), fill=FG)
        d.text((76 * s, 268 * s), "Guitar, bass and ukulele.", font=font(38 * s, "Semibold"), fill=MUTED)
        d.text((76 * s, 320 * s), "Free, offline, no ads.", font=font(38 * s, "Semibold"), fill=TUNED)
    path = OUT / "feature-graphic/feature-graphic.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    supersampled((1024, 500), 3, paint).save(path)


CARDS = [
    ("01-dial", "Play a string.\nSee which way to turn.", FLAT),
    ("02-strobe", "Strobe precision\nfor setup work.", TUNED),
    ("05-dropd", "Warns before you\nsnap a string.", SHARP),
    ("03-field", "Readable from\nacross the stage.", SHARP),
    ("04-trace", "See a slipping peg\nin the pitch trace.", TUNED),
    ("06-settings", "Every tuning free.\nA4 from 415 to 466 Hz.", TUNED),
]


def rounded(img: Image.Image, radius: int) -> Image.Image:
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, img.width, img.height], radius, fill=255)
    out = Image.new("RGBA", img.size)
    out.paste(img, (0, 0), mask)
    return out


def cards():
    target = OUT / "phone-screenshots"
    target.mkdir(parents=True, exist_ok=True)
    for old in target.glob("*.png"):
        old.unlink()
    W, H = 1080, 1920
    for i, (name, caption, accent) in enumerate(CARDS, 1):
        card = Image.new("RGB", (W, H), BG)
        d = ImageDraw.Draw(card)
        d.rounded_rectangle([72, 96, 72 + 64, 96 + 8], 4, fill=accent)
        d.multiline_text((72, 132), caption, font=font(70, "Heavy"), fill=FG, spacing=14)
        shot = Image.open(SHOTS / f"{name}.png").convert("RGB")
        h = H - 430
        w = round(shot.width * h / shot.height)
        shot = rounded(shot.resize((w, h), Image.LANCZOS), 44)
        x = (W - w) // 2
        d.rounded_rectangle([x - 10, 380 - 10, x + w + 10, 380 + h + 10], 54, fill=SURFACE)
        card.paste(shot, (x, 380), shot)
        card.save(target / f"{i:02d}-{name.split('-', 1)[1]}.png")


if __name__ == "__main__":
    icon()
    feature()
    cards()
    print(f"Wrote artwork to {OUT.relative_to(ROOT)}")
