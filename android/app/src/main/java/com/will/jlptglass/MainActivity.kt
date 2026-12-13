package com.will.jlptglass

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * Rokid Glasses 용 JLPT 학습 화면.
 * 흐름: [단어 카드] → [예문1] → [예문1 해설] → [예문2] → … → [예문5 해설] → 다음 단어
 * 입력: 앞으로 스와이프/→ = 다음, 뒤로 스와이프/← = 이전, 탭 = 다시 듣기(또는 정답 공개), 길게 누르기 = 자동 모드 on/off
 */
class MainActivity : Activity() {

    private enum class Phase { WORD, SENT, NOTES }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var cfg: Config
    private lateinit var deck: Deck
    private lateinit var speaker: Speaker
    private lateinit var baseDir: File

    private var wi = 0           // 단어 index
    private var si = 0           // 예문 index
    private var phase = Phase.WORD
    private var revealed = true  // 회상 모드에서 발음/뜻 공개 여부
    private var autoMode = false
    private var lastKey = "-"
    private var pendingAdvance: Runnable? = null

    private lateinit var status: TextView
    private lateinit var main: TextView
    private lateinit var sub1: TextView
    private lateinit var sub2: TextView
    private lateinit var debug: TextView
    private lateinit var gestures: GestureDetector

    private val green = Color.rgb(0, 255, 102)
    private val dim = Color.rgb(0, 150, 60)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        baseDir = getExternalFilesDir(null) ?: filesDir
        File(baseDir, "decks").mkdirs()
        File(baseDir, "audio").mkdirs()
        cfg = Config.load(File(baseDir, "config.json"))
        autoMode = cfg.autoMode
        deck = loadDeck(cfg.deck)
        speaker = Speaker(this, File(baseDir, "audio"), cfg.ttsRateJa, cfg.ttsRateKo)
        speaker.statusListener = { updateStatus() }

        buildUi()
        restoreProgress()
        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { lastKey = "tap"; onTap(); return true }
            override fun onLongPress(e: MotionEvent) { lastKey = "long"; toggleAuto() }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val forward = if (abs(vx) >= abs(vy)) vx < 0 else vy < 0
                lastKey = "fling ${if (abs(vx) >= abs(vy)) "x" else "y"}=${(if (abs(vx) >= abs(vy)) vx else vy).toInt()}"
                if (forward xor cfg.swipeInvert) next() else prev()
                return true
            }
        })
        show()
    }

    // ---------- 데이터 ----------

    private fun loadDeck(name: String): Deck {
        val ext = File(baseDir, "decks/$name.json")
        val json = when {
            ext.exists() -> ext.readText()
            runCatching { assets.open("decks/$name.json").close() }.isSuccess ->
                assets.open("decks/$name.json").bufferedReader().use { it.readText() }
            else -> {
                // 설정한 덱이 없으면 외부 폴더 → assets 순으로 첫 번째 덱 사용
                val f = File(baseDir, "decks").listFiles { f -> f.name.endsWith(".json") && !f.name.endsWith(".audio.json") }
                    ?.sortedBy { it.name }?.firstOrNull()
                f?.readText() ?: assets.list("decks")!!.first { it.endsWith(".json") }
                    .let { assets.open("decks/$it").bufferedReader().use { r -> r.readText() } }
            }
        }
        return Deck.parse(json)
    }

    private fun prefs() = getSharedPreferences("progress", MODE_PRIVATE)

    private fun restoreProgress() {
        val p = prefs().getString("pos_${deck.id}", null)?.split(",") ?: return
        wi = p.getOrNull(0)?.toIntOrNull()?.coerceIn(0, deck.words.lastIndex) ?: 0
        si = p.getOrNull(1)?.toIntOrNull()?.coerceIn(0, deck.words[wi].sentences.lastIndex.coerceAtLeast(0)) ?: 0
        phase = Phase.WORD   // 다시 켰을 때는 단어 카드부터
    }

    private fun saveProgress() {
        prefs().edit().putString("pos_${deck.id}", "$wi,$si").apply()
    }

    // ---------- 화면 ----------

    private fun px(fraction: Float): Float {
        val w = resources.displayMetrics.widthPixels.toFloat()
        return w * fraction * cfg.textScale
    }

    private fun tv(sizeFrac: Float, color: Int, jp: Boolean): TextView = TextView(this).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(sizeFrac))
        setLineSpacing(0f, 1.08f)
        if (jp) textLocale = Locale.JAPAN   // 한자를 일본식 글꼴로 표시
        gravity = Gravity.START
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)   // 검정 = 투명 (waveguide)
            val pad = px(0.035f).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        status = tv(0.036f, dim, false)
        main = tv(0.066f, green, true).apply { typeface = Typeface.DEFAULT_BOLD }
        sub1 = tv(0.046f, green, false)
        sub2 = tv(0.046f, green, false)
        debug = tv(0.03f, dim, false)
        val gap = { h: Float -> View(this).apply { layoutParams = LinearLayout.LayoutParams(1, px(h).toInt()) } }
        root.addView(status)
        root.addView(gap(0.02f))
        root.addView(main)
        root.addView(gap(0.025f))
        root.addView(sub1)
        root.addView(gap(0.012f))
        root.addView(sub2)
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(debug)
        setContentView(root)
    }

    private fun word() = deck.words[wi]
    private fun sent() = word().sentences[si]

    private fun updateStatus() {
        val pos = when (phase) {
            Phase.WORD -> "단어"
            Phase.SENT -> "예문 ${si + 1}/${word().sentences.size}"
            Phase.NOTES -> "해설 ${si + 1}/${word().sentences.size}"
        }
        status.text = "${deck.level}  ${wi + 1}/${deck.words.size}  ·  $pos" + if (autoMode) "  ·  AUTO" else ""
        val tts = (if (speaker.jaTtsOk) "" else " [ja TTS 없음]") + (if (speaker.koTtsOk) "" else " [ko TTS 없음]")
        debug.text = if (cfg.showKeyDebug) "입력: $lastKey$tts" else ""
        debug.visibility = if (cfg.showKeyDebug) View.VISIBLE else View.GONE
    }

    /** 현재 상태를 화면에 그리고 음성을 재생 */
    private fun show() {
        cancelAdvance()
        val w = word()
        when (phase) {
            Phase.WORD -> {
                revealed = true
                main.text = w.disp
                main.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(0.1f))
                sub1.text = if (cfg.showHangul) w.hangul else ""
                sub2.text = listOf(w.ko, w.pos).filter { it.isNotEmpty() }.joinToString("  ·  ")
                speaker.play(w.audio + Clip.pause(400)) { afterAudio() }
            }
            Phase.SENT -> {
                val s = sent()
                main.text = s.disp
                main.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(0.066f))
                revealed = cfg.recallDelayMs <= 0
                renderSentenceSubs()
                val items = ArrayList<Clip>()
                repeat(cfg.jaRepeat) { i -> if (i > 0) items += Clip.pause(700); items += s.audioJa }
                if (cfg.readKoTranslation && revealed) { items += Clip.pause(300); items += s.audioKo }
                speaker.play(items) {
                    if (!revealed) {
                        // 회상 모드: 떠올릴 시간을 준 뒤 정답 공개
                        schedule(cfg.recallDelayMs) { reveal() }
                    } else afterAudio()
                }
            }
            Phase.NOTES -> {
                revealed = true
                val s = sent()
                main.text = "주요 단어"
                main.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(0.05f))
                sub1.text = s.notes.joinToString("\n") { n ->
                    val head = "${n.disp}  ${n.ko}"
                    if (n.formDisp != null) "$head\n   └ ${n.formDisp} : ${n.formKo ?: ""}" else head
                }
                sub1.textLocale = Locale.JAPAN
                sub2.text = ""
                speaker.play(s.audioNotes) { afterAudio() }
            }
        }
        if (phase != Phase.NOTES) sub1.textLocale = Locale.KOREA
        updateStatus()
        saveProgress()
    }

    private fun renderSentenceSubs() {
        val s = sent()
        sub1.text = if (revealed && cfg.showHangul) s.hangul else ""
        sub2.text = if (revealed && cfg.showKo) s.ko else if (!revealed) "…" else ""
    }

    private fun reveal() {
        if (phase != Phase.SENT || revealed) return
        revealed = true
        renderSentenceSubs()
        if (cfg.readKoTranslation) speaker.play(listOf(sent().audioKo)) { afterAudio() } else afterAudio()
    }

    private fun afterAudio() {
        if (autoMode) schedule(cfg.pauseMs) { next() }
    }

    private fun schedule(ms: Long, block: () -> Unit) {
        cancelAdvance()
        val r = Runnable { pendingAdvance = null; block() }
        pendingAdvance = r
        handler.postDelayed(r, ms)
    }

    private fun cancelAdvance() {
        pendingAdvance?.let { handler.removeCallbacks(it) }
        pendingAdvance = null
    }

    // ---------- 이동 ----------

    private fun next() {
        val w = word()
        when (phase) {
            Phase.WORD -> if (w.sentences.isNotEmpty()) { si = 0; phase = Phase.SENT } else nextWord()
            Phase.SENT -> phase = if (sent().notes.isNotEmpty()) Phase.NOTES else advanceSentence()
            Phase.NOTES -> phase = advanceSentence()
        }
        show()
    }

    private fun advanceSentence(): Phase {
        return if (si + 1 < word().sentences.size) { si++; Phase.SENT } else { nextWord(); Phase.WORD }
    }

    private fun nextWord() {
        wi = (wi + 1) % deck.words.size
        si = 0
        phase = Phase.WORD
    }

    private fun prev() {
        when (phase) {
            Phase.WORD -> {
                wi = if (wi == 0) deck.words.lastIndex else wi - 1
                val n = word().sentences.size
                if (n > 0) { si = n - 1; phase = Phase.NOTES }
            }
            Phase.SENT -> if (si == 0) phase = Phase.WORD else { si--; phase = Phase.NOTES }
            Phase.NOTES -> phase = Phase.SENT
        }
        show()
    }

    private fun onTap() {
        if (phase == Phase.SENT && !revealed) { speaker.stop(); cancelAdvance(); reveal(); updateStatus(); return }
        show()   // 다시 듣기
    }

    private fun toggleAuto() {
        autoMode = !autoMode
        updateStatus()
        if (autoMode) afterAudio() else cancelAdvance()
    }

    // ---------- 입력 ----------

    private var centerDownAt = 0L

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        lastKey = "key ${KeyEvent.keyCodeToString(keyCode)}($keyCode)"
        updateStatus()
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_NAVIGATE_NEXT,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (event.repeatCount == 0) { if (cfg.swipeInvert) prev() else next() }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_NAVIGATE_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (event.repeatCount == 0) { if (cfg.swipeInvert) next() else prev() }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                if (event.repeatCount == 0) centerDownAt = SystemClock.uptimeMillis()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                if (SystemClock.uptimeMillis() - centerDownAt > 700) toggleAuto() else onTap()
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestures.onTouchEvent(ev)
        return true
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        // 일부 기기는 터치패드를 일반 모션 이벤트(스크롤)로 보낸다
        if (ev.action == MotionEvent.ACTION_SCROLL) {
            val v = ev.getAxisValue(MotionEvent.AXIS_VSCROLL)
            val h = ev.getAxisValue(MotionEvent.AXIS_HSCROLL)
            val d = if (abs(h) > abs(v)) h else v
            lastKey = "scroll h=$h v=$v"
            if (SystemClock.uptimeMillis() - lastScrollAt > 400 && d != 0f) {
                lastScrollAt = SystemClock.uptimeMillis()
                if ((d < 0) xor cfg.swipeInvert) next() else prev()
            }
            updateStatus()
            return true
        }
        gestures.onTouchEvent(ev)
        return super.dispatchGenericMotionEvent(ev)
    }

    private var lastScrollAt = 0L

    override fun onPause() {
        super.onPause()
        saveProgress()
        cancelAdvance()
        speaker.stop()
    }

    override fun onResume() {
        super.onResume()
        if (::deck.isInitialized && ::main.isInitialized && pendingAdvance == null) updateStatus()
    }

    override fun onDestroy() {
        speaker.shutdown()
        super.onDestroy()
    }
}
