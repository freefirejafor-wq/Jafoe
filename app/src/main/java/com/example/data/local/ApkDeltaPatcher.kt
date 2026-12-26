package com.example.data.local

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Pure-Kotlin binary delta patch applier for CineNova Smart Updates (`CNDELTA1` format).
 *
 * Reconstructs the exact byte-for-byte signed target APK from the currently installed APK
 * (`context.applicationInfo.sourceDir`) + a compact `.cndelta` patch file (~2-6 MB instead of 40-60 MB)
 * so APK Signature Scheme v2/v3 stays 100% intact with zero native library bloat.
 *
 * Binary format (inside a GZIP stream):
 * - Magic: 8 ASCII bytes `"CNDELTA1"`
 * - Target file size: big-endian 64-bit Long
 * - Target SHA-256: 32 raw bytes
 * - Sequence of operations until `OP_EOF`:
 *   - `OP_COPY (0x01)`: big-endian Long `offset`, big-endian Int `length` -> copy from base APK
 *   - `OP_DATA (0x02)`: big-endian Int `length`, followed by `length` raw literal bytes
 *   - `OP_EOF  (0x00)`: end of stream
 */
object ApkDeltaPatcher {

    private val MAGIC = byteArrayOf('C'.code.toByte(), 'N'.code.toByte(), 'D'.code.toByte(), 'E'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte(), 'A'.code.toByte(), '1'.code.toByte())
    private const val OP_EOF = 0
    private const val OP_COPY = 1
    private const val OP_DATA = 2

    fun getInstalledBaseApk(context: Context): File? {
        val path = context.applicationInfo?.sourceDir?.trim().orEmpty()
        if (path.isBlank()) return null
        val file = File(path)
        return file.takeIf { it.exists() && it.canRead() && it.length() >= 500_000L }
    }

    fun applyPatch(
        baseApk: File,
        patchFile: File,
        outputApk: File,
        expectedSha256Hex: String = ""
    ): Result<File> = runCatching {
        require(baseApk.exists() && baseApk.canRead()) { "Installed base APK is unreadable" }
        require(patchFile.exists() && patchFile.length() >= 32L) { "Delta patch file is invalid" }

        val tempOut = File(outputApk.parentFile, "${outputApk.name}.patch.tmp")
        if (tempOut.exists()) tempOut.delete()

        val digest = MessageDigest.getInstance("SHA-256")
        var writtenBytes = 0L
        val expectedSize: Long
        val headerSha256Hex: String

        try {
            RandomAccessFile(baseApk, "r").use { baseRaf ->
                val baseLen = baseRaf.length()
                DataInputStream(BufferedInputStream(GZIPInputStream(FileInputStream(patchFile)), 64 * 1024)).use { din ->
                    val magic = ByteArray(8)
                    din.readFully(magic)
                    require(magic.contentEquals(MAGIC)) { "Unsupported delta patch magic header" }

                    expectedSize = din.readLong()
                    require(expectedSize in 500_000L..300_000_000L) { "Invalid patched APK size ($expectedSize)" }

                    val headerSha = ByteArray(32)
                    din.readFully(headerSha)
                    headerSha256Hex = headerSha.joinToString("") { "%02x".format(it) }

                    BufferedOutputStream(FileOutputStream(tempOut), 64 * 1024).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val op = din.read()
                            if (op < 0 || op == OP_EOF) break
                            when (op) {
                                OP_COPY -> {
                                    val offset = din.readLong()
                                    var remaining = din.readInt()
                                    require(offset >= 0L && remaining > 0 && offset + remaining <= baseLen) {
                                        "Delta COPY out of bounds ($offset + $remaining > $baseLen)"
                                    }
                                    baseRaf.seek(offset)
                                    while (remaining > 0) {
                                        val chunk = minOf(remaining, buf.size)
                                        baseRaf.readFully(buf, 0, chunk)
                                        out.write(buf, 0, chunk)
                                        digest.update(buf, 0, chunk)
                                        writtenBytes += chunk
                                        remaining -= chunk
                                    }
                                }
                                OP_DATA -> {
                                    var remaining = din.readInt()
                                    require(remaining > 0 && remaining <= 128 * 1024 * 1024) {
                                        "Delta DATA length invalid ($remaining)"
                                    }
                                    while (remaining > 0) {
                                        val chunk = minOf(remaining, buf.size)
                                        din.readFully(buf, 0, chunk)
                                        out.write(buf, 0, chunk)
                                        digest.update(buf, 0, chunk)
                                        writtenBytes += chunk
                                        remaining -= chunk
                                    }
                                }
                                else -> error("Unknown delta opcode: $op")
                            }
                        }
                        out.flush()
                    }
                }
            }

            require(writtenBytes == expectedSize) {
                "Patched APK size mismatch (got $writtenBytes, expected $expectedSize)"
            }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            require(actualSha256.equals(headerSha256Hex, ignoreCase = true)) {
                "Patched APK SHA-256 mismatch (header check failed)"
            }
            if (expectedSha256Hex.isNotBlank()) {
                require(actualSha256.equals(expectedSha256Hex.trim(), ignoreCase = true)) {
                    "Patched APK SHA-256 mismatch (config check failed)"
                }
            }

            if (outputApk.exists()) outputApk.delete()
            if (!tempOut.renameTo(outputApk)) {
                tempOut.copyTo(outputApk, overwrite = true)
                tempOut.delete()
            }
            outputApk
        } catch (t: Throwable) {
            runCatching { tempOut.delete() }
            throw t
        }
    }
}
