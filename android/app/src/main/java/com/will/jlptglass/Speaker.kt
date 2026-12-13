package com.will.jlptglass

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale

/**
 * 오디오 조각(Clip)을 순서대로 재생한다.
 * 1순위: 외부 폴더의 mp3 (files/audio/<id>.mp3, adb push 로 교체 가능)
 * 2순위: APK 안의 assets/audio/<id>.mp3
 * 3순위: 기기 내장 TTS (ja-JP / ko-KR) — mp3 가 없을 때의 대체 수단
 */
class Speaker(
    private val ctx: Context,
    private val audioDir: File,
    var rateJa: Float,
    var rateKo: Float
) : TextToSpeech.OnInitListener {

    private val main = Handler(Looper.getMainLooper())
    private val tts = TextToSpeech(ctx, this)
    private var ttsReady = false
    var jaTtsOk = false
        private set
    var koTtsOk = false
        private set
    private var enTtsOk = false

    private val assetAudio: Set<String> =
        runCatching { ctx.assets.list("audio")?.toSet() ?: emptySet() }.getOrDefault(emptySet())

    private var queue = ArrayDeque<Clip>()
    private var onDone: (() -> Unit)? = null
    private var player: MediaPlayer? = null
    private var generation = 0
    var statusListener: (() -> Unit)? = null

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            jaTtsOk = tts.isLanguageAvailable(Locale.JAPAN) >= TextToSpeech.LANG_AVAILABLE
            koTtsOk = tts.isLanguageAvailable(Locale.KOREA) >= TextToSpeech.LANG_AVAILABLE
            enTtsOk = tts.isLanguageAvailable(Locale.US) >= TextToSpeech.LANG_AVAILABLE
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) = finished(utteranceId)
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = finished(utteranceId)
                override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)
            })
        }
        main.post { statusListener?.invoke() }
    }

    private fun finished(utteranceId: String?) {
        val gen = utteranceId?.substringBefore(':')?.toIntOrNull() ?: return
        main.post { next(gen) }
    }

    /** 새 재생 목록 시작 (이전 재생은 즉시 중단) */
    fun play(items: List<Clip>, done: (() -> Unit)? = null) {
        stop()
        queue = ArrayDeque(items)
        onDone = done
        val gen = generation
        main.post { next(gen) }
    }

    fun stop() {
        generation++
        queue.clear()
        onDone = null
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        if (ttsReady) tts.stop()
    }

    fun hasMp3(c: Clip) = File(audioDir, c.id + ".mp3").exists() || assetAudio.contains(c.id + ".mp3")

    private fun next(gen: Int) {
        if (gen != generation) return
        val c = queue.removeFirstOrNull()
        if (c == null) {
            val d = onDone; onDone = null; d?.invoke(); return
        }
        when {
            c.lang == "pause" -> main.postDelayed({ next(gen) }, c.text.toLongOrNull() ?: 500L)
            File(audioDir, c.id + ".mp3").exists() -> playFile(gen, c, File(audioDir, c.id + ".mp3"))
            assetAudio.contains(c.id + ".mp3") -> playFile(gen, c, null)
            else -> speak(gen, c)
        }
    }

    private fun playFile(gen: Int, c: Clip, file: File?) {
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            if (file != null) {
                mp.setDataSource(file.path)
            } else {
                ctx.assets.openFd("audio/${c.id}.mp3").use { fd ->
                    mp.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                }
            }
            mp.setOnCompletionListener {
                it.release(); if (player === it) player = null
                main.post { next(gen) }
            }
            mp.setOnErrorListener { p, _, _ ->
                p.release(); if (player === p) player = null
                main.post { speak(gen, c) }; true
            }
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            mp.release(); if (player === mp) player = null
            speak(gen, c)
        }
    }

    private fun speak(gen: Int, c: Clip) {
        if (gen != generation) return
        val ok = when (c.lang) { "ja" -> jaTtsOk; "en" -> enTtsOk; else -> koTtsOk }
        if (!ttsReady || !ok) {
            // 음성이 없으면 글자 수에 비례해 잠시 멈춘 뒤 진행 (화면은 계속 보이도록)
            main.postDelayed({ next(gen) }, 400L + 120L * c.text.length.coerceAtMost(30))
            return
        }
        tts.setLanguage(when (c.lang) { "ja" -> Locale.JAPAN; "en" -> Locale.US; else -> Locale.KOREA })
        tts.setSpeechRate(if (c.lang == "ja") rateJa else rateKo)
        tts.speak(c.text, TextToSpeech.QUEUE_FLUSH, null, "$gen:${c.id}")
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
