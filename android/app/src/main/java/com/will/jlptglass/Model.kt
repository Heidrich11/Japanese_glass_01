package com.will.jlptglass

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 오디오 한 조각: 언어, TTS 대체용 텍스트, mp3 파일 이름(clip id) */
data class Clip(val lang: String, val text: String, val id: String) {
    companion object {
        fun from(a: JSONArray) = Clip(a.getString(0), a.getString(1), a.getString(2))
        fun list(a: JSONArray?): List<Clip> =
            if (a == null) emptyList() else (0 until a.length()).map { from(a.getJSONArray(it)) }

        fun pause(ms: Long) = Clip("pause", ms.toString(), "")
    }
}

data class Note(
    val disp: String, val pos: String, val ko: String,
    val formDisp: String?, val formKo: String?
)

data class Sentence(
    val disp: String, val hangul: String, val ko: String,
    val audioJa: Clip, val audioKo: Clip,
    val notes: List<Note>, val audioNotes: List<Clip>
)

data class Word(
    val disp: String, val hangul: String, val ko: String, val pos: String, val level: String,
    val audio: List<Clip>, val sentences: List<Sentence>
)

/** days: 일차별 단어 index 목록. 일차 정보가 없는 덱은 전체를 1일차 하나로 본다. */
data class Deck(val id: String, val title: String, val level: String, val words: List<Word>, val days: List<List<Int>>) {
    companion object {
        fun parse(json: String): Deck {
            val o = JSONObject(json)
            val ws = o.getJSONArray("words")
            val words = (0 until ws.length()).map { i ->
                val w = ws.getJSONObject(i)
                val ss = w.getJSONArray("sentences")
                Word(
                    disp = w.getString("disp"),
                    hangul = w.optString("hangul"),
                    ko = w.optString("ko"),
                    pos = w.optString("pos"),
                    level = w.optString("level"),
                    audio = Clip.list(w.optJSONArray("audio")),
                    sentences = (0 until ss.length()).map { j ->
                        val s = ss.getJSONObject(j)
                        val ns = s.optJSONArray("notes") ?: JSONArray()
                        Sentence(
                            disp = s.getString("disp"),
                            hangul = s.optString("hangul"),
                            ko = s.optString("ko"),
                            audioJa = Clip.from(s.getJSONArray("audio_ja")),
                            audioKo = Clip.from(s.getJSONArray("audio_ko")),
                            notes = (0 until ns.length()).map { k ->
                                val n = ns.getJSONObject(k)
                                Note(
                                    disp = n.getString("disp"),
                                    pos = n.optString("pos"),
                                    ko = n.optString("ko"),
                                    formDisp = n.optString("form_disp").ifEmpty { null },
                                    formKo = n.optString("form_ko").ifEmpty { null }
                                )
                            },
                            audioNotes = Clip.list(s.optJSONArray("audio_notes"))
                        )
                    }
                )
            }
            val ds = o.optJSONArray("days")
            val days = if (ds == null || ds.length() == 0) listOf(words.indices.toList())
            else (0 until ds.length()).map { d -> val a = ds.getJSONArray(d); (0 until a.length()).map { a.getInt(it) } }
            return Deck(o.optString("id"), o.optString("title"), o.optString("level"), words, days)
        }
    }
}

/** /sdcard/Android/data/com.will.jlptglass/files/config.json 으로 덮어쓸 수 있는 설정 */
data class Config(
    val deck: String = "course",
    val autoMode: Boolean = false,        // true: 오디오가 끝나면 자동으로 다음 (라디오 모드)
    val jaRepeat: Int = 1,                // 일본어 문장 반복 횟수
    val readKoTranslation: Boolean = false, // 문장 뒤에 한국어 번역도 읽기
    val pauseMs: Long = 1500,             // 자동 모드에서 다음 화면까지 쉬는 시간
    val recallDelayMs: Long = 0,          // >0 이면 일본어만 먼저 보여주고 n ms 뒤 발음/뜻 공개
    val showHangul: Boolean = true,
    val showKo: Boolean = true,
    val textScale: Float = 1.0f,
    val swipeInvert: Boolean = false,     // 스와이프 방향이 반대로 느껴지면 true
    val showKeyDebug: Boolean = true,     // 화면 하단에 마지막 입력(keycode) 표시
    val ttsRateJa: Float = 0.9f,
    val ttsRateKo: Float = 1.0f
) {
    fun toJson(): String = JSONObject().apply {
        put("deck", deck); put("autoMode", autoMode); put("jaRepeat", jaRepeat)
        put("readKoTranslation", readKoTranslation); put("pauseMs", pauseMs)
        put("recallDelayMs", recallDelayMs); put("showHangul", showHangul); put("showKo", showKo)
        put("textScale", textScale.toDouble()); put("swipeInvert", swipeInvert)
        put("showKeyDebug", showKeyDebug); put("ttsRateJa", ttsRateJa.toDouble())
        put("ttsRateKo", ttsRateKo.toDouble())
    }.toString(2)

    companion object {
        fun load(file: File): Config {
            val d = Config()
            if (!file.exists()) {
                runCatching { file.parentFile?.mkdirs(); file.writeText(d.toJson()) }
                return d
            }
            return runCatching {
                val o = JSONObject(file.readText())
                Config(
                    deck = o.optString("deck", d.deck),
                    autoMode = o.optBoolean("autoMode", d.autoMode),
                    jaRepeat = o.optInt("jaRepeat", d.jaRepeat).coerceIn(1, 5),
                    readKoTranslation = o.optBoolean("readKoTranslation", d.readKoTranslation),
                    pauseMs = o.optLong("pauseMs", d.pauseMs),
                    recallDelayMs = o.optLong("recallDelayMs", d.recallDelayMs),
                    showHangul = o.optBoolean("showHangul", d.showHangul),
                    showKo = o.optBoolean("showKo", d.showKo),
                    textScale = o.optDouble("textScale", d.textScale.toDouble()).toFloat(),
                    swipeInvert = o.optBoolean("swipeInvert", d.swipeInvert),
                    showKeyDebug = o.optBoolean("showKeyDebug", d.showKeyDebug),
                    ttsRateJa = o.optDouble("ttsRateJa", d.ttsRateJa.toDouble()).toFloat(),
                    ttsRateKo = o.optDouble("ttsRateKo", d.ttsRateKo.toDouble()).toFloat()
                )
            }.getOrDefault(d)
        }
    }
}
