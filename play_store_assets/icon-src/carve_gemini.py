"""Carve 帥 into Gemini's blank piece artworks, in the board's own Kaiti, as an engraving:
the stroke colour plus a thin inner shadow on the upper-left and a highlight on the lower-right."""
import glob, os, sys
import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

sys.path.insert(0, '/Users/ying/claude/.work/chess-icons-1206')
from make_icons import masked  # noqa: E402

D = '/Users/ying/claude/.work/chess-promo-1206/gemini-icon'
KAI = '/Users/ying/claude/chinese_chess_mobile/app/src/main/res/font/jade_chess_kai.ttf'
LABEL = '/System/Library/Fonts/Hiragino Sans GB.ttc'


def piece_circle(img, kind):
    a = np.asarray(img.convert('RGB')).astype(int)
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    if kind == 'a':   # ivory: warm, red channel at least green
        m = (r > 200) & (r >= g - 4) & (b < r - 15)
    else:             # pale jade: very light
        m = (r + g + b) / 3 > 200
    ys, xs = np.nonzero(m)
    x0, x1 = np.percentile(xs, [0.5, 99.5]); y0, y1 = np.percentile(ys, [0.5, 99.5])
    return (x0 + x1) / 2, (y0 + y1) / 2, ((x1 - x0) + (y1 - y0)) / 4


def carve(path, kind):
    img = Image.open(path).convert('RGBA')
    s = img.width
    cx, cy, R = piece_circle(img, kind)
    font = ImageFont.truetype(KAI, int(R * 1.2))
    probe = Image.new('L', (s, s), 0)
    ImageDraw.Draw(probe).text((s // 2, s // 2), '帥', font=font, fill=255, stroke_width=max(2, s // 170), stroke_fill=255)
    g = probe.crop(probe.getbbox())
    mask = Image.new('L', (s, s), 0)
    mask.paste(g, (int(cx - g.width / 2), int(cy - g.height / 2)))
    if kind == 'a':
        fill, dark, light = (20, 112, 100), (6, 60, 54), (255, 248, 230)
    else:
        fill, dark, light = (18, 98, 88), (4, 50, 45), (240, 255, 250)
    off = max(2, s // 300)
    # inner shadow: the glyph shifted down-right, cut by the glyph, sits on its upper-left inner edge
    shadow = ImageChops.subtract(mask, ImageChops.offset(mask, off, off)).filter(ImageFilter.GaussianBlur(off * 0.8))
    high = ImageChops.subtract(ImageChops.offset(mask, off, off), mask).filter(ImageFilter.GaussianBlur(off * 0.8))
    out = img.copy()
    out.paste(Image.new('RGBA', (s, s), fill + (255,)), (0, 0), mask)
    out.paste(Image.new('RGBA', (s, s), dark + (255,)), (0, 0), shadow.point(lambda v: int(v * 0.8)))
    out.paste(Image.new('RGBA', (s, s), light + (255,)), (0, 0), high.point(lambda v: int(v * 0.55)))
    return out


def main():
    os.makedirs(f'{D}/carved', exist_ok=True)
    names = sorted(glob.glob(f'{D}/icon-*.png'))
    done = []
    for p in names:
        k = os.path.basename(p)[5]
        out = carve(p, k)
        q = f'{D}/carved/{os.path.basename(p)}'
        out.save(q)
        done.append(q)
    W, H = 1500, 720
    S = Image.new('RGB', (W, H), (238, 235, 228))
    d = ImageDraw.Draw(S)
    fT = ImageFont.truetype(LABEL, 30); fS = ImageFont.truetype(LABEL, 22)
    d.text((40, 26), 'Gemini Carbon High 画的棋子，「帥」用棋盘楷体刻上', font=fT, fill=(30, 40, 36))
    for i, q in enumerate(done):
        big = masked(Image.open(q).convert('RGBA').resize((220, 220), Image.LANCZOS), 'square')
        x = 40 + i * 240
        S.paste(big, (x, 90), big)
        lab = os.path.basename(q)[5:7]
        d.text((x + 110 - d.textlength(lab, font=fS) / 2, 322), lab, font=fS, fill=(60, 70, 66))
    d.text((40, 400), '搜索结果里的大小，和你别的图标摆在一起：', font=fS, fill=(60, 70, 66))
    row = [('/Users/ying/claude/telewise/store-assets/app-icon-512.png', 'Telewise'),
           ('/Users/ying/claude/WatchReader/store-assets/app-icon-512-s1.png', 'WatchReader'),
           ('/Users/ying/claude/WatchChess/.claude/worktrees/review-1206/store-assets/icon-512.png', 'WatchChess')] + \
          [(q, os.path.basename(q)[5:7]) for q in done]
    for j, (p, lab) in enumerate(row):
        im = masked(Image.open(p).convert('RGBA').resize((88, 88), Image.LANCZOS), 'square')
        x = 50 + j * 160
        S.paste(im, (x, 450), im)
        d.text((x + 44 - d.textlength(lab, font=fS) / 2, 552), lab, font=fS, fill=(60, 70, 66))
    S.save(f'{D}/carved-sheet.jpg', quality=90)
    print('ok')


if __name__ == '__main__':
    main()
