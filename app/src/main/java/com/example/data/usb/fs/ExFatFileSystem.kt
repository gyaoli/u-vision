package com.example.data.usb.fs

import me.jahnen.libaums.core.driver.BlockDeviceDriver
import me.jahnen.libaums.core.fs.AbstractUsbFile
import me.jahnen.libaums.core.fs.FileSystem
import me.jahnen.libaums.core.fs.FileSystemCreator
import me.jahnen.libaums.core.fs.UsbFile
import me.jahnen.libaums.core.partition.PartitionTableEntry
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.GregorianCalendar

class ExFatFileSystemCreator : FileSystemCreator {
    override fun read(entry: PartitionTableEntry, blockDevice: BlockDeviceDriver): FileSystem? {
        val boot = UsbBlockReader.readBytes(blockDevice, 0L, 512)
        val oem = String(boot, 3, 8, StandardCharsets.US_ASCII)
        if (oem != "EXFAT   ") return null
        if (UsbBlockReader.u16(boot, 510) != 0xAA55) return null

        val fatOffsetSectors = UsbBlockReader.u32(boot, 0x50)
        val fatLengthSectors = UsbBlockReader.u32(boot, 0x54)
        val clusterHeapOffsetSectors = UsbBlockReader.u32(boot, 0x58)
        val clusterCount = UsbBlockReader.u32(boot, 0x5C)
        val rootDirFirstCluster = UsbBlockReader.u32(boot, 0x60)
        val volumeSerial = UsbBlockReader.i32(boot, 0x64)
        val volumeLengthSectors = UsbBlockReader.i64(boot, 0x48).coerceAtLeast(0L)
        val bytesPerSectorShift = UsbBlockReader.u8(boot, 0x6C)
        val sectorsPerClusterShift = UsbBlockReader.u8(boot, 0x6D)

        if (bytesPerSectorShift !in 9..12) return null
        val totalShift = bytesPerSectorShift + sectorsPerClusterShift
        if (totalShift !in 9..25) return null
        if (rootDirFirstCluster < 2L || clusterCount <= 0L) return null

        val bytesPerSector = 1L shl bytesPerSectorShift
        val bytesPerCluster = 1 shl totalShift

        return ExFatFileSystem(
            blockDevice = blockDevice,
            bytesPerSector = bytesPerSector,
            bytesPerCluster = bytesPerCluster,
            fatByteOffset = fatOffsetSectors * bytesPerSector,
            fatByteLength = fatLengthSectors * bytesPerSector,
            clusterHeapByteOffset = clusterHeapOffsetSectors * bytesPerSector,
            clusterCount = clusterCount,
            rootDirFirstCluster = rootDirFirstCluster,
            volumeSerial = volumeSerial,
            capacityBytes = volumeLengthSectors * bytesPerSector,
        )
    }
}

class ExFatFileSystem internal constructor(
    private val blockDevice: BlockDeviceDriver,
    private val bytesPerSector: Long,
    private val bytesPerCluster: Int,
    private val fatByteOffset: Long,
    private val fatByteLength: Long,
    private val clusterHeapByteOffset: Long,
    private val clusterCount: Long,
    private val rootDirFirstCluster: Long,
    private val volumeSerial: Int,
    private val capacityBytes: Long,
) : FileSystem {

    private val fatPageLock = Any()
    private val fatPageCache = object : LinkedHashMap<Long, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean = size > 64
    }

    private val cachedVolumeLabel: String
    private val rootFile: ExFatUsbFile

    init {
        val rootBytes = readDirectoryBytes(
            firstCluster = rootDirFirstCluster,
            dataLength = Long.MAX_VALUE,
            noFatChain = false,
            isRoot = true,
        )
        cachedVolumeLabel = parseVolumeLabel(rootBytes)
            ?: String.format("%04X-%04X", (volumeSerial ushr 16) and 0xFFFF, volumeSerial and 0xFFFF)
        rootFile = ExFatUsbFile(
            fs = this,
            parentFile = null,
            fileName = "",
            isDir = true,
            isRootDir = true,
            firstCluster = rootDirFirstCluster,
            dataLength = rootBytes.size.toLong(),
            validDataLength = rootBytes.size.toLong(),
            noFatChain = false,
            lastModMs = 0L,
            preloadedDirBytes = rootBytes,
        )
    }

    override val rootDirectory: UsbFile
        get() = rootFile

    override val volumeLabel: String
        get() = cachedVolumeLabel

    override val capacity: Long
        get() = capacityBytes

    override val occupiedSpace: Long
        get() = 0L

    override val freeSpace: Long
        get() = 0L

    override val chunkSize: Int
        get() = bytesPerCluster

    override val type: Int
        get() = FS_TYPE_EXFAT

    internal fun clusterToOffset(cluster: Long): Long =
        clusterHeapByteOffset + (cluster - 2L) * bytesPerCluster.toLong()

    private fun nextCluster(cluster: Long): Long {
        if (cluster < 2L || cluster > clusterCount + 1L) return -1L
        val entryByteOffset = fatByteOffset + cluster * 4L
        if (entryByteOffset + 4L > fatByteOffset + fatByteLength) return -1L
        val pageIndex = entryByteOffset / FAT_PAGE_SIZE
        val pageOffset = (entryByteOffset % FAT_PAGE_SIZE).toInt()
        val page = synchronized(fatPageLock) {
            fatPageCache[pageIndex] ?: run {
                val diskOffset = pageIndex * FAT_PAGE_SIZE
                val loaded = UsbBlockReader.readBytes(blockDevice, diskOffset, FAT_PAGE_SIZE)
                fatPageCache[pageIndex] = loaded
                loaded
            }
        }
        val next = UsbBlockReader.u32(page, pageOffset)
        return if (next in 2L..(clusterCount + 1L)) next else -1L
    }

    internal fun buildExtents(
        firstCluster: Long,
        byteLength: Long,
        noFatChain: Boolean,
    ): List<DataExtent> {
        if (byteLength <= 0L || firstCluster < 2L) return emptyList()
        if (noFatChain) {
            return listOf(DataExtent(clusterToOffset(firstCluster), byteLength))
        }
        val clusterSize = bytesPerCluster.toLong()
        val maxClusters = ((byteLength + clusterSize - 1L) / clusterSize).coerceAtMost(clusterCount)
        val extents = mutableListOf<DataExtent>()
        var current = firstCluster
        var runStart = firstCluster
        var runClusters = 0L
        var hops = 0L
        var remaining = byteLength

        while (current >= 2L && remaining > 0L && hops < maxClusters) {
            hops++
            if (runClusters == 0L) {
                runStart = current
                runClusters = 1L
            } else if (current == runStart + runClusters) {
                runClusters++
            } else {
                val runBytes = minOf(runClusters * clusterSize, remaining)
                extents += DataExtent(clusterToOffset(runStart), runBytes)
                remaining -= runBytes
                runStart = current
                runClusters = 1L
            }
            if (remaining <= runClusters * clusterSize) break
            val next = nextCluster(current)
            if (next < 2L || next == current) break
            current = next
        }

        if (runClusters > 0L && remaining > 0L) {
            val runBytes = minOf(runClusters * clusterSize, remaining)
            extents += DataExtent(clusterToOffset(runStart), runBytes)
        }
        return extents
    }

    internal fun readDirectoryBytes(
        firstCluster: Long,
        dataLength: Long,
        noFatChain: Boolean,
        isRoot: Boolean,
    ): ByteArray {
        if (firstCluster < 2L) return ByteArray(0)
        if (!isRoot && noFatChain) {
            val toRead = minOf(dataLength, MAX_DIR_BYTES).toInt()
            if (toRead <= 0) return ByteArray(0)
            return UsbBlockReader.readBytes(blockDevice, clusterToOffset(firstCluster), toRead)
        }

        val clusterSize = bytesPerCluster
        val maxBytes = if (isRoot) MAX_DIR_BYTES.toInt() else minOf(dataLength, MAX_DIR_BYTES).toInt()
        if (maxBytes <= 0) return ByteArray(0)

        val chunks = mutableListOf<ByteArray>()
        var totalRead = 0
        var current = firstCluster
        val visited = HashSet<Long>()
        while (current >= 2L && totalRead < maxBytes && visited.add(current)) {
            val toRead = minOf(clusterSize, maxBytes - totalRead)
            val data = UsbBlockReader.readBytes(blockDevice, clusterToOffset(current), toRead)
            chunks += data
            totalRead += data.size
            if (totalRead >= maxBytes) break
            val next = nextCluster(current)
            if (next < 2L) break
            current = next
        }

        val combined = ByteArray(totalRead)
        var pos = 0
        for (c in chunks) {
            System.arraycopy(c, 0, combined, pos, c.size)
            pos += c.size
        }
        return combined
    }

    internal fun readExtents(
        extents: List<DataExtent>,
        dataLength: Long,
        validDataLength: Long,
        offset: Long,
        dest: ByteBuffer,
    ) {
        UsbBlockReader.readFromExtents(
            blockDevice = blockDevice,
            extents = extents,
            logicalLength = dataLength,
            validLength = validDataLength.coerceAtMost(dataLength),
            fileOffset = offset,
            dest = dest,
        )
    }

    private fun parseVolumeLabel(rootBytes: ByteArray): String? {
        var off = 0
        while (off + 32 <= rootBytes.size) {
            val type = UsbBlockReader.u8(rootBytes, off)
            if (type == 0x00) break
            if (type == 0x83) {
                val charCount = UsbBlockReader.u8(rootBytes, off + 1).coerceIn(0, 11)
                if (charCount > 0) {
                    val label = String(rootBytes, off + 2, charCount * 2, StandardCharsets.UTF_16LE).trim()
                    if (label.isNotEmpty()) return label
                }
            }
            off += 32
        }
        return null
    }

    internal fun parseDirectoryEntries(parent: ExFatUsbFile, dirBytes: ByteArray): List<ExFatUsbFile> {
        val result = mutableListOf<ExFatUsbFile>()
        var off = 0
        while (off + 32 <= dirBytes.size) {
            val type = UsbBlockReader.u8(dirBytes, off)
            if (type == 0x00) break
            if ((type and 0x80) == 0) {
                off += 32
                continue
            }
            if (type == 0x85) {
                val secondaryCount = UsbBlockReader.u8(dirBytes, off + 1)
                if (secondaryCount >= 2 && off + (1 + secondaryCount) * 32 <= dirBytes.size) {
                    val attr = UsbBlockReader.u16(dirBytes, off + 4)
                    val isDir = (attr and 0x10) != 0
                    val dosModTime = UsbBlockReader.u32(dirBytes, off + 12)
                    val modMs = decodeDosTimestamp(dosModTime)

                    val streamOff = off + 32
                    val streamType = UsbBlockReader.u8(dirBytes, streamOff)
                    if (streamType == 0xC0) {
                        val flags = UsbBlockReader.u8(dirBytes, streamOff + 1)
                        val noFatChain = (flags and 0x02) != 0
                        val nameLen = UsbBlockReader.u8(dirBytes, streamOff + 3)
                        val validLen = UsbBlockReader.i64(dirBytes, streamOff + 8).coerceAtLeast(0L)
                        val firstCluster = UsbBlockReader.u32(dirBytes, streamOff + 20)
                        val dataLen = UsbBlockReader.i64(dirBytes, streamOff + 24).coerceAtLeast(0L)

                        val nameBuilder = StringBuilder(nameLen)
                        for (secIdx in 2..secondaryCount) {
                            val nameOff = off + secIdx * 32
                            if (UsbBlockReader.u8(dirBytes, nameOff) == 0xC1) {
                                val chunkChars = minOf(15, nameLen - nameBuilder.length)
                                if (chunkChars > 0) {
                                    nameBuilder.append(
                                        String(dirBytes, nameOff + 2, chunkChars * 2, StandardCharsets.UTF_16LE),
                                    )
                                }
                            }
                        }
                        val name = nameBuilder.toString()
                        if (name.isNotEmpty() && name != "." && name != "..") {
                            result += ExFatUsbFile(
                                fs = this,
                                parentFile = parent,
                                fileName = name,
                                isDir = isDir,
                                isRootDir = false,
                                firstCluster = firstCluster,
                                dataLength = dataLen,
                                validDataLength = validLen,
                                noFatChain = noFatChain,
                                lastModMs = modMs,
                                preloadedDirBytes = null,
                            )
                        }
                    }
                    off += (1 + secondaryCount) * 32
                    continue
                }
            }
            off += 32
        }
        return result
    }

    private fun decodeDosTimestamp(dos: Long): Long {
        if (dos == 0L) return 0L
        val seconds = ((dos and 0x1FL) * 2L).toInt()
        val minutes = ((dos ushr 5) and 0x3FL).toInt()
        val hours = ((dos ushr 11) and 0x1FL).toInt()
        val day = ((dos ushr 16) and 0x1FL).toInt().coerceIn(1, 31)
        val month = (((dos ushr 21) and 0x0FL).toInt() - 1).coerceIn(0, 11)
        val year = (((dos ushr 25) and 0x7FL).toInt() + 1980)
        return GregorianCalendar(year, month, day, hours, minutes, seconds).timeInMillis
    }

    companion object {
        const val FS_TYPE_EXFAT = 100
        private const val FAT_PAGE_SIZE = 4096
        private const val MAX_DIR_BYTES = 16L * 1024L * 1024L
    }
}

internal class ExFatUsbFile(
    private val fs: ExFatFileSystem,
    private val parentFile: ExFatUsbFile?,
    private val fileName: String,
    private val isDir: Boolean,
    private val isRootDir: Boolean,
    private val firstCluster: Long,
    private val dataLength: Long,
    private val validDataLength: Long,
    private val noFatChain: Boolean,
    private val lastModMs: Long,
    preloadedDirBytes: ByteArray?,
) : AbstractUsbFile() {

    private var cachedChildren: Array<UsbFile>? = null
    private var cachedExtents: List<DataExtent>? = null
    private var initialDirBytes: ByteArray? = preloadedDirBytes

    override val isDirectory: Boolean
        get() = isDir

    override var name: String
        get() = fileName
        set(_) {
            throw IOException("Read-only exFAT filesystem")
        }

    override val parent: UsbFile?
        get() = parentFile

    override var length: Long
        get() = if (isDir) 0L else dataLength
        set(_) {
            throw IOException("Read-only exFAT filesystem")
        }

    override val isRoot: Boolean
        get() = isRootDir

    override fun createdAt(): Long = lastModMs

    override fun lastModified(): Long = lastModMs

    override fun lastAccessed(): Long = lastModMs

    override fun list(): Array<String> = listFiles().map { it.name }.toTypedArray()

    override fun listFiles(): Array<UsbFile> {
        if (!isDir) throw IOException("Not a directory: $fileName")
        cachedChildren?.let { return it }
        val bytes = initialDirBytes ?: fs.readDirectoryBytes(
            firstCluster = firstCluster,
            dataLength = dataLength,
            noFatChain = noFatChain,
            isRoot = isRootDir,
        )
        initialDirBytes = null
        val children = fs.parseDirectoryEntries(this, bytes).toTypedArray<UsbFile>()
        cachedChildren = children
        return children
    }

    override fun read(offset: Long, destination: ByteBuffer) {
        if (isDir) throw IOException("Cannot read directory: $fileName")
        val extents = cachedExtents ?: fs.buildExtents(
            firstCluster = firstCluster,
            byteLength = dataLength,
            noFatChain = noFatChain,
        ).also { cachedExtents = it }
        fs.readExtents(
            extents = extents,
            dataLength = dataLength,
            validDataLength = validDataLength,
            offset = offset,
            dest = destination,
        )
    }

    override fun write(offset: Long, source: ByteBuffer) {
        throw IOException("Read-only exFAT filesystem")
    }

    override fun flush() = Unit

    override fun close() = Unit

    override fun createDirectory(name: String): UsbFile {
        throw IOException("Read-only exFAT filesystem")
    }

    override fun createFile(name: String): UsbFile {
        throw IOException("Read-only exFAT filesystem")
    }

    override fun moveTo(destination: UsbFile) {
        throw IOException("Read-only exFAT filesystem")
    }

    override fun delete() {
        throw IOException("Read-only exFAT filesystem")
    }
}
