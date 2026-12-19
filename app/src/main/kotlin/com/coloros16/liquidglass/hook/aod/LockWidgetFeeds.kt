package com.coloros16.liquidglass.hook.aod

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.coloros16.liquidglass.engine.LockUpdateSignal
import com.coloros16.liquidglass.log.Lg

/**
 * 锁屏小组件的真值来源：步数传感器与当前媒体会话。
 *
 * 全部事件驱动（传感器回调 / 会话监听），不做轮询；进程内各一份，[ensure] 幂等。
 */
object AodStepState {

    private const val TAG = "LgLockWidget"

    @Volatile
    var steps: Int? = null
        private set

    /** 数据变化回调（主线程）。 */
    internal val changes = LockUpdateSignal()

    private var registered = false
    private var listener: SensorEventListener? = null
    private var manager: SensorManager? = null

    fun ensure(context: Context) {
        if (registered) return
        synchronized(this) {
            if (registered) return
            registered = true
            val app = context.applicationContext ?: context
            val sensorManager = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: run {
                registered = false
                return
            }
            val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: run {
                registered = false
                Lg.i(TAG, "step sensor absent")
                return
            }
            val l = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val value = event.values.firstOrNull()?.toInt() ?: return
                    if (value == steps) return
                    steps = value
                    changes.publish()
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            val ok = runCatching {
                sensorManager.registerListener(
                    l, sensor, SensorManager.SENSOR_DELAY_NORMAL, Handler(Looper.getMainLooper()),
                )
            }.getOrDefault(false)
            if (ok) {
                listener = l
                manager = sensorManager
            } else {
                registered = false
                Lg.i(TAG, "step sensor denied")
            }
        }
    }

    fun release() {
        val l = listener
        listener = null
        registered = false
        steps = null
        if (l != null) runCatching { manager?.unregisterListener(l) }
        manager = null
    }
}

object AodMediaState {

    private const val TAG = "LgLockWidget"

    @Volatile
    var title: String? = null
        private set

    @Volatile
    var artist: String? = null
        private set

    @Volatile
    var playing: Boolean = false
        private set

    internal val changes = LockUpdateSignal()

    private var installed = false
    private var manager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            apply(metadata, controller?.playbackState)
            changes.publish()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            apply(controller?.metadata, state)
            changes.publish()
        }
    }

    fun ensure(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val app = context.applicationContext ?: context
            val msm = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: run {
                Lg.i(TAG, "media session service absent")
                return
            }
            manager = msm
            val l = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
                bind(controllers)
            }
            val ok = runCatching { msm.addOnActiveSessionsChangedListener(l, null) }.isSuccess
            if (!ok) {
                Lg.i(TAG, "media sessions denied")
                return
            }
            sessionsListener = l
            installed = true
            bind(runCatching { msm.getActiveSessions(null) }.getOrNull() ?: emptyList())
        }
    }

    private fun bind(controllers: List<MediaController>?) {
        val previous = controller
        if (previous != null) runCatching { previous.unregisterCallback(callback) }
        val next = controllers?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers?.firstOrNull()
        controller = next
        if (next != null) runCatching { next.registerCallback(callback) }
        apply(next?.metadata, next?.playbackState)
        changes.publish()
    }

    private fun apply(metadata: MediaMetadata?, state: PlaybackState?) {
        title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        playing = state?.state == PlaybackState.STATE_PLAYING
    }

    fun release() {
        val c = controller
        if (c != null) runCatching { c.unregisterCallback(callback) }
        controller = null
        val l = sessionsListener
        if (l != null) runCatching { manager?.removeOnActiveSessionsChangedListener(l) }
        sessionsListener = null
        installed = false
        title = null
        artist = null
        playing = false
    }
}
