package com.example.lume.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.lume.CustomNavigator
import com.example.lume.PlayerViewModel
import com.example.lume.R
import com.example.lume.Screen
import com.example.lume.data.PersonalizedRecommendation
import com.example.lume.data.PersonalizedRecommendationResult
import com.example.lume.data.RecommendationMode
import com.example.lume.data.VectorSearchManager

private val RecCard = Color(0xFF221A1E)
private val RecCardElevated = Color(0xFF2C2227)
private val RecAccent = Color(0xFFE27D60)
private val RecTextPrimary = Color(0xFFFBF8F5)
private val RecTextSub = Color(0xCCDDD2C8)

@Composable
fun RecommendationsScreen(
    viewModel: PlayerViewModel,
    navigator: CustomNavigator,
    onNavigateToAnalyze: () -> Unit,
    onNavigateToLibrary: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedMode by remember { mutableStateOf(RecommendationMode.FOR_YOU) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var wasOnPlayer by remember { mutableStateOf(navigator.currentScreen == Screen.Player) }
    var isLoading by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<PersonalizedRecommendationResult?>(null) }

    val activeTrackUri = viewModel.playbackQueue.getOrNull(viewModel.currentTrackIndex)?.uri

    // Recalcular al volver desde PlayerScreen hacia esta pestaña
    LaunchedEffect(navigator.currentScreen) {
        val isOnPlayer = navigator.currentScreen == Screen.Player
        if (wasOnPlayer && !isOnPlayer) {
            refreshTrigger++
        }
        wasOnPlayer = isOnPlayer
    }

    // Recalcular si la app vuelve desde segundo plano estando en esta pestaña
    DisposableEffect(lifecycleOwner) {
        var hasSeenFirstResume = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (hasSeenFirstResume) {
                    refreshTrigger++
                } else {
                    hasSeenFirstResume = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Recalcular SIEMPRE al entrar a la pestaña, al cambiar de filtro o al refrescar
    LaunchedEffect(selectedMode, refreshTrigger, viewModel.playlist.size) {
        isLoading = true
        viewModel.flushListeningStatsNow()
        val tracksSnapshot = viewModel.playlist.toList()
        val recentUris = viewModel.getRecentSessionUris()
        result = VectorSearchManager.generatePersonalizedRecommendations(
            context = context,
            allTracks = tracksSnapshot,
            mode = selectedMode,
            limit = 30,
            recentUris = recentUris
        )
        isLoading = false
    }

    val currentResult = result
    val recommendations = currentResult?.items.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Cabecera
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = RecCard,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(RecAccent.copy(alpha = 0.22f), Color.Transparent)
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = RecAccent,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = null,
                                            tint = Color.Black,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "Recomendaciones para ti",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RecTextPrimary
                                    )
                                    Text(
                                        text = when (selectedMode) {
                                            RecommendationMode.FOR_YOU -> "Según lo que más escuchas y tus favoritas"
                                            RecommendationMode.DISCOVER -> "Canciones sin escuchar afines a tu gusto"
                                            RecommendationMode.THIS_WEEK -> if (currentResult?.usedFallbackHistory == true) {
                                                "Basado en tu historial reciente"
                                            } else {
                                                "Inspirado en lo que escuchaste esta semana"
                                            }
                                        },
                                        fontSize = 12.sp,
                                        color = RecTextSub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            IconButton(
                                onClick = { if (!isLoading) refreshTrigger++ },
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Actualizar sugerencias",
                                    tint = RecTextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        // Filtros de modo
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RecommendationFilterChip(
                                label = "Para ti",
                                selected = selectedMode == RecommendationMode.FOR_YOU,
                                onClick = { selectedMode = RecommendationMode.FOR_YOU }
                            )
                            RecommendationFilterChip(
                                label = "Sin escuchar",
                                selected = selectedMode == RecommendationMode.DISCOVER,
                                onClick = { selectedMode = RecommendationMode.DISCOVER }
                            )
                            RecommendationFilterChip(
                                label = "Esta semana",
                                selected = selectedMode == RecommendationMode.THIS_WEEK,
                                onClick = { selectedMode = RecommendationMode.THIS_WEEK }
                            )
                        }

                        // Inspirado en (semillas top)
                        val seeds = currentResult?.seedTracks.orEmpty()
                        if (!isLoading && seeds.isNotEmpty()) {
                            val seedSummary = seeds.take(3).joinToString(" · ") { it.title }
                            Text(
                                text = "Inspirado en: $seedSummary",
                                fontSize = 11.5.sp,
                                color = RecTextSub.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Botones de acción rápida cuando hay recomendaciones
                        if (!isLoading && recommendations.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = RecAccent,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clickable {
                                            val queue = recommendations.map { it.track }
                                            viewModel.playTrack(queue.first(), queue)
                                            navigator.pushFade(Screen.Player)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_play),
                                            contentDescription = null,
                                            tint = Color.Black,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Reproducir todo",
                                            color = Color.Black,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = RecCardElevated,
                                    border = BorderStroke(1.dp, RecAccent.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clickable {
                                            viewModel.startSongRadio(recommendations.first().track)
                                            navigator.pushFade(Screen.Player)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_radio),
                                            contentDescription = null,
                                            tint = RecAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Iniciar radio",
                                            color = RecTextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Estados de carga / vacío / lista
        when {
            isLoading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = RecAccent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "Calculando tus sugerencias...",
                                fontSize = 13.sp,
                                color = RecTextSub
                            )
                        }
                    }
                }
            }

            currentResult == null || currentResult.totalVectors == 0 -> {
                item {
                    EmptyRecommendationsCard(
                        iconRes = R.drawable.ic_radio,
                        title = "Prepara tu biblioteca para recibir sugerencias",
                        message = "Analiza tu música una sola vez para que Lume pueda sugerirte canciones parecidas a lo que más escuchas y descubrir temas nuevos en tu biblioteca.",
                        actionLabel = "Ir a Analyze",
                        onAction = onNavigateToAnalyze
                    )
                }
            }

            !currentResult.hasListeningHistory -> {
                item {
                    EmptyRecommendationsCard(
                        iconRes = R.drawable.ic_smart_fire,
                        title = "Aún estamos conociendo tus gustos",
                        message = "Reproduce algunas canciones o marca tus favoritas y vuelve aquí. Cada vez que entres, las sugerencias se actualizarán automáticamente con lo que hayas escuchado.",
                        actionLabel = "Explorar canciones",
                        onAction = onNavigateToLibrary
                    )
                }
            }

            recommendations.isEmpty() -> {
                item {
                    EmptyRecommendationsCard(
                        iconRes = R.drawable.ic_smart_diamond,
                        title = if (selectedMode == RecommendationMode.DISCOVER) {
                            "¡Ya exploraste casi toda tu música!"
                        } else {
                            "No encontramos suficientes coincidencias"
                        },
                        message = if (selectedMode == RecommendationMode.DISCOVER) {
                            "Has escuchado casi todas las canciones analizadas de tu biblioteca. Prueba el modo \"Para ti\" o analiza nuevas canciones añadidas."
                        } else {
                            "Añade o analiza más canciones en tu biblioteca para ampliar las recomendaciones."
                        },
                        actionLabel = if (selectedMode == RecommendationMode.DISCOVER) "Ver Para ti" else "Ir a Analyze",
                        onAction = {
                            if (selectedMode == RecommendationMode.DISCOVER) {
                                selectedMode = RecommendationMode.FOR_YOU
                            } else {
                                onNavigateToAnalyze()
                            }
                        }
                    )
                }
            }

            else -> {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${recommendations.size} sugerencias para ti",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RecTextSub
                        )
                        val unheardCount = recommendations.count { it.isNewDiscovery }
                        if (unheardCount > 0 && selectedMode != RecommendationMode.DISCOVER) {
                            Text(
                                text = "$unheardCount sin escuchar",
                                fontSize = 11.5.sp,
                                color = RecAccent,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = recommendations,
                    key = { _, item -> "${selectedMode.name}_${item.track.uri}" }
                ) { _, rec ->
                    val isPlaying = rec.track.uri == activeTrackUri
                    val liveFavorite = viewModel.playlist.find { it.uri == rec.track.uri }?.isFavorite
                        ?: rec.track.isFavorite

                    RecommendationTrackCard(
                        recommendation = rec,
                        isPlaying = isPlaying,
                        isFavorite = liveFavorite,
                        onFavoriteToggle = { viewModel.toggleFavorite(rec.track) },
                        onClick = {
                            val queue = recommendations.map { it.track }
                            viewModel.playTrack(rec.track, queue)
                            navigator.pushFade(Screen.Player)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun RecommendationFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) RecAccent else Color.White.copy(alpha = 0.08f),
        border = if (selected) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.Black else RecTextPrimary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun RecommendationTrackCard(
    recommendation: PersonalizedRecommendation,
    isPlaying: Boolean,
    isFavorite: Boolean,
    onFavoriteToggle: () -> Unit,
    onClick: () -> Unit
) {
    val track = recommendation.track
    Surface(
        color = if (isPlaying) RecAccent.copy(alpha = 0.14f) else RecCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (isPlaying) RecAccent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.25f))
            ) {
                TrackCover(track = track, modifier = Modifier.fillMaxSize())
                if (isPlaying) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        PlayingEqualizerBars(
                            isPlaying = true,
                            color = RecAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    fontSize = 14.5.sp,
                    fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isPlaying) RecAccent else RecTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val artistLabel = if (track.artist.isBlank() || track.artist.equals("Unknown Artist", ignoreCase = true)) {
                    "Artista desconocido"
                } else {
                    track.artist
                }
                Text(
                    text = artistLabel,
                    fontSize = 12.sp,
                    color = RecTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = RecAccent.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = "${recommendation.percentage}%",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = RecAccent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (recommendation.isNewDiscovery) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color(0xFF4CAF50).copy(alpha = 0.20f)
                        ) {
                            Text(
                                text = "Nueva",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFA5D6A7),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "Similar a ${recommendation.matchedSeedTitle}",
                        fontSize = 11.sp,
                        color = RecTextSub.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            IconButton(
                onClick = onFavoriteToggle,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorito",
                    tint = if (isFavorite) RecAccent else RecTextSub.copy(alpha = 0.7f),
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyRecommendationsCard(
    iconRes: Int,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = RecCard,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = RecAccent.copy(alpha = 0.16f),
                modifier = Modifier.size(54.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = null,
                        tint = RecAccent,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = RecTextPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                fontSize = 12.5.sp,
                color = RecTextSub,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(4.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = RecAccent,
                modifier = Modifier.clickable { onAction() }
            ) {
                Text(
                    text = actionLabel,
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)
                )
            }
        }
    }
}
