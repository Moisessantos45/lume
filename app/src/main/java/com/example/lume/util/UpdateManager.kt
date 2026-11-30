package com.example.lume.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val fileId: String,
    val fileName: String,
    val remoteVersion: String
)

object UpdateManager {
    private const val TAG = "UpdateManager"
    private const val API_BASE_URL = "https://apps.mmabitec.uk/api/v3"
    private const val LEGACY_UPDATE_CHANNEL_ID = "lume_updates_channel"
    private const val UPDATE_CHANNEL_ID = "lume_updates_channel_v2"
    private const val UPDATE_NOTIFICATION_ID = 2001

    fun cleanupPendingApks(context: Context) {
        try {
            val dir = context.getExternalFilesDir(null) ?: context.cacheDir
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".apk", ignoreCase = true)) {
                    file.delete()
                }
            }
            context.cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".apk", ignoreCase = true)) {
                    file.delete()
                }
            }
        } catch (_: Exception) {}
    }

    suspend fun checkUpdate(context: Context): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        try {
            val endpoint = "$API_BASE_URL/version/lume?platforms=android"
            val url = URL(endpoint)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 12000
            conn.readTimeout = 12000
            conn.setRequestProperty("Accept", "application/json")

            val responseCode = conn.responseCode
            val responseText = if (responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            }
            conn.disconnect()

            if (responseCode != 200) {
                return@withContext Result.failure(Exception("HTTP $responseCode: $responseText"))
            }

            val json = JSONObject(responseText)
            if (!json.has("data") || json.isNull("data")) {
                return@withContext Result.success(null)
            }

            val data = json.getJSONObject("data")
            val id = data.optString("id", "")
            val name = data.optString("name", "")
            val lastVersion = data.optString("lastVersion", "")
            val remoteVersion = if (lastVersion.isNotBlank()) lastVersion else extractVersionFromName(name)

            val currentVersion = getAppVersionName(context)
            if (remoteVersion.isNotBlank() && compareVersions(remoteVersion, currentVersion) > 0) {
                Result.success(AppUpdateInfo(fileId = id, fileName = name, remoteVersion = remoteVersion))
            } else {
                Result.success(null)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadApk(
        context: Context,
        fileId: String,
        fileName: String,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val downloadUrl = "$API_BASE_URL/download/$fileId"
            val url = URL(downloadUrl)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 20000
            conn.readTimeout = 30000

            if (conn.responseCode != 200) {
                conn.disconnect()
                return@withContext Result.failure(Exception("Error al descargar archivo: HTTP ${conn.responseCode}"))
            }

            val totalBytes = conn.contentLength.toLong()
            val dir = context.getExternalFilesDir(null) ?: context.cacheDir
            val cleanName = if (fileName.isNotBlank()) fileName else "lume-update.apk"
            val targetFile = File(dir, cleanName)

            conn.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(8 * 1024)
                    var read: Int
                    var receivedBytes = 0L
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        receivedBytes += read
                        if (totalBytes > 0) {
                            val progress = (receivedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
                            onProgress(progress)
                        }
                    }
                    output.flush()
                }
            }
            conn.disconnect()
            Result.success(targetFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun installApk(context: Context, apkFile: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    val settingsIntent = Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(settingsIntent)
                    return
                }
            }

            val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            } else {
                Uri.fromFile(apkFile)
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            val resolveInfo = context.packageManager.queryIntentActivities(intent, 0)
            if (resolveInfo.isNotEmpty()) {
                context.startActivity(intent)
            } else {
                val packageInstallerIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                }
                context.startActivity(packageInstallerIntent)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getAppVersionName(context: Context): String {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pInfo.versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    fun showUpdateNotification(context: Context, newVersion: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                Log.w(TAG, "POST_NOTIFICATIONS permission not granted; skipping update notification")
                return
            }
        }

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Log.w(TAG, "App notifications are disabled in system settings; skipping update notification")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (notificationManager.getNotificationChannel(LEGACY_UPDATE_CHANNEL_ID) != null) {
                notificationManager.deleteNotificationChannel(LEGACY_UPDATE_CHANNEL_ID)
            }
            val channel = android.app.NotificationChannel(
                UPDATE_CHANNEL_ID,
                "Actualizaciones",
                android.app.NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notificaciones de nuevas versiones de Lume"
                enableLights(true)
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val launchIntent = Intent(context, com.example.lume.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("navigate_to_tab", "About")
        }

        val pendingIntent = android.app.PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            launchIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            } else {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        val notification = androidx.core.app.NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Nueva versión de Lume ($newVersion)")
            .setContentText("Toca aquí para ver detalles y descargar la actualización.")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setCategory(androidx.core.app.NotificationCompat.CATEGORY_STATUS)
            .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(androidx.core.app.NotificationCompat.DEFAULT_ALL)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .build()

        try {
            notificationManager.notify(UPDATE_NOTIFICATION_ID, notification)
            Log.d(TAG, "Update notification posted for version $newVersion (id=$UPDATE_NOTIFICATION_ID)")
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException posting update notification", e)
        }
    }

    fun compareVersions(v1: String, v2: String): Int {
        val clean1 = v1.trim().removePrefix("v").removePrefix("V")
        val clean2 = v2.trim().removePrefix("v").removePrefix("V")
        val parts1 = clean1.split(".").mapNotNull { it.toIntOrNull() }
        val parts2 = clean2.split(".").mapNotNull { it.toIntOrNull() }

        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val num1 = parts1.getOrElse(i) { 0 }
            val num2 = parts2.getOrElse(i) { 0 }
            if (num1 != num2) {
                return num1.compareTo(num2)
            }
        }
        return 0
    }

    private fun extractVersionFromName(name: String): String {
        val regex = Regex("""\d+(\.\d+)+""")
        return regex.find(name)?.value ?: ""
    }
}
