# Lume Music — Contexto Técnico del Proyecto (Guía para LLMs y Desarrolladores)

Este documento describe la arquitectura, estructura, convenciones, invariantes críticas y flujo de trabajo de **Lume**, un reproductor de música local para Android escrito en Kotlin + Jetpack Compose + Media3. Su propósito es que cualquier desarrollador o LLM pueda incorporarse al repositorio sin romper decisiones de diseño ni introducir regresiones.

---

## 1. Visión General y Stack Tecnológico

- **Nombre de la app:** Lume (`com.example.lume`)
- **Plataforma:** Android nativo (`minSdk = 27`, `targetSdk = 36`, `compileSdk = 36`)
- **Lenguaje y JVM:** Kotlin `2.0.21`, Java compatibility `11`, KSP `2.2.10-2.0.2`
- **Build system:** Gradle Kotlin DSL (`app/build.gradle.kts`, versiones centralizadas en `gradle/libs.versions.toml`)
- **UI:** Jetpack Compose (BOM `2024.09.00`) + Material 3 (`material-icons-core`, **NO** `material-icons-extended`)
- **Audio:** AndroidX Media3 `1.4.1` (`media3-exoplayer`, `media3-session`)
- **Persistencia local:** Room `2.7.0` (`lume.db`, versión 5) + `SharedPreferences`
- **Splash Screen:** `androidx.core:core-splashscreen:1.0.0`
- **Servicios externos opcionales:**
  - **API de vectorización (embeddings):** `BuildConfig.VECTOR_API_URL` (por defecto `https://lumevec.mmabitec.uk`, configurable por propiedad Gradle o variable de entorno `VECTOR_API_URL`)
  - **API de actualizaciones OTA:** `https://apps.mmabitec.uk/api/v3`

---

## 2. Estructura del Repositorio

```text
lume/
├── app/
│   ├── build.gradle.kts                 # Config Android, versionName/versionCode, VECTOR_API_URL
│   ├── proguard-rules.pro               # Reglas R8 (keep LumeApplication, PlaybackService, MainActivity, Media3)
│   └── src/main/
│       ├── AndroidManifest.xml          # Permisos, FileProvider, LumeApplication, MainActivity, Services
│       ├── res/
│       │   ├── drawable/                # Iconos vectoriales, icon.png, splash_logo.xml
│       │   ├── values/                  # colors.xml, strings.xml, themes.xml
│       │   ├── values-night/            # themes.xml (paridad con modo oscuro)
│       │   └── xml/                     # file_paths.xml (FileProvider para APKs), backup_rules.xml
│       └── java/com/example/lume/
│           ├── LumeApplication.kt       # Application: onTrimMemory() y onLowMemory()
│           ├── MainActivity.kt          # MainActivity + PlayerViewModel + modelos Track/Playlist/RepeatMode
│           ├── CustomNavigator.kt       # Navegación ligera Screen.Library <-> Screen.Player
│           ├── data/
│           │   ├── AppDatabase.kt       # Room DB v5 + migraciones 3->4 y 4->5
│           │   ├── MusicRepository.kt   # Repositorio de pistas, carpetas, playlists y letras
│           │   ├── TrackEntity.kt       # Entidades TrackEntity y FolderEntity
│           │   ├── TrackDao.kt          # DAO de pistas, carpetas y playlists
│           │   ├── PlaylistEntity.kt    # Entidades PlaylistEntity y PlaylistTrackEntity
│           │   ├── LyricsEntity.kt      # Entidad de letras (planas y sincronizadas LRC)
│           │   ├── LyricsDao.kt         # DAO de letras (upsert, insertIgnore, getAllSongIds)
│           │   ├── EmbeddingEntity.kt   # Entidad BLOB de embeddings (384 float32 LE)
│           │   ├── EmbeddingDao.kt      # DAO de embeddings
│           │   └── VectorSearchManager.kt # Motor de embeddings, caché RAM, API/JSON y recomendaciones
│           ├── services/
│           │   ├── PlaybackService.kt   # MediaSessionService + ExoPlayer 32-bit float + LoudnessEnhancer
│           │   ├── SmartShuffleService.kt # Algoritmo heurístico de reproducción aleatoria inteligente
│           │   └── FingerprintExportService.kt # ForegroundService (dataSync) para exportar huellas de audio
│           ├── ui/
│           │   ├── MainScreen.kt        # Pantalla principal: HorizontalPager (8 tabs), subvistas y mini-player
│           │   ├── PlayerScreen.kt      # Reproductor fullscreen, gestos, letras, opciones y canciones similares
│           │   ├── RecommendationsScreen.kt # Recomendaciones personalizadas multi-semilla
│           │   ├── VectorScreen.kt      # Pestaña "Analyze": vectorización vía API/JSON + selector manual
│           │   ├── StatsScreen.kt       # Estadísticas, exportación e importación de letras (con reemplazo selectivo)
│           │   ├── AboutScreen.kt       # Información de app y descargador/instalador OTA
│           │   ├── TrackRow.kt          # Fila de canción reutilizable
│           │   ├── TrackCover.kt        # Carátula con CoverCache + extracción de paleta dinámica
│           │   ├── AlbumCard.kt         # Tarjeta de álbum
│           │   ├── ArtistCard.kt        # Tarjeta de artista
│           │   ├── AlphabetFastScroller.kt # Fast scroller alfabético lateral
│           │   └── AudioProcessorScreen.kt # Pantalla auxiliar de procesamiento de audio
│           └── util/
│               ├── CoverCache.kt        # Caché LruCache (<=24MB RGB_565) + disco + Semaphore(3)
│               ├── SongIdGenerator.kt   # Hash determinístico SHA-256 (16 hex) + sal/gema
│               ├── UpdateManager.kt     # Chequeo, descarga resiliente (.tmp), notificación e instalación APK
│               ├── AudioFingerprinter.kt # Generación de huellas acústicas
│               ├── Debouncer.kt         # Anti-rebote para acciones de UI y navegación
│               └── TextSanitizer.kt     # Normalización y limpieza de metadatos/títulos
├── docs/
│   ├── PROJECT_CONTEXT.md               # Este documento
│   └── SUGERENCIAS_INTELIGENTES_VECTORES.md # Diseño detallado del sistema vectorial
├── gradle/libs.versions.toml            # Catálogo de versiones
└── scripts/fingerprint_audio.py         # Script auxiliar de fingerprinting
```

---

## 3. Arquitectura y Flujo de Estado

### 3.1 Modelo de estado principal (`PlayerViewModel` en `MainActivity.kt`)
- `PlayerViewModel` concentra el estado de la biblioteca (`playlist`, `recentTracks`, `folders`, `customPlaylists`), la cola activa (`playbackQueue`, `activeSourceQueue`, `currentTrackIndex`), el estado de reproducción (`isPlaying`, `currentPosition`, `duration`, `repeatMode`, `isShuffleEnabled`, `isInfiniteRadioEnabled`, `crossfadeSeconds`, `playbackSpeed`, `audioGainDb`, `sleepTimerMinutes`) y la sincronización con `PlaybackService`.
- **Ciclo de vida y limpieza:**
  - `observePlaylists()` protege contra múltiples collectors usando `playlistsObserverJob?.isActive`.
  - `SmartShuffleService.warmUp()` solo corre una vez al cargar la biblioteca (`smartShuffleWarmedUp`).
  - `onCleared()` guarda estadísticas pendientes, cancela todos los jobs (`cancelPendingRadioFetch()`, `sleepTimerJob`, `crossfadeRampJob`, `playlistsObserverJob`, `playlistTracksJob`, `scope.cancel()`) y desvincula el listener de `ExoPlayer`.

### 3.2 Navegación (`CustomNavigator` + `MainScreen`)
- `MainActivity` compone `MainScreen` como base y `PlayerScreen` superpuesto con `AnimatedVisibility` (slide vertical + fade).
- `MainScreen` usa `HorizontalPager` (`beyondViewportPageCount = 0`) sobre **8 pestañas** sin nombres técnicos:
  1. `All Songs`
  2. `Last`
  3. `Favorites`
  4. `Playlists` (subcategorías: *Playlists*, *Artistas*, *Álbumes*, más playlists inteligentes)
  5. `Recommendations` → `RecommendationsScreen`
  6. `Stats` → `StatsScreen`
  7. `Analyze` → `VectorScreen`
  8. `About` → `AboutScreen`
- Las subvistas (*Search*, *Artista*, *Álbum*, *Playlist*, *Smart Playlist*) se muestran como overlay (`AnimatedVisibility`) sobre el `HorizontalPager` con `userScrollEnabled = !isInSubView`, conservando la posición de scroll de cada pestaña al volver atrás.
- `RecommendationsScreen` y `VectorScreen` reciben `isSettledOnTab = pagerState.settledPage == page` para **no** disparar cálculos ni llamadas HTTP `/health` al deslizar rápido por encima de ellas.

---

## 4. Persistencia de Datos

### 4.1 Base de datos Room (`lume.db`, versión 5)
Definida en `AppDatabase.kt`:
- `tracks` (`TrackEntity`): `uri` (PK), `title`, `artist`, `album`, `genre`, `durationMs`, `year`, `composer`, `isFavorite`, `songId` (agregado en `MIGRATION_4_5`).
- `folders` (`FolderEntity`): URIs SAF persistibles (`takePersistableUriPermission`).
- `playlists` (`PlaylistEntity`) y `playlist_tracks` (`PlaylistTrackEntity`).
- `lyrics` (`LyricsEntity`): `songId` (PK), `plainLyrics`, `syncedLyrics` (LRC), `instrumental`.
- `track_embeddings` (`EmbeddingEntity`): `songId` (PK), `embedding` (`ByteArray` de 384 `float32` little-endian = 1536 bytes).

### 4.2 `SharedPreferences`
| Archivo | Claves principales | Uso |
|---|---|---|
| `lume_playback_prefs` | `last_track_uri`, `last_track_position`, `infinite_radio_enabled`, `crossfade_seconds`, `repeat_mode`, `shuffle_enabled`, `audio_gain_db` | Restaurar estado y preferencias del reproductor tras reinicios |
| `lume_stats_prefs` | `total_listening_time_ms`, `song_listening_times`, `song_listening_times_weekly`, `current_week_key`, `song_listening_times_monthly`, `current_month_key`, `hour_listening_times`, `song_play_counts` | Estadísticas y cálculo de recomendaciones personalizadas. Se persiste en bloques cada 5s en `Dispatchers.IO` (`flushPendingListeningStats` / `flushListeningStatsNow`) |
| `lume_update_prefs` | `last_update_check_time_ms` | Cooldown persistente de **10 minutos** para chequeos automáticos de actualización |

### 4.3 Esquema de `songId` (`SongIdGenerator`)
- Normaliza artista y título (minúsculas, NFD sin diacríticos, sin puntuación) → `SHA-256("artista|titulo")` truncado a **16 caracteres hex**.
- Colisiones (remixes, versiones en vivo) se resuelven con sal por álbum o `"gema_N"` (`assignUniqueSongIds`).
- **Regla:** preservar siempre el `songId` persistido en BD al enriquecer metadatos (`loadFullMetadata`), y usar `VectorSearchManager.getCandidateIdsForTrack(track)` al cruzar con JSONs externos (vectores o letras).

---

## 5. Reglas e Invariantes Críticas (NO ROMPER)

### 5.1 Audio, Gapless y Radio Infinita (`PlaybackService.kt`, `MainActivity.kt`)
1. **Motor de audio en `PlaybackService`:**
   - `DefaultRenderersFactory` con `.setEnableAudioFloatOutput(true)` (salida PCM 32-bit float para alta resolución) y `.setEnableAudioTrackPlaybackParams(true)`.
   - `ExoPlayer.Builder` con `.setWakeMode(C.WAKE_MODE_LOCAL)` (evita cortes con pantalla apagada), `.setAudioAttributes(attrs, true)` y `.setHandleAudioBecomingNoisy(true)`.
   - `LoudnessEnhancer` **desactivado por defecto (`0 dB`)** para no comprimir/clipear música moderna; configurable de `0` a `+6 dB` (`audio_gain_db`) y siempre liberado en `onDestroy()`.
2. **Invariante de cola interna de `ExoPlayer`:**
   - Para evitar desincronización entre la UI (`playbackQueue`) y el audio real de `ExoPlayer`, **cualquier** cambio de cola o modo (`toggleInfiniteRadio`, `toggleShuffle`, `toggleRepeatMode`, `setCrossfadeDuration`, `setSleepTimer(0)`, `onMediaItemTransition`) debe limpiar ítems precargados obsoletos mediante `clearPreloadedGaplessTracks()` antes de precargar la siguiente pista con `prepareNextGaplessTrack()`.
3. **Seguridad concurrente en Radio Infinita:**
   - `preFetchRadioTrack()` y `startSongRadio()` usan tokens monotónicos (`radioFetchGeneration`, `radioSessionGeneration`), snapshots inmutables en el hilo principal antes de pasar a `Dispatchers.IO`, y `withContext(Dispatchers.Main + NonCancellable)` en `finally`. No mutar `SnapshotStateList` desde `Dispatchers.IO`.
4. **Recuperación ante errores y reinicio del servicio:**
   - `playerListener.onPlayerError` registra el error en Logcat (`PlayerViewModel`), guarda `resumePos` y reintenta automáticamente hasta 2 veces desde ese milisegundo.
   - Si `PlaybackService` se recrea (`player.currentMediaItem == null`), `initPlayer()` **no** debe sobrescribir `currentPosition` con `0L`, y `togglePlay()` reanuda desde la última posición guardada.

### 5.2 IDs de Notificaciones (Colisiones prohibidas)
| ID | Propietario | Canal |
|---|---|---|
| `1001` | **Media3 `DefaultMediaNotificationProvider`** (`PlaybackService`) | `default_channel_id` |
| `2001` | **`UpdateManager`** (actualizaciones OTA) | `lume_updates_channel_v2` (`IMPORTANCE_HIGH`) |
| `4107` | **`FingerprintExportService`** (`dataSync`) | `fp_export` (`IMPORTANCE_LOW`) |

- **Regla:** Nunca reutilizar el ID `1001` fuera de Media3. Si alguna vez necesitas subir la importancia de un `NotificationChannel` en Android 8+, crea un nuevo `channelId` y elimina el anterior (los canales son inmutables una vez creados).

### 5.3 Actualizaciones OTA (`UpdateManager.kt`, `AboutScreen.kt`, `MainActivity.kt`)
- Chequeo automático en `MainActivity.onStart()` con cooldown persistente de **10 minutos** (`lume_update_prefs`) para no disparar el rate-limit (`HTTP 429`) de nginx.
- `downloadApk()` debe enviar siempre `Accept-Encoding: identity` (evita que nginx aplique gzip/chunked a los `.apk` y conserva `Content-Length`) y `Connection: close`, descargar a `.apk.tmp`, verificar `receivedBytes == totalBytes` y reintentar hasta 3 veces solo en errores de red/`5xx` (**nunca** reintentar `4xx`/`429`).
- `AboutScreen` cachea `pendingUpdateInfo` para que reintentar una descarga fallida no gaste otra llamada a `/version/lume`.

### 5.4 Vectores, Recomendaciones y Letras
- **No modificar `VectorSearchManager.findSimilarTracks()`** salvo corrección estricta: alimenta Radio Infinita y "Similares" en `PlayerScreen`.
- Las recomendaciones personalizadas usan `generatePersonalizedRecommendations()` (enfoque **multi-semilla** ponderado por tiempo de escucha + reproducciones + favoritas, con modos `FOR_YOU`, `DISCOVER` y `THIS_WEEK`).
- `RecommendationsScreen` recalcula al entrar/tocar la pestaña, cambiar filtro o pulsar actualizar — **NO** agregar recálculo al minimizar `PlayerScreen` ni en `ON_RESUME`.
- En `VectorScreen` (**Analyze**):
  - Si `isApiOnline != true`, todos los controles de vectorización por API deben permanecer bloqueados; el usuario puede reintentar tocando la píldora de estado o usar importación JSON local.
  - Tanto la API (`ApiSendScope.SELECTED_SONGS`) como el JSON local (`allowedSongIds`) soportan selección manual de canciones.
- En `StatsScreen` (Importación de Letras): soporta *Fusionar*, *Elegir canciones a reemplazar* (`replaceSelectedLyrics`) y *Reemplazar todo*.

### 5.5 Memoria y Rendimiento (`CoverCache.kt`, `LumeApplication.kt`, `PlayerScreen.kt`)
- `CoverCache` mantiene un `LruCache` con tope de `24 MB` (`RGB_565`), `Semaphore(3)` para acotar `MediaMetadataRetriever` nativos (siempre liberado en `finally`), `noCoverCache` y caché de miniaturas en disco (`cacheDir/covers`, máx. 600 archivos).
- Usar siempre `240x240` en `CoverCache.loadCover()` para compartir caché entre `TrackCover` y `PlayerScreen`.
- `LumeApplication.onTrimMemory()` vacía `CoverCache` al pasar a segundo plano (`TRIM_MEMORY_UI_HIDDEN`) y libera `VectorSearchManager.vectorCache` cuando no hay Radio Infinita sonando activamente.
- En `PlayerScreen`, `similarTracks` se carga de forma diferida **solo** cuando `showSimilarSongs == true`.

### 5.6 UI, Gestos y Splash Screen
- **Paleta oficial (tema oscuro):**
  - Fondo: `#141113`
  - Tarjetas: `#221A1E` / elevadas `#2C2227`
  - Acento coral: `#E27D60`
  - Texto primario: `#FBF8F5` / secundario `#CCDDD2C8`
- **Iconos:** el proyecto usa `androidx.compose.material:material-icons-core` + drawables XML propios en `res/drawable/`. No importar íconos de `material-icons-extended`.
- **Idioma y UX:** textos de UI en español natural sin jerga técnica en pantallas de usuario final (los nombres de los chips principales permanecen en inglés corto: `All Songs`, `Last`, `Favorites`, `Playlists`, `Recommendations`, `Stats`, `Analyze`, `About`).
- **Gestos en `PlayerScreen`:** bloqueo de eje (`lockedAxis`) tras `16.dp` de arrastre para que bajar y volver a subir el reproductor nunca dispare cambio de pista, y exclusión de swipe horizontal en el 18% superior de la pantalla.
- **Splash Screen:** `splash_logo.xml` es un `layer-list` de `288dp × 288dp` con `@drawable/icon` centrado en `148dp × 144dp`. Tanto `values/themes.xml` como `values-night/themes.xml` deben definir `android:windowSplashScreenBackground` y `android:windowSplashScreenAnimatedIcon` (`tools:targetApi="31"`).

---

## 6. Cómo Trabajar y Verificar Cambios

### Comandos útiles
```bash
# Compilar código Kotlin (verificación rápida estándar)
./gradlew :app:compileDebugKotlin

# Validar recursos XML + Manifest + Kotlin (cuando se tocan res/ o AndroidManifest.xml)
./gradlew :app:processDebugResources :app:processDebugManifest :app:compileDebugKotlin

# Generar APK debug
./gradlew :app:assembleDebug

# Ejecutar tests unitarios
./gradlew :app:testDebugUnitTest
```

### Checklist rápido para LLMs antes de editar
1. **No subir `versionCode` ni `versionName`** en `app/build.gradle.kts` salvo que el usuario lo pida explícitamente.
2. **Mantener las reglas ProGuard** en `app/proguard-rules.pro` si se añade un nuevo `Service`, `Application`, `Receiver` o clase referenciada por reflexión/Manifest (`isMinifyEnabled = true` en release).
3. **Respetar el hilo principal:** Room, `MediaMetadataRetriever`, red, `JSONObject` pesados y decodificación de bitmaps siempre en `Dispatchers.IO` o `Dispatchers.Default`; estado de Compose solo en `Dispatchers.Main`.
4. **Verificar siempre con Gradle** (`./gradlew :app:compileDebugKotlin` como mínimo) después de cada cambio y confirmar cero errores de compilación.
