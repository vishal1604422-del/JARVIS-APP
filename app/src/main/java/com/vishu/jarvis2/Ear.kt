package com.vishu.jarvis2

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import java.io.ByteArrayOutputStream

/** Keeps the microphone open the whole time and cuts the audio into spoken sentences, so the mic never switches on and off. */
object Ear {
    @Volatile private var run = false
    @Volatile private var gen = 0
    private var th: Thread? = null
    private const val RATE = 16000
    private const val FRAME = 320

    fun wav(pcm: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(); val n = pcm.size
        fun i32(v: Int) { o.write(v and 255); o.write((v shr 8) and 255); o.write((v shr 16) and 255); o.write((v shr 24) and 255) }
        fun i16(v: Int) { o.write(v and 255); o.write((v shr 8) and 255) }
        o.write("RIFF".toByteArray()); i32(36 + n); o.write("WAVEfmt ".toByteArray()); i32(16); i16(1); i16(1); i32(RATE); i32(RATE * 2); i16(2); i16(16)
        o.write("data".toByteArray()); i32(n); o.write(pcm)
        return o.toByteArray()
    }

    private fun put(o: ByteArrayOutputStream, f: ShortArray) { for (s in f) { o.write(s.toInt() and 255); o.write((s.toInt() shr 8) and 255) } }

    fun start(source: Int, gate: () -> Boolean, onUtt: (ByteArray) -> Unit, onFail: (String) -> Unit) {
        if (run) return
        run = true; gen++; val my = gen
        th = Thread {
            var rec: AudioRecord? = null
            var noiseSuppressor: NoiseSuppressor? = null
            var echoCanceler: AcousticEchoCanceler? = null
            var gainControl: AutomaticGainControl? = null
            try {
                val minB = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                rec = AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minB, FRAME * 32))
                if (rec.state != AudioRecord.STATE_INITIALIZED) { onFail("Microphone could not start. Close other apps that use the mic."); run = false; return@Thread }
                // Enable the phone's built-in voice cleanup when the device supports it.
                // Effects are optional: a device/ROM that rejects one still records normally.
                try { if (NoiseSuppressor.isAvailable()) noiseSuppressor = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } } catch (_: Exception) {}
                try { if (AutomaticGainControl.isAvailable()) gainControl = AutomaticGainControl.create(rec.audioSessionId)?.apply { enabled = true } } catch (_: Exception) {}
                try { if (source == android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION && AcousticEchoCanceler.isAvailable()) echoCanceler = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } } catch (_: Exception) {}
                rec.startRecording()
                val buf = ShortArray(FRAME); val pre = ArrayDeque<ShortArray>(); val utt = ByteArrayOutputStream()
                var floor = 180.0; var speech = false; var loud = 0; var quiet = 0; var voiced = 0
                while (run && my == gen) {
                    val n = rec.read(buf, 0, FRAME)
                    if (n < 0) {
                        // the system took the mic for a moment (call, other app): wait and open it again
                        try { rec.stop() } catch (x: Exception) {}
                        Thread.sleep(500)
                        try { rec.startRecording() } catch (x: Exception) {}
                        continue
                    }
                    if (n == 0) continue
                    if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { try { rec.startRecording() } catch (x: Exception) {} }
                    var sum = 0.0; for (i in 0 until n) sum += buf[i].toDouble() * buf[i].toDouble()
                    val rms = Math.sqrt(sum / n); val thr = floor * 2.2 + 180
                    if (!gate()) { speech = false; utt.reset(); loud = 0; quiet = 0; voiced = 0; pre.clear(); continue }
                    if (!speech) {
                        if (rms < thr) floor = (floor * 0.98 + rms * 0.02).coerceIn(50.0, 2500.0)
                        pre.addLast(buf.copyOf(n)); if (pre.size > 18) pre.removeFirst()
                        if (rms > thr) loud++ else loud = 0
                        if (loud >= 3) { speech = true; quiet = 0; voiced = 0; utt.reset(); for (f in pre) put(utt, f); pre.clear() }
                    } else {
                        put(utt, buf.copyOf(n))
                        if (rms > thr * 0.7) { quiet = 0; voiced++ } else quiet++
                        if (quiet >= 28 || utt.size() > RATE * 2 * 20) {
                            speech = false; loud = 0
                            if (voiced >= 9) onUtt(utt.toByteArray())
                            utt.reset(); pre.clear()
                        }
                    }
                }
            } catch (e: Exception) { onFail("Microphone error: " + e.message); run = false }
            finally { try { rec?.stop() } catch (e: Exception) {}; try { rec?.release() } catch (e: Exception) {}; try { noiseSuppressor?.release() } catch (e: Exception) {}; try { echoCanceler?.release() } catch (e: Exception) {}; try { gainControl?.release() } catch (e: Exception) {} }
        }
        th?.start()
    }

    fun stop() { run = false }
    fun running() = run
}
