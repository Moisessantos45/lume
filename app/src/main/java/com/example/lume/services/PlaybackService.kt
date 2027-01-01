package com.example.lume.services

import android.app.PendingIntent
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.lume.MainActivity
import com.example.lume.PlayerViewModel

class PlaybackService : MediaSessionService() {

    companion object {
        @Volatile
        var playerViewModelInstance: PlayerViewModel? = null
        @Volatile
        var playerInstance: ExoPlayer? = null
            internal set

        private var enhancer: android.media.audiofx.LoudnessEnhancer? = null
        @Volatile
        private var currentAudioGainDb: Int = 0

        @OptIn(UnstableApi::class)
        fun createLumePlayer(context: Context): ExoPlayer {
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
            currentAudioGainDb = prefs.getInt("audio_gain_db", 0).coerceIn(0, 6)

            val attrs = androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            val renderersFactory = DefaultRenderersFactory(appCtx)
                .setEnableAudioFloatOutput(true)
                .setEnableAudioTrackPlaybackParams(true)
            val p = ExoPlayer.Builder(appCtx, renderersFactory)
                .setAudioAttributes(attrs, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(androidx.media3.common.C.WAKE_MODE_LOCAL)
                .build()
            p.addListener(object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    attachEnhancer(audioSessionId)
                }
            })
            attachEnhancer(p.audioSessionId)
            return p
        }

        fun setAudioGainDb(gainDb: Int) {
            currentAudioGainDb = gainDb.coerceIn(0, 6)
            val sessionId = playerInstance?.audioSessionId ?: androidx.media3.common.C.AUDIO_SESSION_ID_UNSET
            attachEnhancer(sessionId)
        }

        private fun attachEnhancer(sessionId: Int) {
            if (currentAudioGainDb <= 0) {
                try {
                    enhancer?.enabled = false
                    enhancer?.release()
                } catch (_: Exception) {}
                enhancer = null
                return
            }
            if (sessionId == androidx.media3.common.C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
            try {
                enhancer?.release()
                enhancer = android.media.audiofx.LoudnessEnhancer(sessionId).apply {
                    setTargetGain(currentAudioGainDb * 100)
                    enabled = true
                }
            } catch (_: Exception) {}
        }

        private val initLock = Object()
        private var initStarted = false
        private var initComplete = false
        private const val TAG = "PlaybackService"
        private const val HEADSET_RESUME_DELAY_MS = 600L
        private const val BLUETOOTH_ACL_RESUME_DELAY_MS = 1200L
        private const val RECENT_PLAYING_WINDOW_MS = 3500L
    }

    private var mediaSession: MediaSession? = null
    private var audioManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var headsetBroadcastReceiver: BroadcastReceiver? = null
    private var headsetResumePlayerListener: Player.Listener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pausedByHeadsetDisconnect = false
    private var lastPlayingTimestampMs = 0L
    private var pendingResumeRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        synchronized(initLock) {
            if (!initStarted || playerInstance == null) {
                initStarted = true
                playerInstance = createLumePlayer(this)
            }
        }
        val player = playerInstance!!


        val forwardingPlayer = object : ForwardingPlayer(player) {
            override fun seekToNext() {
                playerViewModelInstance?.next()
            }
            override fun seekToNextMediaItem() {
                playerViewModelInstance?.next()
            }
            override fun seekToPrevious() {
                playerViewModelInstance?.previous()
            }
            override fun seekToPreviousMediaItem() {
                playerViewModelInstance?.previous()
            }


            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setSessionActivity(pendingIntent)
            .build()

        addSession(mediaSession!!)
        setupHeadsetAutoResume(player)
    }

    private fun isHeadsetOutputDevice(device: AudioDeviceInfo): Boolean {
        if (!device.isSink) return false
        return when (device.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> true
            else -> {
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    device.type == AudioDeviceInfo.TYPE_HEARING_AID) ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
            }
        }
    }

    private fun wasPlayingRecently(player: ExoPlayer): Boolean {
        if (player.isPlaying || player.playWhenReady) return true
        if (lastPlayingTimestampMs <= 0L) return false
        return (SystemClock.elapsedRealtime() - lastPlayingTimestampMs) <= RECENT_PLAYING_WINDOW_MS
    }

    private fun markPausedByHeadsetDisconnect(player: ExoPlayer, source: String) {
        if (player.currentMediaItem == null || player.playbackState == Player.STATE_ENDED) return
        pausedByHeadsetDisconnect = true
        cancelPendingHeadsetResume()
        Log.d(TAG, "Marked pausedByHeadsetDisconnect=true (source=$source)")
    }

    private fun cancelPendingHeadsetResume() {
        pendingResumeRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingResumeRunnable = null
    }

    private fun scheduleHeadsetResume(
        player: ExoPlayer,
        am: AudioManager,
        source: String,
        delayMs: Long = HEADSET_RESUME_DELAY_MS
    ) {
        cancelPendingHeadsetResume()
        Log.d(TAG, "Scheduling headset resume in ${delayMs}ms (source=$source)")
        val runnable = Runnable {
            pendingResumeRunnable = null
            if (!pausedByHeadsetDisconnect) return@Runnable
            if (playerInstance !== player) return@Runnable
            if (am.mode != AudioManager.MODE_NORMAL) {
                Log.d(TAG, "Skipping headset resume: audio mode=${am.mode}")
                return@Runnable
            }
            if (player.currentMediaItem == null || player.playbackState == Player.STATE_ENDED) {
                pausedByHeadsetDisconnect = false
                return@Runnable
            }
            pausedByHeadsetDisconnect = false
            if (!player.isPlaying) {
                if (player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                }
                Log.d(TAG, "Auto-resuming playback after headset reconnect (source=$source)")
                player.play()
            }
        }
        pendingResumeRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun setupHeadsetAutoResume(player: ExoPlayer) {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = am

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                lastPlayingTimestampMs = SystemClock.elapsedRealtime()
                if (isPlaying) {
                    pausedByHeadsetDisconnect = false
                    cancelPendingHeadsetResume()
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady &&
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                ) {
                    markPausedByHeadsetDisconnect(player, "exo_noisy")
                } else if (playWhenReady) {
                    pausedByHeadsetDisconnect = false
                    cancelPendingHeadsetResume()
                }
            }
        }
        headsetResumePlayerListener = listener
        player.addListener(listener)

        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (!pausedByHeadsetDisconnect) return
                if (addedDevices.none { isHeadsetOutputDevice(it) }) return
                scheduleHeadsetResume(player, am, "audio_device_added")
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                if (removedDevices.none { isHeadsetOutputDevice(it) }) return
                cancelPendingHeadsetResume()
                if (wasPlayingRecently(player)) {
                    markPausedByHeadsetDisconnect(player, "audio_device_removed")
                }
            }
        }
        audioDeviceCallback = callback
        am.registerAudioDeviceCallback(callback, mainHandler)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                when (action) {
                    AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                        if (wasPlayingRecently(player)) {
                            markPausedByHeadsetDisconnect(player, "broadcast_noisy")
                        }
                    }
                    BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                        val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        if (state == BluetoothProfile.STATE_DISCONNECTED ||
                            state == BluetoothProfile.STATE_DISCONNECTING
                        ) {
                            cancelPendingHeadsetResume()
                            if (wasPlayingRecently(player)) {
                                markPausedByHeadsetDisconnect(player, "bt_a2dp_disconnected")
                            }
                        } else if (state == BluetoothProfile.STATE_CONNECTED && pausedByHeadsetDisconnect) {
                            scheduleHeadsetResume(player, am, "bt_a2dp_connected")
                        }
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        cancelPendingHeadsetResume()
                        if (wasPlayingRecently(player)) {
                            markPausedByHeadsetDisconnect(player, "bt_acl_disconnected")
                        }
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        if (pausedByHeadsetDisconnect && pendingResumeRunnable == null) {
                            scheduleHeadsetResume(
                                player,
                                am,
                                "bt_acl_connected",
                                delayMs = BLUETOOTH_ACL_RESUME_DELAY_MS
                            )
                        }
                    }
                    Intent.ACTION_HEADSET_PLUG -> {
                        val state = intent.getIntExtra("state", -1)
                        if (state == 0) {
                            cancelPendingHeadsetResume()
                            if (wasPlayingRecently(player)) {
                                markPausedByHeadsetDisconnect(player, "wired_unplugged")
                            }
                        } else if (state == 1 && pausedByHeadsetDisconnect) {
                            scheduleHeadsetResume(player, am, "wired_plugged")
                        }
                    }
                }
            }
        }
        headsetBroadcastReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(Intent.ACTION_HEADSET_PLUG)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        cancelPendingHeadsetResume()
        pausedByHeadsetDisconnect = false
        headsetBroadcastReceiver?.let { receiver ->
            try {
                unregisterReceiver(receiver)
            } catch (_: Exception) {}
        }
        headsetBroadcastReceiver = null
        audioDeviceCallback?.let { cb ->
            try {
                audioManager?.unregisterAudioDeviceCallback(cb)
            } catch (_: Exception) {}
        }
        audioDeviceCallback = null
        audioManager = null
        headsetResumePlayerListener?.let { listener ->
            playerInstance?.removeListener(listener)
        }
        headsetResumePlayerListener = null
        try {
            enhancer?.release()
        } catch (_: Exception) {}
        enhancer = null
        mediaSession?.run {
            removeSession(this)
            player.release()
            release()
            mediaSession = null
        }
        synchronized(initLock) {
            playerInstance = null
            playerViewModelInstance = null
            initStarted = false
            initComplete = false
        }
        super.onDestroy()
    }
}
