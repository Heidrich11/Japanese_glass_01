# JLPT Glass — Rokid Glasses용 일본어 학습 앱 (v0.1)

출퇴근 중에 **듣고 보면서** 익히는 JLPT 단어·예문 학습 앱입니다. 말할 필요는 없습니다.

```
[단어 카드] → [예문1: 일본어 음성 + 한글 발음 + 뜻] → [예문1 해설: 주요 단어 음성] → [예문2] … → 다음 단어
```

## 사용법

**코스:** N5+N4 1,549단어를 60일로 나눈 일차 코스입니다 (하루 약 26단어, N5·N4 섞어서).
예문이 아직 없는 단어는 단어 카드(단어·읽기·뜻·음성)로만 나오고, 예문이 추가되면 업데이트된 APK에 자동 반영됩니다.

| 하고 싶은 것 | 방법 |
|---|---|
| **시작** | 안경 앱 목록에서 *JLPT Glass* 실행. 목록에 없으면 PC에서 `adb shell am start -n com.will.jlptglass/.MainActivity`. 마지막 위치에서 이어서 시작 |
| 다음 | 앞으로 스와이프 (또는 →) |
| **지나간 내용 다시 보기** | 뒤로 스와이프 (←): 해설 → 예문 → 이전 단어 → 전날 순으로 거슬러 올라감 |
| 다시 듣기 | 탭 |
| **메뉴** | 더블탭 (또는 MENU 키) → 이어서 학습 / 오늘 처음부터 / 어제 복습 / Day 선택 / 자동 모드 / 종료. 메뉴에서는 스와이프=이동, 탭=선택, 더블탭=닫기 |
| 자동 모드 (걸을 때) | 길게 누르기, 또는 메뉴 → 자동 모드 |
| **종료** | 메뉴 → 종료, 또는 BACK. 진행 위치는 자동 저장 |

- 하루 분량을 끝내면 "Day N 완료!" 화면이 나오고, 앞으로 스와이프하면 다음 날로 넘어갑니다.
- "이어서 학습"은 지금까지 가장 멀리 간 위치로 돌아갑니다. 복습하러 앞쪽으로 가도 진도는 그대로 남습니다.

> 터치패드가 어떤 신호로 들어오는지는 기기에서 확인해야 합니다. 화면 맨 아래 `입력:` 줄에 마지막 입력이 표시되니,
> 방향이 반대면 `config.json`의 `"swipeInvert": true`, 반응이 없으면 표시된 keycode를 알려 주세요 (매핑 추가).

---|---|
| 앞으로 스와이프 / → | 다음 |
| 뒤로 스와이프 / ← | 이전 |
| 탭 | 다시 듣기 (회상 모드에서는 정답 공개) |
| 길게 누르기 | 자동 모드(라디오 모드) 켜기/끄기 |

> 터치패드가 어떤 신호로 들어오는지는 기기에서 확인해야 합니다. 화면 맨 아래 `입력:` 줄에 마지막 입력이 표시되니,
> 방향이 반대면 `config.json`의 `"swipeInvert": true`, 반응이 없으면 표시된 keycode를 알려 주세요 (매핑 추가).

---

## 폴더 구성

```
android/              Android Studio 프로젝트 (Kotlin, 외부 라이브러리 없음)
  (빌드 때 out/decks/*.json 이 APK에 자동 포함)
content_src/n4_*.txt        예문 원본 (사람이 읽고 고칠 수 있는 텍스트 형식)
out/decks/course.json       앱용 60일 코스 (tools/build_course.py 로 생성)
data/vocab/jlpt_N5~N1.csv   ★ 통합 어휘 목록 8,688개 (N5 842 / N4 760 / N3 2,168 / N2 2,006 / N1 2,912)
                            = 공개 JLPT 목록(MIT) + 기출 단어장. 기출 단어(kichul=1)가 위쪽, 한국어 뜻 2,187개 포함
data/sources/               공개 JLPT 목록 원본(open-anki-jlpt-decks, MIT 라이선스)
data/words_N5~N1.csv        첨부한 기출 단어장에서 추출한 단어 목록 (N5 256 / N4 479 / N3 421 / N2 661 / N1 468)
data/grammar_N5~N1.csv      같은 단어장의 문법 체크북 항목
tools/
  build_content.py          예문 원본(.txt) → 앱용 덱 JSON + 오디오 목록
  make_audio.py             오디오 목록 → mp3 (Edge neural TTS, 무료)
  gen_sentences_gemini.py   단어 목록 → Gemini로 예문 5개 + 해설 자동 생성
  preview_hud.py            PC에서 안경 화면 미리 보기 PNG
  push_to_glasses.bat/.sh   APK 설치 + 덱·오디오·설정 복사
config.json                 앱 설정 (adb push 로 교체)
```

---

## 1단계 — APK 만들기 (둘 중 하나)

**A. GitHub Actions (설치 없이 클라우드 빌드)**
1. 이 저장소에 push 하면 자동 빌드
2. 약 2분 뒤 저장소의 **Releases → 최신 build** 에서 `JLPT_Glass.apk` 다운로드
   (https://github.com/Heidrich11/Japanese_glass_01/releases/latest)

**B. Android Studio**
1. Android Studio에서 `android/` 폴더 열기 (Gradle 동기화 자동 진행)
2. Build → Build APK(s) → `android/app/build/outputs/apk/debug/app-debug.apk`

## 2단계 — 안경에 설치 (사이드로딩)

1. 안경: 설정 → 개발자 옵션 → USB(또는 무선) 디버깅 켜기
2. PC에 adb 설치 (Android SDK Platform-Tools), 연결 확인: `adb devices`
3. 이 폴더에서 실행:
   - Windows: `tools\push_to_glasses.bat path\to\app-debug.apk`
   - Mac/Linux: `tools/push_to_glasses.sh path/to/app-debug.apk`
4. 런처에 안 보이면: `adb shell am start -n com.will.jlptglass/.MainActivity`

## 3단계 — 고품질 음성 넣기 (권장)

mp3가 없으면 안경의 내장 TTS로 읽습니다. 내장 일본어·한국어 TTS가 없으면 화면 하단에 `[ja TTS 없음]`이 뜹니다.
PC에서 neural 음성을 미리 만들어 넣으면 음질이 좋고 오프라인(지하철)에서도 안정적입니다.

```bash
pip install edge-tts
python tools/make_audio.py out/decks/course.audio.json out/audio
tools/push_to_glasses.sh                                                 # 덱·오디오만 다시 복사
```
목소리 변경: `--ja-voice ja-JP-KeitaNeural` (남성), `--ja-rate -20%` (더 느리게)

## 4단계 — 덱 늘리기 (N4 전체 → N3 → … N1)

> **비용 안전장치**: AI Studio에서 키를 만들 때 **결제(billing) 계정을 연결하지 않은 프로젝트**를 쓰면 무료 등급으로만 동작해
> 요금이 청구될 수 없습니다. 대신 하루 요청 수 한도가 있고, 무료 등급 데이터는 Google 제품 개선에 쓰일 수 있습니다.
> `--batch 5` 로 한 요청에 5단어씩 묶어 한도를 아낍니다. 한도에 걸리면 다음 날 같은 명령을 다시 실행하면 이어서 생성합니다.

```bash
pip install google-genai fugashi unidic-lite
set GEMINI_API_KEY=발급받은키            # Mac/Linux: export GEMINI_API_KEY=...
python tools/gen_sentences_gemini.py data/vocab/jlpt_N4.csv content_src/n4_full.txt --level N4 --limit 50 --batch 5
python tools/build_course.py 60            # content_src/n5_*.txt, n4_*.txt 를 모두 모아 코스 재생성
python tools/make_audio.py out/decks/n4_full.audio.json out/audio
tools/push_to_glasses.sh
```
- 앱이 쓸 덱은 `config.json`의 `"deck": "n4_full"` 로 바꾸고 다시 push.
- 생성기는 각 문장의 읽기를 형태소 사전(UniDic)과 대조해 `n4_full.txt.warnings.txt`에 기록합니다. 사전 쪽이 틀린 경우가 많지만
  (例: 十分→じゅうぶん/じゅっぷん, 九時→きゅうじ/くじ), **경고 목록은 한 번씩 훑어보세요.**
- 읽기가 사전과 다른 단어는 TTS에 가나로 넘겨서 엉뚱하게 읽는 일을 막습니다.

### 예문 원본 형식 (직접 고치기)
```
# 歩[ある]く | 걷다 | 동사
S: 雨[あめ]の日[ひ]は_歩[ある]くのが大変[たいへん]です。      ← 한자[읽기], 조사 は/へ 는 は_ へ_
K: 비 오는 날은 걷는 것이 힘듭니다.
N: 大変[たいへん] | な형용사 | 힘듦, 큰일임                   ← 주요 단어 해설
N: 歩[ある]く | 동사 | 걷다 | 歩[ある]いて | 걸어서           ← (선택) 문장 속 활용형
```

## config.json 주요 설정

| 키 | 기본값 | 설명 |
|---|---|---|
| `autoMode` | false | 오디오가 끝나면 자동으로 다음 화면 (걸을 때 = 라디오 모드) |
| `jaRepeat` | 1 | 일본어 문장 반복 횟수 (쉐도잉용 2~3 추천) |
| `readKoTranslation` | false | 문장 뒤에 한국어 번역도 음성으로 |
| `recallDelayMs` | 0 | 예: 3000 → 일본어만 먼저 보여주고 3초 뒤 발음·뜻 공개 (능동 회상) |
| `showHangul` | true | 한글 발음 표시. 실력이 오르면 false 권장 (장음·촉음 감각 때문) |
| `textScale` | 1.0 | 글자 크기 배율 |
| `swipeInvert` | false | 스와이프 방향 반전 |
| `showKeyDebug` | true | 하단에 입력 신호 표시 (매핑 확인 후 false) |

**추천 조합** — 걸을 때: `autoMode true, jaRepeat 2, readKoTranslation true` / 앉아서: `recallDelayMs 3000`

## 알아 둘 점
- Rokid Glasses의 YodaOS-Sprite 위에서 일반 Android 앱으로 동작하도록 만들었지만, 실기에서 테스트하지는 못했습니다.
  처음 실행할 때 터치패드 입력·TTS 유무·글자 크기를 확인해 주세요.
- 한글 발음은 학습용 근사 표기입니다 (ん=ㄴ받침, っ=ㅅ받침, 장음=`-`).
- 첨부 단어장(일단합격 시리즈 등)에서 뽑은 목록은 **개인 학습용**으로만 쓰세요.
- 화면이 꺼지거나 다른 앱으로 전환되면 재생이 멈추고, 다시 켜면 해당 단어 카드부터 이어집니다.
