# 🎵 Lume

<div align="center">
  <img src="lume.png" alt="Lume Logo" width="140" style="border-radius: 28px;" />
  <p><strong>Reproductor de música moderno, elegante e inteligente para Android</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android" />
    <img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Compose" />
    <img src="https://img.shields.io/badge/Media3-ExoPlayer-FF6F00?style=for-the-badge" alt="Media3" />
    <img src="https://img.shields.io/badge/Room-Database-2E7D32?style=for-the-badge&logo=sqlite&logoColor=white" alt="Room" />
  </p>
</div>

---

## 🌟 Descripción General

**Lume** es un reproductor de música local para Android diseñado desde cero con **Jetpack Compose** y **AndroidX Media3**. Combina una estética minimalista y moderna con herramientas avanzadas como sincronización interactiva de letras (LRC), análisis estadístico de escucha y un motor de huellas acústicas (Audio Fingerprinting) basado en FFT.

---

## ✨ Características Principales

### 🎨 Diseño y Experiencia de Usuario
- **Tema Dinámico Adaptativo:** Los colores de fondo y acento se extraen dinámicamente de la carátula de cada canción mediante algoritmos de paleta de color y gradientes animados.
- **Diseño Moderno:**
  - **Modo Vertical:** Carátula cuadrada con esquinas pronunciadas o vista alternativa en forma de silueta orgánica (blob).
  - **Modo Horizontal (Landscape):** Relación de aspecto panorámica 16:9 con controles optimizados para uso en coche o sobre mesa.
- **Microinteracciones y Gestos:** Desliza hacia abajo para minimizar el reproductor; desliza horizontalmente de izquierda a derecha para alternar de canción de forma precisa evitando saltos accidentales por gestos verticales.
- **Navegación Limpia y Minimalista:** Pestañas superiores esenciales (`All Songs`, `Last`, `Favorites`, `Playlists`, `Recomendaciones`, `Stats`, `Audio`), integrando vistas de Artistas y Álbumes de manera organizada dentro de `Playlists`.
- **MiniPlayer con Glassmorphism:** Barra flotante minimalista con indicador de reproducción y controles rápidos.

### 🎶 Reproducción y Sonido
- **Motor Media3 ExoPlayer:** Reproducción local de baja latencia con soporte para formatos FLAC, MP3, AAC, OGG, WAV, M4A, etc.
- **Servicio en Segundo Plano:** `PlaybackService` con integración completa de `MediaSession`, controles de notificación y bloqueo de pantalla.
- **Smart Shuffle (Aleatorio Inteligente):** Reproducción aleatoria inteligente que pondera tus canciones favoritas y frecuencias de escucha sin repetir canciones seguidas.
- **Radio Infinita (Autoplay por Vectores):** Continuación automática de la reproducción al finalizar la cola, agregando dinámicamente temas afines calculados en segundo plano sin cortes.
- **Temporizador de Apagado (Sleep Timer):** Apagado automático configurable (15, 30, 45, 60 minutos o al finalizar la canción actual) con atenuación progresiva (*fade-out* suave en los últimos 15 segundos) para conciliar el sueño sin cortes bruscos.
- **Crossfade y Reproducción Gapless:** Transición continua sin silencios (*Gapless Playback puro*) mediante pre-buffering en ExoPlayer o fundido cruzado regulable (2s, 4s, 6s, 8s, 12s) con curvas de atenuación suave para cambios acústicos fluidos entre pistas, gestionable cómodamente desde el panel de opciones de reproducción.
- **Selector de Velocidad Integrado:** Ajusta el tempo de reproducción desde `0.5x` hasta `2.0x` dentro del modal de opciones para mantener la interfaz principal limpia y espaciosa.

### 📜 Letras Sincronizadas e Interactivas (LRC)
- **Sincronización en Tiempo Real:** Detección precisa de la línea activa con escala, opacidad y resalte de acento.
- **Salto Táctil (Seek on Click):** Toca cualquier verso para mover la reproducción a ese segundo exacto.
- **Desplazamiento Automático Suave:** Centrado automático continuo de la letra en pantalla.
- **Mini Overlay de Letras:** Indicador flotante del verso actual sobre la carátula del álbum en la vista principal.

### 📂 Playlists Inteligentes y Dinámicas
- **💎 Joyas Olvidadas:** Algoritmo dinámico que identifica pistas con baja rotación o cero reproducciones para redescubrir tesoros ocultos de tu colección.
- **🔥 Más Escuchadas (Top Hits):** Colección automática de tus canciones con mayor frecuencia y tiempo de reproducción acumulado.
- **⏳ Por Épocas (Décadas):** Clasificación automática por períodos musicales (*80s/90s*, *2000s*, *2010s*, *2020+*) basada en metadatos ID3 de año.
- **🆕 Recién Añadidas:** Acceso instantáneo a las últimas canciones importadas a la biblioteca.

### ✨ Sugerencias Inteligentes y Búsqueda Vectorial (v5.0+)
- **Vectorización en la Nube con API:** Integración directa con el servicio de vectorización [LumeVec](https://github.com/Moisessantos45/LumeVec) para generar y sincronizar embeddings sin requerir procesos locales manuales.
- **Embeddings Multilingües:** Basado en SentenceTransformers (`paraphrase-multilingual-MiniLM-L12-v2`, 384 dimensiones) para capturar afinidad semántica y de metadatos.
- **Cálculo Instantáneo (<5 ms):** Comparación por similitud coseno en memoria de vectores normalizados L2 directamente en el dispositivo.
- **Motor de Re-ranking y Anti-Bucle:**
  - **Exclusión Directa y Decaimiento Exponencial:** Evita bucles repetitivos al excluir automáticamente las últimas canciones reproducidas en la sesión y atenuar de forma exponencial pistas anteriores.
  - **Límite por Artista (Artist Capping):** Máximo 3 canciones por artista para evitar monopolios y forzar variedad musical en las sugerencias.
  - **Puentes Semánticos (Zona 62%–82%):** Inyección de canciones afines pero con variedad instrumental/sonora para permitir salir de géneros pequeños o clusters cerrados de forma natural.
- **Cero Consumo de Audio en Red:** Toda la vectorización opera sobre metadatos enriquecidos (~600 KB de tráfico para 2,500 canciones), garantizando privacidad, rapidez y cero consumo excesivo de batería.
- **Identificadores Únicos con Sal ("Gema"):** Manejo avanzado de duplicados y versiones alternativas (remixes, vivo, reediciones) garantizando `songId` único persistido en SQLite (Schema v5).
- *Documentación detallada en:* [docs/SUGERENCIAS_INTELIGENTES_VECTORES.md](docs/SUGERENCIAS_INTELIGENTES_VECTORES.md).

### 🔤 Navegación Rápida A-Z (Alphabet Fast Scroller)
- Tira alfabética lateral (`A-Z + #`) con respuesta háptica integrada.
- Detección precisa según el orden por artista y burbuja flotante indicadora para saltar instantáneamente en colecciones grandes.

### 📊 Panel de Estadísticas (`StatsScreen`)
- **Tiempo Total de Escucha:** Conteo en tiempo real acumulado de tus horas y minutos de música.
- **Género y Artista Favorito:** Métricas automáticas basadas en tu historial real de escucha.
- **Gráfica de Actividad por Hora:** Visualización de tus momentos del día con mayor actividad e identificación de tu hora pico.
- **Top 10 de Canciones y Artistas:** Filtros por período: *Semanal*, *Mensual* y *Historial Completo*.
- **Exportación e Importación:** Exporta tu biblioteca completa y estadísticas a JSON o importa archivos de letras sincronizadas con opciones de fusión o reemplazo.

### ℹ️ Acerca de y Actualizaciones OTA Integradas (`AboutScreen`)
- **Información del Proyecto y Desarrollador:** Enlaces al repositorio oficial de GitHub ([github.com/Moisessantos45/lume](https://github.com/Moisessantos45/lume)), perfil del creador Moisés Santos y términos de la licencia MIT.
- **Comprobador de Actualizaciones:** Verificación de versiones contra la API de distribución (`https://apps.mmabitec.uk/api/v3`), descarga de APKs con progreso en tiempo real y desencadenamiento automático del instalador del sistema mediante `FileProvider`.
- **Limpieza Automática:** Los instaladores APK temporales se purgan automáticamente para evitar acumulación de archivos innecesarios.

---

## 🛠️ Arquitectura y Tecnologías

Lume está estructurado siguiendo las directrices modernas de desarrollo en Android:

- **UI:** [Jetpack Compose](https://developer.android.com/jetpack/compose) con [Material 3](https://m3.material.io/).
- **Arquitectura:** MVVM (Model-View-ViewModel) con Kotlin Coroutines y `StateFlow`.
- **Reproducción:** [AndroidX Media3 ExoPlayer](https://developer.android.com/guide/topics/media/media3) + `MediaSessionService`.
- **Persistencia Local:** [Room Database](https://developer.android.com/training/data-storage/room) con SQLite para canciones, carpetas, listas de reproducción y letras sincronizadas.
- **Almacenamiento y Archivos:** Storage Access Framework (SAF) para escaneo y lectura sin requerir permisos invasivos de almacenamiento completo.
- **Procesamiento de Señales:** Transformada Rápida de Fourier (FFT) en Kotlin para extracción de huellas de audio.

```
com.example.lume/
├── data/                  # Entidades Room, DAOs y Repositorio de Datos
│   ├── AppDatabase.kt
│   ├── LyricsEntity.kt & LyricsDao.kt
│   ├── TrackEntity.kt & TrackDao.kt
│   └── MusicRepository.kt
├── services/              # Servicios de reproducción y tareas en segundo plano
│   ├── PlaybackService.kt
│   ├── SmartShuffleService.kt
│   └── FingerprintExportService.kt
├── ui/                    # Pantallas, componentes y tema Compose
│   ├── MainScreen.kt
│   ├── PlayerScreen.kt
│   ├── StatsScreen.kt
│   ├── AudioProcessorScreen.kt
│   ├── AlphabetFastScroller.kt
│   └── TrackCover.kt & TrackRow.kt
└── util/                  # Utilidades y procesamiento de audio
    ├── AudioFingerprinter.kt
    ├── SongIdGenerator.kt
    └── Debouncer.kt
```

---

## 📋 Requisitos de Sistema

| Requisito | Versión Mínima |
|-----------|----------------|
| **Sistema Operativo** | Android 8.1 Oreo (API 27+) |
| **Objetivo / Target SDK** | Android 16 (API 36) |
| **Java / JDK** | JDK 11 o superior |
| **Gradle** | 8.x |

---

## 🚀 Compilación e Instalación

Para compilar el proyecto localmente mediante el terminal:

1. **Clonar el repositorio:**
   ```bash
   git clone https://github.com/tu-usuario/lume.git
   cd lume
   ```

2. **Compilar el APK de depuración (Debug):**
   ```bash
   ./gradlew assembleDebug
   ```

3. **Instalar en un dispositivo o emulador conectado:**
   ```bash
   ./gradlew installDebug
   ```

---

## 📄 Licencia

Este proyecto se distribuye bajo los términos de la licencia detallada en el archivo [LICENSE](LICENSE).
