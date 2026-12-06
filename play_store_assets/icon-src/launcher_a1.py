"""Launcher icons for the phone app from the chosen artwork (Gemini piece a1, 帥 carved).

Adaptive icon: the whole artwork goes in the background layer, scaled so that it fills a little
more than the 72dp visible area of the 108dp canvas (the piece, about 70% of the artwork, then sits
inside the 66dp safe zone); the margin outside is the artwork itself stretched and blurred so a
launcher that shows more than 72dp still sees an even jade ground. The foreground is transparent.
Legacy ic_launcher.png (API < 26) is the artwork with rounded corners.
"""
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ART = '/Users/ying/claude/.work/chess-promo-1206/gemini-icon/carved/icon-a1.png'
RES = Path(sys.argv[1])
DENS = [('mdpi', 1), ('hdpi', 1.5), ('xhdpi', 2), ('xxhdpi', 3), ('xxxhdpi', 4)]


def rounded(img, r=0.2):
    s = img.width
    m = Image.new('L', (s * 4, s * 4), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, s * 4 - 1, s * 4 - 1], radius=int(s * 4 * r), fill=255)
    out = img.convert('RGBA')
    out.putalpha(m.resize((s, s), Image.LANCZOS))
    return out


def main():
    art = Image.open(ART).convert('RGB')
    for name, f in DENS:
        full = int(108 * f)
        inner = int(70 * f)
        bg = art.resize((full, full), Image.LANCZOS).filter(ImageFilter.GaussianBlur(full * 0.04))
        bg.paste(art.resize((inner, inner), Image.LANCZOS), ((full - inner) // 2, (full - inner) // 2))
        d = RES / f'mipmap-{name}'
        bg.save(d / 'ic_launcher_background.png')
        Image.new('RGBA', (full, full), (0, 0, 0, 0)).save(d / 'ic_launcher_foreground.png')
        legacy = int(48 * f)
        rounded(art.resize((legacy, legacy), Image.LANCZOS)).save(d / 'ic_launcher.png')
    print('ok')


if __name__ == '__main__':
    main()
