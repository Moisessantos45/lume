package com.example.lume

import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.Manifest
import android.content.Context
import com.example.lume.data.VectorSearchManager
import com.example.lume.ui.MainScreen
import com.example.lume.ui.PlayerScreen
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.media.MediaMetadataRetriever
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material3.*
import java.util.Calendar
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.lume.data.MusicRepository
import com.example.lume.services.SmartShuffleService
import com.example.lume.services.PlaybackService
import com.example.lume.util.Debouncer
import com.example.lume.util.TextSanitizer
import com.example.lume.util.rememberDebouncer
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.BorderStroke

data class Track(
    val uri: String,
    val title: String,
    val artist: String = "Unknown Artist",
    val album: String = "Unknown Album",
    val genre: String? = null,
    val durationMs: Long = 0L,
    val year: Int? = null,
    val composer: String? = null,
    val isFavorite: Boolean = false,
    val songId: String = ""
)

data class Playlist(
    val id: Long,
    val name: String
)

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

class PlayerViewModel : ViewModel() {
    var repeatMode by mutableStateOf(RepeatMode.OFF)
    var playbackSpeed by mutableStateOf(1f)
    private val exoPlayer: ExoPlayer?
        get() = PlaybackService.playerInstance
    val playlist = mutableStateListOf<Track>()
    val recentTracks = mutableStateListOf<Track>()
    val playbackQueue = mutableStateListOf<Track>()
    val activeSourceQueue = mutableListOf<Track>()
    val folders = mutableStateListOf<String>()
    var currentTrackIndex by mutableIntStateOf(-1)
    var isPlaying by mutableStateOf(false)
    var currentPosition by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var isShuffleEnabled by mutableStateOf(false)
    var isInfiniteRadioEnabled by mutableStateOf(false)
    var isRadioCalculatingNext by mutableStateOf(false)
    var selectedMainTab by mutableStateOf<String?>(null)
    var sleepTimerMinutes by mutableStateOf<Int?>(null)
    var sleepTimerRemainingSeconds by mutableStateOf<Long?>(null)
    private var sleepTimerJob: kotlinx.coroutines.Job? = null
    var crossfadeSeconds by mutableIntStateOf(0)
    var audioGainDb by mutableIntStateOf(0)
    private var isCrossfading = false
    private var crossfadeRampJob: kotlinx.coroutines.Job? = null
    var isLoading by mutableStateOf(false)
    var loadingProgress by mutableIntStateOf(0)
    var isSyncing by mutableStateOf(false)
    private val playedUris = mutableSetOf<String>()
    private val sessionHistoryUris = mutableListOf<String>()
    private var appContext: Context? = null

    fun getRecentSessionUris(): List<String> = synchronized(sessionHistoryUris) { sessionHistoryUris.toList() }
    private var lastCountedTrackUri: String? = null
    private var lastCountedPosition: Long = -1L
    private var lastErrorRecoveryUri: String? = null
    private var lastErrorRecoveryCount = 0
    private var lastErrorRecoveryTimeMs = 0L
    private var pendingStatsTrackUri: String? = null
    private var pendingStatsMs: Long = 0L
    private var progressTickCount = 0
    private var playbackPrefsLoaded = false
    private var repository: MusicRepository? = null
    private val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
    private val debouncer = Debouncer()
    private var isFetchingRadioTrack = false
    private var isPlayNextOnFetchComplete = false
    private var radioFetchJob: kotlinx.coroutines.Job? = null
    private var radioFetchGeneration = 0L
    private var radioSessionGeneration = 0L

    private fun cancelPendingRadioFetch() {
        radioFetchGeneration++
        radioFetchJob?.cancel()
        radioFetchJob = null
        isFetchingRadioTrack = false
        isPlayNextOnFetchComplete = false
        isRadioCalculatingNext = false
    }

    val customPlaylists = mutableStateListOf<Playlist>()
    val selectedPlaylistTracks = mutableStateListOf<Track>()
    val playlistTrackCounts = androidx.compose.runtime.mutableStateMapOf<Long, Int>()
    private var playlistsObserverJob: kotlinx.coroutines.Job? = null
    private var playlistTracksJob: kotlinx.coroutines.Job? = null
    private var smartShuffleWarmedUp = false

    fun observePlaylists(context: Context) {
        if (playlistsObserverJob?.isActive == true) return
        playlistsObserverJob = scope.launch {
            val repo = repository ?: MusicRepository.get(context)
            repo.observePlaylists().collect { list ->
                withContext(Dispatchers.Main) {
                    customPlaylists.clear()
                    customPlaylists.addAll(list)
                }
                val counts = list.associate { it.id to repo.getTrackCountForPlaylist(it.id) }
                withContext(Dispatchers.Main) {
                    playlistTrackCounts.putAll(counts)
                }
            }
        }
    }

    fun createPlaylist(context: Context, name: String) {
        scope.launch {
            val repo = repository ?: MusicRepository.get(context)
            repo.createPlaylist(name)
        }
    }

    fun updatePlaylistName(context: Context, id: Long, name: String) {
        scope.launch {
            val repo = repository ?: MusicRepository.get(context)
            repo.updatePlaylistName(id, name)
        }
    }

    fun deletePlaylist(context: Context, id: Long) {
        scope.launch {
            val repo = repository ?: MusicRepository.get(context)
            repo.deletePlaylist(id)
        }
    }

    fun addTracksToPlaylist(context: Context, playlistId: Long, trackUris: List<String>) {
        scope.launch {
            val repo = repository ?: MusicRepository.get(context)
            repo.addTracksToPlaylist(playlistId, trackUris)
            val count = repo.getTrackCountForPlaylist(playlistId)
            withContext(Dispatchers.Main) { playlistTrackCounts[playlistId] = count }
        }
    }

    fun removeTrackFromPlaylist(context: Context, playlistId: Long, trackUri: String) {
        scope.launch {
            val repo = repository ?: MusicRepository.get(context)
            repo.removeTrackFromPlaylist(playlistId, trackUri)
            val count = repo.getTrackCountForPlaylist(playlistId)
            withContext(Dispatchers.Main) { playlistTrackCounts[playlistId] = count }
        }
    }

    fun loadPlaylistTracks(context: Context, playlistId: Long) {
        playlistTracksJob?.cancel()
        playlistTracksJob = scope.launch {
            val repo = repository ?: MusicRepository.get(context)
            repo.observePlaylistTracks(playlistId).collect { list ->
                withContext(Dispatchers.Main) {
                    selectedPlaylistTracks.clear()
                    selectedPlaylistTracks.addAll(list)
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            this@PlayerViewModel.isPlaying = playing
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                val currentUri = mediaItem?.localConfiguration?.uri?.toString()
                val foundIdx = if (currentUri != null) {
                    playbackQueue.indexOfFirst { it.uri == currentUri || Uri.parse(it.uri).toString() == currentUri }
                } else -1

                if (foundIdx != -1) {
                    currentTrackIndex = foundIdx
                    val track = playbackQueue[foundIdx]
                    val d = exoPlayer?.duration ?: 0L
                    if (d > 0L) {
                        this@PlayerViewModel.duration = d
                    } else if (track.durationMs > 0L) {
                        this@PlayerViewModel.duration = track.durationMs
                    }
                    this@PlayerViewModel.currentPosition = 0L
                    appContext?.let { ctx ->
                        SmartShuffleService.instance.recordPlay(track, ctx)
                        ctx.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                            .edit()
                            .putString("last_track_uri", track.uri)
                            .putLong("last_track_position", 0L)
                            .apply()
                    }
                    playedUris.add(track.uri)
                    synchronized(sessionHistoryUris) {
                        sessionHistoryUris.remove(track.uri)
                        sessionHistoryUris.add(track.uri)
                        if (sessionHistoryUris.size > 25) sessionHistoryUris.removeAt(0)
                    }
                    prepareNextGaplessTrack()
                    if (isInfiniteRadioEnabled && repeatMode != RepeatMode.ONE) {
                        preFetchRadioTrack(track)
                    }
                } else if (playbackQueue.isNotEmpty()) {
                    // Resync ExoPlayer if it transitioned to a stale track no longer in playbackQueue
                    if (isInfiniteRadioEnabled && repeatMode != RepeatMode.ONE) {
                        if (currentTrackIndex + 1 in playbackQueue.indices) {
                            playTrack(currentTrackIndex + 1)
                        } else {
                            exoPlayer?.pause()
                            val curr = playbackQueue.getOrNull(currentTrackIndex)
                            if (curr != null) {
                                preFetchRadioTrack(curr, autoPlayWhenDone = true)
                            }
                        }
                    } else {
                        val fallbackIdx = (currentTrackIndex + 1) % playbackQueue.size
                        playTrack(fallbackIdx)
                    }
                }
            }
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) {
                val d = exoPlayer?.duration ?: 0L
                this@PlayerViewModel.duration = if (d < 0) 0L else d
            } else if (state == Player.STATE_ENDED) {
                if (sleepTimerMinutes == 0) {
                    cancelSleepTimer()
                    exoPlayer?.pause()
                    this@PlayerViewModel.isPlaying = false
                    return
                }
                val currentPos = exoPlayer?.currentPosition ?: 0L
                val dur = exoPlayer?.duration ?: 0L
                if (dur <= 0L || (currentPos < 1000L && dur > 5000L)) {
                    return
                }
                this@PlayerViewModel.next(isAutoEnd = true)
            }
        }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            Log.e("PlayerViewModel", "ExoPlayer error (${error.errorCodeName}): ${error.message}", error)
            val player = exoPlayer ?: return
            val track = playbackQueue.getOrNull(currentTrackIndex) ?: return
            val resumePos = player.currentPosition.takeIf { it > 0L } ?: currentPosition.coerceAtLeast(0L)
            currentPosition = resumePos
            appContext?.let { ctx ->
                ctx.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putString("last_track_uri", track.uri)
                    .putLong("last_track_position", resumePos)
                    .apply()
            }

            val now = SystemClock.elapsedRealtime()
            if (lastErrorRecoveryUri != track.uri || (now - lastErrorRecoveryTimeMs) > 30_000L) {
                lastErrorRecoveryUri = track.uri
                lastErrorRecoveryCount = 0
            }

            if (lastErrorRecoveryCount < 2) {
                lastErrorRecoveryCount++
                lastErrorRecoveryTimeMs = now
                Log.w("PlayerViewModel", "Recovering playback #$lastErrorRecoveryCount for ${track.title} at ${resumePos}ms")
                val metadata = androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .build()
                val mediaItem = MediaItem.Builder()
                    .setUri(Uri.parse(track.uri))
                    .setMediaMetadata(metadata)
                    .build()
                player.setMediaItem(mediaItem, resumePos)
                player.prepare()
                player.play()
                if (crossfadeSeconds == 0) {
                    prepareNextGaplessTrack()
                }
            } else {
                this@PlayerViewModel.isPlaying = false
            }
        }
    }

    suspend fun initPlayer(context: Context) {
        appContext = context.applicationContext
        repository = MusicRepository.get(context)
        observePlaylists(context)

        withContext(Dispatchers.Main) {
            PlaybackService.playerViewModelInstance = this@PlayerViewModel
        }

        val player = PlaybackService.playerInstance ?: run {
            withContext(Dispatchers.Main) {
                context.startService(Intent(context, PlaybackService::class.java))
            }
            waitForPlayerInstance(context)
        }
        
        withContext(Dispatchers.Main) {
            if (!playbackPrefsLoaded) {
                val prefs = context.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                val savedRepeat = prefs.getString("repeat_mode", null)
                repeatMode = savedRepeat?.let { name ->
                    try {
                        RepeatMode.valueOf(name)
                    } catch (_: IllegalArgumentException) {
                        RepeatMode.OFF
                    }
                } ?: RepeatMode.OFF
                isShuffleEnabled = prefs.getBoolean("shuffle_enabled", false)
                isInfiniteRadioEnabled = prefs.getBoolean("infinite_radio_enabled", false)
                crossfadeSeconds = prefs.getInt("crossfade_seconds", 0)
                audioGainDb = prefs.getInt("audio_gain_db", 0).coerceIn(0, 6)
                PlaybackService.setAudioGainDb(audioGainDb)
                playbackPrefsLoaded = true
            }
            player.removeListener(playerListener)
            player.addListener(playerListener)
            player.repeatMode = when (repeatMode) {
                RepeatMode.OFF -> Player.REPEAT_MODE_OFF
                RepeatMode.ALL -> Player.REPEAT_MODE_OFF
                RepeatMode.ONE -> Player.REPEAT_MODE_ONE
            }
            this@PlayerViewModel.isPlaying = player.isPlaying
            if (player.currentMediaItem != null) {
                val d = player.duration
                if (d > 0L) this@PlayerViewModel.duration = d
                this@PlayerViewModel.currentPosition = player.currentPosition
            } else if (currentTrackIndex in playbackQueue.indices) {
                val track = playbackQueue[currentTrackIndex]
                val prefs = context.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                val savedUri = prefs.getString("last_track_uri", null)
                val savedPos = if (savedUri == track.uri) prefs.getLong("last_track_position", 0L) else 0L
                val restoredPos = if (this@PlayerViewModel.currentPosition > 0L) {
                    this@PlayerViewModel.currentPosition
                } else {
                    savedPos
                }
                this@PlayerViewModel.currentPosition = restoredPos
                if (this@PlayerViewModel.duration <= 0L && track.durationMs > 0L) {
                    this@PlayerViewModel.duration = track.durationMs
                }
            }
        }
        if (playlist.isEmpty()) {
            loadSavedState(context)
        } else if (playbackQueue.isEmpty()) {
            playbackQueue.addAll(playlist)
        }
        if (!smartShuffleWarmedUp && playlist.isNotEmpty()) {
            SmartShuffleService.instance.warmUp(playlist, context)
            smartShuffleWarmedUp = true
        }
    }

    private suspend fun waitForPlayerInstance(context: Context, timeoutMs: Long = 5000): ExoPlayer {
        val startTime = System.currentTimeMillis()
        while (PlaybackService.playerInstance == null) {
            if (System.currentTimeMillis() - startTime > timeoutMs) {
                return withContext(Dispatchers.Main) {
                    PlaybackService.createLumePlayer(context).also { PlaybackService.playerInstance = it }
                }
            }
            kotlinx.coroutines.delay(50)
        }
        return PlaybackService.playerInstance!!
    }

    private fun loadSavedState(context: Context) {
        scope.launch {
            val repo = repository ?: return@launch
            val loadedTracks = repo.loadTracks()
            val loadedFolders = repo.loadFolders()
            val loadedRecent = repo.loadTracksByInsertion()
            withContext(Dispatchers.Main) {
                playlist.clear()
                playlist.addAll(loadedTracks)
                recentTracks.clear()
                recentTracks.addAll(loadedRecent)
                folders.clear()
                folders.addAll(loadedFolders)
                activeSourceQueue.clear()
                activeSourceQueue.addAll(loadedTracks)
                playbackQueue.clear()
                playbackQueue.addAll(loadedTracks)

                val prefs = context.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                val savedRepeat = prefs.getString("repeat_mode", null)
                repeatMode = savedRepeat?.let { name ->
                    try {
                        RepeatMode.valueOf(name)
                    } catch (_: IllegalArgumentException) {
                        RepeatMode.OFF
                    }
                } ?: RepeatMode.OFF
                isShuffleEnabled = prefs.getBoolean("shuffle_enabled", false)
                isInfiniteRadioEnabled = prefs.getBoolean("infinite_radio_enabled", false)
                crossfadeSeconds = prefs.getInt("crossfade_seconds", 0)
                audioGainDb = prefs.getInt("audio_gain_db", 0).coerceIn(0, 6)
                PlaybackService.setAudioGainDb(audioGainDb)
                playbackPrefsLoaded = true
                exoPlayer?.repeatMode = when (repeatMode) {
                    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
                    RepeatMode.ALL -> Player.REPEAT_MODE_OFF
                    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
                }
                val lastUri = prefs.getString("last_track_uri", null)
                val lastPos = prefs.getLong("last_track_position", 0L)
                if (lastUri != null) {
                    val idx = playbackQueue.indexOfFirst { it.uri == lastUri }
                    if (idx != -1) {
                        currentTrackIndex = idx
                        val track = playbackQueue[idx]
                        val metadata = androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .build()
                        val mediaItem = MediaItem.Builder()
                            .setUri(Uri.parse(track.uri))
                            .setMediaMetadata(metadata)
                            .build()
                        
                        val currentMediaItem = exoPlayer?.currentMediaItem
                        val currentUriStr = currentMediaItem?.localConfiguration?.uri?.toString()
                        if (currentUriStr != null && currentUriStr == track.uri) {
                            currentPosition = exoPlayer?.currentPosition ?: 0L
                            duration = exoPlayer?.duration ?: 0L
                            isPlaying = exoPlayer?.isPlaying ?: false
                        } else {
                            exoPlayer?.apply {
                                setMediaItem(mediaItem)
                                seekTo(lastPos)
                                prepare()
                            }
                            currentPosition = lastPos
                            duration = if (track.durationMs < 0) 0L else track.durationMs
                        }
                        if (isInfiniteRadioEnabled) {
                            playbackQueue.clear()
                            playbackQueue.add(track)
                            currentTrackIndex = 0
                            clearPreloadedGaplessTracks()
                            preFetchRadioTrack(track)
                        } else if (crossfadeSeconds == 0) {
                            prepareNextGaplessTrack()
                        }
                    }
                }
            }
            if (loadedTracks.isNotEmpty()) {
                SmartShuffleService.instance.warmUp(loadedTracks, context)
                smartShuffleWarmedUp = true
            }
            syncAllFolders(context)
        }
    }

    private suspend fun syncAllFolders(context: Context) {
        val repo = repository ?: return
        val foldersSnapshot = folders.toList()
        if (foldersSnapshot.isEmpty()) return

        withContext(Dispatchers.Main) { isSyncing = true }
        try {
            val toAdd = mutableListOf<Track>()
            val toRemove = mutableListOf<String>()
            val foldersDropped = mutableListOf<String>()

            for (folderStr in foldersSnapshot) {
                val treeUri = try {
                    Uri.parse(folderStr)
                } catch (e: Exception) {
                    foldersDropped.add(folderStr)
                    continue
                }
                val folderPrefix = treeUri.toString() + "/document/"
                try {
                    val walked = walkFolderUris(context, treeUri)
                    val walkedUris = walked.map { it.first }.toSet()
                    val dbUrisInFolder = repo.getAllTrackUris().filter { it.startsWith(folderPrefix) }.toSet()
                    val newUris = walkedUris - dbUrisInFolder
                    val removedUris = dbUrisInFolder - walkedUris
                    for ((uri, name) in walked) {
                        if (uri in newUris) {
                            toAdd.add(createBasicTrack(uri, name))
                        }
                    }
                    toRemove.addAll(removedUris)
                } catch (e: SecurityException) {
                    e.printStackTrace()
                    foldersDropped.add(folderStr)
                } catch (e: java.io.FileNotFoundException) {
                    e.printStackTrace()
                    foldersDropped.add(folderStr)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            for (folderStr in foldersDropped) {
                val prefix = Uri.parse(folderStr).toString() + "/document/"
                val stale = repo.getAllTrackUris().filter { it.startsWith(prefix) }
                toRemove.addAll(stale)
            }
            val removeDistinct = toRemove.distinct()

            val existingIds = playlist.map { it.songId }.filter { it.isNotBlank() }.toSet()
            val assignedToAdd = com.example.lume.util.SongIdGenerator.assignUniqueSongIds(toAdd, existingIds)

            if (assignedToAdd.isNotEmpty()) repo.addTracks(assignedToAdd)
            for (uri in removeDistinct) repo.removeTrack(uri)
            for (folderStr in foldersDropped) repo.removeFolder(folderStr)

            if (assignedToAdd.isNotEmpty() || removeDistinct.isNotEmpty() || foldersDropped.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    if (removeDistinct.isNotEmpty()) {
                        val removeSet = removeDistinct.toSet()
                        val removedIndexes = playlist.indices
                            .filter { playlist[it].uri in removeSet }
                            .sortedDescending()
                        for (idx in removedIndexes) {
                            playlist.removeAt(idx)
                        }

                        val currentUri = playbackQueue.getOrNull(currentTrackIndex)?.uri
                        val qRemovedIndexes = playbackQueue.indices
                            .filter { playbackQueue[it].uri in removeSet }
                            .sortedDescending()
                        for (idx in qRemovedIndexes) {
                            if (idx == currentTrackIndex) {
                                exoPlayer?.stop()
                                currentTrackIndex = -1
                                isPlaying = false
                            } else if (currentTrackIndex in (idx + 1)..<playbackQueue.size) {
                                currentTrackIndex -= 1
                            }
                            playbackQueue.removeAt(idx)
                        }
                        if (currentUri != null && currentTrackIndex != -1) {
                            val newIdx = playbackQueue.indexOfFirst { it.uri == currentUri }
                            if (newIdx == -1) {
                                currentTrackIndex = -1
                            } else if (newIdx != currentTrackIndex) {
                                currentTrackIndex = newIdx
                            }
                        }
                    }
                    if (assignedToAdd.isNotEmpty()) {
                        playlist.addAll(assignedToAdd)
                        playlist.sortBy { "${it.artist.lowercase()}|${it.title.lowercase()}" }
                    }
                    if (foldersDropped.isNotEmpty()) {
                        folders.removeAll(foldersDropped.toSet())
                    }
                    SmartShuffleService.instance.warmUp(playlist, context)
                    refreshRecentTracks()
                }
            }
        } finally {
            withContext(Dispatchers.Main) { isSyncing = false }
        }
    }

    fun addFolder(context: Context, uri: Uri) {
        if (!debouncer.tryAcquire("addFolder")) return
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            val path = uri.toString()
            if (!folders.contains(path)) {
                folders.add(path)
                isLoading = true
                loadingProgress = 0
                scope.launch {
                    val newTracks = scanFolderWithProgress(context, uri) { progress ->
                        loadingProgress = progress
                    }
                    val existingIds = playlist.map { it.songId }.filter { it.isNotBlank() }.toSet()
                    val assignedTracks = com.example.lume.util.SongIdGenerator.assignUniqueSongIds(newTracks, existingIds)
                    repository?.addTracks(assignedTracks)
                    repository?.addFolder(path)
                    withContext(Dispatchers.Main) {
                        playlist.addAll(assignedTracks)
                        playlist.sortBy { "${it.artist.lowercase()}|${it.title.lowercase()}" }
                        if (playbackQueue.isEmpty()) {
                            playbackQueue.addAll(playlist)
                        }
                        SmartShuffleService.instance.warmUp(playlist, context)
                        isLoading = false
                        refreshRecentTracks()
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            isLoading = false
        }
    }

    fun addSongs(context: Context, uris: List<Uri>) {
        if (!debouncer.tryAcquire("addSongs")) return
        val newTracks = mutableListOf<Track>()
        for (uri in uris) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                val name = getFileName(context, uri)
                val track = getTrackWithMetadata(context, uri, name)
                if (!playlist.any { it.uri == track.uri }) {
                    newTracks.add(track)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        if (newTracks.isNotEmpty()) {
            scope.launch {
                val existingIds = playlist.map { it.songId }.filter { it.isNotBlank() }.toSet()
                val assignedTracks = com.example.lume.util.SongIdGenerator.assignUniqueSongIds(newTracks, existingIds)
                repository?.addTracks(assignedTracks)
                withContext(Dispatchers.Main) {
                    playlist.addAll(assignedTracks)
                    playlist.sortBy { "${it.artist.lowercase()}|${it.title.lowercase()}" }
                    if (playbackQueue.isEmpty()) {
                        playbackQueue.addAll(playlist)
                    }
                    SmartShuffleService.instance.warmUp(playlist, context)
                    refreshRecentTracks()
                }
            }
        }
    }

    fun playTrack(index: Int, isCrossfade: Boolean = false) {
        if (!debouncer.tryAcquire("playTrack")) return
        if (index in playbackQueue.indices) {
            cancelPendingRadioFetch()
            lastErrorRecoveryUri = null
            lastErrorRecoveryCount = 0
            currentTrackIndex = index
            var track = playbackQueue[index]
            appContext?.let { ctx ->
                val fullTrack = loadFullMetadata(ctx, track)
                if (fullTrack.title != track.title || fullTrack.artist != track.artist || fullTrack.album != track.album ||
                    fullTrack.genre != track.genre || fullTrack.durationMs != track.durationMs || fullTrack.songId != track.songId) {
                    track = fullTrack
                    playbackQueue[index] = track
                    val pIdx = playlist.indexOfFirst { it.uri == track.uri }
                    if (pIdx != -1) {
                        playlist[pIdx] = track
                    }
                }
            }
            val metadata = androidx.media3.common.MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .build()
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(track.uri))
                .setMediaMetadata(metadata)
                .build()
            exoPlayer?.apply {
                clearMediaItems()
                setMediaItem(mediaItem)
                repeatMode = when (this@PlayerViewModel.repeatMode) {
                    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
                    RepeatMode.ALL -> Player.REPEAT_MODE_OFF
                    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
                }
                seekTo(0, 0L)
                prepare()
                if (isCrossfade || isCrossfading) {
                    volume = 0f
                    play()
                    crossfadeRampJob?.cancel()
                    crossfadeRampJob = scope.launch(Dispatchers.Main) {
                        val durationRamp = (crossfadeSeconds * 400L).coerceIn(400L, 2500L)
                        val steps = 16
                        val stepDelay = durationRamp / steps
                        for (i in 1..steps) {
                            kotlinx.coroutines.delay(stepDelay)
                            if (sleepTimerRemainingSeconds == null || (sleepTimerRemainingSeconds ?: 0L) > 15L) {
                                exoPlayer?.volume = (i.toFloat() / steps.toFloat()).coerceIn(0f, 1f)
                            }
                        }
                        if (sleepTimerRemainingSeconds == null || (sleepTimerRemainingSeconds ?: 0L) > 15L) {
                            exoPlayer?.volume = 1f
                        }
                        isCrossfading = false
                    }
                } else {
                    if (sleepTimerRemainingSeconds == null || (sleepTimerRemainingSeconds ?: 0L) > 15L) {
                        volume = 1f
                    }
                    play()
                }
                if (crossfadeSeconds == 0) {
                    prepareNextGaplessTrack()
                }
            }
            appContext?.let {
                SmartShuffleService.instance.recordPlay(track, it)
                val prefs = it.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                prefs.edit()
                    .putString("last_track_uri", track.uri)
                    .putLong("last_track_position", 0L)
                    .apply()
            }
            playedUris.add(track.uri)
            synchronized(sessionHistoryUris) {
                sessionHistoryUris.remove(track.uri)
                sessionHistoryUris.add(track.uri)
                if (sessionHistoryUris.size > 25) sessionHistoryUris.removeAt(0)
            }
            if (isInfiniteRadioEnabled && repeatMode != RepeatMode.ONE) {
                preFetchRadioTrack(track)
            }
        }
    }

    fun playTrack(track: Track, newQueue: List<Track>, isCrossfade: Boolean = false) {
        radioSessionGeneration++
        cancelPendingRadioFetch()
        activeSourceQueue.clear()
        activeSourceQueue.addAll(newQueue)
        if (isInfiniteRadioEnabled) {
            playbackQueue.clear()
            playbackQueue.add(track)
            playTrack(0, isCrossfade)
        } else {
            playbackQueue.clear()
            playbackQueue.addAll(newQueue)
            val index = playbackQueue.indexOfFirst { it.uri == track.uri }
            if (index != -1) {
                playTrack(index, isCrossfade)
            }
        }
    }

    fun togglePlay() {
        if (!debouncer.tryAcquire("togglePlay")) return
        exoPlayer?.let { player ->
            if (player.isPlaying) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                currentPosition = pos
                player.pause()
                if (currentTrackIndex in playbackQueue.indices) {
                    val track = playbackQueue[currentTrackIndex]
                    appContext?.let { ctx ->
                        ctx.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                            .edit()
                            .putString("last_track_uri", track.uri)
                            .putLong("last_track_position", pos)
                            .apply()
                    }
                    flushPendingListeningStats(force = true)
                }
            } else {
                if (currentTrackIndex in playbackQueue.indices) {
                    val track = playbackQueue[currentTrackIndex]
                    if (player.currentMediaItem == null) {
                        val metadata = androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .build()
                        val mediaItem = MediaItem.Builder()
                            .setUri(Uri.parse(track.uri))
                            .setMediaMetadata(metadata)
                            .build()
                        player.setMediaItem(mediaItem, currentPosition.coerceAtLeast(0L))
                        player.prepare()
                        if (crossfadeSeconds == 0) {
                            prepareNextGaplessTrack()
                        }
                    } else if (player.playbackState == Player.STATE_IDLE) {
                        val resumePos = player.currentPosition.takeIf { it > 0L } ?: currentPosition.coerceAtLeast(0L)
                        player.seekTo(resumePos)
                        player.prepare()
                    } else if (player.playbackState == Player.STATE_ENDED) {
                        player.seekTo(0L)
                    }
                    player.play()
                } else {
                    if (playbackQueue.isNotEmpty()) {
                        playTrack(0)
                    } else if (playlist.isNotEmpty()) {
                        playbackQueue.clear()
                        playbackQueue.addAll(playlist)
                        playTrack(0)
                    }
                }
            }
        }
    }

    private fun preFetchRadioTrack(current: Track, autoPlayWhenDone: Boolean = false) {
        if (!isInfiniteRadioEnabled) return
        if (currentTrackIndex < playbackQueue.size - 1) return
        if (isFetchingRadioTrack) {
            if (autoPlayWhenDone) {
                isPlayNextOnFetchComplete = true
                isRadioCalculatingNext = true
            }
            return
        }
        val token = ++radioFetchGeneration
        val playlistSnapshot = playlist.toList()
        val queueUrisSnapshot = playbackQueue.map { it.uri }.toSet()
        val playedUrisSnapshot = playedUris.toSet()

        isFetchingRadioTrack = true
        isPlayNextOnFetchComplete = autoPlayWhenDone
        if (autoPlayWhenDone) {
            isRadioCalculatingNext = true
        }
        radioFetchJob?.cancel()
        radioFetchJob = scope.launch {
            try {
                val nextTrack = fetchNextRadioTrack(
                    current = current,
                    playlistSnapshot = playlistSnapshot,
                    queueUrisSnapshot = queueUrisSnapshot,
                    playedUrisSnapshot = playedUrisSnapshot
                )
                withContext(Dispatchers.Main) {
                    if (token != radioFetchGeneration || !isInfiniteRadioEnabled) {
                        return@withContext
                    }
                    val activeTrack = playbackQueue.getOrNull(currentTrackIndex)
                    if (activeTrack?.uri != current.uri) {
                        return@withContext
                    }
                    val shouldPlayNow = isPlayNextOnFetchComplete
                    if (nextTrack != null && playbackQueue.none { it.uri == nextTrack.uri }) {
                        playbackQueue.add(nextTrack)
                        if (shouldPlayNow) {
                            isFetchingRadioTrack = false
                            isPlayNextOnFetchComplete = false
                            isRadioCalculatingNext = false
                            playTrack(playbackQueue.size - 1)
                        } else if (crossfadeSeconds == 0) {
                            prepareNextGaplessTrack()
                        }
                    } else if (shouldPlayNow && playbackQueue.isNotEmpty()) {
                        isFetchingRadioTrack = false
                        isPlayNextOnFetchComplete = false
                        isRadioCalculatingNext = false
                        val nextIndex = (currentTrackIndex + 1) % playbackQueue.size
                        playTrack(nextIndex)
                    }
                }
            } finally {
                withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) {
                    if (token == radioFetchGeneration) {
                        isFetchingRadioTrack = false
                        isPlayNextOnFetchComplete = false
                        isRadioCalculatingNext = false
                    }
                }
            }
        }
    }

    fun next(isAutoEnd: Boolean = false) {
        if (!isAutoEnd && isRadioCalculatingNext) return
        val cooldown = if (isAutoEnd) 250L else 800L
        if (!isAutoEnd) {
            if (!debouncer.tryAcquire("track_nav", cooldown)) return
        } else {
            if (!debouncer.tryAcquire("auto_track_nav", cooldown)) return
        }
        if (playbackQueue.isEmpty()) return
        val crossfadeFlag = isCrossfading || (!isAutoEnd && crossfadeSeconds > 0 && isPlaying)

        if (isAutoEnd && repeatMode == RepeatMode.ONE) {
            playTrack(currentTrackIndex, crossfadeFlag)
            return
        }

        if (isInfiniteRadioEnabled && repeatMode != RepeatMode.ONE) {
            if (currentTrackIndex < playbackQueue.size - 1) {
                playTrack(currentTrackIndex + 1, crossfadeFlag)
            } else {
                val curr = playbackQueue.getOrNull(currentTrackIndex)
                if (curr != null) {
                    preFetchRadioTrack(curr, autoPlayWhenDone = true)
                }
            }
            return
        }

        if (isAutoEnd && repeatMode == RepeatMode.OFF) {
            val isQueueFinished = if (isShuffleEnabled) {
                playedUris.size >= playbackQueue.size
            } else {
                currentTrackIndex >= playbackQueue.size - 1
            }

            if (isQueueFinished) {
                isPlaying = false
                currentPosition = 0L
                exoPlayer?.seekTo(0L)
                exoPlayer?.pause()
                return
            }
        }

        if (isShuffleEnabled) {
            val currentUri = playbackQueue.getOrNull(currentTrackIndex)?.uri ?: ""
            val candidates = playbackQueue.map { it.uri }
            appContext?.let { ctx ->
                val nextUri = SmartShuffleService.instance.nextSmartSong(currentUri, candidates, playedUris, ctx)
                if (nextUri != null) {
                    val idx = playbackQueue.indexOfFirst { it.uri == nextUri }
                    if (idx != -1) {
                        playTrack(idx, crossfadeFlag)
                        return
                    }
                }
            }
            val nextIndex = (currentTrackIndex + 1) % playbackQueue.size
            playTrack(nextIndex, crossfadeFlag)
        } else {
            val nextIndex = (currentTrackIndex + 1) % playbackQueue.size
            playTrack(nextIndex, crossfadeFlag)
        }
    }

    fun toggleInfiniteRadio() {
        radioSessionGeneration++
        cancelPendingRadioFetch()
        isInfiniteRadioEnabled = !isInfiniteRadioEnabled
        appContext?.let {
            it.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("infinite_radio_enabled", isInfiniteRadioEnabled)
                .apply()
        }
        val curr = playbackQueue.getOrNull(currentTrackIndex)
        if (isInfiniteRadioEnabled) {
            if (curr != null) {
                val history = playbackQueue.take(currentTrackIndex + 1)
                playbackQueue.clear()
                playbackQueue.addAll(history)
                currentTrackIndex = playbackQueue.size - 1
                clearPreloadedGaplessTracks()
                preFetchRadioTrack(curr)
            }
        } else {
            if (curr != null) {
                val sourceIndex = activeSourceQueue.indexOfFirst { it.uri == curr.uri }
                if (sourceIndex != -1) {
                    playbackQueue.clear()
                    playbackQueue.addAll(activeSourceQueue)
                    currentTrackIndex = sourceIndex
                } else {
                    val libraryIndex = playlist.indexOfFirst { it.uri == curr.uri }
                    if (libraryIndex != -1) {
                        playbackQueue.clear()
                        playbackQueue.addAll(playlist)
                        currentTrackIndex = libraryIndex
                    } else if (activeSourceQueue.isNotEmpty()) {
                        playbackQueue.clear()
                        playbackQueue.add(curr)
                        playbackQueue.addAll(activeSourceQueue)
                        currentTrackIndex = 0
                    }
                }
            } else if (activeSourceQueue.isNotEmpty()) {
                playbackQueue.clear()
                playbackQueue.addAll(activeSourceQueue)
                currentTrackIndex = 0
            } else if (playlist.isNotEmpty()) {
                playbackQueue.clear()
                playbackQueue.addAll(playlist)
                currentTrackIndex = 0
            }
            prepareNextGaplessTrack()
        }
    }

    private suspend fun fetchNextRadioTrack(
        current: Track,
        playlistSnapshot: List<Track>,
        queueUrisSnapshot: Set<String>,
        playedUrisSnapshot: Set<String>
    ): Track? {
        val ctx = appContext ?: return null
        val candidates = playlistSnapshot.filter { it.uri != current.uri }
        if (candidates.isEmpty()) return null

        val unqueuedCandidates = candidates.filter { it.uri !in queueUrisSnapshot }
        val pool = if (unqueuedCandidates.isNotEmpty()) unqueuedCandidates else candidates

        try {
            if (VectorSearchManager.hasVectorForTrack(ctx, current)) {
                val similar = VectorSearchManager.findSimilarTracks(
                    context = ctx,
                    currentTrack = current,
                    candidateTracks = pool,
                    limit = 15,
                    recentUris = getRecentSessionUris()
                )
                val match = similar.firstOrNull { it.track.uri !in queueUrisSnapshot }?.track
                    ?: similar.firstOrNull()?.track
                if (match != null) return match
            }
        } catch (_: Exception) {}

        try {
            val nextUri = SmartShuffleService.instance.nextSmartSong(
                current.uri,
                pool.map { it.uri },
                playedUrisSnapshot,
                ctx
            )
            if (nextUri != null) {
                val match = pool.find { it.uri == nextUri }
                if (match != null) return match
            }
        } catch (_: Exception) {}

        return pool.firstOrNull { it.uri !in queueUrisSnapshot } ?: pool.randomOrNull()
    }

    fun startSongRadio(track: Track) {
        val sessionToken = ++radioSessionGeneration
        cancelPendingRadioFetch()
        isInfiniteRadioEnabled = true
        appContext?.let {
            it.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("infinite_radio_enabled", true)
                .apply()
        }
        if (activeSourceQueue.isEmpty()) {
            activeSourceQueue.addAll(playlist)
        }
        val playlistSnapshot = playlist.toList()
        playbackQueue.clear()
        playbackQueue.add(track)
        playTrack(0)

        scope.launch {
            val ctx = appContext ?: return@launch
            try {
                val initialSimilar = VectorSearchManager.findSimilarTracks(
                    context = ctx,
                    currentTrack = track,
                    candidateTracks = playlistSnapshot,
                    limit = 5,
                    recentUris = getRecentSessionUris()
                ).map { it.track }.filter { it.uri != track.uri }.take(3)

                if (initialSimilar.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        if (sessionToken == radioSessionGeneration &&
                            isInfiniteRadioEnabled &&
                            playbackQueue.getOrNull(currentTrackIndex)?.uri == track.uri
                        ) {
                            val uniqueToAdd = initialSimilar.filter { sim -> playbackQueue.none { it.uri == sim.uri } }
                            if (uniqueToAdd.isNotEmpty()) {
                                playbackQueue.addAll(uniqueToAdd)
                                prepareNextGaplessTrack()
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun toggleShuffle() {
        isShuffleEnabled = !isShuffleEnabled
        appContext?.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
            ?.edit()
            ?.putBoolean("shuffle_enabled", isShuffleEnabled)
            ?.apply()
        prepareNextGaplessTrack()
    }

    fun toggleRepeatMode() {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        appContext?.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
            ?.edit()
            ?.putString("repeat_mode", repeatMode.name)
            ?.apply()
        exoPlayer?.repeatMode = when (repeatMode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_OFF
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        prepareNextGaplessTrack()
    }

        fun changePlaybackSpeed(speed: Float) {
        playbackSpeed = speed
        exoPlayer?.setPlaybackParameters(
            androidx.media3.common.PlaybackParameters(speed)
        )
    }

    fun previous() {
        if (isRadioCalculatingNext) return
        if (!debouncer.tryAcquire("track_nav", 800L)) return
        if (playbackQueue.isEmpty()) return
        val pos = exoPlayer?.currentPosition ?: currentPosition
        if (pos > 3000L) {
            seekTo(0L)
            return
        }
        cancelPendingRadioFetch()
        val prevIndex = if (currentTrackIndex - 1 < 0) playbackQueue.size - 1 else currentTrackIndex - 1
        playTrack(prevIndex)
    }

    fun seekTo(position: Long) {
        exoPlayer?.seekTo(position)
        currentPosition = position
        if (currentTrackIndex in playbackQueue.indices) {
            val track = playbackQueue[currentTrackIndex]
            appContext?.let { ctx ->
                val prefs = ctx.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                prefs.edit()
                    .putString("last_track_uri", track.uri)
                    .putLong("last_track_position", position)
                    .apply()
            }
        }
    }

    fun updateProgress() {
        exoPlayer?.let {
            currentPosition = it.currentPosition
            val d = it.duration
            duration = if (d < 0) 0L else d

            if (sleepTimerMinutes == 0) {
                val trackRemainingMs = (d - currentPosition).coerceAtLeast(0L)
                sleepTimerRemainingSeconds = trackRemainingMs / 1000L
                if (trackRemainingMs <= 15000L && d > 15000L) {
                    val vol = (trackRemainingMs.toFloat() / 15000f).coerceIn(0f, 1f)
                    it.volume = vol
                } else if (it.volume < 1f && (sleepTimerRemainingSeconds ?: 0L) > 15L) {
                    it.volume = 1f
                }
            } else if (crossfadeSeconds > 0 && d > (crossfadeSeconds * 1000L) && currentPosition > 2000L && !isCrossfading) {
                val remainingMs = d - currentPosition
                val fadeMs = crossfadeSeconds * 1000L
                if (sleepTimerMinutes == null || (sleepTimerRemainingSeconds ?: 99L) > 15L) {
                    if (remainingMs in 351..fadeMs) {
                        val factor = (remainingMs.toFloat() / fadeMs).coerceIn(0f, 1f)
                        it.volume = factor
                    } else if (remainingMs in 1..350) {
                        isCrossfading = true
                        it.volume = 0f
                        next(isAutoEnd = true)
                    }
                }
            }

            if (currentTrackIndex in playbackQueue.indices) {
                val track = playbackQueue[currentTrackIndex]
                progressTickCount++
                if (pendingStatsTrackUri != null && pendingStatsTrackUri != track.uri) {
                    flushPendingListeningStats(force = true)
                }
                pendingStatsTrackUri = track.uri
                pendingStatsMs += 500L

                val isNewOrRepeated = track.uri != lastCountedTrackUri ||
                    (track.uri == lastCountedTrackUri && currentPosition < lastCountedPosition - 1000L && lastCountedPosition > 2000L)
                if (isNewOrRepeated) {
                    lastCountedTrackUri = track.uri
                    val uriToCount = track.uri
                    appContext?.let { ctx ->
                        scope.launch {
                            val statsPrefs = ctx.getSharedPreferences("lume_stats_prefs", Context.MODE_PRIVATE)
                            val playCountsStr = statsPrefs.getString("song_play_counts", null)
                            val playCountsJson = if (playCountsStr != null) org.json.JSONObject(playCountsStr) else org.json.JSONObject()
                            playCountsJson.put(uriToCount, playCountsJson.optInt(uriToCount, 0) + 1)
                            statsPrefs.edit().putString("song_play_counts", playCountsJson.toString()).apply()
                        }
                    }
                }
                lastCountedPosition = currentPosition

                if (progressTickCount % 4 == 0) {
                    val posSnapshot = currentPosition
                    val uriSnapshot = track.uri
                    appContext?.let { ctx ->
                        ctx.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                            .edit()
                            .putString("last_track_uri", uriSnapshot)
                            .putLong("last_track_position", posSnapshot)
                            .apply()
                    }
                }
                if (pendingStatsMs >= 5000L) {
                    flushPendingListeningStats(force = false)
                }
            }
        }
    }

    suspend fun flushListeningStatsNow() {
        val uri = pendingStatsTrackUri ?: return
        val deltaMs = pendingStatsMs
        if (deltaMs <= 0L) return
        pendingStatsMs = 0L
        val ctx = appContext ?: return
        withContext(Dispatchers.IO) {
            writeListeningStatsDelta(ctx, uri, deltaMs)
        }
    }

    private fun flushPendingListeningStats(force: Boolean) {
        val uri = pendingStatsTrackUri ?: return
        val deltaMs = pendingStatsMs
        if (deltaMs <= 0L || (!force && deltaMs < 5000L)) return
        pendingStatsMs = 0L
        val ctx = appContext ?: return
        scope.launch {
            writeListeningStatsDelta(ctx, uri, deltaMs)
        }
    }

    private fun writeListeningStatsDelta(ctx: Context, uri: String, deltaMs: Long) {
        try {
            val statsPrefs = ctx.getSharedPreferences("lume_stats_prefs", Context.MODE_PRIVATE)
            val totalTime = statsPrefs.getLong("total_listening_time_ms", 0L) + deltaMs
            val rawSongTimes = statsPrefs.getString("song_listening_times", null)
            val songTimesJson = if (rawSongTimes != null) org.json.JSONObject(rawSongTimes) else org.json.JSONObject()
            songTimesJson.put(uri, songTimesJson.optLong(uri, 0L) + deltaMs)

            val cal = java.util.Calendar.getInstance()
            val weekKey = "${cal.get(java.util.Calendar.YEAR)}-W${cal.get(java.util.Calendar.WEEK_OF_YEAR).toString().padStart(2, '0')}"
            val monthKey = "${cal.get(java.util.Calendar.YEAR)}-${(cal.get(java.util.Calendar.MONTH) + 1).toString().padStart(2, '0')}"

            val storedWeekKey = statsPrefs.getString("current_week_key", null)
            val rawWeeklySongTimes = if (storedWeekKey == weekKey) statsPrefs.getString("song_listening_times_weekly", null) else null
            val weeklySongTimesJson = if (rawWeeklySongTimes != null) org.json.JSONObject(rawWeeklySongTimes) else org.json.JSONObject()
            weeklySongTimesJson.put(uri, weeklySongTimesJson.optLong(uri, 0L) + deltaMs)

            val storedMonthKey = statsPrefs.getString("current_month_key", null)
            val rawMonthlySongTimes = if (storedMonthKey == monthKey) statsPrefs.getString("song_listening_times_monthly", null) else null
            val monthlySongTimesJson = if (rawMonthlySongTimes != null) org.json.JSONObject(rawMonthlySongTimes) else org.json.JSONObject()
            monthlySongTimesJson.put(uri, monthlySongTimesJson.optLong(uri, 0L) + deltaMs)

            val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
            val rawHourTimes = statsPrefs.getString("hour_listening_times", null)
            val hourTimesJson = if (rawHourTimes != null) org.json.JSONObject(rawHourTimes) else org.json.JSONObject()
            hourTimesJson.put(hour.toString(), hourTimesJson.optLong(hour.toString(), 0L) + deltaMs)

            statsPrefs.edit()
                .putLong("total_listening_time_ms", totalTime)
                .putString("song_listening_times", songTimesJson.toString())
                .putString("song_listening_times_weekly", weeklySongTimesJson.toString())
                .putString("current_week_key", weekKey)
                .putString("song_listening_times_monthly", monthlySongTimesJson.toString())
                .putString("current_month_key", monthKey)
                .putString("hour_listening_times", hourTimesJson.toString())
                .apply()
        } catch (e: Exception) {
            Log.w("PlayerViewModel", "Failed to flush listening stats", e)
        }
    }

    fun setSleepTimer(minutes: Int) {
        cancelSleepTimer()
        sleepTimerMinutes = minutes
        if (minutes > 0) {
            sleepTimerRemainingSeconds = minutes * 60L
            sleepTimerJob = scope.launch(Dispatchers.Main) {
                while (isActive) {
                    kotlinx.coroutines.delay(1000L)
                    val remaining = (sleepTimerRemainingSeconds ?: 0L) - 1L
                    sleepTimerRemainingSeconds = remaining
                    if (remaining in 1..15) {
                        val vol = (remaining.toFloat() / 15f).coerceIn(0f, 1f)
                        exoPlayer?.volume = vol
                    } else if (remaining <= 0) {
                        exoPlayer?.volume = 0f
                        exoPlayer?.pause()
                        isPlaying = false
                        exoPlayer?.volume = 1f
                        sleepTimerMinutes = null
                        sleepTimerRemainingSeconds = null
                        break
                    } else {
                        if (exoPlayer != null && exoPlayer!!.volume < 1f) {
                            exoPlayer?.volume = 1f
                        }
                    }
                }
            }
        } else if (minutes == 0) {
            exoPlayer?.let { player ->
                val trackRemainingMs = (player.duration - player.currentPosition).coerceAtLeast(0L)
                sleepTimerRemainingSeconds = trackRemainingMs / 1000L
            }
            clearPreloadedGaplessTracks()
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerMinutes = null
        sleepTimerRemainingSeconds = null
        exoPlayer?.volume = 1f
        prepareNextGaplessTrack()
    }

    fun setCrossfadeDuration(seconds: Int) {
        crossfadeSeconds = seconds
        appContext?.let { ctx ->
            ctx.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                .edit()
                .putInt("crossfade_seconds", seconds)
                .apply()
        }
        if (seconds == 0) {
            prepareNextGaplessTrack()
        } else {
            clearPreloadedGaplessTracks()
        }
    }

    fun setAudioGain(gainDb: Int) {
        val clamped = gainDb.coerceIn(0, 6)
        audioGainDb = clamped
        appContext?.let { ctx ->
            ctx.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
                .edit()
                .putInt("audio_gain_db", clamped)
                .apply()
        }
        PlaybackService.setAudioGainDb(clamped)
    }

    fun getNextTrackIndexPreview(): Int? {
        if (playbackQueue.isEmpty()) return null
        if (repeatMode == RepeatMode.ONE) return currentTrackIndex
        if (isInfiniteRadioEnabled) {
            return if (currentTrackIndex + 1 in playbackQueue.indices) currentTrackIndex + 1 else null
        }
        if (isShuffleEnabled) {
            val currentUri = playbackQueue.getOrNull(currentTrackIndex)?.uri ?: ""
            val candidates = playbackQueue.map { it.uri }
            val nextUri = appContext?.let { ctx ->
                SmartShuffleService.instance.nextSmartSong(currentUri, candidates, playedUris, ctx)
            }
            if (nextUri != null) {
                val idx = playbackQueue.indexOfFirst { it.uri == nextUri }
                if (idx != -1) return idx
            }
        }
        if (repeatMode == RepeatMode.OFF && currentTrackIndex >= playbackQueue.size - 1) {
            return null
        }
        return (currentTrackIndex + 1) % playbackQueue.size
    }

    private fun clearPreloadedGaplessTracks() {
        val player = exoPlayer ?: return
        val currIdx = player.currentMediaItemIndex
        if (currIdx == androidx.media3.common.C.INDEX_UNSET) return
        if (player.mediaItemCount > currIdx + 1) {
            player.removeMediaItems(currIdx + 1, player.mediaItemCount)
        }
        if (currIdx > 0) {
            player.removeMediaItems(0, currIdx)
        }
    }

    private fun prepareNextGaplessTrack() {
        val player = exoPlayer ?: return
        clearPreloadedGaplessTracks()
        if (crossfadeSeconds != 0) return
        if (repeatMode == RepeatMode.ONE) return
        if (sleepTimerMinutes == 0) return
        if (player.mediaItemCount == 0) return
        val nextIdx = getNextTrackIndexPreview() ?: return
        if (nextIdx in playbackQueue.indices) {
            val nextTrack = playbackQueue[nextIdx]
            val metadata = androidx.media3.common.MediaMetadata.Builder()
                .setTitle(nextTrack.title)
                .setArtist(nextTrack.artist)
                .build()
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(nextTrack.uri))
                .setMediaMetadata(metadata)
                .build()
            player.addMediaItem(mediaItem)
        }
    }

    fun getSmartPlaylistTitle(type: String?): String {
        return when (type) {
            "forgotten" -> "Joyas Olvidadas"
            "top" -> "Más Escuchadas"
            "recent_added" -> "Recién Añadidas"
            "decade_80_90" -> "Años 80s y 90s"
            "decade_00" -> "Años 2000s"
            "decade_10" -> "Años 2010s"
            "decade_20" -> "Época 2020+"
            else -> "Playlist Inteligente"
        }
    }

    fun getAvailableDecades(): List<Pair<String, String>> {
        val all = playlist.toList()
        val list = mutableListOf<Pair<String, String>>()
        val count8090 = all.count { it.year != null && it.year in 1980..1999 }
        if (count8090 > 0) list.add("decade_80_90" to "Años 80s y 90s ($count8090)")
        val count00 = all.count { it.year != null && it.year in 2000..2009 }
        if (count00 > 0) list.add("decade_00" to "Años 2000s ($count00)")
        val count10 = all.count { it.year != null && it.year in 2010..2019 }
        if (count10 > 0) list.add("decade_10" to "Años 2010s ($count10)")
        val count20 = all.count { it.year != null && it.year >= 2020 }
        if (count20 > 0) list.add("decade_20" to "Época 2020+ ($count20)")
        return list
    }

    fun getSmartPlaylistTracks(type: String, context: Context): List<Track> {
        val all = playlist.toList()
        if (all.isEmpty()) return emptyList()

        return when (type) {
            "forgotten" -> {
                val statsPrefs = context.getSharedPreferences("lume_stats_prefs", Context.MODE_PRIVATE)
                val rawPlayCounts = statsPrefs.getString("song_play_counts", null)
                val playCounts = mutableMapOf<String, Int>()
                if (rawPlayCounts != null) {
                    try {
                        val json = org.json.JSONObject(rawPlayCounts)
                        json.keys().forEach { k -> playCounts[k] = json.optInt(k, 0) }
                    } catch (_: Exception) {}
                }
                all.filter { (playCounts[it.uri] ?: 0) <= 1 }
                    .sortedWith(compareByDescending<Track> { it.isFavorite }.thenBy { it.title.lowercase() })
                    .take(60)
            }
            "top" -> {
                val statsPrefs = context.getSharedPreferences("lume_stats_prefs", Context.MODE_PRIVATE)
                val rawPlayCounts = statsPrefs.getString("song_play_counts", null)
                val playCounts = mutableMapOf<String, Int>()
                if (rawPlayCounts != null) {
                    try {
                        val json = org.json.JSONObject(rawPlayCounts)
                        json.keys().forEach { k -> playCounts[k] = json.optInt(k, 0) }
                    } catch (_: Exception) {}
                }
                val topList = all.filter { (playCounts[it.uri] ?: 0) > 0 }
                    .sortedByDescending { playCounts[it.uri] ?: 0 }
                    .take(60)
                if (topList.isNotEmpty()) topList else all.take(25)
            }
            "recent_added" -> {
                if (recentTracks.isNotEmpty()) recentTracks.take(60) else all.takeLast(60).reversed()
            }
            "decade_80_90" -> {
                all.filter { it.year != null && it.year in 1980..1999 }.sortedBy { it.year }
            }
            "decade_00" -> {
                all.filter { it.year != null && it.year in 2000..2009 }.sortedBy { it.year }
            }
            "decade_10" -> {
                all.filter { it.year != null && it.year in 2010..2019 }.sortedBy { it.year }
            }
            "decade_20" -> {
                all.filter { it.year != null && it.year >= 2020 }.sortedBy { it.year }
            }
            else -> all
        }
    }

    fun resetStats(context: Context) {
        val statsPrefs = context.getSharedPreferences("lume_stats_prefs", Context.MODE_PRIVATE)
        statsPrefs.edit().clear().apply()
        lastCountedTrackUri = null
        lastCountedPosition = -1L
        pendingStatsTrackUri = null
        pendingStatsMs = 0L
    }

    fun clearAll(context: Context) {
        if (!debouncer.tryAcquire("clearAll")) return
        radioSessionGeneration++
        cancelPendingRadioFetch()
        playlist.clear()
        playbackQueue.clear()
        folders.clear()
        currentTrackIndex = -1
        isPlaying = false
        currentPosition = 0L
        duration = 0L
        recentTracks.clear()
        playedUris.clear()
        synchronized(sessionHistoryUris) { sessionHistoryUris.clear() }
        exoPlayer?.stop()
        val prefs = context.getSharedPreferences("lume_playback_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        scope.launch {
            repository?.clearTracks()
            repository?.clearFolders()
        }
    }

    fun toggleFavorite(track: Track) {
        if (!debouncer.tryAcquire("toggleFavorite")) return
        val index = playlist.indexOfFirst { it.uri == track.uri }
        if (index != -1) {
            val updated = playlist[index].copy(isFavorite = !playlist[index].isFavorite)
            playlist[index] = updated
            scope.launch {
                repository?.updateFavorite(track.uri, updated.isFavorite)
            }
        }
        val qIndex = playbackQueue.indexOfFirst { it.uri == track.uri }
        if (qIndex != -1) {
            playbackQueue[qIndex] = playbackQueue[qIndex].copy(isFavorite = !playbackQueue[qIndex].isFavorite)
        }
        val rIndex = recentTracks.indexOfFirst { it.uri == track.uri }
        if (rIndex != -1) {
            recentTracks[rIndex] = recentTracks[rIndex].copy(isFavorite = !recentTracks[rIndex].isFavorite)
        }
    }

    fun refreshRecentTracks() {
        scope.launch {
            val repo = repository ?: return@launch
            val list = repo.loadTracksByInsertion()
            withContext(Dispatchers.Main) {
                recentTracks.clear()
                recentTracks.addAll(list)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        val uri = pendingStatsTrackUri
        val deltaMs = pendingStatsMs
        val ctx = appContext
        if (uri != null && deltaMs > 0L && ctx != null) {
            pendingStatsMs = 0L
            writeListeningStatsDelta(ctx, uri, deltaMs)
        }
        cancelPendingRadioFetch()
        sleepTimerJob?.cancel()
        crossfadeRampJob?.cancel()
        playlistsObserverJob?.cancel()
        playlistTracksJob?.cancel()
        scope.cancel()
        PlaybackService.playerViewModelInstance = null
        PlaybackService.playerInstance?.removeListener(playerListener)
    }

    private fun getFileName(context: Context, uri: Uri): String {
        var result: String? = null
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index != -1) {
                        result = cursor.getString(index)
                    }
                }
            }
        }
        if (result == null) {
            result = uri.path
            val cut = result?.lastIndexOf('/') ?: -1
            if (cut != -1) {
                result = result?.substring(cut + 1)
            }
        }
        return result ?: "Unknown Track"
    }

    private fun getTrackWithMetadata(context: Context, uri: Uri, defaultTitle: String): Track {
        val retriever = MediaMetadataRetriever()
        var title = defaultTitle
        var artist = "Unknown Artist"
        var album = "Unknown Album"
        var genre: String? = null
        var durationMs = 0L
        var year: Int? = null
        var composer: String? = null
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.let { genre = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { durationMs = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.toIntOrNull()?.let { year = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)?.let { composer = it }
        } catch (e: Exception) {
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
            }
        }
        if (artist == "Unknown Artist" || artist.isBlank()) {
            val fileName = getFileName(context, uri)
            val nameWithoutExt = if (fileName.isNotBlank() && fileName != "Unknown Track") {
                fileName.substringBeforeLast(".")
            } else {
                defaultTitle.substringBeforeLast(".")
            }
            val parsed = parseFileName(nameWithoutExt)
            if (parsed.first.isNotEmpty()) {
                artist = parsed.first
                if (title == defaultTitle || title == "Unknown Track" || title.isBlank() || title == fileName) {
                    title = parsed.second
                }
            }
        }
        val sTitle = TextSanitizer.sanitize(title)
        val sArtist = TextSanitizer.sanitize(artist)
        return Track(
            uri = uri.toString(),
            title = sTitle,
            artist = sArtist,
            album = TextSanitizer.sanitize(album),
            genre = genre?.let { TextSanitizer.sanitize(it) },
            durationMs = durationMs,
            year = year,
            composer = composer?.let { TextSanitizer.sanitize(it) },
            songId = com.example.lume.util.SongIdGenerator.generate(sArtist, sTitle)
        )
    }

    private fun scanFolder(context: Context, treeUri: Uri): List<Track> {
        return walkFolderUris(context, treeUri).map { (uri, name) -> createBasicTrack(uri, name) }
    }

    private fun scanFolderWithProgress(context: Context, treeUri: Uri, onProgress: (Int) -> Unit): List<Track> {
        val entries = walkFolderUris(context, treeUri, onProgress)
        return entries.map { (uri, name) -> createBasicTrack(uri, name) }
    }

    private fun walkFolderUris(
        context: Context,
        treeUri: Uri,
        onCount: (Int) -> Unit = {}
    ): List<Pair<String, String>> {
        val entries = mutableListOf<Pair<String, String>>()
        val docIdsToScan = mutableListOf<String>()
        var totalFound = 0
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            docIdsToScan.add(rootDocId)
            while (docIdsToScan.isNotEmpty()) {
                val currentDocId = docIdsToScan.removeAt(0)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    if (idCol != -1 && nameCol != -1 && mimeCol != -1) {
                        while (cursor.moveToNext()) {
                            val docId = cursor.getString(idCol)
                            val name = cursor.getString(nameCol)
                            val mimeType = cursor.getString(mimeCol)
                            if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                                docIdsToScan.add(docId)
                            } else if (mimeType.startsWith("audio/") || name.endsWith(".mp3", true) || name.endsWith(".flac", true)) {
                                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                entries.add(Pair(fileUri.toString(), name))
                                totalFound++
                                if (totalFound % 100 == 0) {
                                    onCount(totalFound)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        onCount(totalFound)
        return entries
    }

    private fun createBasicTrack(uri: String, fileName: String): Track {
        val nameWithoutExt = fileName.substringBeforeLast(".")
        val parsed = parseFileName(nameWithoutExt)
        val rawArtist = parsed.first.ifEmpty { "Unknown Artist" }
        val rawTitle = parsed.second.ifEmpty { nameWithoutExt }
        val sTitle = TextSanitizer.sanitize(rawTitle)
        val sArtist = TextSanitizer.sanitize(rawArtist)
        return Track(
            uri = uri,
            title = sTitle,
            artist = sArtist,
            songId = com.example.lume.util.SongIdGenerator.generate(sArtist, sTitle)
        )
    }

    private fun parseFileName(name: String): Pair<String, String> {
        val separators = listOf(" - ", " – ", " — ", " _ ", "-", "_")
        for (sep in separators) {
            val parts = name.split(sep, limit = 2)
            if (parts.size == 2) {
                val first = parts[0].trim()
                val second = parts[1].trim()
                if (first.isNotEmpty() && second.isNotEmpty()) {
                    return Pair(first, second)
                }
            }
        }
        return Pair("", name)
    }

    private fun loadFullMetadata(context: Context, track: Track): Track {
        return try {
            val retrieved = getTrackWithMetadata(context, Uri.parse(track.uri), track.title)
            // Priorizar la información ya validada y saneada en track (de la BD SQLite o scan inicial)
            // para no alterar títulos ni artistas canónicos indexados en los vectores
            val finalArtist = if (track.artist.isNotBlank() && !track.artist.equals("Unknown Artist", ignoreCase = true)) {
                track.artist
            } else if (retrieved.artist.isNotBlank() && !retrieved.artist.equals("Unknown Artist", ignoreCase = true)) {
                retrieved.artist
            } else {
                track.artist.ifBlank { retrieved.artist }
            }
            val finalTitle = if (track.title.isNotBlank() && !track.title.equals("Unknown Track", ignoreCase = true)) {
                track.title
            } else if (retrieved.title.isNotBlank() && !retrieved.title.equals("Unknown Track", ignoreCase = true)) {
                retrieved.title
            } else {
                track.title.ifBlank { retrieved.title }
            }
            val finalAlbum = if (track.album.isNotBlank() && !track.album.equals("Unknown Album", ignoreCase = true)) {
                track.album
            } else if (retrieved.album.isNotBlank() && !retrieved.album.equals("Unknown Album", ignoreCase = true)) {
                retrieved.album
            } else {
                track.album.ifBlank { retrieved.album }
            }
            val finalGenre = if (!track.genre.isNullOrBlank()) track.genre else retrieved.genre
            val finalDuration = if (track.durationMs > 0) track.durationMs else retrieved.durationMs
            val finalYear = track.year ?: retrieved.year
            val finalComposer = track.composer ?: retrieved.composer
            // Preservar de forma estricta el songId original persistido en BD (puede contener gema/salt para unicidad)
            val finalSongId = if (track.songId.isNotBlank()) track.songId else retrieved.songId

            retrieved.copy(
                artist = finalArtist,
                title = finalTitle,
                album = finalAlbum,
                genre = finalGenre,
                durationMs = finalDuration,
                year = finalYear,
                composer = finalComposer,
                songId = finalSongId,
                isFavorite = track.isFavorite
            )
        } catch (e: Exception) {
            track
        }
    }
}

class MainActivity : ComponentActivity() {
    companion object {
        private const val TAG = "MainActivity"
        private const val UPDATE_PREFS_NAME = "lume_update_prefs"
        private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_time_ms"
        private const val UPDATE_CHECK_COOLDOWN_MS = 10 * 60 * 1000L
    }

    private val playerViewModel: PlayerViewModel by viewModels()
    private var updateCheckJob: kotlinx.coroutines.Job? = null

    private fun hasNotificationPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch(Dispatchers.IO) {
            playerViewModel.initPlayer(applicationContext)
        }
        if (hasNotificationPermission()) {
            checkAppUpdateAndNotify()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationNavigation(intent)
    }

    private fun handleNotificationNavigation(intent: Intent?) {
        val targetTab = intent?.getStringExtra("navigate_to_tab")
        if (!targetTab.isNullOrBlank()) {
            playerViewModel.selectedMainTab = targetTab
            intent.removeExtra("navigate_to_tab")
        }
    }

    private val runtimePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val notifGranted = results[Manifest.permission.POST_NOTIFICATIONS] == true
        if (notifGranted) {
            checkAppUpdateAndNotify()
        } else if (results.containsKey(Manifest.permission.POST_NOTIFICATIONS)) {
            Log.w(TAG, "POST_NOTIFICATIONS permission denied; update notifications disabled")
        }
        if (results.containsKey(Manifest.permission.BLUETOOTH_CONNECT)) {
            val btGranted = results[Manifest.permission.BLUETOOTH_CONNECT] == true
            Log.d(TAG, "BLUETOOTH_CONNECT permission granted=$btGranted")
        }
    }

    private fun checkAppUpdateAndNotify() {
        if (updateCheckJob?.isActive == true) return
        val prefs = applicationContext.getSharedPreferences(UPDATE_PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastCheckMs = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
        val elapsedMs = now - lastCheckMs
        if (lastCheckMs > 0L && elapsedMs in 0 until UPDATE_CHECK_COOLDOWN_MS) {
            val remainingSec = (UPDATE_CHECK_COOLDOWN_MS - elapsedMs) / 1000L
            Log.d(TAG, "Skipping update check; cooldown active (${remainingSec}s remaining)")
            return
        }
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, now).apply()

        updateCheckJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                val updateResult = com.example.lume.util.UpdateManager.checkUpdate(applicationContext)
                updateResult.onSuccess { updateInfo ->
                    if (updateInfo != null) {
                        Log.d(TAG, "New app version found: ${updateInfo.remoteVersion}")
                        com.example.lume.util.UpdateManager.showUpdateNotification(
                            applicationContext,
                            updateInfo.remoteVersion
                        )
                    } else {
                        Log.d(TAG, "App is up to date")
                    }
                }.onFailure { error ->
                    Log.w(TAG, "Failed to check for app updates", error)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error checking for app updates", e)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleNotificationNavigation(intent)

        lifecycleScope.launch(Dispatchers.IO) {
            com.example.lume.util.UpdateManager.cleanupPendingApks(applicationContext)
        }

        val missingPermissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
            missingPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasBluetoothConnectPermission()) {
            missingPermissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (missingPermissions.isNotEmpty()) {
            runtimePermissionsLauncher.launch(missingPermissions.toTypedArray())
        }

        setContent {
            LaunchedEffect(playerViewModel.isPlaying) {
                while (playerViewModel.isPlaying) {
                    playerViewModel.updateProgress()
                    delay(500)
                }
            }
            val navigator = remember { CustomNavigator() }
            val LumeBg = Color(0xFF141113)
            val LumeAccent = Color(0xFFE27D60)
            val LumeCard = Color(0xFF221A1E)
            val LumeText = Color(0xFFFBF8F5)

            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = LumeBg,
                    surface = LumeCard,
                    primary = LumeAccent,
                    onBackground = LumeText,
                    onSurface = LumeText
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = LumeBg) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        MainScreen(viewModel = playerViewModel, navigator = navigator)
                        AnimatedVisibility(
                            visible = navigator.currentScreen == Screen.Player,
                            enter = slideInVertically(animationSpec = tween(350)) { it } + fadeIn(animationSpec = tween(350)),
                            exit = slideOutVertically(animationSpec = tween(300)) { it } + fadeOut(animationSpec = tween(300))
                        ) {
                            PlayerScreen(viewModel = playerViewModel, navigator = navigator)
                        }
                    }
                }
            }
        }
    }
}

fun Modifier.simpleVerticalScrollbar(
    state: androidx.compose.foundation.lazy.LazyListState,
    width: androidx.compose.ui.unit.Dp = 4.dp
): Modifier = this.then(
    Modifier.drawWithContent {
        drawContent()
        
        val layoutInfo = state.layoutInfo
        val totalItems = layoutInfo.totalItemsCount
        val visibleItems = layoutInfo.visibleItemsInfo
        
        if (totalItems > 0 && visibleItems.isNotEmpty()) {
            val firstVisible = visibleItems.first()
            val lastVisible = visibleItems.last()
            val visibleCount = visibleItems.size
            
            if (visibleCount < totalItems) {
                val viewportHeight = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
                val totalHeight = (viewportHeight.toFloat() / visibleCount) * totalItems
                
                val firstItemOffset = firstVisible.offset
                val averageItemHeight = (lastVisible.offset - firstVisible.offset).toFloat() / (visibleCount - 1).coerceAtLeast(1)
                val scrolledBytes = (firstVisible.index * averageItemHeight) - firstItemOffset
                
                val scrollPercent = (scrolledBytes / (totalHeight - viewportHeight)).coerceIn(0f, 1f)
                
                val scrollbarHeight = (viewportHeight.toFloat() / totalHeight) * viewportHeight
                val maxScrollbarOffset = viewportHeight - scrollbarHeight
                val scrollbarOffset = scrollPercent * maxScrollbarOffset
                
                drawRoundRect(
                    color = Color(0xFFC9A227),
                    topLeft = androidx.compose.ui.geometry.Offset(this.size.width - width.toPx() - 4.dp.toPx(), scrollbarOffset),
                    size = androidx.compose.ui.geometry.Size(width.toPx(), scrollbarHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(width.toPx() / 2),
                    alpha = 0.6f
                )
            }
        }
    }
)