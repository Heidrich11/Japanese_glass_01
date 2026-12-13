"""deck 의 오디오 manifest(*.audio.json) → mp3 파일 생성 (Microsoft Edge neural TTS, 무료, 인터넷 필요)

설치:  pip install edge-tts
사용:  python tools/make_audio.py out/decks/n4_sample.audio.json out/audio
옵션:  --ja-voice ja-JP-NanamiNeural  --ko-voice ko-KR-SunHiNeural  --ja-rate -10%
이미 만들어진 파일은 건너뛰므로 여러 번 실행해도 됩니다.
"""
import argparse, asyncio, json, os, sys

try:
    import edge_tts
except ImportError:
    sys.exit('edge-tts 가 필요합니다:  pip install edge-tts')


async def one(sem, cid, item, outdir, voices, rates, retries=3):
    path = os.path.join(outdir, cid + '.mp3')
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return 'skip'
    lang = item['lang']
    async with sem:
        for k in range(retries):
            try:
                c = edge_tts.Communicate(item['text'], voices[lang], rate=rates[lang])
                await c.save(path + '.part')
                os.replace(path + '.part', path)
                return 'ok'
            except Exception as e:  # 네트워크 일시 오류 재시도
                if k == retries - 1:
                    print('실패:', cid, item['text'][:30], e)
                    return 'fail'
                await asyncio.sleep(2 * (k + 1))


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('manifest', nargs='+')
    ap.add_argument('outdir')
    ap.add_argument('--ja-voice', default='ja-JP-NanamiNeural')   # 남성: ja-JP-KeitaNeural
    ap.add_argument('--ko-voice', default='ko-KR-SunHiNeural')    # 남성: ko-KR-InJoonNeural
    ap.add_argument('--ja-rate', default='-10%')                  # 학습용으로 약간 느리게
    ap.add_argument('--ko-rate', default='+0%')
    ap.add_argument('--jobs', type=int, default=6)
    a = ap.parse_args()
    os.makedirs(a.outdir, exist_ok=True)
    items = {}
    for m in a.manifest:
        items.update(json.load(open(m, encoding='utf-8')))
    sem = asyncio.Semaphore(a.jobs)
    voices = {'ja': a.ja_voice, 'ko': a.ko_voice, 'en': 'en-US-JennyNeural'}
    rates = {'ja': a.ja_rate, 'ko': a.ko_rate, 'en': '+0%'}
    res = await asyncio.gather(*[one(sem, cid, it, a.outdir, voices, rates) for cid, it in items.items()])
    print({k: res.count(k) for k in set(res)}, '→', a.outdir)


if __name__ == '__main__':
    asyncio.run(main())
