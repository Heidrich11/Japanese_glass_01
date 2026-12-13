"""공개 JLPT 어휘 목록(open-anki-jlpt-decks, MIT) + 기출 단어장(data/words_N*.csv) → data/vocab/jlpt_N*.csv

열: level, word, reading, markup, meaning_ko, meaning_en, kichul(기출 단어장에 있으면 1), source
- 같은 단어가 여러 레벨에 있으면 가장 쉬운 레벨에만 남긴다.
- 기출 단어장에만 있는 단어도 포함한다.
- 정렬: 기출(1) 먼저, 그다음 원래 순서 → 앱/생성기가 위에서부터 쓰면 빈출 단어부터 학습
"""
import csv, re, os
ROOT = os.path.join(os.path.dirname(__file__), '..')
LEVELS = ['N5', 'N4', 'N3', 'N2', 'N1']
KANJI = r'[一-鿿々〆ヶ]'

def kata2hira(s):
    return ''.join(chr(ord(c) - 0x60) if 'ァ' <= c <= 'ヶ' else c for c in s)

def furigana(word, reading):
    """踏む/ふむ → 踏[ふ]む , 取り消す/とりけす → 取[と]り消[け]す"""
    if not re.search(KANJI, word):
        return word
    parts = re.findall(KANJI + '+|[^一-鿿々〆ヶ]+', word)
    pat = ''.join('(.+?)' if re.match(KANJI, p) else '(' + re.escape(kata2hira(p)) + ')' for p in parts)
    m = re.fullmatch(pat, kata2hira(reading))
    if not m:
        return f'{word}[{reading}]' if all(re.match(KANJI, c) for c in word) else ''
    return ''.join(f'{p}[{g}]' if re.match(KANJI, p) else p for p, g in zip(parts, m.groups()))

def norm(w):
    return w.replace('～', '').replace('〜', '').strip()

# 기출 단어장
wb = {}
for lv in LEVELS:
    for r in csv.DictReader(open(f'{ROOT}/data/words_{lv}.csv', encoding='utf-8')):
        wb.setdefault(norm(r['word']), dict(r, level=lv))

seen, out = set(), {lv: [] for lv in LEVELS}
for lv in LEVELS:
    for i, r in enumerate(csv.DictReader(open(f'{ROOT}/data/sources/{lv.lower()}.csv', encoding='utf-8'))):
        w = r['expression'].strip(); rd = r['reading'].strip()
        key = norm(w)
        if key in seen:
            continue
        seen.add(key)
        b = wb.get(key)
        out[lv].append(dict(level=lv, word=w, reading=rd, markup=furigana(w, rd),
                            meaning_ko=b['meaning_ko'] if b else '', meaning_en=r['meaning'],
                            kichul=1 if b else 0, source='open-jlpt' + ('+기출' if b else ''), _i=i))
# 기출 단어장에만 있는 단어
for key, b in wb.items():
    if key in seen:
        continue
    seen.add(key)
    lv = b['level']
    out[lv].append(dict(level=lv, word=b['word'], reading=b['reading'], markup=b['markup'], meaning_ko=b['meaning_ko'],
                        meaning_en='', kichul=1, source='기출', _i=10**6))

fields = ['level', 'word', 'reading', 'markup', 'meaning_ko', 'meaning_en', 'kichul', 'source']
tot = 0
for lv in LEVELS:
    rows = sorted(out[lv], key=lambda d: (-d['kichul'], d['_i']))
    with open(f'{ROOT}/data/vocab/jlpt_{lv}.csv', 'w', newline='', encoding='utf-8') as f:
        wr = csv.DictWriter(f, fieldnames=fields, extrasaction='ignore'); wr.writeheader(); wr.writerows(rows)
    k = sum(d['kichul'] for d in rows); nomk = sum(1 for d in rows if not d['markup'])
    tot += len(rows)
    print(f'{lv}: {len(rows):5d}개 (기출 {k}, 한국어 뜻 있음 {sum(1 for d in rows if d["meaning_ko"])}, markup 실패 {nomk})')
print('합계', tot)
