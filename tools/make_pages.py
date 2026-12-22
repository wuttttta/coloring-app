#!/usr/bin/env python3
"""Source of every coloring page. All drawings are original, written here as SVG.

Run:  python3 tools/make_pages.py            (needs chromium + Pillow + numpy)
Writes app/src/main/assets/pages/NN_name.png (grey line art, black = line) and regions.txt
(the number of fillable regions per page, which the unit test checks the app's own
region finder against). --preview DIR also writes randomly filled previews.
"""
import math, os, subprocess, sys, tempfile, random
import numpy as np
from PIL import Image

W, H = 1600, 1200
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'app/src/main/assets/pages')

STYLE = ('<style>*{fill:#fff;stroke:#000;stroke-width:11;stroke-linejoin:round;stroke-linecap:round;'
         'vector-effect:non-scaling-stroke}.n{fill:none}.k{fill:#000}</style>')


def mir(s):
    return s + f'<g transform="translate({W} 0) scale(-1 1)">{s}</g>'

def cloud(x, y, s=1.0):
    return (f'<path transform="translate({x} {y}) scale({s})" d="M0 0 a45 45 0 0 1 60 -50 a60 60 0 0 1 110 -15 '
            f'a50 50 0 0 1 80 55 a40 40 0 0 1 -15 78 h-225 a40 40 0 0 1 -10 -68 z"/>')

def sun(x, y, r, n=10):
    o = ''
    for i in range(n):
        a = 2 * math.pi * i / n
        d = 0.2
        p = [(x + r * 1.22 * math.cos(a - d), y + r * 1.22 * math.sin(a - d)),
             (x + r * 1.85 * math.cos(a), y + r * 1.85 * math.sin(a)),
             (x + r * 1.22 * math.cos(a + d), y + r * 1.22 * math.sin(a + d))]
        o += '<polygon points="%s"/>' % ' '.join('%.0f,%.0f' % q for q in p)
    return o + f'<circle cx="{x}" cy="{y}" r="{r}"/>'

def star(x, y, r):
    p = []
    for i in range(10):
        a = -math.pi / 2 + math.pi * i / 5
        rr = r if i % 2 == 0 else r * 0.45
        p.append('%.0f,%.0f' % (x + rr * math.cos(a), y + rr * math.sin(a)))
    return '<polygon points="%s"/>' % ' '.join(p)

def heart(x, y, s=1.0):
    return (f'<path transform="translate({x} {y}) scale({s})" d="M50 110 C50 90 0 70 0 30 C0 -10 50 -10 50 22 '
            f'C50 -10 100 -10 100 30 C100 70 50 90 50 110 Z"/>')

def flower(x, y, r):
    o = f'<path class="n" d="M{x} {y} V{y + 3 * r}"/>'
    for i in range(5):
        a = -math.pi / 2 + 2 * math.pi * i / 5
        o += '<circle cx="%.0f" cy="%.0f" r="%.0f"/>' % (x + 0.85 * r * math.cos(a), y + 0.85 * r * math.sin(a), 0.6 * r)
    return o + f'<circle cx="{x}" cy="{y}" r="{0.5 * r:.0f}"/>'

def hill(y, dip=70):
    return f'<path d="M-20 {y} Q800 {y - dip} 1620 {y} V1220 H-20 Z"/>'

def waves(y, amp=60):
    d = f'M-20 {y} Q80 {y - amp} 180 {y}'
    for x in range(380, 1800, 200):
        d += f' T{x} {y}'
    return f'<path d="{d} V1220 H-20 Z"/>'

def clip(shape_attrs, tag, inner, cid='c'):
    """inner lines clipped to a shape, with the shape's outline redrawn on top."""
    return (f'<clipPath id="{cid}"><{tag} {shape_attrs}/></clipPath><{tag} {shape_attrs}/>'
            f'<g clip-path="url(#{cid})">{inner}</g><{tag} class="n" {shape_attrs}/>')

def eye(x, y, r, dx=0, dy=0):
    return f'<circle cx="{x}" cy="{y}" r="{r}"/><circle class="k" cx="{x + dx}" cy="{y + dy}" r="{r * 0.45:.0f}"/>'

def birds(x, y):
    return f'<path class="n" d="M{x} {y} q30 -35 60 0 q30 -35 60 0"/>'


PAGES = {}

PAGES['blank'] = ''

PAGES['cat'] = (
    hill(1010) + sun(1380, 190, 85) + cloud(150, 230) +
    '<path d="M1000 900 C1230 920 1300 700 1190 590 C1150 550 1090 590 1130 640 C1190 720 1130 830 990 820 Z"/>'
    '<ellipse cx="800" cy="820" rx="250" ry="270"/><ellipse cx="800" cy="880" rx="140" ry="180"/>'
    '<ellipse cx="680" cy="1075" rx="95" ry="50"/><ellipse cx="920" cy="1075" rx="95" ry="50"/>'
    + mir('<path d="M590 330 L550 120 L750 240 Z"/><path d="M612 285 L592 185 L690 245 Z"/>') +
    '<ellipse cx="800" cy="420" rx="265" ry="225"/>'
    + mir(eye(695, 400, 46, 4, 6) + '<path class="n" d="M610 490 L470 460 M610 520 L470 535"/>') +
    '<path d="M770 470 H830 L800 505 Z"/>'
    '<path class="n" d="M800 505 Q800 550 750 550 M800 505 Q800 550 850 550"/>'
)

PAGES['fish'] = (
    '<path d="M-20 1060 Q200 990 400 1060 T800 1060 T1200 1060 T1620 1060 V1220 H-20 Z"/>'
    '<path d="M190 1050 C140 940 260 890 200 770 C310 870 220 950 280 1050 Z"/>'
    '<path d="M1380 1050 C1330 960 1440 900 1390 800 C1490 880 1410 960 1460 1050 Z"/>'
    + star(1150, 1010, 70) +
    '<path d="M1130 600 L1420 400 Q1340 600 1420 800 Z"/>'
    '<path d="M620 420 Q800 200 1000 420 Z"/><path d="M700 790 Q800 950 920 800 Z"/>'
    + clip('cx="800" cy="600" rx="380" ry="230"', 'ellipse',
           '<path class="n" d="M570 300 Q650 600 570 900 M720 300 Q800 600 720 900 M880 300 Q960 600 880 900 M1030 300 Q1100 600 1030 900"/>') +
    eye(500, 545, 46, -6, 4) + '<path class="n" d="M440 660 Q480 700 530 665"/>'
    '<circle cx="290" cy="360" r="42"/><circle cx="230" cy="240" r="30"/><circle cx="330" cy="150" r="22"/>'
    '<circle cx="1300" cy="250" r="36"/><circle cx="1240" cy="140" r="24"/>'
)

PAGES['butterfly'] = (
    cloud(120, 200, 0.9) + cloud(1230, 180, 0.9) + flower(180, 980, 55) + flower(1420, 1000, 55) +
    mir('<path d="M800 560 C700 240 300 140 220 380 C160 560 500 690 800 620 Z"/>'
        '<path d="M800 620 C560 640 330 760 400 940 C470 1090 740 980 800 700 Z"/>'
        '<circle cx="430" cy="400" r="72"/><circle cx="610" cy="480" r="42"/><circle cx="550" cy="840" r="62"/>'
        '<path class="n" d="M780 340 Q720 200 640 190"/><circle cx="632" cy="186" r="18"/>') +
    '<ellipse cx="800" cy="660" rx="46" ry="240"/>'
    '<path class="n" d="M756 600 H844 M758 700 H842 M764 800 H836"/>'
    '<circle cx="800" cy="385" r="62"/><circle class="k" cx="778" cy="375" r="8"/><circle class="k" cx="822" cy="375" r="8"/>'
    '<path class="n" d="M780 400 Q800 420 820 400"/>'
)

PAGES['flower'] = (
    hill(1040) + sun(1380, 200, 85) + cloud(130, 230) +
    '<path d="M775 1000 V560 H825 V1000 Z"/>'
    '<path d="M825 800 C900 700 1050 700 1100 760 C1020 860 900 860 825 800 Z"/>'
    '<path d="M775 880 C700 780 550 780 500 840 C580 940 700 940 775 880 Z"/>'
    + ''.join(f'<ellipse cx="800" cy="190" rx="78" ry="135" transform="rotate({i * 36} 800 400)"/>' for i in range(10)) +
    '<circle cx="800" cy="400" r="135"/><circle class="k" cx="755" cy="375" r="12"/><circle class="k" cx="845" cy="375" r="12"/>'
    '<path class="n" d="M745 425 Q800 480 855 425"/>'
    '<path d="M640 980 H960 L920 1160 H680 Z"/><rect x="610" y="920" width="380" height="70" rx="18"/>'
)

PAGES['car'] = (
    sun(1380, 190, 80) + cloud(250, 240) + cloud(760, 130, 0.8) +
    '<path d="M-20 900 Q400 560 820 900 Z"/><path d="M700 900 Q1200 620 1620 900 Z"/>'
    '<path d="M-20 880 H1620 V1220 H-20 Z"/>'
    + ''.join(f'<rect x="{x}" y="1070" width="170" height="34" rx="10"/>' for x in (80, 500, 920, 1340)) +
    '<path d="M250 880 V700 Q250 640 320 630 L520 610 L640 440 Q660 410 700 410 H1020 Q1060 410 1085 440 L1210 620 L1330 650 Q1390 665 1390 730 V880 Z"/>'
    '<path d="M670 470 H810 V610 H580 Z"/><path d="M860 470 H1030 L1130 610 H860 Z"/>'
    '<path class="n" d="M835 610 V880"/><rect x="880" y="660" width="64" height="24" rx="12"/>'
    '<ellipse cx="1345" cy="725" rx="30" ry="40"/><rect x="250" y="700" width="42" height="72" rx="10"/>'
    '<circle cx="500" cy="860" r="112"/><circle cx="500" cy="860" r="52"/>'
    '<circle cx="1140" cy="860" r="112"/><circle cx="1140" cy="860" r="52"/>'
)

PAGES['rocket'] = (
    star(250, 250, 62) + star(1370, 720, 52) + star(300, 820, 48) + star(1180, 1020, 42) + star(450, 540, 38) + star(1120, 120, 36) +
    '<circle cx="1290" cy="330" r="135"/><circle cx="1240" cy="290" r="36"/><circle cx="1335" cy="385" r="26"/>'
    '<path d="M680 880 Q800 1300 920 880 Z"/><path d="M730 880 Q800 1120 870 880 Z"/>'
    + mir('<path d="M640 680 L470 930 L640 880 Z"/>') +
    clip('d="M800 110 C620 300 620 600 640 900 H960 C980 600 980 300 800 110 Z"', 'path',
         '<path class="n" d="M600 370 Q800 320 1000 370 M600 790 Q800 830 1000 790"/>') +
    '<circle cx="800" cy="545" r="95"/><circle cx="800" cy="545" r="60"/>'
)

PAGES['house'] = (
    sun(210, 200, 85) + cloud(1150, 170) + birds(560, 170) +
    hill(960) +
    '<rect x="1250" y="700" width="72" height="270"/><circle cx="1286" cy="590" r="175"/>'
    '<rect x="990" y="270" width="84" height="190"/>'
    '<rect x="450" y="520" width="700" height="440"/><path d="M370 545 L800 215 L1230 545 Z"/>'
    '<rect x="740" y="720" width="124" height="240" rx="12"/><circle class="k" cx="838" cy="850" r="10"/>'
    + ''.join(f'<rect x="{x}" y="620" width="150" height="150"/><path class="n" d="M{x + 75} 620 V770 M{x} 695 H{x + 150}"/>' for x in (520, 930)) +
    '<circle cx="800" cy="420" r="52"/>'
    '<path d="M740 960 Q700 1100 600 1220 H1020 Q900 1100 864 960 Z"/>'
    + flower(300, 1010, 42)
)

PAGES['ladybug'] = (
    sun(230, 200, 85) + cloud(1150, 190) + hill(1040, 40) + flower(220, 960, 48) + flower(1400, 980, 48) +
    '<path class="n" d="M560 560 L440 480 M520 700 L380 700 M570 850 L450 930 M1040 560 L1160 480 M1080 700 L1220 700 M1030 850 L1150 930"/>'
    + mir('<path class="n" d="M750 290 Q700 190 640 180"/><circle cx="632" cy="176" r="18"/>') +
    '<circle cx="800" cy="400" r="135"/>' + mir(eye(745, 340, 30, 3, 3)) +
    '<circle cx="800" cy="690" r="285"/><path class="n" d="M800 405 V975"/>'
    + mir('<circle cx="680" cy="560" r="52"/><circle cx="640" cy="750" r="58"/><circle cx="720" cy="890" r="40"/>')
)

PAGES['snail'] = (
    sun(240, 200, 85) + cloud(1100, 180) + hill(1010, 40) + flower(170, 930, 45) +
    '<path d="M260 1000 Q260 900 420 900 H1300 Q1360 900 1360 800 V620 Q1360 520 1430 520 Q1500 520 1500 620 V820 Q1500 1000 1300 1000 Z"/>'
    '<path class="n" d="M1400 525 L1375 410 M1460 525 L1495 410"/><circle cx="1372" cy="385" r="30"/><circle cx="1500" cy="385" r="30"/>'
    '<circle class="k" cx="1374" cy="383" r="10"/><circle class="k" cx="1502" cy="383" r="10"/>'
    '<path class="n" d="M1400 640 Q1430 670 1465 640"/>'
    + ''.join(f'<circle cx="{780 - (300 - r) // 6}" cy="{650 + (300 - r) // 5}" r="{r}"/>' for r in (300, 220, 140, 62))
)

PAGES['icecream'] = (
    heart(220, 260, 1.3) + heart(1250, 220, 1.1) + star(300, 800, 60) + star(1300, 760, 70) + heart(1180, 980, 0.9) + star(420, 1040, 40) +
    '<circle cx="800" cy="95" r="52"/><path class="n" d="M800 45 Q830 8 885 14"/>'
    '<circle cx="800" cy="270" r="155"/><circle cx="685" cy="455" r="165"/><circle cx="915" cy="455" r="165"/>'
    + clip('d="M620 610 H980 L800 1150 Z"', 'path',
           '<path class="n" d="M700 560 L960 1000 M560 620 L900 1150 M900 560 L640 1000 M1040 620 L700 1150"/>') +
    '<rect x="585" y="565" width="430" height="64" rx="32"/>'
    + ''.join(f'<rect x="{x}" y="{y}" width="56" height="22" rx="11" transform="rotate({a} {x + 28} {y + 11})"/>'
              for x, y, a in ((740, 200, 30), (820, 290, -40), (620, 400, 60), (700, 490, -20), (900, 380, 20), (960, 480, -50)))
)

PAGES['owl'] = (
    '<circle cx="1360" cy="220" r="115"/><circle cx="1320" cy="190" r="28"/><circle cx="1395" cy="260" r="20"/>'
    + star(250, 200, 55) + star(480, 420, 36) + star(1250, 620, 42) + star(160, 640, 40) +
    '<rect x="-20" y="980" width="1640" height="80"/>'
    '<path d="M180 980 C120 900 160 830 250 820 C290 890 260 950 180 980 Z"/>'
    '<path d="M1420 980 C1480 900 1440 830 1350 820 C1310 890 1340 950 1420 980 Z"/>'
    + mir('<path d="M560 380 L530 190 L700 290 Z"/>') +
    '<ellipse cx="800" cy="620" rx="300" ry="365"/><ellipse cx="800" cy="740" rx="180" ry="220"/>'
    '<path class="n" d="M700 700 q30 30 60 0 M840 700 q30 30 60 0 M770 780 q30 30 60 0 M700 860 q30 30 60 0 M840 860 q30 30 60 0"/>'
    + mir('<path d="M515 520 C390 650 410 850 540 930 C570 800 565 650 515 520 Z"/>'
          '<circle cx="690" cy="465" r="112"/><circle cx="690" cy="465" r="56"/><circle class="k" cx="695" cy="470" r="24"/>') +
    '<path d="M765 560 H835 L800 635 Z"/>'
    '<ellipse cx="715" cy="985" rx="55" ry="30"/><ellipse cx="885" cy="985" rx="55" ry="30"/>'
)

PAGES['turtle'] = (
    sun(240, 200, 85) + cloud(1050, 170) + hill(1000, 40) + flower(1420, 900, 45) +
    '<ellipse cx="520" cy="900" rx="82" ry="112"/><ellipse cx="1040" cy="900" rx="82" ry="112"/>'
    '<path d="M330 820 L215 880 L350 890 Z"/>'
    '<ellipse cx="1230" cy="700" rx="150" ry="122"/>' + eye(1285, 665, 28, 4, 2) +
    '<path class="n" d="M1270 745 Q1320 770 1355 735"/>'
    + clip('d="M360 860 C360 370 1160 370 1160 860 Z"', 'path',
           '<polygon points="660,570 760,510 860,570 860,690 760,750 660,690"/>'
           '<path class="n" d="M660 570 L500 470 M760 510 V360 M860 570 L1020 470 M860 690 L1000 860 M660 690 L520 860 M760 750 V860"/>') +
    '<rect x="290" y="840" width="940" height="84" rx="42"/>'
)

PAGES['whale'] = (
    sun(1370, 190, 80) + cloud(180, 220) + cloud(900, 150, 0.8) + birds(1050, 340) +
    waves(800) +
    '<ellipse cx="650" cy="225" rx="28" ry="72"/><ellipse cx="560" cy="255" rx="28" ry="72" transform="rotate(-28 560 255)"/>'
    '<ellipse cx="740" cy="255" rx="28" ry="72" transform="rotate(28 740 255)"/>'
    + clip('d="M300 700 C300 400 700 330 1000 420 C1150 470 1250 560 1330 540 C1300 480 1320 400 1400 360 C1420 450 1500 470 1540 440 C1540 560 1440 640 1340 650 C1200 900 300 950 300 700 Z"', 'path',
           '<path class="n" d="M280 745 Q700 840 1300 690"/>') +
    eye(520, 610, 32, 3, 3) + '<path class="n" d="M340 705 Q420 745 500 710"/>'
    '<path d="M700 740 Q760 900 890 860 Q830 770 700 740 Z"/>'
)

PAGES['balloon'] = (
    sun(220, 200, 80) + cloud(1150, 200) + cloud(180, 560, 0.9) + cloud(1220, 640, 0.8) + birds(300, 400) +
    '<path d="M-20 1100 Q300 960 640 1100 Z"/><path d="M500 1100 Q1000 940 1620 1100 Z"/><path d="M-20 1100 H1620 V1220 H-20 Z"/>'
    + clip('d="M800 100 C500 100 420 380 480 560 C520 680 680 780 720 820 H880 C920 780 1080 680 1120 560 C1180 380 1100 100 800 100 Z"', 'path',
           '<path class="n" d="M800 100 C700 300 700 600 765 820 M800 100 C900 300 900 600 835 820 M800 100 C520 250 560 650 730 820 M800 100 C1080 250 1040 650 870 820"/>') +
    '<rect x="712" y="815" width="176" height="42" rx="12"/>'
    '<path class="n" d="M730 857 L742 950 M870 857 L858 950"/>'
    '<path d="M718 950 H882 L866 1085 H734 Z"/><path class="n" d="M726 1015 H874"/>'
)

PAGES['robot'] = (
    '<path d="M-20 1130 H1620 V1220 H-20 Z"/>' + star(260, 260, 60) + star(1340, 220, 50) + star(1380, 760, 44) + star(220, 760, 44) +
    '<path class="n" d="M800 150 V230"/><circle cx="800" cy="125" r="32"/>'
    '<rect x="556" y="320" width="50" height="100" rx="12"/><rect x="994" y="320" width="50" height="100" rx="12"/>'
    '<rect x="600" y="230" width="400" height="285" rx="40"/>' + mir(eye(710, 345, 52, 0, 4)) +
    '<rect x="700" y="435" width="200" height="44" rx="10"/><path class="n" d="M750 435 V479 M800 435 V479 M850 435 V479"/>'
    '<rect x="760" y="515" width="80" height="50"/>'
    + mir('<rect x="420" y="580" width="112" height="300" rx="50"/><circle cx="476" cy="915" r="62"/>'
          '<rect x="620" y="935" width="120" height="170" rx="16"/><rect x="580" y="1090" width="200" height="72" rx="30"/>') +
    '<rect x="540" y="560" width="520" height="385" rx="40"/><rect x="640" y="620" width="320" height="160" rx="22"/>'
    '<circle cx="700" cy="700" r="36"/><circle cx="800" cy="700" r="36"/><circle cx="900" cy="700" r="36"/>'
    '<rect x="640" y="820" width="320" height="62" rx="22"/>'
)

PAGES['dino'] = (
    sun(230, 200, 85) + cloud(620, 170, 0.9) +
    '<path d="M1160 960 L1330 520 H1440 L1620 960 Z"/><path d="M1330 520 Q1385 450 1440 520 L1462 610 Q1385 560 1305 610 Z"/>'
    + hill(990, 40) +
    '<path d="M520 740 C350 760 220 820 110 950 C300 900 420 900 580 900 Z"/>'
    '<rect x="610" y="850" width="115" height="230" rx="45"/><rect x="930" y="850" width="115" height="230" rx="45"/>'
    '<path d="M900 640 C960 500 980 380 990 300 C1000 200 1160 180 1200 260 C1230 330 1180 380 1110 380 C1090 480 1080 620 1030 780 Z"/>'
    '<ellipse cx="760" cy="740" rx="305" ry="200"/>'
    '<circle class="k" cx="1120" cy="268" r="16"/><path class="n" d="M1125 330 Q1170 342 1196 312"/>'
    '<circle cx="640" cy="680" r="46"/><circle cx="790" cy="640" r="36"/><circle cx="720" cy="790" r="40"/><circle cx="900" cy="740" r="32"/>'
    '<rect x="520" y="830" width="122" height="270" rx="50"/><rect x="840" y="830" width="122" height="270" rx="50"/>'
)

PAGES['sailboat'] = (
    sun(240, 200, 85) + cloud(1120, 170) + birds(420, 420) + birds(1250, 470) +
    '<rect x="785" y="170" width="30" height="580"/><path d="M815 175 L925 212 L815 250 Z"/>'
    '<path d="M840 290 L1180 690 H840 Z"/><path d="M760 320 V690 H470 Z"/>'
    '<path d="M400 740 H1220 L1120 960 H520 Z"/><path class="n" d="M428 800 H1192"/>'
    '<circle cx="650" cy="852" r="28"/><circle cx="800" cy="852" r="28"/><circle cx="950" cy="852" r="28"/>'
    + waves(930)
)

PAGES['mushroom'] = (
    cloud(140, 220) + cloud(1200, 160, 0.9) + hill(1020, 40) + flower(230, 930, 48) +
    '<path d="M700 620 C680 800 660 950 640 1030 H960 C940 950 920 800 900 620 Z"/>'
    '<path d="M340 640 C340 190 1260 190 1260 640 Q800 730 340 640 Z"/>'
    '<circle cx="600" cy="430" r="72"/><circle cx="850" cy="345" r="62"/><circle cx="1050" cy="500" r="66"/><circle cx="770" cy="565" r="40"/><circle cx="475" cy="575" r="34"/>'
    '<path d="M745 1030 V900 Q800 835 855 900 V1030 Z"/><circle cx="800" cy="770" r="42"/><path class="n" d="M800 728 V812 M758 770 H842"/>'
    '<rect x="1300" y="880" width="72" height="160" rx="20"/><path d="M1195 905 C1195 715 1477 715 1477 905 Z"/>'
    '<circle cx="1290" cy="820" r="26"/><circle cx="1385" cy="835" r="22"/>'
)

PAGES['cupcake'] = (
    heart(180, 240, 1.2) + star(1330, 280, 66) + heart(1280, 760, 1.0) + star(260, 780, 56) + star(1150, 120, 36) + heart(420, 80, 0.7) +
    '<ellipse cx="800" cy="1105" rx="430" ry="52"/>'
    + clip('d="M520 700 H1080 L1010 1100 H590 Z"', 'path',
           '<path class="n" d="M620 700 L655 1100 M710 700 L728 1100 M800 700 V1100 M890 700 L872 1100 M980 700 L945 1100"/>') +
    '<ellipse cx="800" cy="640" rx="335" ry="112"/><ellipse cx="800" cy="500" rx="255" ry="102"/><ellipse cx="800" cy="375" rx="165" ry="88"/>'
    '<circle cx="800" cy="245" r="66"/><path class="n" d="M800 180 Q820 120 880 110"/>'
    + ''.join(f'<rect x="{x}" y="{y}" width="56" height="22" rx="11" transform="rotate({a} {x + 28} {y + 11})"/>'
              for x, y, a in ((560, 640, 30), (700, 680, -30), (880, 690, 20), (1010, 630, -40), (640, 500, -20), (900, 520, 40), (760, 390, 20)))
)

PAGES['rainbow'] = (
    cloud(660, 150, 0.9) + birds(300, 200) + birds(1200, 260) +
    '<clipPath id="c"><rect x="0" y="0" width="1600" height="965"/></clipPath><g clip-path="url(#c)">'
    + ''.join(f'<circle cx="800" cy="950" r="{r}"/>' for r in (620, 540, 460, 380, 300, 220)) + '</g>'
    + sun(210, 190, 70) + hill(940, 50) +
    cloud(40, 890, 1.15) + cloud(1230, 890, 1.15) + flower(560, 1040, 40) + flower(1040, 1050, 40)
)

PAGES['teddy'] = (
    heart(170, 220, 1.2) + heart(1300, 260, 1.0) + star(1340, 800, 56) + star(230, 800, 50) +
    mir('<circle cx="600" cy="245" r="95"/><circle cx="600" cy="245" r="48"/>'
        '<ellipse cx="640" cy="1030" rx="115" ry="92"/><ellipse cx="640" cy="1040" rx="62" ry="50"/>'
        '<ellipse cx="500" cy="720" rx="90" ry="155" transform="rotate(25 500 720)"/>') +
    '<ellipse cx="800" cy="790" rx="262" ry="272"/><ellipse cx="800" cy="840" rx="150" ry="170"/>'
    '<circle cx="800" cy="400" r="232"/><ellipse cx="800" cy="475" rx="102" ry="82"/>'
    '<ellipse class="k" cx="800" cy="438" rx="36" ry="25"/><path class="n" d="M800 463 V495 M760 510 Q800 540 840 510"/>'
    '<circle class="k" cx="708" cy="360" r="22"/><circle class="k" cx="892" cy="360" r="22"/>'
    + mir('<path d="M800 650 L690 595 V705 Z"/>') + '<circle cx="800" cy="650" r="28"/>'
)

BARRIER = 128  # a pixel at least this dark (as alpha) is a line; must match RegionMap.BARRIER


def render(name, body, tmp):
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}">'
           f'{STYLE}<rect x="-20" y="-20" width="{W + 40}" height="{H + 40}" style="stroke:none"/>{body}</svg>')
    html = os.path.join(tmp, name + '.html')
    png = os.path.join(tmp, name + '.png')
    with open(html, 'w') as f:
        f.write('<!doctype html><html><body style="margin:0;overflow:hidden;background:#fff">' + svg + '</body></html>')
    subprocess.run(['chromium', '--headless', '--no-sandbox', '--disable-gpu', '--hide-scrollbars',
                    '--force-device-scale-factor=1', f'--window-size={W},{H}', f'--screenshot={png}', 'file://' + html],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    im = Image.open(png).convert('L')
    assert im.size == (W, H), im.size
    return im


def label(im):
    """4-connected regions of non-line pixels. Returns (label image, number of regions)."""
    free = (255 - np.asarray(im).astype(np.int32)) < BARRIER
    parent = [0]
    def find(a):
        while parent[a] != a:
            parent[a] = parent[parent[a]]
            a = parent[a]
        return a
    lab = np.zeros((H, W), np.int32)
    prev = []
    for y in range(H):
        row = free[y]
        d = np.diff(np.concatenate(([0], row.view(np.int8), [0])))
        starts, ends = np.nonzero(d == 1)[0], np.nonzero(d == -1)[0]
        cur = []
        j = 0
        for s, e in zip(starts, ends):
            me = len(parent); parent.append(me)
            while j < len(prev) and prev[j][1] <= s:
                j += 1
            k = j
            while k < len(prev) and prev[k][0] < e:
                ra, rb = find(me), find(prev[k][2])
                if ra != rb:
                    parent[max(ra, rb)] = min(ra, rb)
                k += 1
            cur.append((s, e, me))
            lab[y, s:e] = me
        prev = cur
    roots = np.array([find(i) for i in range(len(parent))], np.int32)
    lab = roots[lab]
    return lab, len(set(roots[1:].tolist()))


def main():
    preview = sys.argv[sys.argv.index('--preview') + 1] if '--preview' in sys.argv else None
    only = [a for a in sys.argv[1:] if a in PAGES]
    os.makedirs(OUT, exist_ok=True)
    if preview:
        os.makedirs(preview, exist_ok=True)
    counts = {}
    with tempfile.TemporaryDirectory() as tmp:
        for i, (name, body) in enumerate(PAGES.items()):
            fn = f'{i:02d}_{name}'
            if only and name not in only:
                continue
            im = render(name, body, tmp)
            im.save(os.path.join(OUT, fn + '.png'), optimize=True)
            lab, n = label(im)
            counts[fn] = n
            sizes = np.bincount(lab.ravel())
            small = int(((sizes > 0) & (sizes < 400)).sum())
            print(f'{fn}: {n} regions, {small} tiny (<400 px)')
            if preview:
                rnd = random.Random(7)
                pal = np.array([[255, 255, 255]] + [[rnd.randint(90, 255) for _ in range(3)] for _ in range(lab.max())], np.uint8)
                rgb = pal[lab]
                a = (255 - np.asarray(im).astype(np.float32))[..., None] / 255
                rgb = (rgb * (1 - a)).astype(np.uint8)
                Image.fromarray(rgb).resize((W // 2, H // 2), Image.LANCZOS).save(os.path.join(preview, fn + '.png'))
    if not only:
        with open(os.path.join(OUT, 'regions.txt'), 'w') as f:
            for fn, n in counts.items():
                f.write(f'{fn} {n}\n')


if __name__ == '__main__':
    main()
