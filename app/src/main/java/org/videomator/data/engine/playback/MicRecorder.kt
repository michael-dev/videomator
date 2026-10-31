package org.videomator.data.engine.playback

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.sqrt

/**
 * Microphone recorder: captures 16-bit PCM mono at 44.1 kHz from [AudioRecord]
 * and streams it into a WAV file (the header sizes are patched on stop).
 * Publishes a live RMS level (0..1) for the recording UI meter.
 *
 * The caller must hold the RECORD_AUDIO runtime permission.
 */
class MicRecorder {

    companion object {
        private const val TAG = "MicRecorder"
        const val SAMPLE_RATE = 44100
        const val CHANNELS = 1
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var record: AudioRecord? = null
    private var job: Job? = null
    private var raf: RandomAccessFile? = null
    private var dataBytes = 0

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _level = MutableStateFlow(0f)
    /** Live input level (RMS, 0..1) for the recording meter. */
    val level: StateFlow<Float> = _level.asStateFlow()

    /** File the current recording is written to (null when idle). */
    var outputFile: File? = null
        private set

    /**
     * Starts recording into [file]. Returns false when the microphone cannot
     * be opened (missing permission, no mic, busy, ...).
     */
    @SuppressLint("MissingPermission")
    fun start(file: File): Boolean {
        if (_isRecording.value) return false
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return false
        var ar: AudioRecord? = null
        var out: RandomAccessFile? = null
        return try {
            ar = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
            if (ar.state != AudioRecord.STATE_INITIALIZED) {
                ar.release()
                return false
            }
            file.parentFile?.mkdirs()
            out = RandomAccessFile(file, "rw")
            out.setLength(0)
            // Placeholder header: sizes are patched on stop
            WavHeader.write(out, CHANNELS, SAMPLE_RATE, 0)
            ar.startRecording()
            record = ar
            raf = out
            dataBytes = 0
            outputFile = file
            _isRecording.value = true
            job = scope.launch {
                val buf = ByteArray(minBuf)
                while (isActive) {
                    val read = try {
                        ar.read(buf, 0, buf.size)
                    } catch (e: Exception) {
                        Log.e(TAG, "read failed", e)
                        break
                    }
                    if (read > 0) {
                        // RMS level over the buffer (16-bit little-endian mono)
                        var sum = 0.0
                        var i = 0
                        val frames = read / 2
                        while (i + 1 < read) {
                            val s = (buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)
                            val v = (if (s >= 0x8000) s - 0x10000 else s) / 32768.0
                            sum += v * v
                            i += 2
                        }
                        _level.value = sqrt(sum / frames.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
                        try {
                            out.write(buf, 0, read)
                            dataBytes += read
                        } catch (e: Exception) {
                            Log.e(TAG, "write failed", e)
                            break
                        }
                    }
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start recording", e)
            // Clean up partial state on failure (no leaked file handles)
            try {
                ar?.release()
            } catch (_: Exception) {
            }
            try {
                out?.close()
            } catch (_: Exception) {
            }
            record = null
            raf = null
            outputFile = null
            _isRecording.value = false
            file.delete()
            false
        }
    }

    /**
     * Stops the recording, patches the WAV header and returns the file
     * (null when nothing was recording).
     */
    fun stop(): File? {
        if (!_isRecording.value) return null
        _isRecording.value = false
        job?.cancel()
        job = null
        try {
            record?.stop()
        } catch (_: Exception) {
        }
        record?.release()
        record = null
        val file = outputFile
        try {
            raf?.let { WavHeader.patchSizes(it, dataBytes) }
            raf?.close()
        } catch (_: Exception) {
        }
        raf = null
        outputFile = null
        _level.value = 0f
        return file
    }

    /** Stops the recording and deletes the partial file. */
    fun cancel() {
        stop()?.delete()
    }
}
