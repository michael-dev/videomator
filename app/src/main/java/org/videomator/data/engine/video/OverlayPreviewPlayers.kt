package org.videomator.data.engine.video

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import android.view.Surface
import java.io.File

/**
 * Pool of muted [MediaPlayer]s backing the PiP overlay layers in the editor
 * preview: one player per overlay clip id, each attached to its own
 * TextureView surface so Compose can position/scale/fade it over the base
 * preview. Audio is always muted — the soundtrack comes from the mixer
 * engine on a single clock, exactly like the base [VideoPreviewPlayer].
 *
 * All methods are synchronized: the Compose side calls them from
 * LaunchedEffect/DisposableEffect on the main thread while player callbacks
 * fire on binder threads.
 */
class OverlayPreviewPlayers(
    private val context: Context,
) {
    companion object {
        private const val TAG = "OverlayPreviewPlayers"
    }

    private class Entry {
        val mp = MediaPlayer()
        var path: String? = null
        var prepared = false
        var pendingMs = 0L
        var wantPlaying = false
    }

    private val entries = HashMap<String, Entry>()

    private fun entry(clipId: String): Entry = entries.getOrPut(clipId) {
        Entry().apply {
            mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            mp.setVolume(0f, 0f)
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            mp.setOnPreparedListener {
                synchronized(entries) {
                    prepared = true
                    try {
                        mp.seekToExactFrame(pendingMs)
                    } catch (e: Exception) {
                        Log.w(TAG, "pending seek failed", e)
                    }
                    if (wantPlaying) {
                        try {
                            mp.start()
                        } catch (e: Exception) {
                            Log.w(TAG, "start after prepare failed", e)
                        }
                    }
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "Overlay player error: what=$what extra=$extra")
                synchronized(entries) { prepared = false }
                true
            }
        }
    }

    /** Attaches (or detaches, with null) the rendering surface of a clip's player. */
    fun attach(clipId: String, surface: Surface?) {
        synchronized(entries) {
            try {
                entry(clipId).mp.setSurface(surface)
            } catch (e: Exception) {
                Log.w(TAG, "Cannot attach overlay surface", e)
            }
        }
    }

    /**
     * Loads [path] for [clipId] when it changed, seeks to [fromMs] and
     * applies the play/pause state. Seeks use SEEK_CLOSEST so a paused scrub
     * shows the frame at the playhead, not the previous keyframe.
     */
    fun playClip(clipId: String, path: String, fromMs: Long, playing: Boolean) {
        synchronized(entries) {
            val e = entry(clipId)
            val ms = fromMs.coerceAtLeast(0L)
            if (e.path != path) {
                try {
                    e.mp.reset()
                    e.mp.setDataSource(context, Uri.fromFile(File(path)))
                    e.path = path
                    e.prepared = false
                    e.pendingMs = ms
                    e.wantPlaying = playing
                    e.mp.prepareAsync()
                } catch (err: Exception) {
                    Log.e(TAG, "Cannot load overlay $path", err)
                    e.prepared = false
                }
                return
            }
            if (!e.prepared) {
                e.pendingMs = ms
                e.wantPlaying = playing
                return
            }
            e.pendingMs = ms
            e.wantPlaying = playing
            try {
                e.mp.seekToExactFrame(ms)
                if (playing) {
                    if (!e.mp.isPlaying) e.mp.start()
                } else {
                    if (e.mp.isPlaying) e.mp.pause()
                }
            } catch (err: IllegalStateException) {
                // transient player state; pending values apply later
            }
        }
    }

    /** Seeks while paused (exact frame). */
    fun seekTo(clipId: String, ms: Long) = playClipSeekOnly(clipId, ms)

    private fun playClipSeekOnly(clipId: String, ms: Long) {
        synchronized(entries) {
            val e = entries[clipId] ?: return
            e.pendingMs = ms.coerceAtLeast(0L)
            if (e.prepared) {
                try {
                    e.mp.seekToExactFrame(e.pendingMs)
                } catch (err: IllegalStateException) {
                }
            }
        }
    }

    /** Current playback position of a clip's player (0 when unknown). */
    fun positionMs(clipId: String): Long {
        synchronized(entries) {
            val e = entries[clipId] ?: return 0L
            return try {
                if (e.prepared) e.mp.currentPosition.toLong().coerceAtLeast(0L) else e.pendingMs
            } catch (err: IllegalStateException) {
                e.pendingMs
            }
        }
    }

    /** Releases a single clip's player and forgets it. */
    fun release(clipId: String) {
        synchronized(entries) {
            entries.remove(clipId)?.let {
                try {
                    it.mp.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Releases the players whose clip id is no longer on the preview. */
    fun releaseUnused(activeClipIds: Set<String>) {
        synchronized(entries) {
            val it = entries.entries.iterator()
            while (it.hasNext()) {
                val (id, e) = it.next()
                if (id !in activeClipIds) {
                    try {
                        e.mp.release()
                    } catch (_: Exception) {
                    }
                    it.remove()
                }
            }
        }
    }

    /** Releases every player (call when the preview leaves the screen). */
    fun releaseAll() {
        synchronized(entries) {
            entries.values.forEach {
                try {
                    it.mp.release()
                } catch (_: Exception) {
                }
            }
            entries.clear()
        }
    }
}
