"""Minimal idle faces without rings. Writes faces.html (sheet) and, with Chrome, faces.png with a power estimate."""
import subprocess, sys, os
from PIL import Image
OUT = sys.argv[1]; HERE = os.path.dirname(os.path.abspath(__file__))
I = '#F4EDDF'; R = '#FF5A3C'; K = '#14110E'
def t(s, y, size, fill, x=225, w=700, a='middle', ls=0, extra=''):
    return f'<text x="{x}" y="{y}" font-size="{size}" fill="{fill}" font-weight="{w}" text-anchor="{a}" letter-spacing="{ls}" {extra}>{s}</text>'
def bg(f): return f'<rect width="450" height="450" fill="{f}"/>'
def lin(i, *stops, d='x1="0" y1="0" x2="0" y2="1"'):
    return f'<linearGradient id="{i}" {d}>' + ''.join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in stops) + '</linearGradient>'
F = [
 ('A', 'Ember', 'Solid red', bg('#D8432A') + t('XSR', 246, 150, I) + t('155', 318, 62, '#2A0D07')),
 ('B', 'Dusk', 'Orange into plum', lin('b', (0, '#F07A3A'), (.5, '#B53A4A'), (1, '#2B1236')) + bg('url(#b)') + t('XSR', 250, 146, '#FFF6E8') + t('155', 316, 54, '#FFD2A8', w=600)),
 ('C', 'Cream', 'Solid cream, best in the sun', bg('#EFE6D3') + t('XSR', 246, 150, K) + t('155', 318, 62, '#D8432A')),
 ('D', 'Racing green', 'Solid dark green', bg('#12382C') + t('XSR', 246, 150, I) + t('155', 316, 56, '#E0B45C', w=600)),
 ('E', 'Low sun', 'Black with a glow from below',
  '<radialGradient id="e" cx=".5" cy="1.12" r=".85"><stop offset="0" stop-color="#FF7A3C"/><stop offset=".38" stop-color="#A8301F"/><stop offset=".72" stop-color="#2A0B0A"/><stop offset="1" stop-color="#000"/></radialGradient>' + bg('#000') + bg('url(#e)') + t('XSR', 226, 146, I) + t('155', 292, 54, '#FFB08A', w=600)),
 ('F', 'Tank', 'Two solid halves, like a painted tank', bg('#EFE6D3') + '<path d="M0 262H450V450H0Z" fill="#B8321F"/><path d="M0 250H450V262H0Z" fill="#14110E"/>' + t('XSR', 228, 148, K) + t('155', 340, 74, I)),
 ('G', 'Clock first', 'Night blue, big time, small name', lin('g', (0, '#1D3557'), (1, '#070D18')) + bg('url(#g)') + t('7:42', 262, 148, I) + t('XSR <tspan fill="#FF7A5C">155</tspan>', 330, 44, '#B9C6DA', w=600, ls=2)),
 ('H', 'Stone', 'Warm grey, soft light from above', lin('h', (0, '#4A443C'), (1, '#0F0D0B')) + bg('url(#h)') + t('XSR', 246, 150, I) + t('155', 316, 56, R, w=600)),
]
import math
SIL = '#C9CDD0'; GR = '#24272A'; CR = '#F0E4CB'
def sk(s, x, y, size, fill, sx=1.0, slant=-12, w=700):   # wide, leaning letters
    return f'<g transform="translate({x} {y}) skewX({slant}) scale({sx} 1)"><text font-size="{size}" fill="{fill}" font-weight="{w}" text-anchor="middle">{s}</text></g>'
def bars(y, h, gap, cols): return ''.join(f'<rect x="0" y="{y + i * (h + gap)}" width="450" height="{h}" fill="{c}"/>' for i, c in enumerate(cols))
def ring(r, w, c): return f'<circle cx="225" cy="225" r="{r}" fill="none" stroke="{c}" stroke-width="{w}"/>'
def tick(a, r1, r2, w, c):
    q = math.radians(a - 90); return f'<path d="M{225 + r1 * math.cos(q):.1f} {225 + r1 * math.sin(q):.1f}L{225 + r2 * math.cos(q):.1f} {225 + r2 * math.sin(q):.1f}" stroke="{c}" stroke-width="{w}"/>'
grey = lin('gr', (0, '#3B4044'), (1, '#131517')) + bg('url(#gr)')
RETRO = [
 ('1', 'Tank stripes', 'Dark grey, three 70s stripes', grey + t('XSR', 218, 146, CR) + bars(246, 13, 6, ['#C8402C', '#E08A3A', '#E9C46A']) + t('155', 370, 60, CR, w=600)),
 ('2', 'Oxblood', 'Deep wine red, silver pinstripe', bg('#4A1016') + ring(204, 3, SIL) + ring(195, 1.5, SIL) + t('XSR', 244, 136, CR) + t('155', 312, 54, SIL, w=600, ls=4)),
 ('3', 'Old gauge', 'Like a classic speedometer', bg('#17191B') + ring(219, 7, SIL) + ''.join(tick(a, 188 if a % 30 else 176, 205, 3 if a % 30 else 7, CR) for a in range(-120, 121, 10)) + tick(120, 168, 205, 9, '#E5432D') + t('XSR', 240, 112, CR) + t('155', 304, 50, '#E5432D', w=600, ls=3)),
 ('4', 'Slant stripes', 'Brown, rust and mustard', bg('#2A1A12') + '<g transform="rotate(-32 225 225)">' + ''.join(f'<rect x="-100" y="{y}" width="650" height="24" fill="{c}"/>' for y, c in ((292, '#A8371F'), (322, '#D9772B'), (352, '#E3B04B'))) + '</g>' + t('XSR', 212, 140, CR, x=212) + t('155', 266, 48, '#E3B04B', x=146, w=600)),
 ('5', 'Petrol blue', 'Solid blue, silver lines, leaning letters', bg('#12343F') + f'<path d="M0 262H450M0 270H450" stroke="{SIL}" stroke-width="3"/>' + sk('XSR', 226, 232, 128, CR, 1.12) + sk('155', 226, 334, 56, '#E8A24A', 1.12, w=600)),
 ('6', 'Race number', 'Dark grey with a cream number plate', grey + '<ellipse cx="225" cy="262" rx="150" ry="100" fill="#EDE2CA"/><ellipse cx="225" cy="262" rx="140" ry="90" fill="none" stroke="#14110E" stroke-width="3"/>' + t('XSR', 124, 74, CR, ls=4) + t('155', 311, 138, K)),
 ('7', 'Sunset', 'Sliced 70s sun on night blue', lin('su', (0, '#F2B84B'), (1, '#C8362B'), ) + bg('#111B2B') + '<circle cx="225" cy="196" r="118" fill="url(#su)"/>' + ''.join(f'<rect x="90" y="{y}" width="270" height="{h}" fill="#111B2B"/>' for y, h in ((212, 5), (232, 8), (254, 12), (279, 40))) + t('XSR 155', 352, 72, CR, ls=1)),
 ('8', 'Tank badge', 'Dark grey, brushed silver badge', grey + '<linearGradient id="bd" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#D9DCDE"/><stop offset=".5" stop-color="#9BA0A4"/><stop offset="1" stop-color="#C2C6C9"/></linearGradient><rect x="58" y="146" width="334" height="124" rx="62" fill="url(#bd)"/><rect x="66" y="154" width="318" height="108" rx="54" fill="#1A1C1E"/>' + t('XSR', 242, 96, '#E4E6E7', ls=8, x=229) + t('155', 334, 54, '#E5432D', w=600, ls=4)),
]
if os.environ.get('FACES') == 'retro': F = RETRO
W, H = 470, 540
def cell(i, k, n, d, body):
    x, y = i % 4 * W + 20, i // 4 * H + 20
    return (f'<g transform="translate({x} {y})"><g clip-path="url(#round)">{body}</g><circle cx="225" cy="225" r="225" fill="none" stroke="#33302B" stroke-width="2"/>'
            f'<text x="0" y="486" font-size="26" fill="#1A1815" font-weight="700">{k}  {n}</text><text x="0" y="514" font-size="20" fill="#5B554C" font-weight="600">{d}</text></g>')
html = f'''<!doctype html><style>@font-face{{font-family:S;font-weight:700;src:url({HERE}/../dial/assets/saira_bold.ttf)}}@font-face{{font-family:S;font-weight:600;src:url({HERE}/../dial/assets/saira_semibold.ttf)}}
body{{margin:0;background:#F7F5F1}}svg{{display:block;font-family:S}}</style><svg width="{4*W+20}" height="{2*H+10}"><defs><clipPath id="round"><circle cx="225" cy="225" r="225"/></clipPath></defs>{''.join(cell(i, *f) for i, f in enumerate(F))}</svg>'''
open(f'{OUT}/faces.html', 'w').write(html)
subprocess.run(['/Applications/Google Chrome.app/Contents/MacOS/Google Chrome', '--headless', '--disable-gpu', '--allow-file-access-from-files', '--hide-scrollbars', f'--window-size={4*W+20},{2*H+10}', f'--screenshot={OUT}/faces.png', f'file://{OUT}/faces.html'], stderr=subprocess.DEVNULL, timeout=40)
def light(im):
    """Share of the light (blue counts more) of an all-white round screen. A guess at OLED power, not a measurement."""
    im = im.convert('RGB').resize((150, 150)); s = n = 0
    for y in range(150):
        for x in range(150):
            if (x - 75) ** 2 + (y - 75) ** 2 > 74 ** 2: continue
            r, g, b = ((v / 255) ** 2.2 for v in im.getpixel((x, y))); s += r + g + 1.6 * b; n += 3.6
    return s / n
sheet = Image.open(f'{OUT}/faces.png')
for i, f in enumerate(F):
    x, y = i % 4 * W + 20, i // 4 * H + 20
    print(f[0], f[1], f'{light(sheet.crop((x, y, x + 450, y + 450))):.0%}')
if len(sys.argv) > 2: print('now', f'{light(Image.open(sys.argv[2])):.0%}')
