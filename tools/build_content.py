"""content_src/*.txt (markup) → deck JSON + 오디오 manifest

사용법:  python tools/build_content.py content_src/n4_sample.txt,content_src/n4_part01.txt out/decks/n4.json N4 "JLPT N4"
"""
import sys, re, json, hashlib, os
sys.path.insert(0, os.path.dirname(__file__))
from kana2hangul import to_hangul, mark_long_vowels, kata2hira

GROUP = re.compile(r'([^\[\]\s|]+?)\[([^\]]+)\]')
KANJI = re.compile(r'[一-鿿々]+$')
# TTS 엔진이 잘못 읽기 쉬운 표기는 TTS에 가나로 넘긴다
AMBIGUOUS = {'十分', '何', '日', '上', '下', '方', '人', '間', '後', '分', '中', '今日', '明日', '昨日', '一日', '一人', '二人',
             '何度', '何か', '来', '寺', '辛', '生', '入', '主', '家'}


def clip_id(lang, text):
    return hashlib.sha1(f'{lang}|{text}'.encode('utf-8')).hexdigest()[:16]


def tokens(markup):
    """markup → [(surface, reading or None, is_particle_wa_e)]"""
    out, pos = [], 0
    for m in GROUP.finditer(markup):
        if m.start() > pos:
            out.extend(_plain(markup[pos:m.start()]))
        base, rd = m.group(1), m.group(2)
        # 그룹 앞에 붙은 가나(예: お金[かね] 의 'お')를 분리
        k = len(base)
        while k > 0 and re.match(r'[一-鿿々]', base[k - 1]):
            k -= 1
        if k > 0:
            out.extend(_plain(base[:k]))
        out.append((base[k:], rd, False))
        pos = m.end()
    out.extend(_plain(markup[pos:]))
    return out


def _plain(s):
    res, i = [], 0
    while i < len(s):
        if s[i] in 'はへ' and i + 1 < len(s) and s[i + 1] == '_':
            res.append((s[i], 'わ' if s[i] == 'は' else 'え', True)); i += 2
        else:
            res.append((s[i], None, False)); i += 1
    return res


try:
    import fugashi
    _TAGGER = fugashi.Tagger()
except Exception:  # fugashi/unidic-lite 미설치 시 AMBIGUOUS 목록만 사용
    _TAGGER = None


def dict_reading(text):
    if not _TAGGER:
        return None
    r = ''
    for w in _TAGGER(text):
        k = getattr(w.feature, 'kana', None)
        r += kata2hira(k) if k and k != '*' else w.surface
    return kata2hira(r)


def tts_text(toks):
    """TTS 엔진이 다르게 읽을 위험이 있는 한자 그룹은 가나로 바꿔서 넘긴다."""
    out = []
    for i, (s, r, p) in enumerate(toks):
        if not r or p:
            out.append(s); continue
        okuri = ''
        j = i + 1
        while j < len(toks) and not toks[j][1] and re.match(r'[ぁ-ゖ]', toks[j][0]):
            okuri += toks[j][0]; j += 1
        mine = kata2hira(r) + okuri
        dr = dict_reading(s + okuri)
        risky = (s in AMBIGUOUS) or (dr is not None and dr != mine)
        out.append(r if risky else s)
    return ''.join(out)


def render(markup):
    toks = tokens(markup)
    WJ = '\u2060'  # word joiner: 한자(읽기) 묶음 안에서 줄바꿈 금지
    disp = ''.join(WJ.join(f'{s}({r})') if (r and not p) else s for s, r, p in toks)
    plain = ''.join(s for s, r, p in toks)
    tts = tts_text(toks)
    kana = ''.join((r if (r and not p) else s) for s, r, p in toks)   # 표기용 읽기 (は 그대로)
    pron = ''.join((mark_long_vowels(r) if (r and not p) else (r if r else s)) for s, r, p in toks)
    # 띄어쓰기: 주제 조사/を/、 뒤, 명사 뒤 조사 뒤
    pieces = [(mark_long_vowels(r) if (r and not p) else (r if r else s)) for s, r, p in toks]
    spaced, prev_noun = '', False
    for i, ((s, r, p), piece) in enumerate(zip(toks, pieces)):
        spaced += piece
        nxt = toks[i + 1][0] if i + 1 < len(toks) else ''
        if p or s in 'を、。':
            spaced += ' '
        elif prev_noun and s in 'がにでもと' and nxt not in ('す', 'し', 'ゃ', 'い', 'き', ''):
            spaced += ' '
        prev_noun = bool(r and not p) or bool(re.match(r'[ァ-ヶー]', s))
    spaced = re.sub(r'([ょゅ]|そ|ありがと)う', r'\1ー', spaced)
    return dict(disp=disp, plain=plain, tts=tts, kana=kata2hira(kana).replace('_', ''), hangul=to_hangul(spaced))


def parse(paths):
    """paths: 파일 하나 또는 쉼표로 구분한 여러 파일 (순서대로 이어 붙임)"""
    lines = []
    for path in str(paths).split(','):
        lines += [(path, i, l) for i, l in enumerate(open(path.strip(), encoding='utf-8'), 1)]
    words, cur, sent = [], None, None
    seen = set()
    for path, ln_no, raw in lines:
        line = raw.rstrip('\n')
        if not line.strip() or line.startswith('##') or (line.startswith('#') and not line.startswith('# ')):
            continue
        if line.startswith('# '):
            parts = [p.strip() for p in line[2:].split('|')]
            if len(parts) < 2:
                continue  # 설명 주석
            cur = dict(markup=parts[0], ko=parts[1], pos=parts[2] if len(parts) > 2 else '', sentences=[])
            if parts[0] in seen:
                print(f'중복 단어 건너뜀: {parts[0]} ({path}:{ln_no})')
                cur = dict(markup='', ko='', pos='', sentences=[])  # 버림용
            else:
                seen.add(parts[0]); words.append(cur)
            sent = None
        elif line.startswith('S:'):
            sent = dict(markup=line[2:].strip(), ko='', notes=[]); cur['sentences'].append(sent)
        elif line.startswith('K:'):
            sent['ko'] = line[2:].strip()
        elif line.startswith('N:'):
            p = [x.strip() for x in line[2:].split('|')]
            if len(p) < 3:
                raise ValueError(f'{path}:{ln_no} N: 형식 오류 → {line}')
            sent['notes'].append(dict(markup=p[0], pos=p[1], ko=p[2],
                                      form=p[3] if len(p) > 3 else '', form_ko=p[4] if len(p) > 4 else ''))
        else:
            raise ValueError(f'{path}:{ln_no} 알 수 없는 줄 → {line}')
    return words


def build(src, out_json, deck_id=None, title=None, level='N4'):
    words = parse(src)
    clips = {}

    def clip(lang, text):
        cid = clip_id(lang, text); clips[cid] = dict(lang=lang, text=text); return [lang, text, cid]

    deck = dict(id=deck_id or os.path.splitext(os.path.basename(out_json))[0], title=title or level, level=level, words=[])
    for wi, w in enumerate(words):
        r = render(w['markup'])
        wd = dict(id=f'{wi:04d}', disp=r['disp'], plain=r['plain'], kana=r['kana'], hangul=r['hangul'], ko=w['ko'], pos=w['pos'],
                  audio=[clip('ja', r['tts']), clip('ko', w['ko'])], sentences=[])
        for s in w['sentences']:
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
            wd['sentences'].append(dict(disp=rs['disp'], plain=rs['plain'], kana=rs['kana'], hangul=rs['hangul'], ko=s['ko'],
                                        audio_ja=clip('ja', rs['tts']), audio_ko=clip('ko', s['ko']),
                                        notes=notes, audio_notes=note_audio))
        deck['words'].append(wd)
    os.makedirs(os.path.dirname(out_json) or '.', exist_ok=True)
    json.dump(deck, open(out_json, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    man = os.path.join(os.path.dirname(out_json), deck['id'] + '.audio.json')
    json.dump(clips, open(man, 'w', encoding='utf-8'), ensure_ascii=False, indent=0)
    ns = sum(len(w['sentences']) for w in deck['words'])
    print(f"{deck['id']}: 단어 {len(deck['words'])}개, 예문 {ns}개, 오디오 클립 {len(clips)}개 → {out_json}")
    return deck


if __name__ == '__main__':
    src, out = sys.argv[1], sys.argv[2]
    level = sys.argv[3] if len(sys.argv) > 3 else 'N4'
    title = sys.argv[4] if len(sys.argv) > 4 else f'JLPT {level}'
    build(src, out, title=title, level=level)
