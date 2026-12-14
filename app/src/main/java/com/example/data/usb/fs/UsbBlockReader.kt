package com.example.data.usb.fs

import me.jahnen.libaums.core.driver.BlockDeviceDriver
import java.nio.ByteBuffer

internal data class DataExtent(
    val diskByteOffset: Long,
    val byteLength: Long,
)

internal object UsbBlockReader {
    const val MAX_USB_CHUNK_BYTES = 16 * 1024

    fun readBytes(
        blockDevice: BlockDeviceDriver,
        byteOffset: Long,
        length: Int,
    ): ByteArray {
        if (length <= 0) return ByteArray(0)
        val dest = ByteArray(length)
        readBytes(blockDevice, byteOffset, dest, 0, length)
        return dest
    }

    fun readBytes(
        blockDevice: BlockDeviceDriver,
        byteOffset: Long,
        dest: ByteArray,
        destOffset: Int = 0,
        length: Int = dest.size - destOffset,
    ) {
        if (length <= 0) return
        var readSoFar = 0
        while (readSoFar < length) {
            val chunk = minOf(MAX_USB_CHUNK_BYTES, length - readSoFar)
            val buf = ByteBuffer.allocate(chunk)
            blockDevice.read(byteOffset + readSoFar, buf)
            System.arraycopy(buf.array(), 0, dest, destOffset + readSoFar, chunk)
            readSoFar += chunk
        }
    }

    fun readFromExtents(
        blockDevice: BlockDeviceDriver,
        extents: List<DataExtent>,
        logicalLength: Long,
        validLength: Long,
        fileOffset: Long,
        dest: ByteBuffer,
    ) {
        if (fileOffset < 0L || !dest.hasRemaining()) return
        val endOffset = minOf(logicalLength, fileOffset + dest.remaining().toLong())
        if (fileOffset >= endOffset) return

        var currentPos = fileOffset
        var extentLogicalStart = 0L

        for (extent in extents) {
            if (currentPos >= endOffset) break
            val extentLogicalEnd = extentLogicalStart + extent.byteLength
            if (extentLogicalEnd <= currentPos) {
                extentLogicalStart = extentLogicalEnd
                continue
            }

            val overlapEnd = minOf(endOffset, extentLogicalEnd)
            while (currentPos < overlapEnd) {
                val availableInExtent = (overlapEnd - currentPos).toInt()
                val chunk = minOf(MAX_USB_CHUNK_BYTES, availableInExtent)
                if (currentPos >= validLength || extent.diskByteOffset < 0L) {
                    val zeroCount = if (currentPos < validLength && extent.diskByteOffset < 0L) {
                        minOf(chunk.toLong(), validLength - currentPos).toInt()
                    } else {
                        chunk
                    }
                    repeat(zeroCount) { dest.put(0) }
                    currentPos += zeroCount
                } else {
                    val validRemaining = minOf(chunk.toLong(), validLength - currentPos).toInt()
                    val physOffset = extent.diskByteOffset + (currentPos - extentLogicalStart)
                    val tmp = ByteBuffer.allocate(validRemaining)
                    blockDevice.read(physOffset, tmp)
                    dest.put(tmp.array(), 0, validRemaining)
                    currentPos += validRemaining
                }
            }
            extentLogicalStart = extentLogicalEnd
        }

        while (currentPos < endOffset && dest.hasRemaining()) {
            dest.put(0)
            currentPos++
        }
    }

    fun u8(b: ByteArray, off: Int): Int = b[off].toInt() and 0xFF

    fun u16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8)

    fun u32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)

    fun i32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    fun i64(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24) or
            ((b[off + 4].toLong() and 0xFFL) shl 32) or
            ((b[off + 5].toLong() and 0xFFL) shl 40) or
            ((b[off + 6].toLong() and 0xFFL) shl 48) or
            ((b[off + 7].toLong() and 0xFFL) shl 56)

    fun readUnsignedLE(b: ByteArray, off: Int, count: Int): Long {
        var result = 0L
        for (i in 0 until count) {
            result = result or ((b[off + i].toLong() and 0xFFL) shl (i * 8))
        }
        return result
    }

    fun readSignedLE(b: ByteArray, off: Int, count: Int): Long {
        if (count <= 0) return 0L
        var result = readUnsignedLE(b, off, count)
        val signBit = 1L shl (count * 8 - 1)
        if ((result and signBit) != 0L && count < 8) {
            result = result or (-1L shl (count * 8))
        }
        return result
    }
}
