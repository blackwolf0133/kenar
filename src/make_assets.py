"""Assemble the offline web bundle for the Android app and draw launcher icons."""
import os, re, shutil
from PIL import Image, ImageDraw, ImageFilter

ROOT = '/home/claude/android'
WWW = f'{ROOT}/proj/assets/www'
FS = f'{ROOT}/fontsrc/node_modules/@fontsource'
PDFJS = '/home/claude/vend/node_modules/pdfjs-dist/build'

shutil.rmtree(WWW, ignore_errors=True)
os.makedirs(f'{WWW}/fonts', exist_ok=True)
os.makedirs(f'{WWW}/vendor', exist_ok=True)

# fonts: latin + latin-ext subsets only (Turkish lives in latin-ext)
want = {
    'manrope': ['400', '500', '600', '700', '800'],
    'fraunces': ['400', '600', '700', '400-italic'],
    'caveat': ['500', '700'],
    'literata': ['400', '600', '400-italic'],
    'atkinson-hyperlegible': ['400', '700'],
}
css = []
for fam, ws in want.items():
    for w in ws:
        for sub in ('latin-ext', 'latin'):
            p = f'{FS}/{fam}/{sub}-{w}.css'
            if not os.path.exists(p):
                raise SystemExit('missing ' + p)
            t = open(p).read()
            for f in re.findall(r'url\(\./files/([^)]+)\)', t):
                if f.endswith('.woff2'):
                    shutil.copy(f'{FS}/{fam}/files/{f}', f'{WWW}/fonts/{f}')
            t = re.sub(r",\s*url\(\./files/[^)]+\.woff\) format\('woff'\)", '', t)
            t = t.replace('url(./files/', 'url(')
            css.append(t)
open(f'{WWW}/fonts/fonts.css', 'w').write('\n'.join(css))

# pdf.js
for f in ('pdf.min.mjs', 'pdf.worker.min.mjs'):
    shutil.copy(f'{PDFJS}/{f}', f'{WWW}/vendor/{f}')
shutil.copy('/home/claude/app/ornek-kitap.pdf', f'{WWW}/ornek-kitap.pdf')

# page: local libs, local fonts, device wording
h = open('/home/claude/app/index.html').read()
h2 = re.sub(r'<link rel="preconnect"[^>]+>\n', '', h)
h2 = re.sub(r'<link href="https://fonts\.googleapis\.com/css2[^"]+" rel="stylesheet">', '<link href="fonts/fonts.css" rel="stylesheet">', h2)
h2 = h2.replace("const PDFV='5.4.296',CDN=`https://cdnjs.cloudflare.com/ajax/libs/pdf.js/${PDFV}/`;",
                "const PDFV='5.4.296',CDN=new URL('vendor/',location.href).href;")
h2 = h2.replace('Dosyalar yalnızca bu tarayıcıda saklanır.', 'Dosyaların yalnızca bu telefonda saklanır. Başka bir uygulamadan “Kenar ile oku” diyerek de PDF açabilirsin.')
assert 'cdnjs' not in h2 and 'googleapis' not in h2, 'external refs left'
assert "new URL('vendor/'" in h2
BUILD = os.environ.get('KENAR_BUILD', '2026120601')
open(f'{WWW}/build.txt', 'w').write(BUILD)
open(f'{WWW}/index.html', 'w').write(h2)

# launcher icons
def draw_icon(S, adaptive_fg=False, bg=True):
    im = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if bg:
        d.rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * .22), fill=(13, 59, 63, 255))
    k = S / 192
    if adaptive_fg:
        k = S / 192 * 0.62
    ox = S / 2 - 96 * k
    oy = S / 2 - 96 * k
    def P(x, y):
        return (ox + x * k, oy + y * k)
    # paper sheet
    sheet = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sheet)
    sd.rounded_rectangle([*P(46, 34), *P(146, 160)], radius=int(8 * k), fill=(248, 250, 249, 255))
    for i, yy in enumerate((66, 84, 102, 120, 138)):
        sd.rounded_rectangle([*P(62, yy), *P(130 if i != 4 else 104, yy + 6)], radius=int(3 * k), fill=(200, 210, 208, 255))
    # highlighter stroke over a line
    sd.rounded_rectangle([*P(56, 76), *P(136, 96)], radius=int(4 * k), fill=(255, 225, 77, 230))
    sd.rounded_rectangle([*P(62, 84), *P(130, 90)], radius=int(3 * k), fill=(90, 80, 30, 255))
    sheet = sheet.rotate(-6, resample=Image.BICUBIC, center=(S / 2, S / 2))
    shadow = sheet.split()[3].point(lambda a: int(a * .35)).filter(ImageFilter.GaussianBlur(4 * k))
    sh = Image.new('RGBA', (S, S), (0, 0, 0, 255)); sh.putalpha(shadow)
    im.alpha_composite(sh, (int(3 * k), int(6 * k)))
    im.alpha_composite(sheet)
    # coral note flag
    flag = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    fd = ImageDraw.Draw(flag)
    fd.rounded_rectangle([*P(126, 40), *P(160, 60)], radius=int(4 * k), fill=(255, 111, 89, 255))
    fd.rounded_rectangle([*P(130, 64), *P(158, 80)], radius=int(4 * k), fill=(126, 224, 181, 255))
    im.alpha_composite(flag.rotate(-6, resample=Image.BICUBIC, center=(S / 2, S / 2)))
    return im

dens = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
RES = f'{ROOT}/proj/res'
for k, px in dens.items():
    os.makedirs(f'{RES}/mipmap-{k}', exist_ok=True)
    big = draw_icon(px * 4)
    big.resize((px, px), Image.LANCZOS).save(f'{RES}/mipmap-{k}/ic_launcher.png')
    fg = draw_icon(int(px * 2.25) * 4, adaptive_fg=True, bg=False)
    fg.resize((int(px * 2.25), int(px * 2.25)), Image.LANCZOS).save(f'{RES}/mipmap-{k}/ic_launcher_fg.png')
os.makedirs(f'{RES}/mipmap-anydpi-v26', exist_ok=True)
open(f'{RES}/mipmap-anydpi-v26/ic_launcher.xml', 'w').write('''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/splash" />
    <foreground android:drawable="@mipmap/ic_launcher_fg" />
</adaptive-icon>
''')
draw_icon(512).save(f'{ROOT}/icon-preview.png')
total = sum(os.path.getsize(os.path.join(dp, f)) for dp, _, fs in os.walk(WWW) for f in fs)
print('assets bytes', total, 'fonts', len(os.listdir(f'{WWW}/fonts')))
