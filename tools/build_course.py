"""N5+N4 60일 코스 덱 생성 → out/decks/course.json

- 대상: data/vocab/jlpt_N5.csv + jlpt_N4.csv 전체 (1,602단어)
- 하루 = N5 약 14개 + N4 약 13개 (레벨을 섞어서 쉬운 단어만 몰리지 않게)
- 예문이 작성된 단어(content_src/*.txt)를 레벨 안에서 먼저 배치 → 초반 일차는 모두 예문 있음
- 예문이 아직 없는 단어는 '단어 카드'(단어·읽기·한글 발음·뜻 + 음성)로만 나오고,
  content_src 에 예문을 추가한 뒤 다시 빌드하면 자동으로 채워진다.

사용: python tools/build_course.py [일수=60]
"""
import csv, glob, json, os, re, sys
sys.path.insert(0, os.path.dirname(__file__))
from build_content import parse, render, clip_id

ROOT = os.path.join(os.path.dirname(__file__), '..')
DAYS = int(sys.argv[1]) if len(sys.argv) > 1 else 60


def plain(markup):
    return re.sub(r'\[[^\]]*\]', '', markup).replace('_', '').strip()


def main():
    files = sorted(glob.glob(f'{ROOT}/content_src/n5_*.txt')) + sorted(glob.glob(f'{ROOT}/content_src/n4_*.txt'))
    content = {}
    for w in parse(','.join(files)):
        if w['markup']:
            content.setdefault(plain(w['markup']), w)

    levels = {}
    for lv in ['N5', 'N4']:
        rows = list(csv.DictReader(open(f'{ROOT}/data/vocab/jlpt_{lv}.csv', encoding='utf-8')))
        rows = [r for r in rows if not r['word'].startswith(('～', '〜'))]   # 접사(～軒 등)는 코스에서 제외
        ready = [r for r in rows if r['word'] in content]
        rest = [r for r in rows if r['word'] not in content]
        levels[lv] = ready + rest
    # 어휘 목록에 없는 예문 단어(예: 急に)는 N4 앞쪽에 넣음
    known = {r['word'] for lv in levels for r in levels[lv]}
    extra = [dict(word=k, reading='', markup=w['markup'], meaning_ko=w['ko'], meaning_en='', level='N4')
             for k, w in content.items() if k not in known]
    levels['N4'] = levels['N4'][:0] + [r for r in levels['N4'] if r['word'] in content] + extra + \
        [r for r in levels['N4'] if r['word'] not in content]

    clips = {}

    def clip(lang, text):
        cid = clip_id(lang, text); clips[cid] = dict(lang=lang, text=text); return [lang, text, cid]

    def word_entry(r, lv):
        c = content.get(r['word'])
        if c:
            src_markup, ko, pos = c['markup'], c['ko'], c['pos']
        else:
            src_markup = r['markup'] or r['word']
            ko = r['meaning_ko'] or r['meaning_en']
            pos = ''
        rw = render(src_markup)
        e = dict(disp=rw['disp'], plain=rw['plain'], kana=rw['kana'], hangul=rw['hangul'], ko=ko, pos=pos, level=lv,
                 audio=[clip('ja', rw['tts']), clip('ko' if r.get('meaning_ko') or c else 'en', ko)], sentences=[])
        for s in (c['sentences'] if c else []):
            rs = render(s['markup'])
            notes, note_audio = [], [clip('ko', '주요 단어')]
            for n in s['notes']:
                rn = render(n['markup'])
                nd = dict(disp=rn['disp'], plain=rn['plain'], pos=n['pos'], ko=n['ko'])
                note_audio += [clip('ja', rn['tts']), clip('ko', n['ko'])]
                if n['form']:
                    rf = render(n['form'])
                    nd.update(form_disp=rf['disp'], form_ko=n['form_ko'])
                    note_audio += [clip('ja', rf['tts']), clip('ko', n['form_ko'])]
                notes.append(nd)
            e['sentences'].append(dict(disp=rs['disp'], plain=rs['plain'], kana=rs['kana'], hangul=rs['hangul'], ko=s['ko'],
                                       audio_ja=clip('ja', rs['tts']), audio_ko=clip('ko', s['ko']),
                                       notes=notes, audio_notes=note_audio))
        return e

    words, days = [], []
    n5, n4 = levels['N5'], levels['N4']
    for d in range(DAYS):
        idx = []
        for lv, lst in (('N5', n5), ('N4', n4)):
            a, b = round(d * len(lst) / DAYS), round((d + 1) * len(lst) / DAYS)
            for r in lst[a:b]:
                idx.append(len(words)); words.append(word_entry(r, lv))
        days.append(idx)

    deck = dict(id='course', title=f'N5+N4 {DAYS}일 코스', level='N5+N4', words=words, days=days)
    out = f'{ROOT}/out/decks/course.json'
    json.dump(deck, open(out, 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
    json.dump(clips, open(f'{ROOT}/out/decks/course.audio.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=0)
    ready_days = 0
    for idx in days:
        if all(words[i]['sentences'] for i in idx):
            ready_days += 1
        else:
            break
    with_s = sum(1 for w in words if w['sentences'])
    print(f'{DAYS}일 코스: 단어 {len(words)}개 (하루 평균 {len(words) / DAYS:.1f}), 예문 있는 단어 {with_s}개, '
          f'예문이 모두 준비된 일차: 1~{ready_days}일차 → {out}')


if __name__ == '__main__':
    main()
