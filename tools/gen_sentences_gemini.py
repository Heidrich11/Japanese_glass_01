"""단어 목록(CSV) → Gemini 로 예문 5개 + 해설 생성 → content_src 형식(.txt)에 이어 쓰기

설치:  pip install google-genai fugashi unidic-lite
키  :  환경변수 GEMINI_API_KEY (https://aistudio.google.com 에서 발급)
사용:  python tools/gen_sentences_gemini.py data/vocab/jlpt_N4.csv content_src/n4_full.txt --level N4 --limit 50 --batch 5
       (--batch: 한 번의 요청에 넣을 단어 수. 무료 등급의 하루 요청 수 한도를 아끼려면 5~10)
       (이미 파일에 있는 단어는 건너뜀 → 중단 후 다시 실행해도 이어서 생성)

생성 후 반드시:  python tools/build_content.py content_src/n4_full.txt out/decks/n4_full.json N4
build 단계에서 형식 오류가 나면 해당 단어 블록을 지우고 다시 생성하세요.
"""
import argparse, csv, os, re, sys, time
sys.path.insert(0, os.path.dirname(__file__))
from build_content import render, dict_reading, tokens
from kana2hangul import kata2hira

PROMPT = """너는 한국인 학습자를 위한 JLPT 교재 저자다. 아래 단어로 JLPT {level} 수준 예문 5개를 만든다.

단어: {word} (읽기: {reading}) — 뜻: {meaning}
(뜻이 영어로 주어졌으면 헤더의 뜻 칸에는 자연스러운 한국어 뜻을 쓴다.)

규칙
- 각 문장은 25자 이내의 자연스러운 일상 일본어. {level} 범위를 넘는 어휘·문법은 쓰지 않는다.
- 5개 문장은 서로 다른 활용형·상황을 보여준다 (예: 현재/과거/て형/부정/가능 등).
- 모든 한자 묶음 뒤에 [히라가나 읽기]를 붙인다. 예: 毎朝[まいあさ]、駅[えき]まで歩[ある]いて行[い]きます。
  * 오쿠리가나는 괄호 밖: 歩[ある]く, 食[た]べる. 가타카나·히라가나 단어에는 읽기를 붙이지 않는다.
- 조사로 쓰인 は 는 は_ , 조사 へ 는 へ_ 로 표기한다 (발음 wa/e 표시용). 예: 私[わたし]は_学生[がくせい]です。 / 日本[にほん]へ_行[い]く
- 각 문장 뒤 N: 줄에 그 문장의 주요 내용어(명사·동사·형용사·부사, 필요하면 문형) 2~4개를 해설한다.
  형식: N: 사전형[읽기] | 품사 | 한국어 뜻 | (선택) 문장 속 활용형[읽기] | (선택) 활용형 뜻
  품사는 명사, 동사, い형용사, な형용사, 부사, 문형, 관용구 중 하나.
- 조사·조동사 자체는 N: 로 쓰지 않는다.

출력 형식 (설명 없이 이 형식만 출력):
# {header} | {meaning_ko} | {pos}
S: (일본어 문장)
K: (자연스러운 한국어 번역)
N: ...
(S/K/N 블록 5회 반복)
"""


def guess_pos(word):
    if word.endswith('い') and not word.endswith(('きれい', 'ない')):
        return 'い형용사'
    if re.search(r'[うくぐすつぬぶむる]$', word):
        return '동사'
    return '명사'


def validate(block, word):
    """블록이 파서·읽기 검증을 통과하는지 확인하고 경고 목록을 돌려준다."""
    warn = []
    lines = [l for l in block.strip().split('\n') if l.strip()]
    if not lines or not lines[0].startswith('# '):
        return None, ['헤더 없음']
    ns = sum(1 for l in lines if l.startswith('S:'))
    if ns != 5:
        warn.append(f'예문 {ns}개')
    for l in lines:
        if not re.match(r'^(# |S:|K:|N:)', l):
            return None, [f'알 수 없는 줄: {l}']
        if l.startswith('S:'):
            m = l[2:].strip()
            if re.search(r'[一-鿿](?![一-鿿々]*\[)', m):
                warn.append(f'읽기 누락 한자: {m}')
            r = render(m)
            dr = dict_reading(r['plain'])
            if dr:
                mine = re.sub(r'[、。「」？！\s]', '', kata2hira(r['kana']))
                if mine != re.sub(r'[、。「」？！\s]', '', dr):
                    warn.append(f'읽기 확인 필요: {r["plain"]} (내 표기 {mine} / 사전 {dr})')
    return '\n'.join(lines), warn


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('csv'); ap.add_argument('out')
    ap.add_argument('--level', default='N4')
    ap.add_argument('--model', default='gemini-3.6-flash')
    ap.add_argument('--limit', type=int, default=50)
    ap.add_argument('--sleep', type=float, default=13.0)   # 무료 등급 분당 요청 한도(약 5 RPM) 보호
    ap.add_argument('--batch', type=int, default=5)
    a = ap.parse_args()
    try:
        from google import genai
    except ImportError:
        sys.exit('pip install google-genai')
    client = genai.Client(api_key=os.environ.get('GEMINI_API_KEY'))
    done = set()
    if os.path.exists(a.out):
        for l in open(a.out, encoding='utf-8'):
            if l.startswith('# '):
                done.add(re.sub(r'\[[^\]]*\]', '', l[2:].split('|')[0]).strip())
    rows = [r for r in csv.DictReader(open(a.csv, encoding='utf-8')) if r['word'] not in done and not r['word'].startswith('～')]
    log = open(a.out + '.warnings.txt', 'a', encoding='utf-8')
    n = 0
    todo = rows[:a.limit]
    for b0 in range(0, len(todo), a.batch):
        chunk = todo[b0:b0 + a.batch]
        prompts = []
        for r in chunk:
            header = r['markup'] if '[' in r.get('markup', '') else r['word']
            meaning = r.get('meaning_ko') or r.get('meaning_en', '')
            prompts.append(PROMPT.format(level=a.level, word=r['word'], reading=r['reading'], meaning=meaning,
                                         meaning_ko=r.get('meaning_ko') or '(한국어 뜻)', header=header,
                                         pos=guess_pos(r['reading'])))
        prompt = prompts[0] if len(prompts) == 1 else (
            f'아래 {len(prompts)}개 단어 각각에 대해 같은 규칙으로 작성하고, 단어 블록을 순서대로 이어서 출력하라.\n\n'
            + '\n\n=====\n\n'.join(prompts))
        try:
            resp = client.models.generate_content(model=a.model, contents=prompt)
            text = resp.text.strip().strip('`')
        except Exception as e:
            print('API 오류:', [r['word'] for r in chunk], e); time.sleep(30); continue
        blocks = [b for b in re.split(r'\n(?=# )', '\n' + text) if b.strip().startswith('# ')]
        for r, blk in zip(chunk, blocks):
            block, warns = validate(blk, r['word'])
            if block is None:
                print('형식 오류, 건너뜀:', r['word'], warns); continue
            with open(a.out, 'a', encoding='utf-8') as f:
                f.write('\n' + block + '\n')
            for w in warns:
                log.write(f"{r['word']}\t{w}\n")
            n += 1
            print(f"[{n}] {r['word']} ✓" + (f'  (경고 {len(warns)}건)' if warns else ''))
        time.sleep(a.sleep)
    print(f'완료: {n}개 단어 추가 → {a.out}  /  검토할 경고: {a.out}.warnings.txt')


if __name__ == '__main__':
    main()
