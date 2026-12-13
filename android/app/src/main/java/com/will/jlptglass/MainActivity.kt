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
 * Rokid Glasses 용 JLPT 학습 화면 (일차 코스).
 * 하루 흐름: [단어 카드] → [예문] → [해설] … × 그날 단어 수 → [Day 완료]
 *
 * 입력 (터치패드 / 키)
 *   앞으로 스와이프 · →      다음
 *   뒤로 스와이프  · ←      이전 (지나간 내용 다시 보기)
 *   탭                       다시 듣기 (회상 모드에서는 정답 공개)
 *   더블탭 · MENU 키          메뉴 (이어서 / 오늘 처음부터 / 어제 복습 / Day 선택 / 자동 모드 / 종료)
 *   길게 누르기               자동 모드 on/off
 *   BACK                     종료 (진행 위치는 자동 저장)
 */
class MainActivity : Activity() {

    private enum class Phase { WORD, SENT, NOTES, DONE }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var cfg: Config
    private lateinit var deck: Deck
    private lateinit var speaker: Speaker
    private lateinit var baseDir: File

    private var day = 0          // 일차 index
    private var pos = 0          // 그날 단어 중 몇 번째
    private var si = 0           // 예문 index
    private var phase = Phase.WORD
    private var revealed = true
    private var autoMode = false
    private var lastKey = "-"
    private var pendingAdvance: Runnable? = null

    // 메뉴
    private var menuOpen = false
    private var menuSel = 0
    private var pickingDay = false
    private var pickDay = 0
    private val menuItems = listOf("이어서 학습", "오늘 처음부터", "어제 복습", "Day 선택", "자동 모드", "종료")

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
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { lastKey = "tap"; onTap(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { lastKey = "double tap"; toggleMenu(); return true }
            override fun onLongPress(e: MotionEvent) { lastKey = "long"; toggleAuto() }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val horizontal = abs(vx) >= abs(vy)
                val forward = if (horizontal) vx < 0 else vy < 0
                lastKey = "fling ${if (horizontal) "x" else "y"}=${(if (horizontal) vx else vy).toInt()}"
                if (forward xor cfg.swipeInvert) onNext() else onPrev()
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
                val f = File(baseDir, "decks").listFiles { f -> f.name.endsWith(".json") && !f.name.endsWith(".audio.json") }
                    ?.sortedBy { it.name }?.firstOrNull()
                f?.readText() ?: assets.list("decks")!!.first { it.endsWith(".json") }
                    .let { assets.open("decks/$it").bufferedReader().use { r -> r.readText() } }
            }
        }
        return Deck.parse(json)
    }

    private fun prefs() = getSharedPreferences("progress", MODE_PRIVATE)

    /** 현재 위치와 '가장 멀리 간 위치(이어서 학습 지점)'를 따로 저장 */
    private fun restoreProgress() {
        val p = prefs().getString("pos_${deck.id}", null)?.split(",")
        day = p?.getOrNull(0)?.toIntOrNull()?.coerceIn(0, deck.days.lastIndex) ?: 0
        pos = p?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, (deck.days[day].size - 1).coerceAtLeast(0)) ?: 0
        si = 0
        phase = Phase.WORD
    }

    private fun frontier(): Pair<Int, Int> {
        val p = prefs().getString("far_${deck.id}", null)?.split(",") ?: return 0 to 0
        val d = p.getOrNull(0)?.toIntOrNull()?.coerceIn(0, deck.days.lastIndex) ?: 0
        val q = p.getOrNull(1)?.toIntOrNull()?.coerceIn(0, (deck.days[d].size - 1).coerceAtLeast(0)) ?: 0
        return d to q
    }

    private fun saveProgress() {
        val e = prefs().edit().putString("pos_${deck.id}", "$day,$pos")
        val (fd, fp) = frontier()
        if (day > fd || (day == fd && pos > fp)) e.putString("far_${deck.id}", "$day,$pos")
        e.apply()
    }

    // ---------- 화면 ----------

    private fun px(fraction: Float): Float = resources.displayMetrics.widthPixels.toFloat() * fraction * cfg.textScale

    private fun tv(sizeFrac: Float, color: Int, jp: Boolean): TextView = TextView(this).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(sizeFrac))
        setLineSpacing(0f, 1.08f)
        if (jp) textLocale = Locale.JAPAN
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

    private fun dayWords() = deck.days[day]
    private fun word() = deck.words[dayWords()[pos]]
    private fun sent() = word().sentences[si]
    private val multiDay get() = deck.days.size > 1

    private fun updateStatus() {
        if (menuOpen) {
            status.text = "메뉴  ·  Day ${day + 1}/${deck.days.size}"
        } else {
            val where = when (phase) {
                Phase.WORD -> "단어"
                Phase.SENT -> "예문 ${si + 1}/${word().sentences.size}"
                Phase.NOTES -> "해설 ${si + 1}/${word().sentences.size}"
                Phase.DONE -> "완료"
            }
            val dayPart = if (multiDay) "Day ${day + 1}/${deck.days.size}  ${minOf(pos + 1, dayWords().size)}/${dayWords().size}"
            else "${deck.level}  ${pos + 1}/${dayWords().size}"
            status.text = "$dayPart  ·  $where" + if (autoMode) "  ·  AUTO" else ""
        }
        val tts = (if (speaker.jaTtsOk) "" else " [ja TTS 없음]") + (if (speaker.koTtsOk) "" else " [ko TTS 없음]")
        debug.text = if (cfg.showKeyDebug) "입력: $lastKey$tts" else ""
        debug.visibility = if (cfg.showKeyDebug) View.VISIBLE else View.GONE
    }

    private fun show() {
        cancelAdvance()
        if (menuOpen) { renderMenu(); return }
        sub1.textLocale = Locale.KOREA
        when (phase) {
            Phase.WORD -> {
                val w = word()
                revealed = true
                main.text = w.disp
                main.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(0.1f))
                sub1.text = if (cfg.showHangul) w.hangul else ""
                val tail = if (w.sentences.isEmpty() && multiDay) "  ·  (예문 준비 중)" else ""
                sub2.text = listOf(w.ko, w.pos).filter { it.isNotEmpty() }.joinToString("  ·  ") + tail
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
                    if (!revealed) schedule(cfg.recallDelayMs) { reveal() } else afterAudio()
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
            Phase.DONE -> {
                main.text = "Day ${day + 1} 완료!"
                main.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(0.08f))
                sub1.text = "오늘 ${dayWords().size}단어를 끝냈습니다."
                sub2.text = if (day < deck.days.lastIndex) "다음으로 넘기면 Day ${day + 2}\n더블탭: 메뉴 (복습·종료)"
                else "코스 마지막 날입니다. 더블탭: 메뉴"
                speaker.play(listOf(Clip("ko", "${day + 1}일차 완료", ""))) {}
            }
        }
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
        if (autoMode && !menuOpen && phase != Phase.DONE) schedule(cfg.pauseMs) { next() }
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

    private fun onNext() { if (menuOpen) menuMove(1) else next() }
    private fun onPrev() { if (menuOpen) menuMove(-1) else prev() }

    private fun next() {
        when (phase) {
            Phase.WORD -> if (word().sentences.isNotEmpty()) { si = 0; phase = Phase.SENT } else nextWord()
            Phase.SENT -> if (sent().notes.isNotEmpty()) phase = Phase.NOTES else advanceSentence()
            Phase.NOTES -> advanceSentence()
            Phase.DONE -> {
                if (day < deck.days.lastIndex) { day++; pos = 0; si = 0; phase = Phase.WORD }
            }
        }
        show()
    }

    private fun advanceSentence() {
        if (si + 1 < word().sentences.size) { si++; phase = Phase.SENT } else nextWord()
    }

    private fun nextWord() {
        si = 0
        if (pos + 1 < dayWords().size) { pos++; phase = Phase.WORD }
        else if (multiDay) phase = Phase.DONE
        else { pos = 0; phase = Phase.WORD }   // 일차 없는 덱은 처음으로
    }

    private fun prev() {
        when (phase) {
            Phase.DONE -> { pos = dayWords().lastIndex; lastStepOfWord() }
            Phase.WORD -> {
                if (pos > 0) { pos--; lastStepOfWord() }
                else if (day > 0) { day--; pos = dayWords().lastIndex; lastStepOfWord() }
            }
            Phase.SENT -> if (si == 0) phase = Phase.WORD else { si--; phase = Phase.NOTES }
            Phase.NOTES -> phase = Phase.SENT
        }
        show()
    }

    private fun lastStepOfWord() {
        val n = word().sentences.size
        if (n > 0) { si = n - 1; phase = Phase.NOTES } else { si = 0; phase = Phase.WORD }
    }

    private fun goTo(d: Int, p: Int) {
        day = d.coerceIn(0, deck.days.lastIndex)
        pos = p.coerceIn(0, (dayWords().size - 1).coerceAtLeast(0))
        si = 0; phase = Phase.WORD
    }

    private fun onTap() {
        if (menuOpen) { menuSelect(); return }
        if (phase == Phase.SENT && !revealed) { speaker.stop(); cancelAdvance(); reveal(); updateStatus(); return }
        show()   // 다시 듣기
    }

    private fun toggleAuto() {
        autoMode = !autoMode
        if (menuOpen) renderMenu()
        updateStatus()
        if (autoMode) afterAudio() else cancelAdvance()
    }

    // ---------- 메뉴 ----------

    private fun toggleMenu() {
        menuOpen = !menuOpen
        pickingDay = false
        menuSel = 0
        speaker.stop(); cancelAdvance()
        if (menuOpen) renderMenu() else show()
    }

    private fun menuMove(d: Int) {
        if (pickingDay) pickDay = (pickDay + d).coerceIn(0, deck.days.lastIndex)
        else menuSel = (menuSel + d + menuItems.size) % menuItems.size
        renderMenu()
    }

    private fun renderMenu() {
        main.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(0.05f))
        if (pickingDay) {
            main.text = "Day 선택"
            sub1.text = "◀  Day ${pickDay + 1}  ▶"
            sub2.text = "스와이프: 일차 변경  ·  탭: 이동  ·  더블탭: 취소"
        } else {
            main.text = "메뉴"
            sub1.text = menuItems.mapIndexed { i, s ->
                val label = if (s == "자동 모드") "$s: ${if (autoMode) "켜짐" else "꺼짐"}" else s
                (if (i == menuSel) "▶ " else "   ") + label
            }.joinToString("\n")
            val (fd, fp) = frontier()
            sub2.text = "이어서: Day ${fd + 1} · ${fp + 1}번째 단어"
        }
        sub1.textLocale = Locale.KOREA
        updateStatus()
    }

    private fun menuSelect() {
        if (pickingDay) { goTo(pickDay, 0); closeMenu(); return }
        when (menuItems[menuSel]) {
            "이어서 학습" -> { val (d, p) = frontier(); goTo(d, p); closeMenu() }
            "오늘 처음부터" -> { goTo(day, 0); closeMenu() }
            "어제 복습" -> { goTo(day - 1, 0); closeMenu() }
            "Day 선택" -> { pickingDay = true; pickDay = day; renderMenu() }
            "자동 모드" -> toggleAuto()
            "종료" -> { saveProgress(); finish() }
        }
    }

    private fun closeMenu() {
        menuOpen = false; pickingDay = false
        show()
    }

    // ---------- 입력 ----------

    private var centerDownAt = 0L
    private var lastCenterUp = 0L
    private var pendingTap: Runnable? = null

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        lastKey = "key ${KeyEvent.keyCodeToString(keyCode)}($keyCode)"
        updateStatus()
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_NAVIGATE_NEXT,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (event.repeatCount == 0) { if (cfg.swipeInvert) onPrev() else onNext() }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_NAVIGATE_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (event.repeatCount == 0) { if (cfg.swipeInvert) onNext() else onPrev() }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                if (event.repeatCount == 0) centerDownAt = SystemClock.uptimeMillis()
                return true
            }
            KeyEvent.KEYCODE_MENU -> { toggleMenu(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                val now = SystemClock.uptimeMillis()
                when {
                    now - centerDownAt > 700 -> toggleAuto()
                    now - lastCenterUp < 350 -> {       // 두 번 눌림 → 메뉴
                        pendingTap?.let { handler.removeCallbacks(it) }; pendingTap = null
                        lastCenterUp = 0L
                        toggleMenu()
                        return true
                    }
                    else -> {                           // 한 번 눌림 → 잠시 기다렸다가 탭 처리
                        val r = Runnable { pendingTap = null; onTap() }
                        pendingTap = r
                        handler.postDelayed(r, 350)
                    }
                }
                lastCenterUp = now
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (menuOpen) { closeMenu(); return }
        saveProgress()
        super.onBackPressed()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestures.onTouchEvent(ev)
        return true
    }

    private var lastScrollAt = 0L

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_SCROLL) {
            val v = ev.getAxisValue(MotionEvent.AXIS_VSCROLL)
            val h = ev.getAxisValue(MotionEvent.AXIS_HSCROLL)
            val d = if (abs(h) > abs(v)) h else v
            lastKey = "scroll h=$h v=$v"
            if (SystemClock.uptimeMillis() - lastScrollAt > 400 && d != 0f) {
                lastScrollAt = SystemClock.uptimeMillis()
                if ((d < 0) xor cfg.swipeInvert) onNext() else onPrev()
            }
            updateStatus()
            return true
        }
        gestures.onTouchEvent(ev)
        return super.dispatchGenericMotionEvent(ev)
    }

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
