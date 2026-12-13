"""일단합격 JLPT 단어장 PDF -> CSV (level, section, word, reading, furigana_markup, meaning_ko)
ruby(후리가나)는 글자 크기로 구분하고, x 위치로 한자에 배정한다."""
import sys, csv, re, unicodedata, collections, pdfplumber

def is_hangul(ch): return '가' <= ch <= '힣' or 'ㄱ' <= ch <= 'ㆎ'
def is_kanji(ch): return '一' <= ch <= '鿿' or ch in '々〆'
def is_kana(ch): return '぀' <= ch <= 'ヿ'
SECTIONS = ['한자 읽기','한자 표기','문맥 규정','유의어','용법','단어 형성']

def page_entries(page, section):
    chars = [c for c in page.chars if c['text'].strip() and c['text'] != '□']
    # 굵게 표현용 중복 글자 제거
    seen=set(); uniq=[]
    for c in chars:
        k=(c['text'],round(c['x0']),round(c['top']))
        if k in seen: continue
        seen.add(k); uniq.append(c)
    chars=uniq
    if not chars: return [], section
    jp_sizes = [c['size'] for c in chars if is_kanji(c['text'])]
    if not jp_sizes: jp_sizes=[c['size'] for c in chars if is_kana(c['text'])]
    if not jp_sizes: return [], section
    base = collections.Counter(round(s,1) for s in jp_sizes).most_common(1)[0][0]
    ruby = [c for c in chars if (is_kana(c['text'])) and c['size'] < base*0.62]
    rest = [c for c in chars if c not in ruby]
    # 라인 클러스터링 (bottom 기준)
    rest.sort(key=lambda c: c['bottom'])
    lines=[]
    for c in rest:
        if lines and abs(lines[-1]['bottom']-c['bottom'])<4.5:
            lines[-1]['chars'].append(c)
        else: lines.append({'bottom':c['bottom'],'chars':[c],'ruby':[]})
    for r in ruby:
        best=None
        for ln in lines:
            tops=[c['top'] for c in ln['chars'] if not is_hangul(c['text'])]
            if not tops: continue
            d=min(tops)-r['bottom']
            if -3<=d<=8 and (best is None or d<best[0]): best=(d,ln)
        if best: best[1]['ruby'].append(r)
    out=[]
    for ln in lines:
        text=''.join(c['text'] for c in sorted(ln['chars'],key=lambda c:c['x0']))
        flat=re.sub(r'(.)\1',r'\1',text.replace(' ',''))
        for s in (SECTIONS if section!='문법' else []):
            if s.replace(' ','') in flat or s.replace(' ','') in text.replace(' ',''): section=s
        if section in ('유의어',None): continue
        if section=='문법' and not text: continue
        cs=sorted(ln['chars'],key=lambda c:c['x0'])
        # jp 묶음 + ko 묶음 단위로 항목 분할
        entries=[]; cur=None
        for c in cs:
            t=c['text']
            if t.isdigit() and c['size']<base*0.7: continue  # 페이지 번호
            jp = is_kanji(t) or is_kana(t) or t in '～〜・ー'
            if t in '()（）': jp = not (cur and cur['ko'])
            if jp and (cur is None or cur['ko']):
                cur={'jp':[],'ko':[]}; entries.append(cur)
            if cur is None: continue
            (cur['ko'] if (not jp and cur['jp']) else cur['jp']).append(c)
        for e in entries:
            if not e['jp']: continue
            x0=min(c['x0'] for c in e['jp'])-3; x1=max(c['x1'] for c in e['jp'])+3
            rb=[r for r in ln['ruby'] if x0<=((r['x0']+r['x1'])/2)<=x1]
            ln['ruby']=[r for r in ln['ruby'] if r not in rb]
            ko=''; prev=None
            for c in e['ko']:
                if prev is not None and c['x0']-prev['x1']>c['size']*0.2: ko+=' '
                ko+=c['text']; prev=c
            out.append((section,e['jp'],rb,ko.strip(' ,')))
    return out, section

def build(jp, rb):
    """markup '去年[きょねん]' 과 전체 읽기 생성"""
    jp=sorted(jp,key=lambda c:c['x0']); rb=sorted(rb,key=lambda c:c['x0'])
    kanji=[c for c in jp if is_kanji(c['text'])]
    assign=collections.defaultdict(list)
    for r in rb:
        cx=(r['x0']+r['x1'])/2
        if not kanji: break
        k=min(kanji,key=lambda k: 0 if k['x0']-2<=cx<=k['x1']+2 else min(abs(cx-k['x0']),abs(cx-k['x1'])))
        assign[id(k)].append(r['text'])
    markup=''; reading=''; i=0
    while i<len(jp):
        c=jp[i]
        if is_kanji(c['text']):
            grp=[c]; j=i+1
            while j<len(jp) and is_kanji(jp[j]['text']): grp.append(jp[j]); j+=1
            rd=''.join(''.join(assign[id(k)]) for k in grp)
            w=''.join(k['text'] for k in grp)
            markup+=f"{w}[{rd}]" if rd else w; reading+=rd; i=j
        else:
            markup+=c['text']; reading+=c['text'] if is_kana(c['text']) else ''; i+=1
    word=''.join(c['text'] for c in jp)
    return word, re.sub(r'\s','',markup), reading

def main(pdf, level, out):
    rows=[]; section=None
    with pdfplumber.open(pdf) as p:
        for pg in p.pages:
            txt=pg.extract_text() or ''
            flat=re.sub(r'(.)\1',r'\1',txt.replace(' ','').replace('\n',''))
            if pg.page_number>3 and ('오답체크북' in flat): break
            if pg.page_number>3 and ('문법체크북' in flat or '문법 체크북' in txt):
                section='문법'; continue
            ents,section=page_entries(pg,section)
            for sec,jp,rb,ko in ents:
                w,m,r=build(jp,rb)
                if len(w)<1 or not ko: continue
                rows.append([level,sec,w,r,m,ko])
    with open(out,'w',newline='',encoding='utf-8') as f:
        wr=csv.writer(f); wr.writerow(['level','section','word','reading','markup','meaning_ko']); wr.writerows(rows)
    print(level,len(rows))
if __name__=='__main__': main(*sys.argv[1:])
