package com.sada.app

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.delay
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * يسجّل PCM 16-bit أحادي إلى WAV (LOSSLESS).
 * - يبدأ بـ VOICE_RECOGNITION (المناسب لأجهزة Realme/OPPO) ثم يجرّب المصادر الأخرى عند الحاجة.
 * - يتحقق من وجود إشارة صوتية فعلية ويتجنب التبديل العشوائي السريع في بداية المكالمة.
 * - لا يغيّر وضع AudioManager إطلاقاً حتى لا يتعارض مع مسار سماعة الأذن العادية.
 */
class CallAudioRecorder(private val ctx: Context, private val forceCall: Boolean = false) {
    @Volatile var running = true

    companion object {
        fun srcId(n: String) = when (n) {
            "VOICE_RECOGNITION" -> MediaRecorder.AudioSource.VOICE_RECOGNITION
            "VOICE_COMMUNICATION" -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            "MIC" -> MediaRecorder.AudioSource.MIC
            "UNPROCESSED" -> MediaRecorder.AudioSource.UNPROCESSED
            else -> MediaRecorder.AudioSource.DEFAULT
        }
        private val ALL = listOf("VOICE_RECOGNITION", "VOICE_COMMUNICATION", "MIC", "UNPROCESSED")
    }

    private fun sources(): List<String> {
        val chosen = if (Settings.source == "AUTO" || Settings.source !in ALL) "VOICE_RECOGNITION" else Settings.source
        return if (Settings.autoFallback || Settings.source == "AUTO")
            listOf(chosen) + ALL.filter { it != chosen } else listOf(chosen)
    }

    private fun open(name: String, sr: Int): AudioRecord? = try {
        val min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufSize = maxOf(min, sr) * 2
        val r = AudioRecord(
            srcId(name),
            sr,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufSize
        )
        if (r.state == AudioRecord.STATE_INITIALIZED) r else { r.release(); null }
    } catch (_: Exception) {
        null
    }

    private fun header(dataLen: Long, sr: Int): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray())
        b.putInt((36 + dataLen).toInt())
        b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray())
        b.putInt(16)
        b.putShort(1)
        b.putShort(1)
        b.putInt(sr)
        b.putInt(sr * 2)
        b.putShort(2)
        b.putShort(16)
        b.put("data".toByteArray())
        b.putInt(dataLen.toInt())
        return b.array()
    }

    suspend fun record() {
        val am = ctx.getSystemService(AudioManager::class.java)
        val inCall = forceCall || am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION
        val sr = Settings.sampleRate
        val order = sources()
        val startTime = System.currentTimeMillis()
        val file = File(Repo.dir, "sada_$startTime.wav")

        var totalSamples = 0L
        var maxRms = 0.0
        var activeSource = ""

        RandomAccessFile(file, "rw").use { raf ->
            raf.write(ByteArray(44))
            var idx = 0
            var rec: AudioRecord? = null
            var cur = ""
            var srcStart = 0L
            var srcMaxAbs = 0
            var srcMaxRms = 0.0
            var switchedCount = 0

            fun startSource(name: String): Boolean {
                val r = open(name, sr) ?: return false
                return try {
                    r.startRecording()
                    rec = r
                    cur = name
                    activeSource = name
                    srcStart = System.currentTimeMillis()
                    srcMaxAbs = 0
                    srcMaxRms = 0.0
                    true
                } catch (_: Exception) {
                    r.release()
                    false
                }
            }

            fun openNext(): Boolean {
                val prev = cur
                rec?.let { runCatching { it.stop() }; it.release() }
                rec = null
                while (idx < order.size) {
                    val candidate = order[idx++]
                    if (candidate != prev && startSource(candidate)) {
                        switchedCount++
                        return true
                    }
                }
                return prev.isNotEmpty() && startSource(prev)
            }

            if (!openNext()) {
                RecorderService.notice.value =
                    "تعذّر فتح الميكروفون. تأكد من منح إذن الميكروفون لصدى وألا يكون تطبيق آخر يحجز المسار الصوتي."
                file.delete()
                return
            }

            RecorderService.state.value = RecState(true, 0L, 0f, cur, inCall)
            val buf = ShortArray(sr / 10)
            val bytes = ByteBuffer.allocate(buf.size * 2).order(ByteOrder.LITTLE_ENDIAN)

            while (running) {
                val r = rec ?: break
                val n = r.read(buf, 0, buf.size)
                if (n < 0) break
                if (n == 0) {
                    delay(10)
                    continue
                }

                var sumSq = 0.0
                var peak = 0
                bytes.clear()
                for (i in 0 until n) {
                    val v = buf[i].toInt()
                    sumSq += v.toDouble() * v
                    bytes.putShort(buf[i])
                    val a = abs(v)
                    if (a > peak) peak = a
                }

                raf.write(bytes.array(), 0, n * 2)
                totalSamples += n

                val rms = sqrt(sumSq / n) / 32768.0
                if (rms > maxRms) maxRms = rms
                if (rms > srcMaxRms) srcMaxRms = rms
                if (peak > srcMaxAbs) srcMaxAbs = peak

                RecorderService.state.value = RecState(
                    recording = true,
                    elapsedMs = totalSamples * 1000L / sr,
                    level = (rms * 10.0).toFloat().coerceIn(0f, 1f),
                    source = cur,
                    inCall = inCall
                )

                val elapsedOnSrc = System.currentTimeMillis() - srcStart
                val deadZeros = elapsedOnSrc > 2500 && srcMaxAbs == 0
                val veryQuiet = elapsedOnSrc > 5000 && srcMaxRms < Settings.SILENT_RMS
                if ((deadZeros || veryQuiet) && idx < order.size && switchedCount < order.size) {
                    openNext()
                }
            }

            rec?.let { runCatching { it.stop() }; it.release() }
            raf.seek(0)
            raf.write(header(totalSamples * 2L, sr))
        }

        if (totalSamples == 0L) {
            file.delete()
            return
        }

        val silent = maxRms < Settings.SILENT_RMS
        val fmt = SimpleDateFormat("HH:mm", Locale.forLanguageTag("ar-u-nu-latn"))
        val title = (if (inCall) "مكالمة" else "تسجيل") + " — " + fmt.format(Date(startTime))
        val durationMs = totalSamples * 1000L / sr

        Repo.addAll(
            listOf(
                Rec(
                    id = UUID.randomUUID().toString(),
                    name = title,
                    path = file.path,
                    durationMs = durationMs,
                    createdAt = startTime,
                    type = if (inCall) "CALL" else "MIC",
                    silent = silent,
                    audioSourceUsed = activeSource
                )
            )
        )

        if (silent) {
            RecorderService.notice.value = if (inCall) {
                "تم حفظ التسجيل بحالة (صامت) بعد تجربة المصادر (${activeSource.ifBlank { "VOICE_RECOGNITION" }}). تأكد من تفعيل خدمة إمكانية الوصول لصدى ومن إعدادات البطارية في Realme."
            } else {
                "التسجيل صامت: لم يتم التقاط مستوى صوت كافٍ. تأكد من سلامة الميكروفون وعدم استخدامه بواسطة تطبيق آخر."
            }
        }
    }
}
