package com.example.data.usb

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.data.model.UsbDriveInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

enum class UsbHotPlugEvent {
    USB_HARDWARE_ATTACHED,
    USB_HARDWARE_DETACHED,
    VOLUME_MOUNTED,
    VOLUME_UNMOUNTED,
}

/**
 * Monitors physically connected USB drives and removable storage volumes on Android TV using:
 * 1. Official StorageManager.StorageVolumeCallback (Android 11+ / API 30+)
 * 2. BroadcastReceiver for ACTION_MEDIA_MOUNTED / UNMOUNTED / EJECT / REMOVED / BAD_REMOVAL
 *    and UsbManager ACTION_USB_DEVICE_ATTACHED / DETACHED (all API levels)
 */
class UsbStorageMonitor(private val context: Context) {

    private val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val _drives = MutableStateFlow<List<UsbDriveInfo>>(emptyList())
    val drives: StateFlow<List<UsbDriveInfo>> = _drives.asStateFlow()

    private val _hasDirectPermission = MutableStateFlow(checkDirectUsbReadPermission())
    val hasDirectPermission: StateFlow<Boolean> = _hasDirectPermission.asStateFlow()

    private var isUsbReceiverRegistered = false
    private var isMediaReceiverRegistered = false
    private var volumeCallback: Any? = null
    private var onUsbEventCallback: ((UsbHotPlugEvent) -> Unit)? = null

    private fun handleSystemBroadcast(intent: Intent?) {
        val action = intent?.action ?: return
        refreshPermissionState()
        refreshConnectedDrives()
        val event = when (action) {
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> UsbHotPlugEvent.USB_HARDWARE_ATTACHED
            UsbManager.ACTION_USB_DEVICE_DETACHED -> UsbHotPlugEvent.USB_HARDWARE_DETACHED
            Intent.ACTION_MEDIA_MOUNTED -> UsbHotPlugEvent.VOLUME_MOUNTED
            Intent.ACTION_MEDIA_UNMOUNTED,
            Intent.ACTION_MEDIA_EJECT,
            Intent.ACTION_MEDIA_REMOVED,
            Intent.ACTION_MEDIA_BAD_REMOVAL,
            -> UsbHotPlugEvent.VOLUME_UNMOUNTED
            else -> UsbHotPlugEvent.VOLUME_MOUNTED
        }
        onUsbEventCallback?.invoke(event)
    }

    private val usbHardwareReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            handleSystemBroadcast(intent)
        }
    }

    private val mediaVolumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            handleSystemBroadcast(intent)
        }
    }

    fun startMonitoring(onUsbEvent: (UsbHotPlugEvent) -> Unit = {}) {
        onUsbEventCallback = onUsbEvent
        refreshPermissionState()
        refreshConnectedDrives()

        // 1. Register system BroadcastReceivers separately so one OEM restriction never blocks the other
        if (!isUsbReceiverRegistered) {
            val usbFilter = IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    context,
                    usbHardwareReceiver,
                    usbFilter,
                    ContextCompat.RECEIVER_EXPORTED,
                )
                isUsbReceiverRegistered = true
            }
        }

        if (!isMediaReceiverRegistered) {
            val mediaFilter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(Intent.ACTION_MEDIA_EJECT)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                addDataScheme("file")
            }
            runCatching {
                ContextCompat.registerReceiver(
                    context,
                    mediaVolumeReceiver,
                    mediaFilter,
                    ContextCompat.RECEIVER_EXPORTED,
                )
                isMediaReceiverRegistered = true
            }
        }

        // 2. Register official StorageVolumeCallback on Android 11+ (most reliable hot-plug API on Android TV)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && volumeCallback == null) {
            runCatching {
                val cb = object : StorageManager.StorageVolumeCallback() {
                    override fun onStateChanged(volume: StorageVolume) {
                        if (!volume.isRemovable) return
                        refreshPermissionState()
                        refreshConnectedDrives()
                        val event = if (
                            volume.state == Environment.MEDIA_MOUNTED ||
                            volume.state == Environment.MEDIA_MOUNTED_READ_ONLY
                        ) {
                            UsbHotPlugEvent.VOLUME_MOUNTED
                        } else {
                            UsbHotPlugEvent.VOLUME_UNMOUNTED
                        }
                        onUsbEventCallback?.invoke(event)
                    }
                }
                storageManager.registerStorageVolumeCallback(context.mainExecutor, cb)
                volumeCallback = cb
            }
        }
    }

    fun stopMonitoring() {
        onUsbEventCallback = null
        if (isUsbReceiverRegistered) {
            runCatching { context.unregisterReceiver(usbHardwareReceiver) }
            isUsbReceiverRegistered = false
        }
        if (isMediaReceiverRegistered) {
            runCatching { context.unregisterReceiver(mediaVolumeReceiver) }
            isMediaReceiverRegistered = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cb = volumeCallback as? StorageManager.StorageVolumeCallback
            if (cb != null) {
                runCatching { storageManager.unregisterStorageVolumeCallback(cb) }
                volumeCallback = null
            }
        }
    }

    fun hasMediaReadFallbackPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VIDEO,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun checkDirectUsbReadPermission(): Boolean {
        if (UsbRawHostManager.hasAnyPermittedDevice(context)) return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager() || hasMediaReadFallbackPermission()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun refreshPermissionState(): Boolean {
        val granted = checkDirectUsbReadPermission()
        _hasDirectPermission.value = granted
        return granted
    }

    fun createAllFilesPermissionIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
        } else {
            createAppDetailsSettingsIntent()
        }
    }

    fun createFallbackAllFilesSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        } else {
            createAppDetailsSettingsIntent()
        }
    }

    fun createAppDetailsSettingsIntent(): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }

    /**
     * Checks whether the TV ROM provides a system "All files access" settings activity (Android 11+).
     * Some stripped-down Android TV / Google TV ROMs omit this screen and rely on SAF fallback.
     */
    fun hasAllFilesSettingsActivity(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true
        val pm = context.packageManager
        val primary = createAllFilesPermissionIntent()
        if (primary.resolveActivity(pm) != null) return true
        val fallback = createFallbackAllFilesSettingsIntent()
        return fallback.resolveActivity(pm) != null
    }

    /**
     * Returns the best resolvable permission Settings Intent for the current Android version & TV ROM.
     */
    fun resolveBestPermissionSettingsIntent(): Intent? {
        val pm = context.packageManager
        val candidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            listOf(
                createAllFilesPermissionIntent(),
                createFallbackAllFilesSettingsIntent(),
                createAppDetailsSettingsIntent(),
            )
        } else {
            listOf(createAppDetailsSettingsIntent())
        }
        return candidates.firstOrNull { it.resolveActivity(pm) != null }
    }

    fun refreshConnectedDrives(): List<UsbDriveInfo> {
        val detected = mutableListOf<UsbDriveInfo>()
        if (UsbRawHostManager.hasActivePartitions()) {
            detected += UsbRawHostManager.getActiveDriveInfos()
        }
        val seenPaths = mutableSetOf<String>()
        val volumes: List<StorageVolume> = runCatching { storageManager.storageVolumes }.getOrDefault(emptyList())

        volumes.filter { it.isRemovable }.forEachIndexed { index, volume ->
            val label = runCatching { volume.getDescription(context) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: "外接 U 盘 ${index + 1}"
            val uuid = volume.uuid
            val state = volume.state
            val isMounted = state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY
            val dir = resolveVolumeDirectory(volume)
            val canonical = dir?.let { runCatching { it.canonicalPath }.getOrNull() }
            if (canonical != null) seenPaths += canonical
            val canRead = dir != null && isDirectoryReadable(dir)

            detected += UsbDriveInfo(
                id = uuid ?: canonical ?: "removable_$index",
                label = label,
                uuid = uuid,
                state = state,
                isMounted = isMounted,
                isRemovable = true,
                directoryPath = dir?.absolutePath,
                canDirectRead = canRead,
            )
        }

        val probeParentDirs = listOf(
            File("/storage"),
            File("/storage/external_storage"),
            File("/mnt/usb"),
            File("/mnt/usbhost"),
            File("/mnt/udisk"),
            File("/mnt/usb_storage"),
            File("/mnt/usb_disk"),
            File("/mnt/media_rw"),
            File("/mnt/external_sd"),
            File("/mnt/sdcard/usbStorage"),
            File("/storage/usbotg"),
        )
        val excludedNames = setOf("emulated", "self", "enc_emulated", "sdcard0", "knox-emulated")

        for (parent in probeParentDirs) {
            if (!parent.exists() || !parent.isDirectory) continue
            val children = runCatching { parent.listFiles() }.getOrNull().orEmpty()
            for (child in children) {
                if (!child.isDirectory) continue
                if (child.name.lowercase() in excludedNames) continue
                val canonical = runCatching { child.canonicalPath }.getOrNull() ?: continue
                if (canonical in seenPaths) continue
                if (!isDirectoryReadable(child)) continue

                seenPaths += canonical
                detected += UsbDriveInfo(
                    id = "mount_${child.name}",
                    label = "U 盘 (${child.name})",
                    uuid = child.name,
                    state = Environment.MEDIA_MOUNTED,
                    isMounted = true,
                    isRemovable = true,
                    directoryPath = child.absolutePath,
                    canDirectRead = true,
                )
            }
        }

        if (detected.isEmpty()) {
            val usbDevices = runCatching { usbManager?.deviceList?.values.orEmpty() }.getOrDefault(emptyList())
            usbDevices
                .filter { device ->
                    device.deviceClass == 8 || (0 until device.interfaceCount).any {
                        device.getInterface(it).interfaceClass == 8
                    }
                }
                .forEach { device ->
                    val name = device.productName?.takeIf { it.isNotBlank() }
                        ?: device.manufacturerName?.takeIf { it.isNotBlank() }
                        ?: "USB 大容量存储设备"
                    detected += UsbDriveInfo(
                        id = "usb_${device.deviceId}",
                        label = name,
                        uuid = null,
                        state = Environment.MEDIA_MOUNTED,
                        isMounted = true,
                        isRemovable = true,
                        directoryPath = null,
                        canDirectRead = false,
                    )
                }
        }

        val filtered = if (detected.size > 1) {
            val nonEfi = detected.filterNot { isEfiBootPartition(it.label, it.directoryPath?.let(::File)) }
            nonEfi.ifEmpty { detected }
        } else {
            detected
        }

        _drives.value = filtered
        return filtered
    }

    private fun isEfiBootPartition(label: String, dir: File?): Boolean {
        val trimmed = label.trim()
        if (trimmed.equals("EFI", ignoreCase = true) || trimmed.equals("ESP", ignoreCase = true)) {
            return true
        }
        if (dir != null) {
            val total = runCatching { dir.totalSpace }.getOrDefault(0L)
            if (total in 1L..(512L * 1024L * 1024L) &&
                runCatching { File(dir, "EFI").isDirectory }.getOrDefault(false)
            ) {
                return true
            }
        }
        return false
    }

    private fun resolveVolumeDirectory(volume: StorageVolume): File? {
        // Android 11+ (API 30+): official public StorageVolume.getDirectory()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { volume.directory }.getOrNull()?.let { return it }
        } else {
            // Android 7.0–10 (API 24–29): resolve real TV box mount path via StorageVolume.getPath()
            val legacyPath = runCatching {
                val method = volume.javaClass.getMethod("getPath")
                method.invoke(volume) as? String
            }.getOrNull()
            if (!legacyPath.isNullOrBlank()) {
                val legacyFile = File(legacyPath)
                if (legacyFile.exists()) return legacyFile
            }
        }
        val uuid = volume.uuid
        if (!uuid.isNullOrBlank()) {
            val standard = File("/storage/$uuid")
            if (standard.exists()) return standard
            val mediaRw = File("/mnt/media_rw/$uuid")
            if (mediaRw.exists()) return mediaRw
        }
        return null
    }

    private fun isDirectoryReadable(dir: File): Boolean {
        return runCatching {
            dir.exists() && dir.isDirectory && dir.canRead() && dir.listFiles() != null
        }.getOrDefault(false)
    }

    fun createOpenDriveIntent(targetDriveId: String? = null): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val volumes = runCatching { storageManager.storageVolumes }.getOrDefault(emptyList())
            val removable = volumes.filter { it.isRemovable }
            val matchedVolume = if (targetDriveId != null) {
                removable.firstOrNull { it.uuid == targetDriveId }
            } else {
                removable.firstOrNull { vol ->
                    val desc = runCatching { vol.getDescription(context) }.getOrNull().orEmpty()
                    !isEfiBootPartition(desc, resolveVolumeDirectory(vol))
                } ?: removable.firstOrNull()
            }
            if (matchedVolume != null) {
                return matchedVolume.createOpenDocumentTreeIntent().apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                    )
                }
            }
        }
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
            )
        }
    }
}
