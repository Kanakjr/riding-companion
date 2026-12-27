"""Ideas for the home cards. Writes styles.png (one idea in three looks) and cards.png (all cards). Numbers are examples."""
import math, os, subprocess, sys
OUT = sys.argv[1]; HERE = os.path.dirname(os.path.abspath(__file__))
I = '#F4EDDF'; R = '#FF5A3C'; K = '#14110E'; CR = '#F0E4CB'; DIM = '#3A352E'
def t(s, y, size, fill, x=225, w=700, a='middle'): return f'<text x="{x}" y="{y}" font-size="{size}" fill="{fill}" font-weight="{w}" text-anchor="{a}">{s}</text>'
def big(n, unit, y, size, fill): return f'<text x="225" y="{y}" font-size="{size}" fill="{fill}" font-weight="700" text-anchor="middle">{n}<tspan font-size="{size*.5:.0f}" dx="10">{unit}</tspan></text>'
def bg(f): return f'<rect width="450" height="450" fill="{f}"/>'
def lin(i, *st): return f'<linearGradient id="{i}" x1="0" y1="0" x2="0" y2="1">' + ''.join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in st) + '</linearGradient>'
def at(a, r, cx=225, cy=225): q = math.radians(a - 90); return cx + r * math.cos(q), cy + r * math.sin(q)
def tick(a, r1, r2, w, c): x, y = at(a, r1); u, v = at(a, r2); return f'<path d="M{x:.1f} {y:.1f}L{u:.1f} {v:.1f}" stroke="{c}" stroke-width="{w}" stroke-linecap="round"/>'
def arc(a, b, r, w, c, cy=225): x, y = at(a, r, cy=cy); u, v = at(b, r, cy=cy); return f'<path d="M{x:.1f} {y:.1f}A{r} {r} 0 {int(b - a > 180)} 1 {u:.1f} {v:.1f}" fill="none" stroke="{c}" stroke-width="{w}"/>'
def ring(on, c, off=DIM): return ''.join(tick(a, 196 if a % 30 else 186, 216, 5 if a % 30 else 8, c if a < on else off) for a in range(0, 360, 6))
def arrow(d, c, y=122, s=1.0): return f'<g transform="translate(225 {y}) rotate({d}) scale({s})"><path d="M0 -66L50 52L0 26L-50 52Z" fill="{c}" stroke="{c}" stroke-width="8" stroke-linejoin="round"/></g>'
ICON = dict(pump="M5 20V5H13V20M3 20H15M13 10H16V16A2 2 0 0 0 20 16V9L17 6M7 9H11", home="M4 11L12 4L20 11V20H14V14H10V20H4Z",
    tool="M14 7A4 4 0 0 1 19 4L16 7L17 8L20 5A4 4 0 0 1 15 11L7 20L4 17L13 9A4 4 0 0 1 14 7", cup="M5 9H17V14A5 5 0 0 1 12 19H10A5 5 0 0 1 5 14ZM17 10H19A2 2 0 0 1 19 15H17M9 3V6M13 3V6")
def icon(n, c, y=372, s=2.1, x=225): return f'<g transform="translate({x-12*s} {y-12*s+12}) scale({s})"><path d="{ICON[n]}" fill="none" stroke="{c}" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></g>'
def stripes(y, h=11, g=5): return ''.join(f'<rect x="0" y="{y+i*(h+g)}" width="450" height="{h}" fill="{c}"/>' for i, c in enumerate(['#C8402C', '#E08A3A', '#E9C46A']))
def sun(y, r, back, clip): return lin('su', (0, '#F2B84B'), (1, '#C8362B')) + f'<circle cx="225" cy="{y}" r="{r}" fill="url(#su)"/>' + ''.join(f'<rect x="60" y="{a}" width="330" height="{h}" fill="{back}"/>' for a, h in clip)
def needle(a, c, cy=225, r=150): x, y = at(a, r, cy=cy); return f'<path d="M225 {cy}L{x:.1f} {y:.1f}" stroke="{c}" stroke-width="10" stroke-linecap="round"/><circle cx="225" cy="{cy}" r="16" fill="{c}"/>'
def tank(c, off, hot): return arc(-70, -46, 172, 24, hot, 214) + arc(-44, 26, 172, 24, c, 214) + arc(28, 70, 172, 24, off, 214)
grey = lambda i: lin(i, (0, '#3B4044'), (1, '#131517')) + bg(f'url(#{i})')

PUMP = bg('#C93A25') + arrow(38, CR) + big('1.2', 'km', 292, 118, CR) + t('Shell', 340, 42, '#FFD9C4', w=600) + icon('pump', CR, 374, 1.9)
FUEL = bg('#EFE6D3') + tank(K, '#CFC4AC', '#C93A25') + icon('pump', K, 128, 3.0) + big('180', 'km', 290, 128, K) + t('left in the tank', 344, 42, '#6B5F4C', w=600)
SUN = bg('#111B2B') + sun(150, 100, '#111B2B', ((150, 4), (168, 7), (188, 80))) + '<path d="M70 196H380" stroke="#E9C46A" stroke-width="4"/>' + big('1', 'h 10', 306, 120, CR) + t('of daylight left', 358, 42, '#B9C6DA', w=600)
STYLES = [
 ('A', 'Dial', 'Same as the arrow screen',
  bg('#000') + ring(150, R) + arrow(38, R, 128, .8) + big('1.2', 'km', 292, 112, I) + t('Shell', 342, 42, '#B8AE9C', w=600),
  bg('#000') + ring(216, I) + icon('pump', R, 110, 3.4) + big('180', 'km', 282, 116, I) + t('left in the tank', 336, 40, '#B8AE9C', w=600),
  bg('#000') + ring(96, '#E9C46A') + sun(136, 56, '#000', ((140, 3), (152, 5), (166, 40))) + big('1', 'h 10', 280, 112, I) + t('of daylight left', 334, 40, '#B8AE9C', w=600)),
 ('B', 'Retro', 'Grey with the tank stripes',
  grey('g1') + arrow(38, CR, 118, .9) + big('1.2', 'km', 276, 116, CR) + stripes(300) + t('Shell', 392, 42, CR, w=600),
  grey('g2') + icon('pump', CR, 100, 3.6) + big('180', 'km', 276, 116, CR) + stripes(300) + t('in the tank', 392, 40, CR, w=600),
  grey('g3') + sun(130, 70, '#2C3033', ((128, 3), (142, 5), (158, 50))) + big('1', 'h 10', 276, 116, CR) + stripes(300) + t('of daylight', 392, 40, CR, w=600)),
 ('C', 'Colour', 'Every card has its own colour', PUMP, FUEL, SUN)]

def place(a, r, name, c, dy=-22): x, y = at(a, r); return f'<circle cx="{x:.0f}" cy="{y:.0f}" r="13" fill="{c}"/>' + t(name, y + dy, 36, I, x=round(x))
def road():
    seg = [(250, 214, '#5DBB7A'), (210, 178, '#5DBB7A'), (174, 144, '#E9B44C'), (140, 114, '#E5432D'), (110, 88, '#E5432D')]
    w = lambda y: 20 + (y - 80) * .62
    return ''.join(f'<path d="M{225-w(a):.0f} {a}L{225+w(a):.0f} {a}L{225+w(b):.0f} {b}L{225-w(b):.0f} {b}Z" fill="{c}"/>' for a, b, c in seg)
CARDS = [
 ('1', 'Nearest pump', 'Arrow points to it', 'Twice: show the way there', PUMP),
 ('2', 'Fuel left', 'You set how far a tank goes', 'Twice: "I filled up"', FUEL),
 ('3', 'Way home', 'Arrow points home', 'Twice: show the way there', bg('#12382C') + arrow(-52, CR) + big('8.4', 'km', 292, 118, CR) + t('Home', 340, 42, '#E0B45C', w=600) + icon('home', '#E0B45C', 374, 1.9)),
 ('4', 'My places', 'Saved places around you', 'Twice: pick the next one', bg('#0E1A1F') + ''.join(f'<circle cx="225" cy="225" r="{r}" fill="none" stroke="#2B4650" stroke-width="3"/>' for r in (75, 140, 205)) + arrow(0, CR, 225, .42) + place(-52, 158, 'Home', '#5DBB7A') + place(48, 150, 'Work', '#E9B44C') + place(128, 120, 'Gym', R, 48) + place(212, 158, 'Food', '#7FB7E6')),
 ('5', 'Repair shop', 'For a puncture or a breakdown', 'Twice: the next nearest', bg('#E3A72F') + arrow(118, K) + big('900', 'm', 292, 118, K) + t('Bike repair', 340, 42, '#5A3D08', w=600) + icon('tool', K, 374, 1.9)),
 ('6', 'Chai break', 'Time since you last stopped', 'Twice: way to a cafe', bg('#4A2A1A') + icon('cup', '#F0C48A', 118, 4.6) + big('1', 'h 20', 280, 120, CR) + t('since a break', 332, 42, '#F0C48A', w=600) + t('Cafe 400 m', 384, 36, CR, w=600)),
 ('7', 'Road ahead', 'From your own past rides', 'Twice: mark a bad spot', bg('#1B1E20') + road() + big('400', 'm', 344, 100, CR) + t('to rough road', 392, 38, '#F08A72', w=600)),
 ('8', 'Daylight', 'Works out sunset by itself', 'Twice: back to main screen', SUN),
 ('9', 'This ride', 'Drawn as you ride', 'Twice: back to main screen', bg('#EFE6D3') + '<path d="M92 166C120 96 160 190 200 132S262 70 292 120S340 150 356 96" fill="none" stroke="#C93A25" stroke-width="13" stroke-linecap="round"/><circle cx="92" cy="166" r="15" fill="#14110E"/><circle cx="356" cy="96" r="15" fill="#C93A25"/>' + big('24', 'km', 296, 132, K) + t('48 minutes', 350, 44, '#6B5F4C', w=600)),
 ('10', 'Lean', 'Tilts with the bike', 'Twice: clear the best', bg('#2F6B8A') + '<g transform="rotate(-24 225 270)"><rect x="-150" y="270" width="750" height="400" fill="#3A241A"/><path d="M-100 270H550" stroke="#F0E4CB" stroke-width="7"/></g>' + t('24°', 196, 140, '#FFFFFF', x=218) + t('best 31°', 362, 46, '#F0C48A', w=600)),
 ('11', 'Height', "Phone's pressure sensor", 'Twice: start again from 0', lin('hh', (0, '#E08A3A'), (1, '#7A2E3A')) + bg('url(#hh)') + '<path d="M-10 262L96 128L160 206L258 74L372 214L420 170L470 262V460H-10Z" fill="#3B1A2B"/><path d="M258 74L222 122L246 136L262 118L284 134L298 122Z" fill="#F0E4CB"/>' + big('612', 'm', 320, 112, CR) + t('up 58 m today', 372, 40, '#F0C48A', w=600)),
 ('12', 'Music', 'What is playing on the phone', 'Twice: next song', bg('#4B1E4F') + ''.join(f'<rect x="{104+i*28}" y="{140-h/2}" width="16" height="{h}" rx="8" fill="#F29BC0"/>' for i, h in enumerate((34, 70, 108, 62, 124, 84, 48, 96, 40))) + t('Song name', 280, 84, CR) + t('Artist', 338, 46, '#F29BC0', w=600)),
]
PINP = "M12 21C10 17 5 14 5 9.5A7 7 0 0 1 19 9.5C19 14 14 17 12 21ZM12 9.5V9.6"
CALL = "M6 4H9L11 9L8.5 10.5A11 11 0 0 0 13.5 15.5L15 13L20 15V18A2 2 0 0 1 18 20A14 14 0 0 1 4 6A2 2 0 0 1 6 4"
BULB = "M9 18H15M10 21H14M12 3A6 6 0 0 0 8.5 14C9 14.5 9 15 9 16H15C15 15 15 14.5 15.5 14A6 6 0 0 0 12 3"
def art(d, c, s=5.0, y=120): return f'<g transform="translate({225-12*s} {y-12*s}) scale({s})"><path d="{d}" fill="none" stroke="{c}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></g>'
def chain(c): return ''.join(f'<rect x="{85+i*58}" y="{104 if i % 2 else 98}" width="50" height="{28 if i % 2 else 40}" rx="{14 if i % 2 else 20}" fill="none" stroke="{c}" stroke-width="9"/>' for i in range(5))
MORE = [
 ('A', 'Save this spot', 'A view or a cafe you liked', 'Twice: save it to the phone', bg('#0F6B66') + art(PINP, CR, 6.2, 128) + t('Save', 296, 112, CR) + t('this spot', 350, 46, '#A9E0D6', w=600)),
 ('B', 'Missed call', 'Only shows if someone called', 'Twice: clear it', bg('#1F4FA3') + art(CALL, CR, 5.4, 124) + t('Name', 292, 108, CR) + t('called 5 min ago', 346, 42, '#BFD3F5', w=600)),
 ('C', 'Chain care', 'Counts km from your rides', 'Twice: "I oiled it"', bg('#6B7075') + chain(CR) + big('320', 'km', 282, 120, '#FFFFFF') + t('to chain oil', 338, 44, '#E4E0D4', w=600)),
 ('D', 'Last places', 'Where you went lately', 'Twice: show the way there', bg('#7A4FA0') + arrow(62, CR) + big('5.6', 'km', 292, 118, CR) + t('Last place', 342, 42, '#E2CDF5', w=600)),
 ('E', 'Almost home', 'Talks to your smart home', 'Twice: lights on at home', bg('#F2B84B') + art(BULB, K, 6.0, 122) + t('Lights', 294, 112, K) + t('on at home', 348, 46, '#5A3D08', w=600)),
 ('F', 'Clock', 'Big time, phone battery below', 'Twice: back to main screen', bg('#D9DCDE') + t('7:42', 250, 180, K) + t('Phone 64%', 330, 50, '#4A4F54', w=600)),
]
def page(name, w, h, body):
    html = f'''<!doctype html><meta charset=utf-8><style>@font-face{{font-family:S;font-weight:700;src:url({HERE}/../dial/assets/saira_bold.ttf)}}@font-face{{font-family:S;font-weight:600;src:url({HERE}/../dial/assets/saira_semibold.ttf)}}
body{{margin:0;background:#F7F5F1}}svg{{display:block;font-family:S}}</style><svg width="{w}" height="{h}"><defs><clipPath id="round"><circle cx="225" cy="225" r="225"/></clipPath></defs>{body}</svg>'''
    open(f'{OUT}/{name}.html', 'w').write(html)
    subprocess.run(['/Applications/Google Chrome.app/Contents/MacOS/Google Chrome', '--headless', '--disable-gpu', '--allow-file-access-from-files', '--hide-scrollbars', f'--window-size={w},{h}', f'--screenshot={OUT}/{name}.png', f'file://{OUT}/{name}.html'], stderr=subprocess.DEVNULL, timeout=40)
def disc(x, y, b): return f'<g transform="translate({x} {y})"><g clip-path="url(#round)">{b}</g></g>'
page('styles', 1800, 1480, ''.join(t(f'{k}  {n}', 200 + r*490, 50, '#1A1815', x=30, a='start') + t(d, 246 + r*490, 26, '#5B554C', x=30, a='start', w=600) + ''.join(disc(390 + i*468, 15 + r*490, b) for i, b in enumerate(cs)) for r, (k, n, d, *cs) in enumerate(STYLES)))
page('cards', 1930, 1800, ''.join(disc(25 + i%4*480, 20 + i//4*595, b) + t(f'{k}  {n}', 512 + i//4*595, 36, '#1A1815', x=30 + i%4*480, a='start') + t(d, 545 + i//4*595, 25, '#5B554C', x=30 + i%4*480, a='start', w=600) + t(a, 577 + i//4*595, 25, '#C2341D', x=30 + i%4*480, a='start', w=600) for i, (k, n, d, a, b) in enumerate(CARDS)))
page('more', 1450, 1210, ''.join(disc(25 + i%3*480, 20 + i//3*595, b) + t(f'{k}  {n}', 512 + i//3*595, 36, '#1A1815', x=30 + i%3*480, a='start') + t(d, 545 + i//3*595, 25, '#5B554C', x=30 + i%3*480, a='start', w=600) + t(a, 577 + i//3*595, 25, '#C2341D', x=30 + i%3*480, a='start', w=600) for i, (k, n, d, a, b) in enumerate(MORE)))
