"""PC에서 안경 화면(480x398, 녹색 단색)을 미리 보기 — 앱과 같은 배치로 PNG 생성
사용: python tools/preview_hud.py out/decks/n4_sample.json 0 out/preview   (단어 index)"""
import sys, json, os
from PIL import Image, ImageDraw, ImageFont
W, H = 480, 398
G, D = (0, 255, 102), (0, 150, 60)
FONT = next((p for p in ['/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc', 'C:/Windows/Fonts/msgothic.ttc',
                         '/System/Library/Fonts/ヒラギノ角ゴシック W3.ttc'] if os.path.exists(p)), None)
BOLD = FONT.replace('Regular', 'Bold') if FONT and os.path.exists(FONT.replace('Regular', 'Bold')) else FONT

def f(frac, bold=False): return ImageFont.truetype(BOLD if bold else FONT, int(W * frac), index=0)

def wrap(d, text, font, width):
    lines = []
    import re
    for para in text.split('\n'):
        cur = ''
        for unit in re.findall(r'(?:.\u2060)+.|.', para):   # word joiner 묶음은 한 덩어리
            u = unit.replace('\u2060', '')
            if d.textlength(cur + u, font=font) > width and cur:
                lines.append(cur); cur = u
            else: cur += u
        lines.append(cur)
    return lines

def screen(status, main, mainfrac, sub1, sub2, footer, path):
    im = Image.new('RGB', (W, H), 'black'); d = ImageDraw.Draw(im)
    pad = int(W * .035); y = pad // 2; tw = W - 2 * pad
    for text, fr, col, bold, gapb in [(status, .036, D, False, .02), (main, mainfrac, G, True, .025), (sub1, .046, G, False, .012), (sub2, .046, G, False, 0)]:
        if not text: y += int(W * gapb); continue
        fo = f(fr, bold)
        for ln in wrap(d, text, fo, tw):
            d.text((pad, y), ln, font=fo, fill=col); y += int(W * fr * 1.3)
        y += int(W * gapb)
    d.text((pad, H - pad - int(W * .03)), footer, font=f(.03), fill=D)
    im.save(path)

deck = json.load(open(sys.argv[1], encoding='utf-8'))
wi = int(sys.argv[2]) if len(sys.argv) > 2 else 0
out = sys.argv[3] if len(sys.argv) > 3 else 'preview'
os.makedirs(out, exist_ok=True)
w = deck['words'][wi]; n = len(deck['words'])
screen(f"{deck['level']}  {wi+1}/{n}  ·  단어", w['disp'], .1, w['hangul'], f"{w['ko']}  ·  {w['pos']}", '입력: -', f'{out}/1_word.png')
s = w['sentences'][0]
screen(f"{deck['level']}  {wi+1}/{n}  ·  예문 1/5", s['disp'], .066, s['hangul'], s['ko'], '입력: key DPAD_RIGHT(22)', f'{out}/2_sentence.png')
notes = '\n'.join(f"{x['disp']}  {x['ko']}" + (f"\n   └ {x['form_disp']} : {x['form_ko']}" if x.get('form_disp') else '') for x in s['notes'])
screen(f"{deck['level']}  {wi+1}/{n}  ·  해설 1/5", '주요 단어', .05, notes, '', '입력: key DPAD_RIGHT(22)', f'{out}/3_notes.png')
print('saved', out)
