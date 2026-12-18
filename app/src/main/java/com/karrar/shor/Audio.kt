package com.karrar.shor

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.os.Build
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.pow

object AudioUtil {
    /** هل توجد سماعة (سلكية/بلوتوث/USB)؟ */
    fun hasHeadphones(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == 26 // BLE headset
        }
    }

    fun recordings(ctx: Context): List<File> =
        ctx.filesDir.listFiles { f -> f.extension == "m4a" }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()
}

/** تسجيل الصوت إلى ملف m4a */
class Recorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    private var file: File? = null

    fun start() {
        val f = File(ctx.filesDir, "shor_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioSamplingRate(44100)
        r.setAudioEncodingBitRate(128000)
        r.setOutputFile(f.absolutePath)
        r.prepare()
        r.start()
        rec = r; file = f
    }

    fun stop() {
        try { rec?.stop() } catch (_: Exception) { file?.delete() }
        rec?.release(); rec = null
    }
}

/** تشغيل مع سرعة + طبقة + تضخيم + إيكولايزر + تكرار */
class ShorPlayer {
    private var mp: MediaPlayer? = null
    private var eq: Equalizer? = null
    private var boost: LoudnessEnhancer? = null
    private var fx: Fx? = null
    private var remaining = 0

    val isPlaying get() = mp != null

    fun play(path: String, fx: Fx, onDone: () -> Unit) {
        stop()
        this.fx = fx
        val p = MediaPlayer()
        p.setDataSource(path)
        p.prepare()
        mp = p
        eq = Equalizer(0, p.audioSessionId).apply { enabled = true }
        boost = LoudnessEnhancer(p.audioSessionId).apply { enabled = true }
        remaining = fx.loops
        p.setOnCompletionListener {
            if (fx.loops == 0 || --remaining > 0) {
                it.start(); apply(fx)
            } else {
                stop(); onDone()
            }
        }
        p.start()
        apply(fx)
    }

    fun apply(fx: Fx) {
        val m = mp ?: return
        eq?.let { e ->
            val r = e.bandLevelRange
            val n = e.numberOfBands.toInt()
            for (i in 0 until n) {
                val db = when (i) { 0 -> fx.bass; n - 1 -> fx.treble; else -> 0f }
                e.setBandLevel(i.toShort(), (db * 100).toInt().coerceIn(r[0].toInt(), r[1].toInt()).toShort())
            }
        }
        boost?.setTargetGain((fx.gain * 100).toInt())
        if (m.isPlaying) {
            m.playbackParams = PlaybackParams().setSpeed(fx.speed).setPitch(fx.pitch)
        }
    }

    fun stop() {
        try { mp?.stop() } catch (_: Exception) {}
        eq?.release(); boost?.release(); mp?.release()
        eq = null; boost = null; mp = null
    }
}

/** صوت مباشر من المايك إلى السماعة (للسماعة فقط حتى ما يصير صفير) */
class LiveEngine {
    @Volatile var gainDb = 6f
    @Volatile var bass = 0f
    @Volatile var treble = 0f
    @Volatile var reverb = false
    @Volatile private var running = false
    @Volatile private var eq: Equalizer? = null
    @Volatile private var rev: PresetReverb? = null
    private var th: Thread? = null

    val isRunning get() = running

    fun updateEffects() {
        eq?.let { e ->
            val r = e.bandLevelRange
            val n = e.numberOfBands.toInt()
            for (i in 0 until n) {
                val db = when (i) { 0 -> bass; n - 1 -> treble; else -> 0f }
                e.setBandLevel(i.toShort(), (db * 100).toInt().coerceIn(r[0].toInt(), r[1].toInt()).toShort())
            }
        }
        rev?.enabled = reverb
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        th = thread(isDaemon = true) {
            val sr = 44100
            val inMin = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val outMin = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC, sr,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, inMin * 2
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(sr)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                )
                .setBufferSizeInBytes(outMin)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            try {
                eq = Equalizer(0, track.audioSessionId).apply { enabled = true }
                rev = PresetReverb(0, track.audioSessionId).apply {
                    preset = PresetReverb.PRESET_LARGEHALL
                    enabled = reverb
                }
                updateEffects()
            } catch (_: Exception) {}
            val buf = ShortArray(512)
            rec.startRecording()
            track.play()
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                val g = 10.0.pow(gainDb / 20.0).toFloat()
                for (i in 0 until n) {
                    buf[i] = (buf[i] * g).toInt().coerceIn(-32768, 32767).toShort()
                }
                track.write(buf, 0, n)
            }
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
            try { track.stop() } catch (_: Exception) {}
            eq?.release(); rev?.release(); eq = null; rev = null
            track.release()
        }
    }

    fun stop() { running = false }
}
