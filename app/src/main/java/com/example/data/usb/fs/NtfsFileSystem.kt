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

class NtfsFileSystemCreator : FileSystemCreator {
    override fun read(entry: PartitionTableEntry, blockDevice: BlockDeviceDriver): FileSystem? {
        val boot = UsbBlockReader.readBytes(blockDevice, 0L, 512)
        val oem = String(boot, 3, 8, StandardCharsets.US_ASCII)
        if (oem != "NTFS    ") return null

        val bytesPerSector = UsbBlockReader.u16(boot, 0x0B)
        if (bytesPerSector !in setOf(512, 1024, 2048, 4096)) return null

        val spcRaw = UsbBlockReader.u8(boot, 0x0D)
        val bytesPerCluster = if (spcRaw > 128) {
            1 shl (256 - spcRaw)
        } else {
            bytesPerSector * spcRaw
        }
        if (bytesPerCluster !in 512..(2 * 1024 * 1024)) return null

        val totalSectors = UsbBlockReader.i64(boot, 0x28).coerceAtLeast(0L)
        val mftStartCluster = UsbBlockReader.i64(boot, 0x30)
        if (mftStartCluster < 0L) return null

        val mftRecSigned = boot[0x40].toInt()
        val mftRecordSize = if (mftRecSigned < 0) 1 shl -mftRecSigned else mftRecSigned * bytesPerCluster
        if (mftRecordSize !in 512..65536) return null

        val idxBlkSigned = boot[0x44].toInt()
        val indexBlockSize = if (idxBlkSigned < 0) 1 shl -idxBlkSigned else idxBlkSigned * bytesPerCluster
        if (indexBlockSize !in 512..65536) return null

        val volumeSerial = UsbBlockReader.i64(boot, 0x48)

        return NtfsFileSystem(
            blockDevice = blockDevice,
            bytesPerCluster = bytesPerCluster,
            mftStartByteOffset = mftStartCluster * bytesPerCluster.toLong(),
            mftRecordSize = mftRecordSize,
            indexBlockSize = indexBlockSize,
            capacityBytes = totalSectors * bytesPerSector.toLong(),
            volumeSerial = volumeSerial,
        )
    }
}

class NtfsFileSystem internal constructor(
    private val blockDevice: BlockDeviceDriver,
    private val bytesPerCluster: Int,
    mftStartByteOffset: Long,
    private val mftRecordSize: Int,
    private val indexBlockSize: Int,
    private val capacityBytes: Long,
    volumeSerial: Long,
) : FileSystem {

    private data class ParsedAttr(
        val type: Int,
        val name: String,
        val nonResident: Boolean,
        val residentData: ByteArray?,
        val lowestVcn: Long,
        val dataSize: Long,
        val initializedSize: Long,
        val extents: List<DataExtent>,
    )

    private data class DirEntryMeta(
        val mftNum: Long,
        val name: String,
        val isDir: Boolean,
        val fileSize: Long,
        val namespace: Int,
        val modTimeMs: Long,
    )

    private val mftExtents: List<DataExtent>
    private val cachedVolumeLabel: String
    private val rootFile: NtfsUsbFile

    init {
        val mft0 = UsbBlockReader.readBytes(blockDevice, mftStartByteOffset, mftRecordSize)
        if (!applyUsaFixups(mft0, "FILE")) {
            throw IOException("Invalid \$MFT record 0")
        }
        val mft0Attrs = parseSingleRecordAttrs(mft0)
        val mftDataAttr = mft0Attrs.firstOrNull { it.type == ATTR_DATA && it.name.isEmpty() }
            ?: throw IOException("Missing \$MFT \$DATA")
        mftExtents = mftDataAttr.extents

        cachedVolumeLabel = readVolumeLabel()
            ?: String.format("NTFS_%08X", volumeSerial.toInt())

        rootFile = NtfsUsbFile(
            fs = this,
            parentFile = null,
            mftNum = ROOT_MFT_RECORD,
            fileName = "",
            isDir = true,
            isRootDir = true,
            hintedSize = 0L,
            lastModMs = 0L,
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
        get() = FS_TYPE_NTFS

    private fun readVolumeLabel(): String? {
        val volRec = readMftRecord(VOLUME_MFT_RECORD) ?: return null
        val attrs = parseRecordAttrsWithList(volRec)
        val volName = attrs.firstOrNull { it.type == ATTR_VOLUME_NAME && it.residentData != null }?.residentData
            ?: return null
        return String(volName, StandardCharsets.UTF_16LE).trim().takeIf { it.isNotEmpty() }
    }

    private fun readMftRecord(recordNum: Long): ByteArray? {
        if (recordNum < 0L) return null
        val buf = ByteBuffer.allocate(mftRecordSize)
        UsbBlockReader.readFromExtents(
            blockDevice = blockDevice,
            extents = mftExtents,
            logicalLength = Long.MAX_VALUE,
            validLength = Long.MAX_VALUE,
            fileOffset = recordNum * mftRecordSize.toLong(),
            dest = buf,
        )
        val rec = buf.array()
        if (!applyUsaFixups(rec, "FILE")) return null
        val flags = UsbBlockReader.u16(rec, 0x16)
        if ((flags and 0x01) == 0) return null
        return rec
    }

    private fun applyUsaFixups(record: ByteArray, expectedMagic: String): Boolean {
        if (record.size < 48) return false
        val magic = String(record, 0, 4, StandardCharsets.US_ASCII)
        if (magic != expectedMagic) return false

        val usaOffset = UsbBlockReader.u16(record, 4)
        val usaCount = UsbBlockReader.u16(record, 6)
        if (usaCount < 2 || usaOffset + usaCount * 2 > record.size) return true

        val usn0 = record[usaOffset]
        val usn1 = record[usaOffset + 1]
        for (i in 1 until usaCount) {
            val sectorEnd = i * 512 - 2
            if (sectorEnd + 1 >= record.size) break
            if (record[sectorEnd] == usn0 && record[sectorEnd + 1] == usn1) {
                record[sectorEnd] = record[usaOffset + i * 2]
                record[sectorEnd + 1] = record[usaOffset + i * 2 + 1]
            }
        }
        return true
    }

    private fun parseSingleRecordAttrs(record: ByteArray): List<ParsedAttr> {
        val result = mutableListOf<ParsedAttr>()
        var off = UsbBlockReader.u16(record, 0x14)
        while (off + 16 <= record.size) {
            val type = UsbBlockReader.i32(record, off)
            if (type == -1) break
            val attrLen = UsbBlockReader.u32(record, off + 4).toInt()
            if (attrLen < 16 || off + attrLen > record.size) break

            val nonResident = UsbBlockReader.u8(record, off + 8) != 0
            val nameLen = UsbBlockReader.u8(record, off + 9)
            val nameOff = UsbBlockReader.u16(record, off + 10)
            val name = if (nameLen > 0 && off + nameOff + nameLen * 2 <= off + attrLen) {
                String(record, off + nameOff, nameLen * 2, StandardCharsets.UTF_16LE)
            } else {
                ""
            }

            if (!nonResident) {
                val valLen = UsbBlockReader.u32(record, off + 16).toInt()
                val valOff = UsbBlockReader.u16(record, off + 20)
                val data = if (valLen >= 0 && off + valOff + valLen <= off + attrLen) {
                    record.copyOfRange(off + valOff, off + valOff + valLen)
                } else {
                    ByteArray(0)
                }
                result += ParsedAttr(
                    type = type,
                    name = name,
                    nonResident = false,
                    residentData = data,
                    lowestVcn = 0L,
                    dataSize = data.size.toLong(),
                    initializedSize = data.size.toLong(),
                    extents = emptyList(),
                )
            } else if (attrLen >= 64) {
                val lowestVcn = UsbBlockReader.i64(record, off + 16)
                val runOffset = UsbBlockReader.u16(record, off + 32)
                val dataSize = UsbBlockReader.i64(record, off + 48).coerceAtLeast(0L)
                val initSize = UsbBlockReader.i64(record, off + 56).coerceAtLeast(0L)
                val extents = if (off + runOffset < off + attrLen) {
                    decodeDataRuns(record, off + runOffset, off + attrLen)
                } else {
                    emptyList()
                }
                result += ParsedAttr(
                    type = type,
                    name = name,
                    nonResident = true,
                    residentData = null,
                    lowestVcn = lowestVcn,
                    dataSize = dataSize,
                    initializedSize = initSize,
                    extents = extents,
                )
            }
            off += attrLen
        }
        return result
    }

    private fun parseRecordAttrsWithList(baseRecord: ByteArray): List<ParsedAttr> {
        val baseAttrs = parseSingleRecordAttrs(baseRecord)
        val attrList = baseAttrs.firstOrNull { it.type == ATTR_ATTRIBUTE_LIST } ?: return baseAttrs
        val listBytes = if (!attrList.nonResident) {
            attrList.residentData ?: return baseAttrs
        } else {
            val size = minOf(attrList.dataSize, 1024L * 1024L).toInt()
            if (size <= 0) return baseAttrs
            val buf = ByteBuffer.allocate(size)
            UsbBlockReader.readFromExtents(
                blockDevice = blockDevice,
                extents = attrList.extents,
                logicalLength = size.toLong(),
                validLength = size.toLong(),
                fileOffset = 0L,
                dest = buf,
            )
            buf.array()
        }

        val extraMftNums = LinkedHashSet<Long>()
        var off = 0
        while (off + 26 <= listBytes.size) {
            val entryLen = UsbBlockReader.u16(listBytes, off + 4)
            if (entryLen < 26 || off + entryLen > listBytes.size) break
            val refMft = UsbBlockReader.i64(listBytes, off + 16) and MFT_RECORD_MASK
            if (refMft > 0L) extraMftNums += refMft
            off += entryLen
        }

        val combined = mutableListOf<ParsedAttr>()
        combined += baseAttrs
        val baseRecordNum = UsbBlockReader.u32(baseRecord, 0x2C)
        for (mftNum in extraMftNums) {
            if (mftNum == baseRecordNum) continue
            val extRec = readMftRecord(mftNum) ?: continue
            combined += parseSingleRecordAttrs(extRec)
        }
        return combined
    }

    private fun decodeDataRuns(b: ByteArray, startOff: Int, endOff: Int): List<DataExtent> {
        val extents = mutableListOf<DataExtent>()
        var pos = startOff
        var currentLcn = 0L
        val clusterBytes = bytesPerCluster.toLong()
        while (pos < endOff) {
            val header = UsbBlockReader.u8(b, pos++)
            if (header == 0) break
            val lenSize = header and 0x0F
            val offSize = (header ushr 4) and 0x0F
            if (lenSize == 0 || pos + lenSize + offSize > endOff) break
            val clusterLen = UsbBlockReader.readUnsignedLE(b, pos, lenSize)
            pos += lenSize
            if (offSize == 0) {
                extents += DataExtent(-1L, clusterLen * clusterBytes)
            } else {
                val delta = UsbBlockReader.readSignedLE(b, pos, offSize)
                pos += offSize
                currentLcn += delta
                extents += DataExtent(currentLcn * clusterBytes, clusterLen * clusterBytes)
            }
        }
        return extents
    }

    internal fun listDirectory(parent: NtfsUsbFile, mftNum: Long): List<NtfsUsbFile> {
        val rec = readMftRecord(mftNum) ?: return emptyList()
        val attrs = parseRecordAttrsWithList(rec)
        val entriesByMft = LinkedHashMap<Long, DirEntryMeta>()

        attrs.filter { it.type == ATTR_INDEX_ROOT && it.name == "\$I30" && it.residentData != null }
            .forEach { attr ->
                val data = attr.residentData!!
                if (data.size >= 32) {
                    parseIndexNode(data, 16, data.size, entriesByMft)
                }
            }

        val indexAllocAttrs = attrs.filter { it.type == ATTR_INDEX_ALLOCATION && it.name == "\$I30" }
            .sortedBy { it.lowestVcn }
        if (indexAllocAttrs.isNotEmpty()) {
            val allocExtents = indexAllocAttrs.flatMap { it.extents }
            val totalLen = indexAllocAttrs.maxOfOrNull { it.dataSize }
                ?.coerceAtMost(MAX_INDEX_ALLOC_BYTES)
                ?: allocExtents.sumOf { it.byteLength }.coerceAtMost(MAX_INDEX_ALLOC_BYTES)
            var offset = 0L
            while (offset + indexBlockSize <= totalLen) {
                val buf = ByteBuffer.allocate(indexBlockSize)
                UsbBlockReader.readFromExtents(
                    blockDevice = blockDevice,
                    extents = allocExtents,
                    logicalLength = totalLen,
                    validLength = totalLen,
                    fileOffset = offset,
                    dest = buf,
                )
                val blk = buf.array()
                if (applyUsaFixups(blk, "INDX") && blk.size >= 40) {
                    parseIndexNode(blk, 24, blk.size, entriesByMft)
                }
                offset += indexBlockSize
            }
        }

        return entriesByMft.values.map { meta ->
            NtfsUsbFile(
                fs = this,
                parentFile = parent,
                mftNum = meta.mftNum,
                fileName = meta.name,
                isDir = meta.isDir,
                isRootDir = false,
                hintedSize = meta.fileSize,
                lastModMs = meta.modTimeMs,
            )
        }
    }

    private fun parseIndexNode(
        b: ByteArray,
        nodeHeaderOff: Int,
        limit: Int,
        out: MutableMap<Long, DirEntryMeta>,
    ) {
        if (nodeHeaderOff + 16 > limit) return
        val entriesRel = UsbBlockReader.u32(b, nodeHeaderOff).toInt()
        val usedSize = UsbBlockReader.u32(b, nodeHeaderOff + 4).toInt()
        val nodeEnd = minOf(limit, nodeHeaderOff + usedSize)
        var off = nodeHeaderOff + entriesRel
        while (off + 16 <= nodeEnd) {
            val entryLen = UsbBlockReader.u16(b, off + 8)
            val keyLen = UsbBlockReader.u16(b, off + 10)
            val entryFlags = UsbBlockReader.u16(b, off + 12)
            if (entryLen < 16 || off + entryLen > nodeEnd) break
            if ((entryFlags and 0x02) != 0) break

            val childMft = UsbBlockReader.i64(b, off) and MFT_RECORD_MASK
            if (childMft >= FIRST_USER_MFT_RECORD && keyLen >= 66 && off + 16 + 66 <= off + entryLen) {
                val fnOff = off + 16
                val modTime = filetimeToEpochMs(UsbBlockReader.i64(b, fnOff + 16))
                val realSize = UsbBlockReader.i64(b, fnOff + 48).coerceAtLeast(0L)
                val fileFlags = UsbBlockReader.u32(b, fnOff + 56)
                val isDir = (fileFlags and 0x10000000L) != 0L
                val nameChars = UsbBlockReader.u8(b, fnOff + 64)
                val namespace = UsbBlockReader.u8(b, fnOff + 65)
                if (nameChars > 0 && fnOff + 66 + nameChars * 2 <= off + entryLen) {
                    val name = String(b, fnOff + 66, nameChars * 2, StandardCharsets.UTF_16LE)
                    if (!name.startsWith("$") && name != "." && name != "..") {
                        val existing = out[childMft]
                        if (existing == null || (existing.namespace == 2 && namespace != 2)) {
                            out[childMft] = DirEntryMeta(
                                mftNum = childMft,
                                name = name,
                                isDir = isDir,
                                fileSize = realSize,
                                namespace = namespace,
                                modTimeMs = modTime,
                            )
                        }
                    }
                }
            }
            off += entryLen
        }
    }

    internal data class ResolvedDataStream(
        val dataSize: Long,
        val initializedSize: Long,
        val residentBytes: ByteArray?,
        val extents: List<DataExtent>,
    )

    internal fun resolveUnnamedData(mftNum: Long): ResolvedDataStream {
        val rec = readMftRecord(mftNum) ?: return ResolvedDataStream(0L, 0L, ByteArray(0), emptyList())
        val dataAttrs = parseRecordAttrsWithList(rec)
            .filter { it.type == ATTR_DATA && it.name.isEmpty() }
            .sortedBy { it.lowestVcn }
        if (dataAttrs.isEmpty()) return ResolvedDataStream(0L, 0L, ByteArray(0), emptyList())

        val first = dataAttrs.first()
        if (!first.nonResident) {
            val bytes = first.residentData ?: ByteArray(0)
            return ResolvedDataStream(bytes.size.toLong(), bytes.size.toLong(), bytes, emptyList())
        }
        val totalSize = dataAttrs.maxOf { it.dataSize }
        val initSize = dataAttrs.maxOf { it.initializedSize }
        val extents = dataAttrs.flatMap { it.extents }
        return ResolvedDataStream(totalSize, initSize, null, extents)
    }

    internal fun readDataStream(stream: ResolvedDataStream, offset: Long, dest: ByteBuffer) {
        if (offset < 0L || !dest.hasRemaining()) return
        val resident = stream.residentBytes
        if (resident != null) {
            if (offset >= resident.size) return
            val count = minOf(dest.remaining(), resident.size - offset.toInt())
            dest.put(resident, offset.toInt(), count)
            return
        }
        UsbBlockReader.readFromExtents(
            blockDevice = blockDevice,
            extents = stream.extents,
            logicalLength = stream.dataSize,
            validLength = stream.initializedSize.coerceAtMost(stream.dataSize),
            fileOffset = offset,
            dest = dest,
        )
    }

    private fun filetimeToEpochMs(filetime: Long): Long {
        if (filetime <= 116444736000000000L) return 0L
        return (filetime - 116444736000000000L) / 10_000L
    }

    companion object {
        const val FS_TYPE_NTFS = 101
        private const val VOLUME_MFT_RECORD = 3L
        private const val ROOT_MFT_RECORD = 5L
        private const val FIRST_USER_MFT_RECORD = 16L
        private const val MFT_RECORD_MASK = 0x0000FFFFFFFFFFFFL
        private const val ATTR_ATTRIBUTE_LIST = 0x20
        private const val ATTR_VOLUME_NAME = 0x60
        private const val ATTR_DATA = 0x80
        private const val ATTR_INDEX_ROOT = 0x90
        private const val ATTR_INDEX_ALLOCATION = 0xA0
        private const val MAX_INDEX_ALLOC_BYTES = 16L * 1024L * 1024L
    }
}

internal class NtfsUsbFile(
    private val fs: NtfsFileSystem,
    private val parentFile: NtfsUsbFile?,
    private val mftNum: Long,
    private val fileName: String,
    private val isDir: Boolean,
    private val isRootDir: Boolean,
    private val hintedSize: Long,
    private val lastModMs: Long,
) : AbstractUsbFile() {

    private var cachedChildren: Array<UsbFile>? = null
    private var cachedStream: NtfsFileSystem.ResolvedDataStream? = null

    private fun ensureStream(): NtfsFileSystem.ResolvedDataStream {
        return cachedStream ?: fs.resolveUnnamedData(mftNum).also { cachedStream = it }
    }

    override val isDirectory: Boolean
        get() = isDir

    override var name: String
        get() = fileName
        set(_) {
            throw IOException("Read-only NTFS filesystem")
        }

    override val parent: UsbFile?
        get() = parentFile

    override var length: Long
        get() = if (isDir) 0L else if (hintedSize > 0L) hintedSize else ensureStream().dataSize
        set(_) {
            throw IOException("Read-only NTFS filesystem")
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
        val children = fs.listDirectory(this, mftNum).toTypedArray<UsbFile>()
        cachedChildren = children
        return children
    }

    override fun read(offset: Long, destination: ByteBuffer) {
        if (isDir) throw IOException("Cannot read directory: $fileName")
        fs.readDataStream(ensureStream(), offset, destination)
    }

    override fun write(offset: Long, source: ByteBuffer) {
        throw IOException("Read-only NTFS filesystem")
    }

    override fun flush() = Unit

    override fun close() = Unit

    override fun createDirectory(name: String): UsbFile {
        throw IOException("Read-only NTFS filesystem")
    }

    override fun createFile(name: String): UsbFile {
        throw IOException("Read-only NTFS filesystem")
    }

    override fun moveTo(destination: UsbFile) {
        throw IOException("Read-only NTFS filesystem")
    }

    override fun delete() {
        throw IOException("Read-only NTFS filesystem")
    }
}
