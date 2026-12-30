package com.example.lume.services

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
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
        private const val HEADSET_RESUME_DELAY_MS = 450L
    }

    private var mediaSession: MediaSession? = null
    private var audioManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var headsetResumePlayerListener: Player.Listener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pausedByHeadsetDisconnect = false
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
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }
    }

    private fun cancelPendingHeadsetResume() {
        pendingResumeRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingResumeRunnable = null
    }

    private fun scheduleHeadsetResume(player: ExoPlayer, am: AudioManager) {
        cancelPendingHeadsetResume()
        val runnable = Runnable {
            pendingResumeRunnable = null
            if (!pausedByHeadsetDisconnect) return@Runnable
            if (playerInstance !== player) return@Runnable
            if (am.mode != AudioManager.MODE_NORMAL || am.isMusicActive) {
                pausedByHeadsetDisconnect = false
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
                player.play()
            }
        }
        pendingResumeRunnable = runnable
        mainHandler.postDelayed(runnable, HEADSET_RESUME_DELAY_MS)
    }

    private fun setupHeadsetAutoResume(player: ExoPlayer) {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = am

        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady &&
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY &&
                    player.currentMediaItem != null &&
                    player.playbackState != Player.STATE_ENDED
                ) {
                    pausedByHeadsetDisconnect = true
                    cancelPendingHeadsetResume()
                } else if (playWhenReady || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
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
                scheduleHeadsetResume(player, am)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                if (removedDevices.any { isHeadsetOutputDevice(it) }) {
                    cancelPendingHeadsetResume()
                }
            }
        }
        audioDeviceCallback = callback
        am.registerAudioDeviceCallback(callback, mainHandler)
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
