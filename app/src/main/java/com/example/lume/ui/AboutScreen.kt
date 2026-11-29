package com.example.lume.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.lume.R
import com.example.lume.util.UpdateManager
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun AboutScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isChecking by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    val animatedProgress by animateFloatAsState(targetValue = downloadProgress, label = "progress_anim")
    val appVersion = remember { UpdateManager.getAppVersionName(context) }
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }

    val primaryColor = Color(0xFFE27D60)
    val bg = Color(0xFF141113)
    val cardBg = Color(0xFF221C1F)
    val textPrimary = Color(0xFFFBF8F5)
    val textSub = Color(0xCCDDD2C8)

    fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "No se pudo abrir el enlace", Toast.LENGTH_SHORT).show()
        }
    }

    fun checkForUpdates() {
        if (isChecking || isDownloading) return
        isChecking = true
        scope.launch {
            val checkResult = UpdateManager.checkUpdate(context)
            checkResult.onSuccess { updateInfo ->
                if (updateInfo != null) {
                    Toast.makeText(context, "Nueva versión ${updateInfo.remoteVersion} encontrada. Descargando...", Toast.LENGTH_SHORT).show()
                    isDownloading = true
                    downloadProgress = 0f
                    val dlResult = UpdateManager.downloadApk(
                        context = context,
                        fileId = updateInfo.fileId,
                        fileName = updateInfo.fileName,
                        onProgress = { p -> downloadProgress = p }
                    )
                    dlResult.onSuccess { apkFile ->
                        Toast.makeText(context, "Descarga completada. Iniciando instalación...", Toast.LENGTH_SHORT).show()
                        UpdateManager.installApk(context, apkFile)
                    }.onFailure { err ->
                        Toast.makeText(context, "Error al descargar actualización: ${err.message}", Toast.LENGTH_LONG).show()
                    }
                    isDownloading = false
                } else {
                    Toast.makeText(context, "Ya tienes la última versión instalada ($appVersion)", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                Toast.makeText(context, "Error al comprobar actualizaciones: ${err.message}", Toast.LENGTH_SHORT).show()
            }
            isChecking = false
        }
    }

    Scaffold(
        containerColor = bg,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Atrás",
                        tint = textPrimary
                    )
                }
                Text(
                    text = "Acerca de Lume",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    ) { paddingValues ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            val horizontalPadding = if (maxWidth > 800.dp) (maxWidth - 800.dp) / 2 else 20.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalPadding)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(primaryColor, primaryColor.copy(alpha = 0.55f))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_play),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(46.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "Lume Music",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = textPrimary
                )

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = primaryColor.copy(alpha = 0.20f),
                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.50f))
                ) {
                    Text(
                        text = "Versión $appVersion",
                        color = primaryColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "Lume es un reproductor de música moderno, minimalista y de código abierto desarrollado para Android. Ofrece reproducción sin pausas (gapless), crossfade suave, letras sincronizadas, radio infinita inteligente con búsqueda vectorial e indexación local de alta fidelidad.",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = textSub,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(24.dp))

                AboutSectionCard(
                    title = "Información de la App",
                    cardBg = cardBg,
                    textPrimary = textPrimary
                ) {
                    AboutInfoRow(
                        icon = Icons.Default.Info,
                        title = "Versión actual",
                        value = appVersion,
                        textPrimary = textPrimary,
                        textSub = textSub
                    )
                    AboutInfoRow(
                        icon = Icons.Default.Info,
                        title = "Motor y Framework",
                        value = "Jetpack Compose + Media3",
                        textPrimary = textPrimary,
                        textSub = textSub
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                AboutSectionCard(
                    title = "Desarrollador y Repositorios",
                    cardBg = cardBg,
                    textPrimary = textPrimary
                ) {
                    AboutInfoRow(
                        icon = Icons.Default.Person,
                        title = "Creado por",
                        value = "Moisés Santos",
                        textPrimary = textPrimary,
                        textSub = textSub
                    )
                    AboutInfoRow(
                        icon = Icons.Default.Info,
                        title = "Contacto",
                        value = "moisessantoshdz45@gmail.com",
                        textPrimary = textPrimary,
                        textSub = textSub,
                        onClick = { openUrl("mailto:moisessantoshdz45@gmail.com") }
                    )
                    AboutInfoRow(
                        icon = Icons.Default.Info,
                        title = "Sitio Web y Portafolio",
                        value = "https://portafolio.mmabitec.uk",
                        textPrimary = textPrimary,
                        textSub = textSub,
                        onClick = { openUrl("https://portafolio.mmabitec.uk") }
                    )
                    AboutInfoRow(
                        icon = Icons.Default.Info,
                        title = "Repositorio del Proyecto",
                        value = "github.com/Moisessantos45/lume",
                        textPrimary = textPrimary,
                        textSub = textSub,
                        onClick = { openUrl("https://github.com/Moisessantos45/lume") }
                    )
                    AboutInfoRow(
                        icon = Icons.Default.Info,
                        title = "Perfil de GitHub",
                        value = "github.com/Moisessantos45",
                        textPrimary = textPrimary,
                        textSub = textSub,
                        onClick = { openUrl("https://github.com/Moisessantos45") }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                AboutSectionCard(
                    title = "Legal y Licencia",
                    cardBg = cardBg,
                    textPrimary = textPrimary
                ) {
                    AboutInfoRow(
                        icon = Icons.Default.Info,
                        title = "Licencia",
                        value = "MIT License (Ver repositorio)",
                        textPrimary = textPrimary,
                        textSub = textSub,
                        onClick = { openUrl("https://github.com/Moisessantos45/lume/blob/main/LICENSE") }
                    )
                    AboutInfoRow(
                        icon = Icons.Default.Info,
                        title = "Política de Privacidad",
                        value = "Tus archivos y música nunca salen de tu dispositivo",
                        textPrimary = textPrimary,
                        textSub = textSub
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = primaryColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clickable(enabled = !isChecking && !isDownloading) {
                            checkForUpdates()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        if (isChecking) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                                Text("Comprobando versión...", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        } else if (isDownloading) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    progress = { animatedProgress },
                                    color = Color.Black,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Descargando... ${(downloadProgress * 100).toInt()}%",
                                    color = Color.Black,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_skip_next),
                                    contentDescription = null,
                                    tint = Color.Black,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Buscar Actualizaciones",
                                    color = Color.Black,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))

                Text(
                    text = "© $currentYear Lume. Todos los derechos reservados.",
                    fontSize = 12.sp,
                    color = textSub.copy(alpha = 0.6f)
                )

                Spacer(modifier = Modifier.height(36.dp))
            }
        }
    }
}

@Composable
private fun AboutSectionCard(
    title: String,
    cardBg: Color,
    textPrimary: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = textPrimary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = cardBg,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}

@Composable
private fun AboutInfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    textPrimary: Color,
    textSub: Color,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = textPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                fontSize = 12.sp,
                color = if (onClick != null) Color(0xFFE27D60) else textSub
            )
        }
    }
}
