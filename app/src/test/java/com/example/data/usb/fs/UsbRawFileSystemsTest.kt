package com.example.data.usb.fs

import me.jahnen.libaums.core.driver.BlockDeviceDriver
import me.jahnen.libaums.core.driver.ByteBlockDevice
import me.jahnen.libaums.core.partition.PartitionTableEntry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class UsbRawFileSystemsTest {

    private class MemoryBlockDevice(
        private val data: ByteArray,
        override val blockSize: Int = 512,
    ) : BlockDeviceDriver {
        override val blocks: Long
            get() = (data.size / blockSize).toLong()
        override fun init() = Unit

        override fun read(blockOffset: Long, buffer: ByteBuffer) {
            val byteStart = (blockOffset * blockSize).toInt()
            val count = buffer.remaining()
            require(byteStart >= 0 && byteStart + count <= data.size) {
                "Out of bounds read: byteStart=$byteStart count=$count total=${data.size}"
            }
            buffer.put(data, byteStart, count)
        }

        override fun write(blockOffset: Long, buffer: ByteBuffer) {
            throw UnsupportedOperationException("Read-only test device")
        }
    }

    private fun putU16(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putU32(b: ByteArray, off: Int, v: Long) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
        b[off + 2] = ((v ushr 16) and 0xFF).toByte()
        b[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun putI64(b: ByteArray, off: Int, v: Long) {
        for (i in 0 until 8) {
            b[off + i] = ((v ushr (i * 8)) and 0xFF).toByte()
        }
    }

    private fun deterministicBytes(length: Int, seed: Int): ByteArray {
        return ByteArray(length) { idx -> ((idx * 31 + seed) and 0xFF).toByte() }
    }

    @Test
    fun exFatReadContiguousAndFragmentedChineseFiles() {
        val sectorSize = 512
        val clusterSize = 4096
        val fatOffsetSectors = 32
        val clusterHeapOffsetSectors = 64
        val clusterCount = 64
        val totalBytes = (clusterHeapOffsetSectors * sectorSize) + (clusterCount * clusterSize)
        val disk = ByteArray(totalBytes)

        // VBR
        "EXFAT   ".toByteArray(StandardCharsets.US_ASCII).copyInto(disk, 3)
        putI64(disk, 0x48, (totalBytes / sectorSize).toLong())
        putU32(disk, 0x50, fatOffsetSectors.toLong())
        putU32(disk, 0x54, 16L)
        putU32(disk, 0x58, clusterHeapOffsetSectors.toLong())
        putU32(disk, 0x5C, clusterCount.toLong())
        putU32(disk, 0x60, 2L) // root dir cluster
        putU32(disk, 0x64, 0x827FDA0AL)
        disk[0x6C] = 9 // 512 bytes/sector
        disk[0x6D] = 3 // 8 sectors/cluster = 4096
        putU16(disk, 510, 0xAA55)

        val fatOff = fatOffsetSectors * sectorSize
        val heapOff = clusterHeapOffsetSectors * sectorSize
        fun clusterOff(c: Int): Int = heapOff + (c - 2) * clusterSize

        // FAT chain: root(2)->EOC, subdir(3)->EOC, fragmented file2: 5 -> 9 -> 7 -> EOC
        putU32(disk, fatOff + 2 * 4, 0xFFFFFFFFL)
        putU32(disk, fatOff + 3 * 4, 0xFFFFFFFFL)
        putU32(disk, fatOff + 5 * 4, 9L)
        putU32(disk, fatOff + 9 * 4, 7L)
        putU32(disk, fatOff + 7 * 4, 0xFFFFFFFFL)

        fun writeExFatEntry(
            dirBase: Int,
            slotIndex: Int,
            name: String,
            isDir: Boolean,
            firstCluster: Long,
            dataLen: Long,
            noFatChain: Boolean,
        ): Int {
            val base = dirBase + slotIndex * 32
            disk[base] = 0x85.toByte()
            disk[base + 1] = 2 // secondaryCount = 2 (1 stream + 1 name, since name.length <= 15)
            putU16(disk, base + 4, if (isDir) 0x10 else 0x20)

            val stream = base + 32
            disk[stream] = 0xC0.toByte()
            disk[stream + 1] = if (noFatChain) 0x03 else 0x01
            disk[stream + 3] = name.length.toByte()
            putI64(disk, stream + 8, dataLen)
            putU32(disk, stream + 20, firstCluster)
            putI64(disk, stream + 24, dataLen)

            val fn = base + 64
            disk[fn] = 0xC1.toByte()
            name.toByteArray(StandardCharsets.UTF_16LE).copyInto(disk, fn + 2)
            return slotIndex + 3
        }

        // Root directory at cluster 2: Volume Label + Subfolder "波西和皮普"
        val rootOff = clusterOff(2)
        disk[rootOff] = 0x83.toByte()
        disk[rootOff + 1] = 8
        "KINGSTON".toByteArray(StandardCharsets.UTF_16LE).copyInto(disk, rootOff + 2)
        writeExFatEntry(rootOff, 1, "波西和皮普", isDir = true, firstCluster = 3L, dataLen = 4096L, noFatChain = true)

        // Subdir "波西和皮普" at cluster 3
        val subOff = clusterOff(3)
        val file1Len = 70_000
        val file1Data = deterministicBytes(file1Len, 17)
        file1Data.copyInto(disk, clusterOff(16)) // contiguous clusters 16..33

        val file2Len = 10_000
        val file2Data = deterministicBytes(file2Len, 93)
        file2Data.copyInto(disk, clusterOff(5), 0, 4096)
        file2Data.copyInto(disk, clusterOff(9), 4096, 8192)
        file2Data.copyInto(disk, clusterOff(7), 8192, file2Len)

        var nextSlot = writeExFatEntry(
            subOff, 0, "波西和皮普 第01集.mp4",
            isDir = false, firstCluster = 16L, dataLen = file1Len.toLong(), noFatChain = true,
        )
        writeExFatEntry(
            subOff, nextSlot, "波西和皮普 第02集.mkv",
            isDir = false, firstCluster = 5L, dataLen = file2Len.toLong(), noFatChain = false,
        )

        val byteDev = ByteBlockDevice(MemoryBlockDevice(disk, sectorSize))
        val fs = ExFatFileSystemCreator().read(PartitionTableEntry(-1, 0L, 0L), byteDev)
        assertNotNull(fs)
        fs!!
        assertEquals("KINGSTON", fs.volumeLabel)

        val rootChildren = fs.rootDirectory.listFiles()
        assertEquals(1, rootChildren.size)
        assertEquals("波西和皮普", rootChildren[0].name)
        assertTrue(rootChildren[0].isDirectory)

        val subChildren = rootChildren[0].listFiles()
        assertEquals(2, subChildren.size)
        val f1 = subChildren.firstOrNull { it.name == "波西和皮普 第01集.mp4" }
        assertNotNull(f1)
        assertEquals(file1Len.toLong(), f1!!.length)

        // Read across 16KB chunk boundaries at unaligned offset
        val sliceBuf = ByteBuffer.allocate(20_000)
        f1.read(12_345L, sliceBuf)
        assertArrayEquals(file1Data.copyOfRange(12_345, 12_345 + 20_000), sliceBuf.array())

        // Read near EOF
        val tailBuf = ByteBuffer.allocate(512)
        f1.read(69_500L, tailBuf)
        assertEquals(500, tailBuf.position())
        assertArrayEquals(file1Data.copyOfRange(69_500, 70_000), tailBuf.array().copyOf(500))

        // Read fragmented NoFatChain=false file across clusters 5 -> 9 -> 7
        val f2 = subChildren.firstOrNull { it.name == "波西和皮普 第02集.mkv" }
        assertNotNull(f2)
        assertEquals(file2Len.toLong(), f2!!.length)
        val f2Buf = ByteBuffer.allocate(file2Len)
        f2.read(0L, f2Buf)
        assertArrayEquals(file2Data, f2Buf.array())
    }

    @Test
    fun ntfsReadResidentAndDataRunChineseFiles() {
        val sectorSize = 512
        val clusterSize = 4096
        val mftRecordSize = 1024
        val totalClusters = 64
        val disk = ByteArray(totalClusters * clusterSize)

        // NTFS BPB
        "NTFS    ".toByteArray(StandardCharsets.US_ASCII).copyInto(disk, 3)
        putU16(disk, 0x0B, sectorSize)
        disk[0x0D] = (clusterSize / sectorSize).toByte()
        putI64(disk, 0x28, (totalClusters * clusterSize / sectorSize).toLong())
        putI64(disk, 0x30, 4L) // $MFT starts at cluster 4
        disk[0x40] = (-10).toByte() // 2^10 = 1024
        disk[0x44] = (-12).toByte() // 2^12 = 4096
        putI64(disk, 0x48, 0x1122334455667788L)

        val mftBase = 4 * clusterSize
        fun writeMftHeaderAndFixups(recOff: Int, flags: Int) {
            "FILE".toByteArray(StandardCharsets.US_ASCII).copyInto(disk, recOff)
            putU16(disk, recOff + 4, 0x30) // USA offset
            putU16(disk, recOff + 6, 3) // 1 USN + 2 sector fixups
            putU16(disk, recOff + 0x14, 0x38) // first attribute offset
            putU16(disk, recOff + 0x16, flags)
            // USN = 0x55AA, and stamp sector ends with USN while storing real bytes in USA
            disk[recOff + 0x30] = 0xAA.toByte()
            disk[recOff + 0x31] = 0x55.toByte()
            disk[recOff + 0x32] = disk[recOff + 510]
            disk[recOff + 0x33] = disk[recOff + 511]
            disk[recOff + 0x34] = disk[recOff + 1022]
            disk[recOff + 0x35] = disk[recOff + 1023]
            disk[recOff + 510] = 0xAA.toByte()
            disk[recOff + 511] = 0x55.toByte()
            disk[recOff + 1022] = 0xAA.toByte()
            disk[recOff + 1023] = 0x55.toByte()
        }

        fun writeResidentAttr(recOff: Int, attrOff: Int, type: Int, name: String, payload: ByteArray): Int {
            val nameBytes = name.toByteArray(StandardCharsets.UTF_16LE)
            val valOff = 24 + nameBytes.size
            val totalLen = ((valOff + payload.size + 7) / 8) * 8
            putU32(disk, recOff + attrOff, type.toLong())
            putU32(disk, recOff + attrOff + 4, totalLen.toLong())
            disk[recOff + attrOff + 8] = 0
            disk[recOff + attrOff + 9] = name.length.toByte()
            putU16(disk, recOff + attrOff + 10, 24)
            putU32(disk, recOff + attrOff + 16, payload.size.toLong())
            putU16(disk, recOff + attrOff + 20, valOff)
            nameBytes.copyInto(disk, recOff + attrOff + 24)
            payload.copyInto(disk, recOff + attrOff + valOff)
            return attrOff + totalLen
        }

        fun writeNonResidentAttr(
            recOff: Int,
            attrOff: Int,
            type: Int,
            dataSize: Long,
            runBytes: ByteArray,
        ): Int {
            val runOff = 64
            val totalLen = ((runOff + runBytes.size + 7) / 8) * 8
            putU32(disk, recOff + attrOff, type.toLong())
            putU32(disk, recOff + attrOff + 4, totalLen.toLong())
            disk[recOff + attrOff + 8] = 1
            putU16(disk, recOff + attrOff + 32, runOff)
            putI64(disk, recOff + attrOff + 48, dataSize)
            putI64(disk, recOff + attrOff + 56, dataSize)
            runBytes.copyInto(disk, recOff + attrOff + runOff)
            return attrOff + totalLen
        }

        fun finishAttrs(recOff: Int, attrOff: Int) {
            putU32(disk, recOff + attrOff, 0xFFFFFFFFL)
        }

        // Record 0 ($MFT): 16 clusters starting at LCN 4 -> run [0x11, 16, 4, 0]
        val rec0 = mftBase + 0 * mftRecordSize
        var a0 = writeNonResidentAttr(rec0, 0x38, 0x80, 16L * clusterSize, byteArrayOf(0x11, 16, 4, 0))
        finishAttrs(rec0, a0)
        writeMftHeaderAndFixups(rec0, 0x01)

        // Record 3 ($Volume): resident $VOLUME_NAME "USB_NTFS"
        val rec3 = mftBase + 3 * mftRecordSize
        val a3 = writeResidentAttr(rec3, 0x38, 0x60, "", "USB_NTFS".toByteArray(StandardCharsets.UTF_16LE))
        finishAttrs(rec3, a3)
        writeMftHeaderAndFixups(rec3, 0x01)

        // Build $INDEX_ROOT payload for Record 5 (Root dir)
        fun buildIndexEntry(mftNum: Long, name: String, fileSize: Long, namespace: Int): ByteArray {
            val nameBytes = name.toByteArray(StandardCharsets.UTF_16LE)
            val keyLen = 66 + nameBytes.size
            val entryLen = ((16 + keyLen + 7) / 8) * 8
            val e = ByteArray(entryLen)
            putI64(e, 0, mftNum)
            putU16(e, 8, entryLen)
            putU16(e, 10, keyLen)
            putI64(e, 16 + 48, fileSize)
            e[16 + 64] = name.length.toByte()
            e[16 + 65] = namespace.toByte()
            nameBytes.copyInto(e, 16 + 66)
            return e
        }

        val eDos = buildIndexEntry(32L, "BO~1.MKV", 50_000L, namespace = 2)
        val eWin32 = buildIndexEntry(32L, "波西和皮普 第01集.mkv", 50_000L, namespace = 1)
        val eSub = buildIndexEntry(33L, "字幕.srt", 38L, namespace = 1)
        val eEnd = ByteArray(16).also {
            putU16(it, 8, 16)
            putU16(it, 12, 0x02)
        }
        val entriesSize = eDos.size + eWin32.size + eSub.size + eEnd.size
        val idxPayload = ByteArray(32 + entriesSize)
        // IndexNodeHeader at offset 16: entriesRel = 16, usedSize = 16 + entriesSize
        putU32(idxPayload, 16, 16L)
        putU32(idxPayload, 20, (16 + entriesSize).toLong())
        var p = 32
        eDos.copyInto(idxPayload, p); p += eDos.size
        eWin32.copyInto(idxPayload, p); p += eWin32.size
        eSub.copyInto(idxPayload, p); p += eSub.size
        eEnd.copyInto(idxPayload, p)

        val rec5 = mftBase + 5 * mftRecordSize
        val a5 = writeResidentAttr(rec5, 0x38, 0x90, "\$I30", idxPayload)
        finishAttrs(rec5, a5)
        writeMftHeaderAndFixups(rec5, 0x03)

        // Record 32: non-resident 50,000-byte video split across LCN 24 (6 clusters) and LCN 34 (7 clusters, delta=+10)
        val videoLen = 50_000
        val videoData = deterministicBytes(videoLen, 42)
        videoData.copyInto(disk, 24 * clusterSize, 0, 6 * clusterSize)
        videoData.copyInto(disk, 34 * clusterSize, 6 * clusterSize, videoLen)
        val rec32 = mftBase + 32 * mftRecordSize
        val run32 = byteArrayOf(
            0x11, 6, 24,
            0x11, 7, 10,
            0,
        )
        val a32 = writeNonResidentAttr(rec32, 0x38, 0x80, videoLen.toLong(), run32)
        finishAttrs(rec32, a32)
        writeMftHeaderAndFixups(rec32, 0x01)

        // Record 33: resident subtitle
        val subBytes = "1\n00:00:01,000 --> 00:00:03,000\n你好".toByteArray(StandardCharsets.UTF_8)
        val rec33 = mftBase + 33 * mftRecordSize
        val a33 = writeResidentAttr(rec33, 0x38, 0x80, "", subBytes)
        finishAttrs(rec33, a33)
        writeMftHeaderAndFixups(rec33, 0x01)

        val byteDev = ByteBlockDevice(MemoryBlockDevice(disk, sectorSize))
        val fs = NtfsFileSystemCreator().read(PartitionTableEntry(-1, 0L, 0L), byteDev)
        assertNotNull(fs)
        fs!!
        assertEquals("USB_NTFS", fs.volumeLabel)

        val files = fs.rootDirectory.listFiles().sortedBy { it.name }
        assertEquals(2, files.size)
        assertEquals("波西和皮普 第01集.mkv", files[1].name)
        assertEquals("字幕.srt", files[0].name)

        // Verify resident file read
        val subBuf = ByteBuffer.allocate(subBytes.size)
        files[0].read(0L, subBuf)
        assertArrayEquals(subBytes, subBuf.array())

        // Verify non-resident 2-extent read crossing LCN 24 -> LCN 34 boundary (24,576)
        val vidBuf = ByteBuffer.allocate(20_000)
        files[1].read(18_000L, vidBuf)
        assertArrayEquals(videoData.copyOfRange(18_000, 38_000), vidBuf.array())
    }
}
