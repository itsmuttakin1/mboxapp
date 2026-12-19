package com.mbox.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.mbox.app.security.CryptoPrefs
import com.mbox.app.utils.DownloadsManager
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.math.BigInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Random-access AES-256-CTR DataSource for M BOX encrypted offline vault files.
 * File layout: [16-byte random IV][AES-256-CTR ciphertext].
 * Allows instant seeking inside ExoPlayer without writing plaintext to disk.
 */
@OptIn(UnstableApi::class)
class EncryptedFileDataSource(
    private val context: Context,
    private val cryptoPrefs: CryptoPrefs
) : BaseDataSource(/* isNetwork = */ false) {

    private var raf: RandomAccessFile? = null
    private var uri: Uri? = null
    private var bytesRemaining: Long = 0L
    private var currentPos: Long = 0L
    private var cipher: Cipher? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)

        val downloadId = dataSpec.uri.host?.ifBlank { null }
            ?: dataSpec.uri.lastPathSegment
            ?: throw IOException("Missing encrypted download ID")

        val file = DownloadsManager.resolveEncryptedFile(context, downloadId)
            ?: throw IOException("Encrypted video not found")
        if (!file.exists() || file.length() <= IV_SIZE) {
            throw IOException("Encrypted video file is missing or incomplete")
        }

        val handle = RandomAccessFile(file, "r")
        raf = handle

        val iv = ByteArray(IV_SIZE)
        handle.seek(0)
        handle.readFully(iv)

        val totalPlainLen = file.length() - IV_SIZE
        val startPos = dataSpec.position
        if (startPos > totalPlainLen) {
            throw EOFException("Position beyond encrypted file length")
        }

        currentPos = startPos
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            totalPlainLen - startPos
        }

        // Seek AES-CTR cipher to the exact byte offset.
        val blockIndex = startPos / BLOCK_SIZE
        val blockOffset = (startPos % BLOCK_SIZE).toInt()
        val counterIv = addToIv(iv, blockIndex)

        val keySpec = SecretKeySpec(DownloadsManager.getOrCreateMasterKey(cryptoPrefs), "AES")
        val c = Cipher.getInstance("AES/CTR/NoPadding")
        c.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(counterIv))
        if (blockOffset > 0) {
            // Advance keystream inside the first block.
            c.update(ByteArray(blockOffset))
        }
        cipher = c

        handle.seek(IV_SIZE + startPos)
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val handle = raf ?: return C.RESULT_END_OF_INPUT
        val c = cipher ?: return C.RESULT_END_OF_INPUT

        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val encBuf = ByteArray(toRead)
        val readCount = handle.read(encBuf, 0, toRead)
        if (readCount <= 0) {
            if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
                return C.RESULT_END_OF_INPUT
            }
            return C.RESULT_END_OF_INPUT
        }

        val plain = c.update(encBuf, 0, readCount) ?: ByteArray(0)
        System.arraycopy(plain, 0, buffer, offset, plain.size)

        currentPos += plain.size
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= plain.size
        }
        bytesTransferred(plain.size)
        return plain.size
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        cipher = null
        try {
            raf?.close()
        } catch (_: Exception) {
        } finally {
            raf = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    class Factory(
        private val context: Context,
        private val cryptoPrefs: CryptoPrefs
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = EncryptedFileDataSource(context, cryptoPrefs)
    }

    companion object {
        const val SCHEME = "mboxenc"
        const val IV_SIZE = 16
        private const val BLOCK_SIZE = 16L

        private fun addToIv(iv: ByteArray, blockOffset: Long): ByteArray {
            if (blockOffset == 0L) return iv.copyOf()
            val ivInt = BigInteger(1, iv)
            val sum = ivInt.add(BigInteger.valueOf(blockOffset))
            val out = ByteArray(IV_SIZE)
            val raw = sum.toByteArray()
            val copyLen = minOf(raw.size, IV_SIZE)
            val srcStart = maxOf(0, raw.size - IV_SIZE)
            val dstStart = IV_SIZE - copyLen
            System.arraycopy(raw, srcStart, out, dstStart, copyLen)
            return out
        }
    }
}
