"""히라가나/가타카나 → 한글 발음 표기 (학습용 근사 표기).
규칙: ん=ㄴ받침, っ=ㅅ받침, 장음(ー)= '-' , か/が·た/だ 구분 위해 무성음은 격음(ㅋ,ㅌ,ㅍ)으로 표기."""

CHO = 'ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ'
JUNG = 'ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ'
JONG = ['', 'ㄱ', 'ㄲ', 'ㄳ', 'ㄴ', 'ㄵ', 'ㄶ', 'ㄷ', 'ㄹ', 'ㄺ', 'ㄻ', 'ㄼ', 'ㄽ', 'ㄾ', 'ㄿ', 'ㅀ', 'ㅁ', 'ㅂ', 'ㅄ', 'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ']

def compose(c, v, j=''):
    return chr(0xAC00 + (CHO.index(c) * 21 + JUNG.index(v)) * 28 + JONG.index(j))

# 행(초성) × 단(모음)
ROWS = {
    'あいうえお': 'ㅇ', 'かきくけこ': 'ㅋ', 'がぎぐげご': 'ㄱ', 'さしすせそ': 'ㅅ', 'ざじずぜぞ': 'ㅈ',
    'たちつてと': 'ㅌ', 'だぢづでど': 'ㄷ', 'なにぬねの': 'ㄴ', 'はひふへほ': 'ㅎ', 'ばびぶべぼ': 'ㅂ',
    'ぱぴぷぺぽ': 'ㅍ', 'まみむめも': 'ㅁ', 'らりるれろ': 'ㄹ',
}
VOW = 'ㅏㅣㅜㅔㅗ'
TABLE = {}
for row, c in ROWS.items():
    for k, v in zip(row, VOW):
        TABLE[k] = (c, v)
# 예외: す/ず/つ/づ → 'ㅡ', ち → ㅊ, じ/ぢ → ㅈ
TABLE.update({'す': ('ㅅ', 'ㅡ'), 'ず': ('ㅈ', 'ㅡ'), 'つ': ('ㅊ', 'ㅡ'), 'づ': ('ㅈ', 'ㅡ'),
              'ち': ('ㅊ', 'ㅣ'), 'ぢ': ('ㅈ', 'ㅣ'), 'ふ': ('ㅎ', 'ㅜ'),
              'や': ('ㅇ', 'ㅑ'), 'ゆ': ('ㅇ', 'ㅠ'), 'よ': ('ㅇ', 'ㅛ'),
              'わ': ('ㅇ', 'ㅘ'), 'を': ('ㅇ', 'ㅗ'), 'ゔ': ('ㅂ', 'ㅜ')})
YOON = {'ゃ': 'ㅑ', 'ゅ': 'ㅠ', 'ょ': 'ㅛ'}
SMALL_V = {'ぁ': 'ㅏ', 'ぃ': 'ㅣ', 'ぅ': 'ㅜ', 'ぇ': 'ㅔ', 'ぉ': 'ㅗ'}
PUNCT = {'、': ', ', '。': '. ', '？': '? ', '！': '! ', '「': "'", '」': "'", '・': ' ', '　': ' ', '～': '~', '〜': '~'}


def kata2hira(s):
    return ''.join(chr(ord(ch) - 0x60) if 'ァ' <= ch <= 'ヶ' else ch for ch in s)


def to_hangul(kana):
    s = kata2hira(kana)
    out = []  # list of [cho, jung, jong] or str
    i = 0
    while i < len(s):
        ch = s[i]
        if ch in TABLE:
            c, v = TABLE[ch]
            if i + 1 < len(s) and s[i + 1] in YOON:
                v = YOON[s[i + 1]]
                if ch in 'しじちぢ' and v == 'ㅑ':
                    pass
                i += 1
            elif i + 1 < len(s) and s[i + 1] in SMALL_V:
                nv = SMALL_V[s[i + 1]]
                v = 'ㅟ' if (ch == 'う' and nv == 'ㅣ') else ('ㅞ' if ch == 'う' and nv == 'ㅔ' else nv)
                if ch in 'ふ' and nv in 'ㅏㅔㅗ':
                    v = {'ㅏ': 'ㅘ', 'ㅔ': 'ㅞ', 'ㅗ': 'ㅗ'}[nv]
                i += 1
            out.append([c, v, ''])
        elif ch == 'ん':
            if out and isinstance(out[-1], list) and not out[-1][2]:
                out[-1][2] = 'ㄴ'
            else:
                out.append('ㄴ')
        elif ch == 'っ':
            if out and isinstance(out[-1], list) and not out[-1][2]:
                out[-1][2] = 'ㅅ'
        elif ch == 'ー':
            out.append('-')
        elif ch in PUNCT:
            out.append(PUNCT[ch])
        elif ch in YOON or ch in SMALL_V:
            c = 'ㅇ'
            out.append([c, YOON.get(ch) or SMALL_V[ch], ''])
        else:
            out.append(ch)
        i += 1
    res = ''.join(compose(*x) if isinstance(x, list) else x for x in out)
    return ' '.join(res.split()).replace(' ,', ',').replace(' .', '.').strip()


def mark_long_vowels(reading):
    """한자 읽기 안의 장음(おう/おお/えい/うう/くう 등)을 ー 로 바꾼다."""
    vowel_of = {}
    for row, _ in ROWS.items():
        for k, v in zip(row, 'aiueo'):
            vowel_of[k] = v
    vowel_of.update({'や': 'a', 'ゆ': 'u', 'よ': 'o', 'わ': 'a', 'ゃ': 'a', 'ゅ': 'u', 'ょ': 'o', 'ゔ': 'u'})
    s = list(kata2hira(reading))
    for i in range(1, len(s)):
        pv = vowel_of.get(s[i - 1])
        if pv is None:
            continue
        if (s[i] == 'う' and pv in 'ou') or (s[i] == 'い' and pv == 'e') or (s[i] == 'お' and pv == 'o'):
            s[i] = 'ー'
    return ''.join(s)


if __name__ == '__main__':
    for t in ['まいあさ、えきまであるいていきます。', 'べんきょう', 'がっこう', 'じゅっぷん', 'メール', 'パーティー', 'ちょっと', 'せんせい']:
        print(t, '→', to_hangul(t if t.isascii() else t), '/', to_hangul(mark_long_vowels(t)))
