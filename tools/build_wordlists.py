"""wordbook_*.csv + N4 필수단어 PDF -> words_N*.csv (중복 제거, 정리)"""
import csv, re, glob, sys, pdfplumber
def is_kanji(ch): return '一'<=ch<='鿿' or ch in '々'
def clean(row):
    lv,sec,w,r,m,ko=row
    while w.endswith('(') : w=w[:-1]; m=m[:-1]; ko='('+ko
    w=w.strip('()'); m=m.strip('()')
    if not w or (any(is_kanji(c) for c in w) and not r): return None
    if len(w)>14: return None
    return dict(level=lv,word=w,reading=r or w,markup=m,meaning_ko=ko.strip(),source='일단합격/'+sec)
out={}
for f in sorted(glob.glob('/home/claude/jlpt/data/wordbook_N*.csv')):
    for row in list(csv.reader(open(f,encoding='utf-8')))[1:]:
        d=clean(row)
        if d: out.setdefault((d['level'],d['word']),d)
# N4 필수단어 (명사/동사/형용사) 표 PDF
for pdf in sys.argv[1:]:
    with pdfplumber.open(pdf) as p:
        for pg in p.pages:
            for line in (pg.extract_text() or '').split('\n'):
                m=re.search(r'(?:^|\s)([ぁ-ゟー]+) (\S+) ([^ぁ-ゟ]+)$',line.strip())
                if not m: continue
                kana,kanji,ko=m.groups()
                w=kana if kanji=='―' else kanji
                key=('N4',w)
                if key in out: continue
                mk=kana if kanji=='―' else (f"{kanji}[{kana}]" if all(is_kanji(c) for c in kanji) else kanji)
                out[key]=dict(level='N4',word=w,reading=kana,markup=mk,meaning_ko=ko,source='N4필수단어')
for lv in ['N5','N4','N3','N2','N1']:
  for kind in ['words','grammar']:
    rows=[d for (l,_),d in out.items() if l==lv and (('문법' in d['source'])==(kind=='grammar'))]
    with open(f'/home/claude/jlpt/data/{kind}_{lv}.csv','w',newline='',encoding='utf-8') as f:
        w=csv.DictWriter(f,fieldnames=['level','word','reading','markup','meaning_ko','source']); w.writeheader(); w.writerows(rows)
    print(lv,kind,len(rows))
