package com.example.data.usb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object UsbDiagnosticLogger {
    private const val MAX_LINES = 200
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun log(tag: String, message: String) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        val line = "[$ts][$tag] $message"
        synchronized(lock) {
            val next = (_logs.value + line).takeLast(MAX_LINES)
            _logs.value = next
        }
    }

    fun clear() {
        synchronized(lock) {
            _logs.value = emptyList()
        }
    }

    @Suppress("DEPRECATION")
    fun dumpSystemSnapshot(context: Context, storageMonitor: UsbStorageMonitor) {
        log("SYS", "${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")

        val isManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            false
        }
        val readMediaVideo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        } else {
            false
        }
        val readExt = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        val hasAllFilesUi = storageMonitor.hasAllFilesSettingsActivity()
        log("PERM", "allFiles=$isManager, mediaVideo=$readMediaVideo, readExt=$readExt, allFilesUI=$hasAllFilesUi")

        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes = runCatching { sm?.storageVolumes.orEmpty() }.getOrDefault(emptyList())
        val removable = volumes.filter { it.isRemovable }
        log("VOL", "total=${volumes.size}, removable=${removable.size}")
        removable.forEachIndexed { idx, vol ->
            val desc = runCatching { vol.getDescription(context) }.getOrNull().orEmpty()
            val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { vol.directory }.getOrNull()
            } else {
                runCatching {
                    val m = vol.javaClass.getMethod("getPath")
                    (m.invoke(vol) as? String)?.let { File(it) }
                }.getOrNull()
            }
            val exists = dir?.exists() == true
            val canRead = dir?.canRead() == true
            val children = runCatching { dir?.listFiles() }.getOrNull()
            val sample = children?.take(3)?.joinToString(",") { it.name }.orEmpty()
            log("VOL[$idx]", "desc=$desc uuid=${vol.uuid} state=${vol.state} dir=${dir?.absolutePath} exists=$exists read=$canRead files=${children?.size} [$sample]")
        }

        val mountLines = runCatching {
            File("/proc/mounts").readLines()
                .filter { line ->
                    !line.contains("emulated") && (
                        line.contains("/storage/") ||
                            line.contains("/mnt/media_rw") ||
                            line.contains("/mnt/usb") ||
                            line.contains("vfat") ||
                            line.contains("exfat") ||
                            line.contains("ntfs")
                        )
                }
                .take(15)
        }.getOrDefault(emptyList())
        if (mountLines.isEmpty()) {
            log("MOUNT", "no matching USB mount lines in /proc/mounts")
        } else {
            mountLines.forEach { line -> log("MOUNT", line) }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val volNames = runCatching { MediaStore.getExternalVolumeNames(context) }
                .onFailure { log("MS_VOL", "getExternalVolumeNames error: ${it.message}") }
                .getOrDefault(emptySet())
            log("MS_VOL", "volumes=${volNames.joinToString(", ")}")
            val nonPrimary = volNames.filter {
                !it.equals(MediaStore.VOLUME_EXTERNAL_PRIMARY, ignoreCase = true) &&
                    !it.equals(MediaStore.VOLUME_EXTERNAL, ignoreCase = true)
            }
            for (v in nonPrimary) {
                probeMediaStoreUri(context, "vid:$v", MediaStore.Video.Media.getContentUri(v))
                probeMediaStoreUri(context, "file:$v", MediaStore.Files.getContentUri(v))
            }
        }
        probeMediaStoreUri(context, "vid:external", MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        probeMediaStoreUri(context, "file:external", MediaStore.Files.getContentUri("external"))
    }

    private fun probeMediaStoreUri(context: Context, label: String, uri: android.net.Uri) {
        val cols = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        runCatching {
            context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                val count = c.count
                val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val firstInfo = if (c.moveToFirst()) {
                    val n = if (nameIdx >= 0) c.getString(nameIdx) else ""
                    val d = if (dataIdx >= 0) c.getString(dataIdx) else ""
                    "first=$n ($d)"
                } else {
                    "empty"
                }
                log("MS[$label]", "rows=$count $firstInfo")
            } ?: log("MS[$label]", "cursor=null")
        }.onFailure { err ->
            log("MS[$label]", "query error: ${err.javaClass.simpleName}: ${err.message}")
        }
    }
}
