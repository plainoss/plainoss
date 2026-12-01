#!/usr/bin/env python3
"""Plain Tuner Play artwork: icon, feature graphic and captioned phone screenshots.

The screenshots are real renders of the app driven through its pitch engine by synthetic
strings (no fabricated UI), one set per Play listing locale. Render them first (JDK 21), then
run this script on macOS:

    cd apps/guitar-tuner-mobile
    ./gradlew :ui:jvmTest -Ptuner.storeShots=true --tests '*StoreScreenshot*'
    python3 ../../tools/store-artwork/tuner-cards.py

For a quick look at a few locales, render and compose only those:

    ./gradlew :ui:jvmTest -Ptuner.storeShots=true -Ptuner.storeLocales=de-DE,ar --tests '*StoreScreenshot*'
    python3 ../../tools/store-artwork/tuner-cards.py de-DE ar

Input: apps/guitar-tuner-mobile/ui/build/store/<locale>/*.png
Output: apps/guitar-tuner-mobile/androidApp/src/main/play/listings/<locale>/graphics/
phone-screenshots/ for every locale in CAPTIONS, plus the icon and feature graphic in en-US.

Captions are set in macOS system fonts chosen per script (FONTS); characters a script font
lacks (Latin, digits) fall back to SF. Each locale gets one caption size, the largest up to
70 px at which all six captions fit. Arabic, Urdu and the Indic scripts need Pillow with raqm
for shaping and bidi. Pillow's wheels load libfribidi at runtime, so the script re-runs itself
with Homebrew's lib on the search path (brew install fribidi) and refuses to run without raqm
rather than write broken text.
"""
import math
import os
import sys
from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont, features

if not features.check("raqm") and "TUNER_CARDS_REEXEC" not in os.environ:
    for lib in ("/opt/homebrew/lib", "/usr/local/lib"):
        if Path(lib, "libfribidi.0.dylib").exists():
            os.environ["DYLD_FALLBACK_LIBRARY_PATH"] = f"{lib}:/usr/local/lib:/usr/lib"
            os.environ["TUNER_CARDS_REEXEC"] = "1"
            os.execv(sys.executable, [sys.executable, *sys.argv])
if not features.check("raqm"):
    sys.exit("Pillow has no raqm (it needs libfribidi: brew install fribidi); non-Latin captions would be broken.")

from fontTools.ttLib import TTFont  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "apps/guitar-tuner-mobile"
SHOTS = APP / "ui/build/store"
LISTINGS = APP / "androidApp/src/main/play/listings"
OUT = LISTINGS / "en-US/graphics"

BG = (14, 17, 20)
SURFACE = (24, 28, 33)
FG = (238, 241, 243)
MUTED = (139, 148, 157)
TUNED = (67, 222, 155)
FLAT = (242, 165, 65)
SHARP = (125, 168, 255)

FONT = "/System/Library/Fonts/SFNS.ttf"


def font(size: int, weight: str = "Bold") -> ImageFont.FreeTypeFont:
    # BASIC layout, as before raqm was available, keeps the Latin artwork exactly as it was.
    f = ImageFont.truetype(FONT, size, layout_engine=ImageFont.Layout.BASIC)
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


# Render name and accent per card, in store order; captions per locale follow the same order.
CARDS = [("01-dial", FLAT), ("02-strobe", TUNED), ("05-dropd", SHARP), ("03-field", SHARP), ("04-trace", TUNED), ("06-settings", TUNED)]

# Each caption is two short lines. Terms follow the locale's full-description.txt (and the app).
CAPTIONS = {
    "en-US": ["Play a string.\nSee which way to turn.", "Strobe precision\nfor setup work.", "Warns before you\nsnap a string.",
              "Readable from\nacross the stage.", "See a slipping peg\nin the pitch trace.", "Every tuning free.\nA4 from 415 to 466 Hz."],
    "de-DE": ["Spiel eine Saite.\nSieh, wohin du drehst.", "Strobe-Präzision\nfür Einstellarbeiten.", "Warnt, bevor\neine Saite reißt.",
              "Von der ganzen\nBühne aus lesbar.", "Wirbel rutscht?\nDer Verlauf zeigt es.", "Jede Stimmung gratis.\nA4 von 415 bis 466 Hz."],
    "es-ES": ["Toca una cuerda.\nMira hacia dónde girar.", "Precisión de estrobo\npara ajustes finos.", "Te avisa antes de\nque rompas una cuerda.",
              "Se lee desde\ntodo el escenario.", "¿Una clavija cede?\nEl trazo lo muestra.", "Todas las afinaciones gratis.\nLa de 415 a 466 Hz."],
    "es-419": ["Toca una cuerda.\nMira hacia dónde girar.", "Precisión de estrobo\npara ajustes finos.", "Te avisa antes de\nque revientes una cuerda.",
               "Se lee desde\ntodo el escenario.", "¿Una clavija cede?\nEl trazo lo muestra.", "Todas las afinaciones gratis.\nLa de 415 a 466 Hz."],
    "fr-FR": ["Jouez une corde.\nVoyez où tourner.", "La précision strobe\npour vos réglages.", "Vous prévient avant\nqu'une corde casse.",
              "Lisible depuis\nle fond de la scène.", "Une mécanique glisse ?\nLa courbe le montre.", "Tous les accordages gratuits.\nDiapason de 415 à 466 Hz."],
    "it-IT": ["Suona una corda.\nVedi dove girare.", "Precisione strobo\nper le regolazioni.", "Ti avvisa prima che\nuna corda si spezzi.",
              "Leggibile da un capo\nall'altro del palco.", "Una meccanica cede?\nLa traccia lo mostra.", "Ogni accordatura gratis.\nDiapason da 415 a 466 Hz."],
    "pt-BR": ["Toque uma corda.\nVeja para onde girar.", "Precisão de strobe\npara regulagem fina.", "Avisa antes de você\narrebentar uma corda.",
              "Legível de qualquer\nponto do palco.", "Tarraxa escorregando?\nO traço mostra na hora.", "Todas as afinações grátis.\nA4 de 415 a 466 Hz."],
    "pt-PT": ["Toque numa corda.\nVeja para onde rodar.", "Precisão de strobe\npara afinação fina.", "Avisa antes de\npartir uma corda.",
              "Legível de qualquer\nponto do palco.", "Carrilha a escorregar?\nO traço mostra logo.", "Todas as afinações grátis.\nA4 de 415 a 466 Hz."],
    "id": ["Petik satu senar.\nLihat arah putarnya.", "Presisi strobo\nuntuk penyetelan halus.", "Memberi tahu\nsebelum senar putus.",
           "Tetap terbaca dari\nujung panggung.", "Dryer mengendur?\nTerlihat jelas di grafik.", "Semua tuning gratis.\nA4 dari 415 hingga 466 Hz."],
    "tr-TR": ["Bir tel çalın.\nYönü hemen görün.", "İnce ayar için\nStrobe hassasiyeti.", "Tel kopmadan\nönce uyarır.",
              "Sahnenin öbür\nucundan okunur.", "Burgu mu kayıyor?\nİz hemen gösterir.", "Tüm akortlar ücretsiz.\nA4 415 ile 466 Hz arası."],
    "vi": ["Gảy một dây.\nBiết ngay vặn chiều nào.", "Độ chính xác strobe\ncho căn chỉnh tinh.", "Cảnh báo trước khi\nbạn làm đứt dây.",
           "Đọc rõ cả từ\ncuối sân khấu.", "Khóa đàn bị trôi?\nBiểu đồ cho thấy ngay.", "Mọi cách lên dây miễn phí.\nA4 từ 415 đến 466 Hz."],
    "ru-RU": ["Сыграйте струну —\nвидно, куда крутить.", "Точность строба\nдля тонкой регулировки.", "Предупредит, прежде\nчем струна лопнет.",
              "Видно с другого\nконца сцены.", "Сползает колок?\nГрафик покажет сразу.", "Все строи бесплатно.\nA4 от 415 до 466 Hz."],
    "ja-JP": ["弦を鳴らすだけ。\n回す向きがすぐわかる。", "ストロボの精度で\n細かな調整も。", "弦を切ってしまう前に\nお知らせします。",
              "ステージの端からでも\nよく見える。", "ペグの緩みも\nトレースで一目瞭然。", "全チューニング無料。\nA4は415〜466 Hz。"],
    "ko-KR": ["줄을 튕기면\n돌릴 방향이 보입니다.", "스트로브의 정밀함으로\n세밀한 셋업까지.", "줄이 끊어지기 전에\n미리 알려 줍니다.",
              "무대 반대편에서도\n잘 보입니다.", "풀리는 줄감개도\n트레이스로 바로 확인.", "모든 튜닝 무료.\nA4 415~466 Hz."],
    "zh-CN": ["拨一下弦，\n就知道往哪边拧。", "频闪级精度，\n精细调校也胜任。", "弦快拧断之前，\n先提醒你。",
              "舞台另一头\n也看得清。", "弦钮跑音，\n轨迹上一眼看出。", "所有调弦免费。\nA4 可调 415–466 Hz。"],
    "zh-TW": ["撥一下弦，\n就知道往哪邊轉。", "頻閃級精準度，\n精細調整也能勝任。", "弦快轉斷之前，\n先提醒你。",
              "舞台另一頭\n也看得清楚。", "弦鈕跑音，\n軌跡上一眼看出。", "所有調弦免費。\nA4 可調 415–466 Hz。"],
    "hi-IN": ["तार बजाइए,\nदेखिए किधर घुमाना है।", "बारीक सेटअप के लिए\nस्ट्रोब जैसी सटीकता।", "तार टूटने से\nपहले ही चेतावनी।",
              "स्टेज के दूसरे छोर\nसे भी साफ़ दिखे।", "खिसकती खूँटी\nट्रेस में तुरंत दिखे।", "हर ट्यूनिंग मुफ़्त।\nरेफ़रेंस पिच 415–466 Hz।"],
    "mr-IN": ["तार छेडा,\nकोणीकडे फिरवायचे ते पाहा.", "बारीक सेटअपसाठी\nस्ट्रोबची अचूकता.", "तार तुटण्याआधीच\nइशारा देतो.",
              "स्टेजच्या टोकावरूनही\nस्पष्ट दिसतो.", "घसरणारी खुंटी\nट्रेसमध्ये लगेच दिसते.", "प्रत्येक ट्यूनिंग मोफत.\nसंदर्भ पिच 415–466 Hz."],
    "bn-BD": ["একটি তার বাজান,\nদেখুন কোন দিকে ঘোরাবেন।", "সূক্ষ্ম সেটআপে\nস্ট্রোবের নির্ভুলতা।", "তার ছেঁড়ার আগেই\nসতর্ক করে।",
              "মঞ্চের অন্য প্রান্ত\nথেকেও পড়া যায়।", "ঢিলে হওয়া পেগ\nট্রেসে সঙ্গে সঙ্গে ধরা পড়ে।", "সব টিউনিং ফ্রি।\nরেফারেন্স পিচ 415–466 Hz।"],
    "ta-IN": ["கம்பியை மீட்டுங்கள்.\nதிருப்பும் திசை தெரியும்.", "நுணுக்கமான செட்அப்புக்கு\nஸ்ட்ரோப் துல்லியம்.", "கம்பி அறுவதற்கு\nமுன்பே எச்சரிக்கும்.",
              "மேடையின் மறுமுனையிலும்\nதெளிவாகத் தெரியும்.", "நழுவும் கீ\nட்ரேஸில் உடனே தெரியும்.", "எல்லா ட்யூனிங்கும் இலவசம்.\nகுறிப்பு பிட்ச் 415–466 Hz."],
    "te-IN": ["తీగను మీటండి.\nఏ వైపు తిప్పాలో చూడండి.", "సూక్ష్మ సెటప్ కోసం\nస్ట్రోబ్ ఖచ్చితత్వం.", "తీగ తెగకముందే\nహెచ్చరిస్తుంది.",
              "స్టేజ్ అవతలి చివర\nనుండీ కనిపిస్తుంది.", "జారుతున్న పెగ్\nట్రేస్‌లో వెంటనే తెలుస్తుంది.", "అన్ని ట్యూనింగ్‌లు ఉచితం.\nరిఫరెన్స్ పిచ్ 415–466 Hz."],
    "ar": ["اعزف على وتر،\nواعرف اتجاه الإدارة.", "دقة الستروب\nلأعمال الضبط الدقيق.", "ينبّهك قبل\nأن ينقطع الوتر.",
           "واضح للقراءة\nمن آخر المسرح.", "مفتاح ينفلت؟\nيظهر فورًا في المسار.", "كل الدوزانات مجانية.\nA4 من 415 إلى 466 Hz."],
    "ur": ["تار بجائیں،\nدیکھیں کدھر گھمانا ہے۔", "باریک سیٹ اپ کے لیے\nاسٹروب جیسی درستگی۔", "تار ٹوٹنے سے\nپہلے خبردار کرے۔",
           "اسٹیج کے دوسرے سرے\nسے بھی صاف نظر آئے۔", "کھسکتی کھونٹی\nٹریس میں فوراً نظر آئے۔", "ہر ٹیوننگ مفت۔\nحوالہ پچ 415 سے 466 Hz۔"],
}

SF_HEAVY = (FONT, 0, "Heavy")
SF_INDIA = "/System/Library/Fonts/SFIndia.ttc"
# (file, face index, variation) and line pitch as a multiple of the font size.
LATIN_SCALE = {"ur": 0.9}  # SF fallback size relative to the script font
# Heiti TC and Hiragino Sans GB stop at Medium / W6: thicken them to sit next to SF Heavy.
STROKE = {"zh-TW": 1, "zh-CN": 1}
FONTS = {
    "ar": ((("/System/Library/Fonts/SFArabic.ttf", 0, "Heavy")), 1.4),
    # Nastaliq is tall with a small body: tighter lines, and smaller SF for the Latin bits.
    "ur": (("/System/Library/Fonts/NotoNastaliq.ttc", 2, None), 1.6),
    "hi-IN": ((SF_INDIA, 1, "Heavy"), 1.4),
    "mr-IN": ((SF_INDIA, 1, "Heavy"), 1.4),
    "bn-BD": ((SF_INDIA, 0, "Heavy"), 1.4),
    "ta-IN": ((SF_INDIA, 7, "Heavy"), 1.4),
    "te-IN": ((SF_INDIA, 8, "Heavy"), 1.45),
    "ja-JP": (("/System/Library/Fonts/ヒラギノ角ゴシック W8.ttc", 0, None), 1.3),
    "ko-KR": (("/System/Library/Fonts/AppleSDGothicNeo.ttc", 16, None), 1.3),
    "zh-CN": (("/System/Library/Fonts/Hiragino Sans GB.ttc", 2, None), 1.3),
    "zh-TW": (("/System/Library/Fonts/STHeiti Medium.ttc", 0, None), 1.3),
}
RTL = {"ar", "ur"}

W, H = 1080, 1920
MARGIN = 72
TEXT_TOP, TEXT_BOTTOM = 116, 352  # below the accent bar, above the framed shot (370)
MAX_SIZE = 70


@lru_cache(None)
def face(spec, size: int) -> ImageFont.FreeTypeFont:
    path, index, variation = spec
    f = ImageFont.truetype(path, size, index=index, layout_engine=ImageFont.Layout.RAQM)
    if variation:
        f.set_variation_by_name(variation)
    return f


@lru_cache(None)
def charset(spec) -> frozenset:
    return frozenset(TTFont(spec[0], fontNumber=spec[1]).getBestCmap())


def runs(line: str, spec, rtl: bool):
    """Splits [line] into (text, font spec) runs in visual order: SF for what the script font lacks."""
    native = charset(spec)
    neutral = set(" .,–-~")
    if rtl:
        # Latin and digits form left-to-right runs (spaces and dashes between them included);
        # the rest is right to left. A two-level bidi is enough for these captions.
        out, i = [], 0
        while i < len(line):
            latin = line[i].isascii() and line[i].isalnum()
            j = i + 1
            while j < len(line):
                c = line[j]
                if latin:
                    if c.isascii() and c.isalnum():
                        j += 1
                    elif c in neutral and j + 1 < len(line) and line[j + 1].isascii() and line[j + 1].isalnum():
                        j += 1
                    else:
                        break
                elif c.isascii() and c.isalnum():
                    break
                else:
                    j += 1
            out.append((line[i:j], SF_HEAVY if latin else spec, "ltr" if latin else "rtl"))
            i = j
        return out[::-1]
    out = []
    for c in line:
        use = spec if ord(c) in native else SF_HEAVY
        if c == " " and out:
            use = out[-1][1]
        if out and out[-1][1] == use:
            out[-1] = (out[-1][0] + c, use, "ltr")
        else:
            out.append((c, use, "ltr"))
    return out


def layout(line: str, spec, rtl: bool, size: int, latin_scale: float = 1.0):
    """Runs with x offsets from the line start, total width and ink top/bottom from the baseline."""
    placed, x, top, bottom = [], 0.0, 0, 0
    for text, s, direction in runs(line, spec, rtl):
        f = face(s, round(size * latin_scale) if s is SF_HEAVY and s is not spec else size)
        missing = [c for c in text if ord(c) not in charset(s) and not c.isspace()]
        if missing:
            raise SystemExit(f"No glyph for {missing} in {s[0]} ({line!r})")
        box = f.getbbox(text, anchor="ls", direction=direction)
        placed.append((text, f, direction, x))
        top, bottom = min(top, box[1]), max(bottom, box[3])
        x += f.getlength(text, direction=direction)
    return placed, x, top, bottom


def caption_layout(locale: str, captions):
    """Largest size up to MAX_SIZE at which every caption of [locale] fits; returns (size, baselines)."""
    spec, pitch = FONTS[locale]
    rtl = locale in RTL
    for size in range(MAX_SIZE, 30, -1):
        first = 132 + face(SF_HEAVY, size).getmetrics()[0]  # SF's baseline, as in the Latin cards
        lines = [[layout(line, spec, rtl, size, LATIN_SCALE.get(locale, 1.0)) for line in c.split("\n")] for c in captions]
        if max(w for c in lines for _, w, _, _ in c) > W - 2 * MARGIN:
            continue
        top = min(first + c[0][2] for c in lines)
        shift = max(0, TEXT_TOP - top)
        bottom = max(first + shift + round(size * pitch) * (len(c) - 1) + c[-1][3] for c in lines)
        if bottom <= TEXT_BOTTOM:
            return size, [first + shift + round(size * pitch) * i for i in range(2)], lines
    raise SystemExit(f"Captions for {locale} do not fit")


def latin_size(captions) -> int:
    for size in range(MAX_SIZE, 30, -1):
        f = font(size, "Heavy")
        if all(f.getlength(line) <= W - 2 * MARGIN for c in captions for line in c.split("\n")):
            return size
    raise SystemExit("Latin captions do not fit")


def rounded(img: Image.Image, radius: int) -> Image.Image:
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, img.width, img.height], radius, fill=255)
    out = Image.new("RGBA", img.size)
    out.paste(img, (0, 0), mask)
    return out


def cards(locale: str):
    captions = CAPTIONS[locale]
    shots = SHOTS / locale
    if not shots.is_dir():
        raise SystemExit(f"No renders in {shots.relative_to(ROOT)}; run the StoreScreenshot test first")
    target = LISTINGS / locale / "graphics/phone-screenshots"
    target.mkdir(parents=True, exist_ok=True)
    for old in target.glob("*.png"):
        old.unlink()
    rtl = locale in RTL
    if locale in FONTS:
        size, baselines, lines = caption_layout(locale, captions)
    else:
        size, baselines, lines = latin_size(captions), None, None
    for i, ((name, accent), caption) in enumerate(zip(CARDS, captions), 1):
        card = Image.new("RGB", (W, H), BG)
        d = ImageDraw.Draw(card)
        bar = W - MARGIN - 64 if rtl else MARGIN
        d.rounded_rectangle([bar, 96, bar + 64, 96 + 8], 4, fill=accent)
        if lines is None:
            d.multiline_text((MARGIN, 132), caption, font=font(size, "Heavy"), fill=FG, spacing=round(14 * size / MAX_SIZE))
        else:
            for (placed, width, _, _), y in zip(lines[i - 1], baselines):
                start = W - MARGIN - width if rtl else MARGIN
                for text, f, direction, x in placed:
                    stroke = STROKE.get(locale, 0)
                    d.text((start + x, y), text, font=f, fill=FG, anchor="ls", direction=direction, stroke_width=stroke, stroke_fill=FG)
        shot = Image.open(shots / f"{name}.png").convert("RGB")
        h = H - 430
        w = round(shot.width * h / shot.height)
        shot = rounded(shot.resize((w, h), Image.LANCZOS), 44)
        x = (W - w) // 2
        d.rounded_rectangle([x - 10, 380 - 10, x + w + 10, 380 + h + 10], 54, fill=SURFACE)
        card.paste(shot, (x, 380), shot)
        card.save(target / f"{i:02d}-{name.split('-', 1)[1]}.png")
    return size


if __name__ == "__main__":
    wanted = sys.argv[1:] or sorted(CAPTIONS)
    unknown = [loc for loc in wanted if loc not in CAPTIONS]
    if unknown:
        raise SystemExit(f"Unknown locale(s) {unknown}; known: {sorted(CAPTIONS)}")
    missing = sorted(p.name for p in LISTINGS.iterdir() if p.is_dir() and p.name not in CAPTIONS)
    if missing:
        raise SystemExit(f"No captions for listing locale(s) {missing}")
    if "en-US" in wanted:
        icon()
        feature()
    for loc in wanted:
        print(f"{loc}: {cards(loc)} px captions")
    print(f"Wrote artwork to {LISTINGS.relative_to(ROOT)}/<locale>/graphics")
