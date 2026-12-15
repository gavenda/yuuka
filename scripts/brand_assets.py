#!/usr/bin/env python3
"""
Cuts every image of Yuuka the Android app ships from the source art in `branding/`.

    python3 scripts/brand_assets.py        # needs Pillow

`branding/` is not in the repository (it is the game's own artwork, kept untracked); what this writes is.
The crops are decided here and nowhere else, so a change of framing is a change to this file and a re-run:

- a portrait per mood, for `YuukaPortrait`: her bust, from her halo down to the foot of the badge
  it is shown in. The badge is drawn in the theme's secondary container and masks her at its scalloped edge.
- the logo and launcher icon: her face on the pyjamas' blue, the same canvas the Android adaptive icon uses.
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
EXPRESSIONS = ROOT / "branding" / "expressions"
ANDROID_RES = ROOT / "app" / "src" / "main" / "res"

MOODS = {
    "neutral": 1,
    "attentive": 2,
    "stern": 5,
    "gentle": 7,
    "pleased": 13,
    "uneasy": 15,
    "asleep": 99,
}

BUST_LEFT, BUST_RIGHT = 80, 700
BADGE_Y, BADGE_RADIUS = 430, (BUST_RIGHT - BUST_LEFT) // 2
BUST_BOTTOM = BADGE_Y + BADGE_RADIUS

ICON_ART_TOP = 80
ICON_LEFT, ICON_TOP, ICON_SIDE = 231, 161, 355
ICON_BACKGROUND = "#9EBCD8"  # SecondarySeed in ui/theme/Color.kt: the pyjamas, in shade
ADAPTIVE_CANVAS, ADAPTIVE_VISIBLE = 648, 432


def expression(number: int) -> Image.Image:
    return Image.open(EXPRESSIONS / f"Yuuka_Pajamas_Portrait_Expression_{number}.webp").convert("RGBA")


def portrait(number: int) -> Image.Image:
    return expression(number).crop((BUST_LEFT, 0, BUST_RIGHT, BUST_BOTTOM))


def icon_canvas() -> Image.Image:
    """The adaptive icon's foreground: her face in the middle two thirds of a transparent canvas."""
    art = expression(MOODS["neutral"])
    ImageDraw.Draw(art).rectangle([0, 0, art.width, ICON_ART_TOP - 1], fill=(0, 0, 0, 0))

    margin = ICON_SIDE * (ADAPTIVE_CANVAS - ADAPTIVE_VISIBLE) // (2 * ADAPTIVE_VISIBLE)
    side = ICON_SIDE + 2 * margin
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    canvas.alpha_composite(art, (margin - ICON_LEFT, margin - ICON_TOP))
    return canvas.resize((ADAPTIVE_CANVAS, ADAPTIVE_CANVAS), Image.LANCZOS)


def on_background(art: Image.Image) -> Image.Image:
    backed = Image.new("RGBA", art.size, ICON_BACKGROUND)
    backed.alpha_composite(art)
    return backed.convert("RGB")


def sized(image: Image.Image, side: int) -> Image.Image:
    return image.resize((side, side), Image.LANCZOS)


def write(image: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.suffix == ".webp":
        image.save(path, "WEBP", quality=88, method=6)
    else:
        image.save(path, "PNG", optimize=True)
    print(f"{path.relative_to(ROOT)}  {image.width}x{image.height}  {path.stat().st_size // 1024} KB")


def main() -> None:
    for mood, number in MOODS.items():
        cut = portrait(number)
        write(cut, ANDROID_RES / "drawable-nodpi" / f"yuuka_{mood}.webp")

    foreground = icon_canvas()
    whole = on_background(foreground)
    inset = (ADAPTIVE_CANVAS - ADAPTIVE_VISIBLE) // 2
    face = whole.crop((inset, inset, inset + ADAPTIVE_VISIBLE, inset + ADAPTIVE_VISIBLE))

    write(foreground, ANDROID_RES / "drawable-nodpi" / "ic_launcher_foreground.webp")
    write(sized(face, 384), ANDROID_RES / "drawable-nodpi" / "yuuka_logo.png")


if __name__ == "__main__":
    main()
