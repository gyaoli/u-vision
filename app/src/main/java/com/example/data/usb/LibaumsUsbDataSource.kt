package com.example.data.usb

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import com.example.data.usb.fs.UsbBlockReader
import me.jahnen.libaums.core.fs.UsbFile
import java.io.IOException
import java.nio.ByteBuffer

@OptIn(UnstableApi::class)
class LibaumsUsbDataSource : BaseDataSource(/* isNetwork = */ false) {
    private var usbFile: UsbFile? = null
    private var lock: Any? = null
    private var currentUri: Uri? = null
    private var position: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        currentUri = dataSpec.uri
        transferInitializing(dataSpec)
        val resolved = UsbRawHostManager.resolveUsbFile(dataSpec.uri)
            ?: throw IOException("Cannot resolve USB raw file: ${dataSpec.uri}")
        val file = resolved.first
        usbFile = file
        lock = resolved.second

        val totalLength = file.length
        if (dataSpec.position > totalLength) {
            throw IOException("Seek position ${dataSpec.position} exceeds file length $totalLength")
        }
        position = dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, totalLength - position)
        } else {
            totalLength - position
        }
        opened = true
        UsbRawHostManager.onStreamOpened()
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val file = usbFile ?: return C.RESULT_END_OF_INPUT
        val fileLock = lock ?: return C.RESULT_END_OF_INPUT

        val toRead = minOf(length.toLong(), bytesRemaining, UsbBlockReader.MAX_USB_CHUNK_BYTES.toLong()).toInt()
        val byteBuffer = ByteBuffer.wrap(buffer, offset, toRead)
        synchronized(fileLock) {
            file.read(position, byteBuffer)
        }
        val readCount = byteBuffer.position() - offset
        if (readCount <= 0) return C.RESULT_END_OF_INPUT

        position += readCount
        bytesRemaining -= readCount
        bytesTransferred(readCount)
        return readCount
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        usbFile = null
        lock = null
        if (opened) {
            opened = false
            UsbRawHostManager.onStreamClosed()
            transferEnded()
        }
    }
}

@OptIn(UnstableApi::class)
class UsbRawDataSourceFactory(private val context: Context) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        val defaultSource = DefaultDataSource(context, false)
        val usbSource = LibaumsUsbDataSource()
        return object : DataSource {
            private var activeSource: DataSource? = null

            override fun addTransferListener(transferListener: TransferListener) {
                defaultSource.addTransferListener(transferListener)
                usbSource.addTransferListener(transferListener)
            }

            override fun open(dataSpec: DataSpec): Long {
                val target = if (dataSpec.uri.scheme == UsbRawHostManager.USB_RAW_URI_SCHEME) {
                    usbSource
                } else {
                    defaultSource
                }
                activeSource = target
                return target.open(dataSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                return activeSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
            }

            override fun getUri(): Uri? = activeSource?.uri

            override fun close() {
                activeSource?.close()
                activeSource = null
            }
        }
    }
}
