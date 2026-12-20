package devs.org.calculator.utils

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.Settings.Secure
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import devs.org.calculator.R
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.database.HiddenFileEntity
import devs.org.calculator.database.HiddenFileRepository
import devs.org.calculator.databinding.BottomSheetEncryptionInfoBinding
import devs.org.calculator.databinding.BottomSheetSetKeyBinding
import devs.org.calculator.databinding.MigrationProgressDialogBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object SecurityUtils {

    const val ENCRYPTED_EXTENSION = ".enc"
    const val DEFAULT_KEY = "encryption_key_default"

    // Magic bytes for the new AES-GCM self-contained format
    private val MAGIC = byteArrayOf('E'.code.toByte(), 'N'.code.toByte(), 'C'.code.toByte(), '3'.code.toByte())
    private const val FORMAT_VERSION: Byte = 1
    private const val FORMAT_VERSION_CHUNKED: Byte = 2

    private const val GCM_TAG_LENGTH_BITS = 128
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val SALT_LENGTH_BYTES = 16
    private const val PBKDF2_ITERATIONS = 10000
    private const val KEY_LENGTH_BITS = 256
    private const val BUFFER_SIZE = 64 * 1024
    private const val CHUNK_SIZE = 1024 * 1024 // 1 MB chunks to avoid OOM on large files
    private const val MAX_EMBEDDED_THUMB_BYTES = 512 * 1024
    private val decryptLock = Any()

    // Legacy parameters
    private const val LEGACY_ALGORITHM = "AES"
    private const val LEGACY_TRANSFORMATION = "AES/CBC/PKCS5Padding"

    data class EncryptedFileMetadata(
        val originalFileName: String,
        val originalExtension: String,
        val fileType: FileManager.FileType
    )

    // ==========================================
    // Key Derivation
    // ==========================================

    fun hasCustomKey(context: Context): Boolean {
        val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
        val customKey = keyStore.getString("custom_key", null)
        return !customKey.isNullOrBlank()
    }

    fun isUsingCustomKey(context: Context): Boolean = hasCustomKey(context)

    fun getCustomKey(context: Context): String? {
        val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
        val customKey = keyStore.getString("custom_key", null)
        return if (!customKey.isNullOrBlank()) customKey else null
    }

    @SuppressLint("HardwareIds")
    fun getDeviceMasterKeyString(context: Context): String {
        val androidId = Secure.getString(
            context.contentResolver,
            Secure.ANDROID_ID
        ) ?: "fallback_id"

        return "${context.packageName}:$androidId:$DEFAULT_KEY"
    }

    fun getMasterKeyString(context: Context): String {
        val customKey = getCustomKey(context)
        if (!customKey.isNullOrEmpty()) {
            return customKey
        }
        return getDeviceMasterKeyString(context)
    }

    private fun derivePbkdf2Key(
        context: Context,
        salt: ByteArray,
        keyOverride: String? = null
    ): SecretKey {
        val password = keyOverride ?: getMasterKeyString(context)
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    @SuppressLint("HardwareIds")
    fun deriveLegacyDeviceKey(context: Context): SecretKey {
        val androidId = Secure.getString(
            context.contentResolver,
            Secure.ANDROID_ID
        ) ?: "fallback_id"

        val rawMaterial = "${context.packageName}:$androidId:$DEFAULT_KEY"
        val digest = MessageDigest.getInstance("SHA-256")
        val keyBytes = digest.digest(rawMaterial.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(keyBytes, LEGACY_ALGORITHM)
    }

    @SuppressLint("HardwareIds")
    fun deriveLegacyKey(context: Context): SecretKey {
        val customKey = getCustomKey(context)
        if (!customKey.isNullOrEmpty()) {
            return try {
                val digest = MessageDigest.getInstance("SHA-256")
                val keyBytes = digest.digest(customKey.toByteArray(Charsets.UTF_8))
                SecretKeySpec(keyBytes, LEGACY_ALGORITHM)
            } catch (_: Exception) {
                deriveLegacyDeviceKey(context)
            }
        }
        return deriveLegacyDeviceKey(context)
    }

    // ==========================================
    // Format Detection
    // ==========================================

    fun isNewFormat(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        return try {
            FileInputStream(file).use { input ->
                val magic = ByteArray(4)
                val read = input.read(magic)
                read == 4 && magic.contentEquals(MAGIC)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isSingleStreamLargeV1(file: File): Boolean {
        if (!file.exists() || file.length() <= 15L * 1024 * 1024) return false
        val isV1 = try {
            FileInputStream(file).use { input ->
                val header = ByteArray(5)
                val read = input.read(header)
                read == 5 &&
                    header[0] == MAGIC[0] &&
                    header[1] == MAGIC[1] &&
                    header[2] == MAGIC[2] &&
                    header[3] == MAGIC[3] &&
                    header[4] == FORMAT_VERSION
            }
        } catch (_: Exception) {
            false
        }
        if (!isV1) return false

        val runtime = Runtime.getRuntime()
        val usedMemory = runtime.totalMemory() - runtime.freeMemory()
        val availableHeap = runtime.maxMemory() - usedMemory
        return availableHeap < (file.length() * 2.2).toLong()
    }

    // ==========================================
    // Metadata Header Inspection (Fast, ~1ms)
    // ==========================================

    fun readMetadataFromEncryptedFile(context: Context, file: File): EncryptedFileMetadata? {
        val meta = attemptReadMetadata(context, file, getMasterKeyString(context))
        if (meta != null) return meta

        if (hasCustomKey(context)) {
            val fallbackKey = getDeviceMasterKeyString(context)
            attemptReadMetadata(context, file, fallbackKey)?.let { return it }
        }
        val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
        val previousKeys = keyStore.getStringSet("previous_custom_keys", emptySet()).orEmpty()
        for (oldKey in previousKeys) {
            if (oldKey.isNotBlank()) {
                attemptReadMetadata(context, file, oldKey)?.let { return it }
            }
        }
        return null
    }

    private fun attemptReadMetadata(context: Context, file: File, masterKey: String): EncryptedFileMetadata? {
        if (!file.exists() || file.length() < (4 + 1 + SALT_LENGTH_BYTES + GCM_IV_LENGTH_BYTES + 4)) {
            return null
        }
        return try {
            FileInputStream(file).use { fis ->
                val dis = DataInputStream(fis)

                val magic = ByteArray(4)
                dis.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return null

                val version = dis.readByte()
                if (version != FORMAT_VERSION && version != FORMAT_VERSION_CHUNKED) return null

                val salt = ByteArray(SALT_LENGTH_BYTES)
                dis.readFully(salt)

                val metaIv = ByteArray(GCM_IV_LENGTH_BYTES)
                dis.readFully(metaIv)

                val metaLen = dis.readInt()
                if (metaLen <= 0 || metaLen > 64 * 1024) return null

                val encMeta = ByteArray(metaLen)
                dis.readFully(encMeta)

                val secretKey = derivePbkdf2Key(context, salt, masterKey)
                val metaCipher = Cipher.getInstance("AES/GCM/NoPadding")
                metaCipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, metaIv))
                val plainMetaBytes = metaCipher.doFinal(encMeta)

                val json = JSONObject(String(plainMetaBytes, Charsets.UTF_8))
                val name = json.optString("name", file.name.removeSuffix(ENCRYPTED_EXTENSION))
                val ext = json.optString("ext", "")
                val typeStr = json.optString("type", "DOCUMENT")
                val fileType = try {
                    FileManager.FileType.valueOf(typeStr)
                } catch (_: Exception) {
                    FileManager.FileType.DOCUMENT
                }

                EncryptedFileMetadata(name, ext, fileType)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun readThumbnailBytesFromEncryptedFile(context: Context, file: File): ByteArray? {
        attemptReadThumbnailBytes(context, file, getMasterKeyString(context))?.let { return it }

        if (hasCustomKey(context)) {
            attemptReadThumbnailBytes(context, file, getDeviceMasterKeyString(context))?.let { return it }
        }
        val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
        val previousKeys = keyStore.getStringSet("previous_custom_keys", emptySet()).orEmpty()
        for (oldKey in previousKeys) {
            if (oldKey.isNotBlank()) {
                attemptReadThumbnailBytes(context, file, oldKey)?.let { return it }
            }
        }
        return null
    }

    private fun attemptReadThumbnailBytes(context: Context, file: File, masterKey: String): ByteArray? {
        if (!file.exists() || file.length() < 64) return null
        return try {
            FileInputStream(file).use { fis ->
                val dis = DataInputStream(fis)
                val magic = ByteArray(4)
                dis.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return null

                val version = dis.readByte()
                if (version != FORMAT_VERSION_CHUNKED) return null

                val salt = ByteArray(SALT_LENGTH_BYTES)
                dis.readFully(salt)

                val metaIv = ByteArray(GCM_IV_LENGTH_BYTES)
                dis.readFully(metaIv)

                val metaLen = dis.readInt()
                if (metaLen <= 0 || metaLen > 64 * 1024) return null
                val encMeta = ByteArray(metaLen)
                dis.readFully(encMeta)

                val thumbLen = dis.readInt()
                if (thumbLen <= 0 || thumbLen > MAX_EMBEDDED_THUMB_BYTES) return null

                val thumbIv = ByteArray(GCM_IV_LENGTH_BYTES)
                dis.readFully(thumbIv)
                val encThumb = ByteArray(thumbLen)
                dis.readFully(encThumb)

                val secretKey = derivePbkdf2Key(context, salt, masterKey)
                val thumbCipher = Cipher.getInstance("AES/GCM/NoPadding")
                thumbCipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, thumbIv))
                thumbCipher.doFinal(encThumb)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractVideoThumbnailJpeg(videoFile: File): ByteArray? {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            var bitmap: android.graphics.Bitmap? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(-1L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 360)
                    ?: retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime()
            } else {
                retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime()
            }
            if (bitmap == null) {
                bitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    android.media.ThumbnailUtils.createVideoThumbnail(videoFile, android.util.Size(360, 360), null)
                } else {
                    @Suppress("DEPRECATION")
                    android.media.ThumbnailUtils.createVideoThumbnail(
                        videoFile.absolutePath,
                        android.provider.MediaStore.Images.Thumbnails.MINI_KIND
                    )
                }
            }
            if (bitmap == null) return null
            val baos = java.io.ByteArrayOutputStream()
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, baos)
            bitmap.recycle()
            val bytes = baos.toByteArray()
            if (bytes.isNotEmpty() && bytes.size <= MAX_EMBEDDED_THUMB_BYTES - 32) bytes else null
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    // ==========================================
    // Encryption (New Format: AES-256-GCM + Header)
    // ==========================================

    fun encryptFile(
        context: Context,
        inputFile: File,
        outputFile: File,
        metadata: EncryptedFileMetadata? = null
    ): Boolean {
        if (!inputFile.exists() || inputFile.length() == 0L) {
            return false
        }

        if (!hasCustomKey(context)) {
            Log.e("SecurityUtils", "Cannot encrypt file: No custom encryption key is set.")
            return false
        }

        val parentDir = outputFile.parentFile ?: inputFile.parentFile ?: context.cacheDir
        val tempOutputFile = File(parentDir, "${outputFile.name}.tmp_${System.currentTimeMillis()}")

        return try {
            val random = SecureRandom()
            val salt = ByteArray(SALT_LENGTH_BYTES).also { random.nextBytes(it) }
            val metaIv = ByteArray(GCM_IV_LENGTH_BYTES).also { random.nextBytes(it) }
            val payloadIv = ByteArray(GCM_IV_LENGTH_BYTES).also { random.nextBytes(it) }

            val secretKey = derivePbkdf2Key(context, salt)

            // 1. Prepare and encrypt metadata
            val origName = metadata?.originalFileName ?: inputFile.name
            val origExt = metadata?.originalExtension ?: getFileExtension(inputFile)
            val fileType = metadata?.fileType ?: detectFileTypeFromBytes(inputFile).second

            val metaJson = JSONObject().apply {
                put("name", origName)
                put("ext", origExt)
                put("type", fileType.name)
            }.toString().toByteArray(Charsets.UTF_8)

            val metaCipher = Cipher.getInstance("AES/GCM/NoPadding")
            metaCipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, metaIv))
            val encMeta = metaCipher.doFinal(metaJson)

            // 1b. Extract and encrypt embedded thumbnail for videos (instant grid previews without decrypting video)
            val plainThumbBytes = if (fileType == FileManager.FileType.VIDEO) {
                extractVideoThumbnailJpeg(inputFile)
            } else null
            val thumbIv: ByteArray?
            val encThumb: ByteArray?
            if (plainThumbBytes != null) {
                thumbIv = ByteArray(GCM_IV_LENGTH_BYTES).also { random.nextBytes(it) }
                val thumbCipher = Cipher.getInstance("AES/GCM/NoPadding")
                thumbCipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, thumbIv))
                encThumb = thumbCipher.doFinal(plainThumbBytes)
            } else {
                thumbIv = null
                encThumb = null
            }

            // 2. Chunk-encrypt file payload (1 MB chunks with isLastChunk AAD binding)
            val payloadCipher = Cipher.getInstance("AES/GCM/NoPadding")

            FileOutputStream(tempOutputFile).use { fos ->
                val dos = DataOutputStream(fos)

                // Write header
                dos.write(MAGIC)
                dos.writeByte(FORMAT_VERSION_CHUNKED.toInt())
                dos.write(salt)
                dos.write(metaIv)
                dos.writeInt(encMeta.size)
                dos.write(encMeta)
                if (encThumb != null && thumbIv != null) {
                    dos.writeInt(encThumb.size)
                    dos.write(thumbIv)
                    dos.write(encThumb)
                } else {
                    dos.writeInt(0)
                }
                dos.write(payloadIv)

                // Encrypt payload in 1 MB chunks
                val totalLen = inputFile.length()
                var totalRead = 0L
                FileInputStream(inputFile).use { fis ->
                    val inBuffer = ByteArray(CHUNK_SIZE)
                    var chunkIndex = 0
                    while (true) {
                        val bytesRead = readUpTo(fis, inBuffer)
                        if (bytesRead <= 0) break
                        totalRead += bytesRead
                        val isLast: Byte = if (totalRead >= totalLen) 1 else 0
                        val chunkIv = deriveChunkIv(payloadIv, chunkIndex)
                        payloadCipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, chunkIv))
                        payloadCipher.updateAAD(chunkAad(chunkIndex, isLast))
                        val encryptedChunk = payloadCipher.doFinal(inBuffer, 0, bytesRead)
                        dos.writeInt(encryptedChunk.size)
                        dos.write(encryptedChunk)
                        chunkIndex++
                    }
                }
                dos.flush()
            }

            if (!tempOutputFile.exists() || tempOutputFile.length() == 0L) {
                if (tempOutputFile.exists()) tempOutputFile.delete()
                return false
            }

            if (outputFile.exists()) {
                outputFile.delete()
            }
            val renamed = tempOutputFile.renameTo(outputFile)
            if (!renamed) {
                tempOutputFile.copyTo(outputFile, overwrite = true)
                tempOutputFile.delete()
            }
            true
        } catch (e: OutOfMemoryError) {
            Log.e("SecurityUtils", "Encryption OOM: ${e.message}")
            if (tempOutputFile.exists()) {
                tempOutputFile.delete()
            }
            false
        } catch (e: Exception) {
            Log.e("SecurityUtils", "Encryption failed: ${e.message}")
            if (tempOutputFile.exists()) {
                tempOutputFile.delete()
            }
            false
        }
    }

    // ==========================================
    // Decryption (Auto-Detects ENC3 vs Legacy CBC)
    // ==========================================

    fun decryptFile(context: Context, inputFile: File, outputFile: File): Boolean {
        if (!inputFile.exists() || inputFile.length() < 16) {
            return false
        }

        // Decrypt strictly one file at a time (1st, then 2nd, then 3rd, ...) to avoid OOM spikes.
        return synchronized(decryptLock) {
            if (isNewFormat(inputFile)) {
                decryptNewFormat(context, inputFile, outputFile)
            } else {
                decryptLegacyFile(context, inputFile, outputFile)
            }
        }
    }

    private fun decryptNewFormat(context: Context, inputFile: File, outputFile: File): Boolean {
        if (attemptDecryptNewFormat(context, inputFile, outputFile, getMasterKeyString(context))) {
            return true
        }
        if (hasCustomKey(context)) {
            val fallbackKey = getDeviceMasterKeyString(context)
            if (attemptDecryptNewFormat(context, inputFile, outputFile, fallbackKey)) {
                return true
            }
        }
        val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
        val previousKeys = keyStore.getStringSet("previous_custom_keys", emptySet()).orEmpty()
        for (oldKey in previousKeys) {
            if (oldKey.isNotBlank() && attemptDecryptNewFormat(context, inputFile, outputFile, oldKey)) {
                return true
            }
        }
        return false
    }

    private fun attemptDecryptNewFormat(
        context: Context,
        inputFile: File,
        outputFile: File,
        masterKey: String
    ): Boolean {
        val parentDir = outputFile.parentFile ?: inputFile.parentFile ?: context.cacheDir
        val tempOutputFile = File(parentDir, "${outputFile.name}.tmp_${System.currentTimeMillis()}")

        return try {
            FileInputStream(inputFile).use { fis ->
                val dis = DataInputStream(fis)

                val magic = ByteArray(4)
                dis.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return false

                val version = dis.readByte()
                if (version != FORMAT_VERSION && version != FORMAT_VERSION_CHUNKED) return false

                val salt = ByteArray(SALT_LENGTH_BYTES)
                dis.readFully(salt)

                val metaIv = ByteArray(GCM_IV_LENGTH_BYTES)
                dis.readFully(metaIv)

                val metaLen = dis.readInt()
                if (metaLen <= 0 || metaLen > 64 * 1024) return false

                // Skip metadata bytes
                val encMeta = ByteArray(metaLen)
                dis.readFully(encMeta)

                if (version == FORMAT_VERSION_CHUNKED) {
                    val thumbLen = dis.readInt()
                    if (thumbLen < 0 || thumbLen > MAX_EMBEDDED_THUMB_BYTES) return false
                    if (thumbLen > 0) {
                        val skipBuf = ByteArray(GCM_IV_LENGTH_BYTES + thumbLen)
                        dis.readFully(skipBuf)
                    }
                }

                val payloadIv = ByteArray(GCM_IV_LENGTH_BYTES)
                dis.readFully(payloadIv)

                val secretKey = derivePbkdf2Key(context, salt, masterKey)
                val payloadCipher = Cipher.getInstance("AES/GCM/NoPadding")

                FileOutputStream(tempOutputFile).use { fos ->
                    if (version == FORMAT_VERSION_CHUNKED) {
                        var chunkLen = try {
                            dis.readInt()
                        } catch (_: java.io.EOFException) {
                            return false
                        }
                        var chunkIndex = 0
                        while (true) {
                            if (chunkLen <= 16 || chunkLen > CHUNK_SIZE + 64) {
                                return false
                            }
                            val encChunk = ByteArray(chunkLen)
                            dis.readFully(encChunk)
                            val nextChunkLen = try {
                                dis.readInt()
                            } catch (_: java.io.EOFException) {
                                -1
                            }
                            val isLast: Byte = if (nextChunkLen == -1) 1 else 0
                            val chunkIv = deriveChunkIv(payloadIv, chunkIndex)
                            payloadCipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, chunkIv))
                            payloadCipher.updateAAD(chunkAad(chunkIndex, isLast))
                            val plainChunk = payloadCipher.doFinal(encChunk)
                            fos.write(plainChunk)
                            if (nextChunkLen == -1) break
                            chunkLen = nextChunkLen
                            chunkIndex++
                        }
                    } else {
                        payloadCipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, payloadIv))
                        val buffer = ByteArray(BUFFER_SIZE)
                        var bytesRead: Int
                        while (fis.read(buffer).also { bytesRead = it } != -1) {
                            val outBuffer = payloadCipher.update(buffer, 0, bytesRead)
                            if (outBuffer != null && outBuffer.isNotEmpty()) {
                                fos.write(outBuffer)
                            }
                        }
                        val finalBytes = payloadCipher.doFinal()
                        if (finalBytes != null && finalBytes.isNotEmpty()) {
                            fos.write(finalBytes)
                        }
                    }
                    fos.flush()
                }
            }

            if (!tempOutputFile.exists() || tempOutputFile.length() == 0L) {
                if (tempOutputFile.exists()) tempOutputFile.delete()
                return false
            }

            if (outputFile.exists()) {
                outputFile.delete()
            }
            val renamed = tempOutputFile.renameTo(outputFile)
            if (!renamed) {
                tempOutputFile.copyTo(outputFile, overwrite = true)
                tempOutputFile.delete()
            }
            true
        } catch (e: OutOfMemoryError) {
            Log.e("SecurityUtils", "attemptDecryptNewFormat OOM: ${e.message}")
            if (tempOutputFile.exists()) {
                tempOutputFile.delete()
            }
            false
        } catch (e: Exception) {
            Log.w("SecurityUtils", "attemptDecryptNewFormat failed: ${e.message}")
            if (tempOutputFile.exists()) {
                tempOutputFile.delete()
            }
            false
        }
    }

    private fun deriveChunkIv(baseIv: ByteArray, chunkIndex: Int): ByteArray {
        val iv = baseIv.copyOf()
        iv[8] = (iv[8].toInt() xor ((chunkIndex ushr 24) and 0xFF)).toByte()
        iv[9] = (iv[9].toInt() xor ((chunkIndex ushr 16) and 0xFF)).toByte()
        iv[10] = (iv[10].toInt() xor ((chunkIndex ushr 8) and 0xFF)).toByte()
        iv[11] = (iv[11].toInt() xor (chunkIndex and 0xFF)).toByte()
        return iv
    }

    private fun chunkAad(chunkIndex: Int, isLastChunk: Byte): ByteArray = byteArrayOf(
        (chunkIndex ushr 24).toByte(),
        (chunkIndex ushr 16).toByte(),
        (chunkIndex ushr 8).toByte(),
        chunkIndex.toByte(),
        isLastChunk
    )

    private fun readUpTo(input: java.io.InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read == -1) break
            total += read
        }
        return total
    }

    private fun decryptLegacyFile(context: Context, inputFile: File, outputFile: File): Boolean {
        // 1. Try with primary legacy key (new custom key if set, device key otherwise)
        val primaryKey = deriveLegacyKey(context)
        if (attemptDecryptLegacy(inputFile, outputFile, primaryKey)) {
            return true
        }

        // 2. If primary key failed, fallback to default legacy device key
        val defaultDeviceKey = deriveLegacyDeviceKey(context)
        if (defaultDeviceKey != primaryKey) {
            Log.d("SecurityUtils", "Legacy decryption with primary key failed. Retrying with legacy device key fallback...")
            if (attemptDecryptLegacy(inputFile, outputFile, defaultDeviceKey)) {
                return true
            }
        }

        return false
    }

    private fun attemptDecryptLegacy(inputFile: File, outputFile: File, secretKey: SecretKey): Boolean {
        val parentDir = outputFile.parentFile ?: inputFile.parentFile ?: return false
        val tempOutputFile = File(parentDir, "${outputFile.name}.tmp_${System.currentTimeMillis()}")

        return try {
            val cipher = Cipher.getInstance(LEGACY_TRANSFORMATION)
            FileInputStream(inputFile).use { input ->
                val iv = ByteArray(16)
                val bytesRead = input.read(iv)
                if (bytesRead != 16) {
                    return false
                }
                cipher.init(Cipher.DECRYPT_MODE, secretKey, IvParameterSpec(iv))

                FileOutputStream(tempOutputFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var bytesReadInner: Int
                    while (input.read(buffer).also { bytesReadInner = it } != -1) {
                        val outBuf = cipher.update(buffer, 0, bytesReadInner)
                        if (outBuf != null && outBuf.isNotEmpty()) {
                            output.write(outBuf)
                        }
                    }
                    val finalBuf = cipher.doFinal()
                    if (finalBuf != null && finalBuf.isNotEmpty()) {
                        output.write(finalBuf)
                    }
                    output.flush()
                }
            }

            if (!tempOutputFile.exists() || tempOutputFile.length() == 0L) {
                if (tempOutputFile.exists()) tempOutputFile.delete()
                return false
            }

            if (outputFile.exists()) {
                outputFile.delete()
            }
            val renamed = tempOutputFile.renameTo(outputFile)
            if (!renamed) {
                tempOutputFile.copyTo(outputFile, overwrite = true)
                tempOutputFile.delete()
            }
            true
        } catch (e: Exception) {
            Log.w("SecurityUtils", "attemptDecryptLegacy failed: ${e.message}")
            if (tempOutputFile.exists()) {
                tempOutputFile.delete()
            }
            false
        }
    }

    // ==========================================
    // Previews (In-Memory First + Safe Cache Wipe)
    // ==========================================

    const val MAX_IN_MEMORY_IMAGE_BYTES = 20L * 1024L * 1024L

    /**
     * Opens a seekable, low-RAM (<3 MB) MediaDataSource backed directly by an ENC3 v2
     * chunked encrypted file. Zero plaintext is ever written to disk.
     * Returns null for non-v2/legacy/invalid files so callers can fall back cleanly.
     */
    fun openEncryptedMediaDataSource(context: Context, inputFile: File): android.media.MediaDataSource? {
        if (!inputFile.exists() || inputFile.length() < 32) return null
        val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
        val previousKeys = keyStore.getStringSet("previous_custom_keys", emptySet()).orEmpty()
        val keys = buildList {
            add(getMasterKeyString(context))
            if (hasCustomKey(context)) add(getDeviceMasterKeyString(context))
            previousKeys.forEach { if (it.isNotBlank()) add(it) }
        }
        for (masterKey in keys) {
            val ds = tryCreateChunkedMediaDataSource(context, inputFile, masterKey)
            if (ds != null) return ds
        }
        return null
    }

    private fun tryCreateChunkedMediaDataSource(
        context: Context,
        inputFile: File,
        masterKey: String
    ): android.media.MediaDataSource? {
        var raf: java.io.RandomAccessFile? = null
        return try {
            raf = java.io.RandomAccessFile(inputFile, "r")
            val fileLen = raf.length()

            val magic = ByteArray(4)
            raf.readFully(magic)
            if (!magic.contentEquals(MAGIC)) { raf.close(); return null }

            val version = raf.readByte()
            if (version != FORMAT_VERSION_CHUNKED) { raf.close(); return null }

            val salt = ByteArray(SALT_LENGTH_BYTES)
            raf.readFully(salt)

            raf.seek(raf.filePointer + GCM_IV_LENGTH_BYTES)
            val metaLen = raf.readInt()
            if (metaLen <= 0 || metaLen > 64 * 1024) { raf.close(); return null }
            raf.seek(raf.filePointer + metaLen)

            val thumbLen = raf.readInt()
            if (thumbLen < 0 || thumbLen > MAX_EMBEDDED_THUMB_BYTES) { raf.close(); return null }
            if (thumbLen > 0) raf.seek(raf.filePointer + GCM_IV_LENGTH_BYTES + thumbLen)

            val payloadIv = ByteArray(GCM_IV_LENGTH_BYTES)
            raf.readFully(payloadIv)

            val secretKey = derivePbkdf2Key(context, salt, masterKey)

            val offsets = ArrayList<Long>()
            val cipherLens = ArrayList<Int>()
            val plainStarts = ArrayList<Long>()
            val plainLens = ArrayList<Int>()
            var totalPlain = 0L

            while (raf.filePointer + 4 <= fileLen) {
                val cLen = raf.readInt()
                if (cLen <= 16 || cLen > CHUNK_SIZE + 64) { raf.close(); return null }
                val cStart = raf.filePointer
                if (cStart + cLen > fileLen) { raf.close(); return null }
                val pLen = cLen - (GCM_TAG_LENGTH_BITS / 8)
                offsets.add(cStart)
                cipherLens.add(cLen)
                plainStarts.add(totalPlain)
                plainLens.add(pLen)
                totalPlain += pLen
                raf.seek(cStart + cLen)
            }
            if (offsets.isEmpty()) { raf.close(); return null }

            val dataSource = ChunkedEncryptedMediaDataSource(
                raf = raf,
                secretKey = secretKey,
                payloadIv = payloadIv,
                chunkOffsets = offsets.toLongArray(),
                chunkCipherLengths = cipherLens.toIntArray(),
                chunkPlainStarts = plainStarts.toLongArray(),
                chunkPlainLengths = plainLens.toIntArray(),
                totalPlainSize = totalPlain
            )

            if (!dataSource.warmFirstChunk()) {
                dataSource.close()
                return null
            }
            dataSource
        } catch (_: Throwable) {
            try { raf?.close() } catch (_: Exception) {}
            null
        }
    }

    private class ChunkedEncryptedMediaDataSource(
        private val raf: java.io.RandomAccessFile,
        private val secretKey: javax.crypto.SecretKey,
        private val payloadIv: ByteArray,
        private val chunkOffsets: LongArray,
        private val chunkCipherLengths: IntArray,
        private val chunkPlainStarts: LongArray,
        private val chunkPlainLengths: IntArray,
        private val totalPlainSize: Long
    ) : android.media.MediaDataSource() {

        private val lock = Any()
        private var closed = false
        private val cache = object : LinkedHashMap<Int, ByteArray>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean {
                return size > 3
            }
        }

        fun warmFirstChunk(): Boolean = synchronized(lock) {
            return getOrDecryptChunk(0) != null
        }

        private fun getOrDecryptChunk(index: Int): ByteArray? {
            if (closed || index < 0 || index >= chunkOffsets.size) return null
            cache[index]?.let { return it }
            return try {
                val enc = ByteArray(chunkCipherLengths[index])
                raf.seek(chunkOffsets[index])
                raf.readFully(enc)
                val isLast: Byte = if (index == chunkOffsets.lastIndex) 1 else 0
                val chunkIv = deriveChunkIv(payloadIv, index)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, chunkIv))
                cipher.updateAAD(chunkAad(index, isLast))
                val plain = cipher.doFinal(enc)
                cache[index] = plain
                plain
            } catch (_: Exception) {
                null
            }
        }

        private fun findChunkIndex(position: Long): Int {
            var lo = 0
            var hi = chunkPlainStarts.lastIndex
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val start = chunkPlainStarts[mid]
                val end = start + chunkPlainLengths[mid]
                when {
                    position < start -> hi = mid - 1
                    position >= end -> lo = mid + 1
                    else -> return mid
                }
            }
            return -1
        }

        override fun getSize(): Long = totalPlainSize

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position < 0 || size == 0) return 0
            if (position >= totalPlainSize) return -1
            synchronized(lock) {
                if (closed) return -1
                val toRead = minOf(size.toLong(), totalPlainSize - position).toInt()
                var copied = 0
                var curPos = position
                while (copied < toRead) {
                    val idx = findChunkIndex(curPos)
                    if (idx < 0) return if (copied > 0) copied else -1
                    val plain = getOrDecryptChunk(idx) ?: return -1
                    val inChunkOffset = (curPos - chunkPlainStarts[idx]).toInt()
                    val available = plain.size - inChunkOffset
                    if (available <= 0) break
                    val copyLen = minOf(available, toRead - copied)
                    System.arraycopy(plain, inChunkOffset, buffer, offset + copied, copyLen)
                    copied += copyLen
                    curPos += copyLen
                }
                return copied
            }
        }

        override fun close() {
            synchronized(lock) {
                if (!closed) {
                    closed = true
                    cache.clear()
                    try { raf.close() } catch (_: Exception) {}
                }
            }
        }
    }

    fun clearPreviewCache(context: Context) {
        try {
            val previewDir = File(context.cacheDir, "previews")
            if (previewDir.exists()) {
                previewDir.deleteRecursively()
            }
            context.cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.startsWith("preview_") || f.name.startsWith("temp_audio") || f.name.startsWith("info_"))) {
                    try { f.delete() } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Decrypts an ENC3 v1/v2 encrypted file directly into a RAM ByteArray without
     * writing any plaintext to disk. Returns null if the file exceeds [maxBytes]
     * (low-RAM safety) or uses legacy format, so callers can fall back gracefully.
     */
    fun decryptBytesToMemory(
        context: Context,
        inputFile: File,
        maxBytes: Long = MAX_IN_MEMORY_IMAGE_BYTES
    ): ByteArray? {
        if (!inputFile.exists() || inputFile.length() < 16 || inputFile.length() > maxBytes) {
            return null
        }
        if (!isNewFormat(inputFile)) return null

        return synchronized(decryptLock) {
            attemptDecryptBytesToMemory(context, inputFile, getMasterKeyString(context), maxBytes)?.let { return it }
            if (hasCustomKey(context)) {
                attemptDecryptBytesToMemory(context, inputFile, getDeviceMasterKeyString(context), maxBytes)?.let { return it }
            }
            val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
            val previousKeys = keyStore.getStringSet("previous_custom_keys", emptySet()).orEmpty()
            for (oldKey in previousKeys) {
                if (oldKey.isNotBlank()) {
                    attemptDecryptBytesToMemory(context, inputFile, oldKey, maxBytes)?.let { return it }
                }
            }
            null
        }
    }

    private fun attemptDecryptBytesToMemory(
        context: Context,
        inputFile: File,
        masterKey: String,
        maxBytes: Long
    ): ByteArray? {
        return try {
            val out = java.io.ByteArrayOutputStream(
                inputFile.length().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            )
            FileInputStream(inputFile).use { fis ->
                val dis = DataInputStream(fis)

                val magic = ByteArray(4)
                dis.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return null

                val version = dis.readByte()
                if (version != FORMAT_VERSION && version != FORMAT_VERSION_CHUNKED) return null

                val salt = ByteArray(SALT_LENGTH_BYTES)
                dis.readFully(salt)

                val metaIv = ByteArray(GCM_IV_LENGTH_BYTES)
                dis.readFully(metaIv)

                val metaLen = dis.readInt()
                if (metaLen <= 0 || metaLen > 64 * 1024) return null

                val encMeta = ByteArray(metaLen)
                dis.readFully(encMeta)

                if (version == FORMAT_VERSION_CHUNKED) {
                    val thumbLen = dis.readInt()
                    if (thumbLen < 0 || thumbLen > MAX_EMBEDDED_THUMB_BYTES) return null
                    if (thumbLen > 0) {
                        val skipBuf = ByteArray(GCM_IV_LENGTH_BYTES + thumbLen)
                        dis.readFully(skipBuf)
                    }
                }

                val payloadIv = ByteArray(GCM_IV_LENGTH_BYTES)
                dis.readFully(payloadIv)

                val secretKey = derivePbkdf2Key(context, salt, masterKey)
                val payloadCipher = Cipher.getInstance("AES/GCM/NoPadding")

                var totalWritten = 0L
                if (version == FORMAT_VERSION_CHUNKED) {
                    var chunkLen = try {
                        dis.readInt()
                    } catch (_: java.io.EOFException) {
                        return null
                    }
                    var chunkIndex = 0
                    while (true) {
                        if (chunkLen <= 16 || chunkLen > CHUNK_SIZE + 64) return null
                        val encChunk = ByteArray(chunkLen)
                        dis.readFully(encChunk)
                        val nextChunkLen = try {
                            dis.readInt()
                        } catch (_: java.io.EOFException) {
                            -1
                        }
                        val isLast: Byte = if (nextChunkLen == -1) 1 else 0
                        val chunkIv = deriveChunkIv(payloadIv, chunkIndex)
                        payloadCipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, chunkIv))
                        payloadCipher.updateAAD(chunkAad(chunkIndex, isLast))
                        val plainChunk = payloadCipher.doFinal(encChunk)
                        totalWritten += plainChunk.size
                        if (totalWritten > maxBytes) return null
                        out.write(plainChunk)
                        if (nextChunkLen == -1) break
                        chunkLen = nextChunkLen
                        chunkIndex++
                    }
                } else {
                    payloadCipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, payloadIv))
                    val buffer = ByteArray(BUFFER_SIZE)
                    var bytesRead: Int
                    while (fis.read(buffer).also { bytesRead = it } != -1) {
                        val outBuffer = payloadCipher.update(buffer, 0, bytesRead)
                        if (outBuffer != null && outBuffer.isNotEmpty()) {
                            totalWritten += outBuffer.size
                            if (totalWritten > maxBytes) return null
                            out.write(outBuffer)
                        }
                    }
                    val finalBytes = payloadCipher.doFinal()
                    if (finalBytes != null && finalBytes.isNotEmpty()) {
                        totalWritten += finalBytes.size
                        if (totalWritten > maxBytes) return null
                        out.write(finalBytes)
                    }
                }
            }
            val result = out.toByteArray()
            if (result.isEmpty()) null else result
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun getDecryptedPreviewFile(context: Context, meta: HiddenFileEntity): File? {
        try {
            val encryptedFile = File(meta.filePath)
            if (!encryptedFile.exists()) {
                Log.e("SecurityUtils", "Encrypted file does not exist: ${meta.filePath}")
                return null
            }

            val previewDir = File(context.cacheDir, "previews")
            if (!previewDir.exists()) {
                previewDir.mkdirs()
            }

            val fileNameHash = (meta.filePath + "_" + encryptedFile.length() + "_" + encryptedFile.lastModified()).hashCode().toString()
            val cachedPreview = File(previewDir, "pre_${fileNameHash}_${meta.fileName}")

            if (cachedPreview.exists() && cachedPreview.length() > 0) {
                return cachedPreview
            }

            val tempPreview = File(previewDir, "pre_${fileNameHash}_${meta.fileName}.tmp")
            val success = decryptFile(context, encryptedFile, tempPreview)

            return if (success && tempPreview.exists() && tempPreview.length() > 0) {
                tempPreview.renameTo(cachedPreview)
                cachedPreview
            } else {
                if (tempPreview.exists()) tempPreview.delete()
                null
            }
        } catch (e: Exception) {
            Log.e("SecurityUtils", "Error in getDecryptedPreviewFile: ${e.message}")
            return null
        }
    }

    fun getDecryptedVideoThumbnail(context: Context, meta: HiddenFileEntity): File? {
        val encryptedFile = File(meta.filePath)
        if (!encryptedFile.exists()) {
            return null
        }

        val previewDir = File(context.cacheDir, "previews")
        if (!previewDir.exists()) {
            previewDir.mkdirs()
        }

        val fileNameHash = (meta.filePath + "_" + encryptedFile.length() + "_" + encryptedFile.lastModified()).hashCode().toString()
        val cachedThumb = File(previewDir, "thumb_${fileNameHash}.jpg")
        if (cachedThumb.exists() && cachedThumb.length() > 0) {
            return cachedThumb
        }

        val rawExt = meta.originalExtension.takeIf { it.isNotBlank() } ?: ".mp4"
        val ext = if (rawExt.startsWith(".")) rawExt else ".$rawExt"
        val tempVideo = File(previewDir, "vthumb_${fileNameHash}_${System.currentTimeMillis()}$ext")
        val tempThumb = File(previewDir, "thumb_${fileNameHash}.jpg.tmp")
        val retriever = android.media.MediaMetadataRetriever()

        return try {
            val decrypted = decryptFile(context, encryptedFile, tempVideo)
            if (!decrypted || !tempVideo.exists() || tempVideo.length() == 0L) {
                return null
            }

            var bitmap: android.graphics.Bitmap? = null
            try {
                retriever.setDataSource(tempVideo.absolutePath)
                bitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(-1L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 360)
                        ?: retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime()
                } else {
                    retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime()
                }
            } catch (e: Exception) {
                Log.w("SecurityUtils", "MediaMetadataRetriever failed for ${meta.fileName}: ${e.message}")
            }

            if (bitmap == null) {
                bitmap = try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        android.media.ThumbnailUtils.createVideoThumbnail(tempVideo, android.util.Size(360, 360), null)
                    } else {
                        @Suppress("DEPRECATION")
                        android.media.ThumbnailUtils.createVideoThumbnail(
                            tempVideo.absolutePath,
                            android.provider.MediaStore.Images.Thumbnails.MINI_KIND
                        )
                    }
                } catch (e: Exception) {
                    Log.w("SecurityUtils", "ThumbnailUtils failed for ${meta.fileName}: ${e.message}")
                    null
                }
            }

            if (bitmap == null) return null

            FileOutputStream(tempThumb).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
            }
            bitmap.recycle()

            if (tempThumb.exists() && tempThumb.length() > 0) {
                tempThumb.renameTo(cachedThumb)
                cachedThumb
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e("SecurityUtils", "Error in getDecryptedVideoThumbnail: ${e.message}")
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
            if (tempVideo.exists()) tempVideo.delete()
            if (tempThumb.exists()) tempThumb.delete()
        }
    }

    fun getUriForPreviewFile(context: Context, file: File): Uri? {
        return try {
            if (!file.exists() || file.length() == 0L) {
                Log.e("SecurityUtils", "Preview file does not exist or is empty: ${file.absolutePath}")
                null
            } else {
                FileProvider.getUriForFile(
                    context,
                    "devs.org.calculator.fileprovider",
                    file
                )
            }
        } catch (e: Exception) {
            Log.e("SecurityUtils", "Error getting URI for preview file: ${e.message}")
            null
        }
    }

    // ==========================================
    // Legacy Migration & File Type Auto-Detection
    // ==========================================

    fun detectFileTypeFromBytes(file: File): Pair<String, FileManager.FileType> {
        if (!file.exists() || file.length() < 4) return Pair(".bin", FileManager.FileType.DOCUMENT)
        return try {
            val header = ByteArray(12)
            FileInputStream(file).use { it.read(header) }

            // JPEG: FF D8 FF
            if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
                Pair(".jpg", FileManager.FileType.IMAGE)
            }
            // PNG: 89 50 4E 47
            else if (header[0] == 0x89.toByte() && header[1] == 0x50.toByte() && header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()) {
                Pair(".png", FileManager.FileType.IMAGE)
            }
            // GIF: GIF8
            else if (header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte()) {
                Pair(".gif", FileManager.FileType.IMAGE)
            }
            // MP4: ....ftyp
            else if (header.size >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()) {
                Pair(".mp4", FileManager.FileType.VIDEO)
            }
            // MP3: ID3 or FF FB
            else if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) {
                Pair(".mp3", FileManager.FileType.AUDIO)
            }
            // PDF: %PDF
            else if (header[0] == 0x25.toByte() && header[1] == 0x50.toByte() && header[2] == 0x44.toByte() && header[3] == 0x46.toByte()) {
                Pair(".pdf", FileManager.FileType.PDF)
            }
            else {
                Pair(".bin", FileManager.FileType.DOCUMENT)
            }
        } catch (_: Exception) {
            Pair(".bin", FileManager.FileType.DOCUMENT)
        }
    }

    fun findLegacyFiles(directory: File): List<File> {
        val result = mutableListOf<File>()
        if (!directory.exists()) return result

        directory.walkTopDown()
            .onEnter { dir ->
                dir == directory || (!dir.name.startsWith(".") && dir.name != FileManager.NOTES_DIR)
            }
            .forEach { file ->
                if (file.isFile && !file.name.startsWith(".") && file.name.endsWith(ENCRYPTED_EXTENSION) && !isNewFormat(file)) {
                    result.add(file)
                }
            }
        return result
    }

    fun migrateFileToNewFormat(
        context: Context,
        legacyFile: File,
        metadata: HiddenFileEntity?
    ): Boolean {
        if (!legacyFile.exists() || isNewFormat(legacyFile)) {
            return true // Already migrated or doesn't exist
        }

        val tempDecrypted = File(legacyFile.parentFile ?: context.cacheDir, "migrate_dec_${System.currentTimeMillis()}.tmp")
        val tempEncrypted = File(legacyFile.parentFile ?: context.cacheDir, "migrate_enc_${System.currentTimeMillis()}.tmp")

        return try {
            // 1. Decrypt legacy file
            val decrypted = decryptLegacyFile(context, legacyFile, tempDecrypted)
            if (!decrypted || !tempDecrypted.exists() || tempDecrypted.length() == 0L) {
                if (tempDecrypted.exists()) tempDecrypted.delete()
                return false
            }

            // 2. Determine metadata
            val origName: String
            val origExt: String
            val fileType: FileManager.FileType

            if (metadata != null) {
                origName = metadata.fileName
                origExt = metadata.originalExtension
                fileType = metadata.fileType
            } else {
                val detected = detectFileTypeFromBytes(tempDecrypted)
                origExt = detected.first
                fileType = detected.second
                val base = legacyFile.name.removeSuffix(ENCRYPTED_EXTENSION)
                origName = if (base.endsWith(origExt, ignoreCase = true)) base else "$base$origExt"
            }

            val metaObj = EncryptedFileMetadata(origName, origExt, fileType)

            // 3. Encrypt with new format
            val encrypted = encryptFile(context, tempDecrypted, tempEncrypted, metaObj)
            if (!encrypted || !tempEncrypted.exists() || tempEncrypted.length() == 0L) {
                if (tempDecrypted.exists()) tempDecrypted.delete()
                if (tempEncrypted.exists()) tempEncrypted.delete()
                return false
            }

            // 4. Atomically replace legacy file
            if (legacyFile.exists()) {
                legacyFile.delete()
            }
            val renamed = tempEncrypted.renameTo(legacyFile)
            if (!renamed) {
                tempEncrypted.copyTo(legacyFile, overwrite = true)
                tempEncrypted.delete()
            }

            // 5. Cleanup
            if (tempDecrypted.exists()) {
                tempDecrypted.delete()
            }
            true
        } catch (e: Exception) {
            Log.e("SecurityUtils", "Failed to migrate ${legacyFile.name}: ${e.message}")
            if (tempDecrypted.exists()) tempDecrypted.delete()
            if (tempEncrypted.exists()) tempEncrypted.delete()
            false
        }
    }

    // ==========================================
    // File Utility Helpers
    // ==========================================

    fun getFileExtension(file: File): String {
        val name = file.name
        val lastDotIndex = name.lastIndexOf('.')
        return if (lastDotIndex > 0) {
            name.substring(lastDotIndex)
        } else {
            ""
        }
    }

    fun changeFileExtension(file: File, newExtension: String): File {
        val name = file.name
        val lastDotIndex = name.lastIndexOf('.')
        val newName = if (lastDotIndex > 0) {
            name.substring(0, lastDotIndex) + newExtension
        } else {
            name + newExtension
        }
        return File(file.parent, newName)
    }

    // ==========================================
    // Custom Key Management
    // ==========================================

    fun setCustomKey(context: Context, key: String): Boolean {
        return try {
            val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
            val existingKey = keyStore.getString("custom_key", null)
            val prevKeys = keyStore.getStringSet("previous_custom_keys", emptySet())?.toMutableSet() ?: mutableSetOf()
            if (!existingKey.isNullOrBlank() && existingKey != key) {
                prevKeys.add(existingKey)
            }
            keyStore.edit().apply {
                putString("custom_key", key)
                putStringSet("previous_custom_keys", prevKeys)
                putBoolean("use_custom_key", true)
                apply()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clearCustomKey(context: Context) {
        val keyStore = context.getSharedPreferences("keystore", Context.MODE_PRIVATE)
        keyStore.edit().apply {
            remove("custom_key")
            putBoolean("use_custom_key", false)
            apply()
        }
        val prefs = context.getSharedPreferences("Settings", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("encryption", false).apply()
    }

    // ==========================================
    // Encryption Info & Set Key Bottom Sheets
    // ==========================================

    fun showSetKeyBottomSheet(
        activity: Activity,
        title: String? = null,
        subtitle: String? = null,
        isForMigration: Boolean = false,
        onKeySet: (String) -> Unit = {},
        onDismissed: () -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        if (!isForMigration) {
            val hiddenDir = File(Environment.getExternalStorageDirectory(), FileManager.HIDDEN_DIR)
            val legacyFiles = findLegacyFiles(hiddenDir)

            if (legacyFiles.isNotEmpty()) {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(activity.getString(R.string.migration_required_before_key_title))
                    .setMessage(activity.getString(R.string.migration_required_before_key_desc))
                    .setPositiveButton(activity.getString(R.string.migrate_old_files_now)) { _, _ ->
                        showMigrationBottomSheet(activity, legacyFiles) {
                            showSetKeyBottomSheet(activity, title, subtitle, isForMigration = false, onKeySet = onKeySet, onDismissed = onDismissed)
                        }
                    }
                    .setNegativeButton(activity.getString(R.string.cancel)) { _, _ ->
                        onDismissed()
                    }
                    .setOnCancelListener {
                        onDismissed()
                    }
                    .show()
                return
            }
        }

        if (!hasCustomKey(activity)) {
            // First time setting key: show educational info sheet first!
            showEncryptionInfoBottomSheet(
                activity = activity,
                onProceed = {
                    showKeyInputDialog(activity, title, subtitle, onKeySet, onDismissed)
                },
                onDismissed = onDismissed
            )
        } else {
            // Key already configured: open change key dialog directly
            showKeyInputDialog(activity, title, subtitle, onKeySet, onDismissed)
        }
    }

    fun showEncryptionInfoBottomSheet(
        activity: Activity,
        onProceed: () -> Unit,
        onDismissed: () -> Unit = {}
    ) {
        val bottomSheet = BottomSheetDialog(activity)
        bottomSheet.expandFully()
        val binding = BottomSheetEncryptionInfoBinding.inflate(activity.layoutInflater)
        bottomSheet.setContentView(binding.root)

        var proceeded = false

        binding.btnProceedSetKey.setOnClickListener {
            proceeded = true
            bottomSheet.dismiss()
            onProceed()
        }

        binding.btnCloseInfo.setOnClickListener {
            bottomSheet.dismiss()
        }

        bottomSheet.setOnDismissListener {
            if (!proceeded) {
                onDismissed()
            }
        }

        bottomSheet.show()
    }

    private fun showKeyInputDialog(
        activity: Activity,
        title: String? = null,
        subtitle: String? = null,
        onKeySet: (String) -> Unit = {},
        onDismissed: () -> Unit = {}
    ) {
        val bottomSheet = BottomSheetDialog(activity)
        bottomSheet.expandFully()
        val binding = BottomSheetSetKeyBinding.inflate(activity.layoutInflater)
        bottomSheet.setContentView(binding.root)

        val isKeyAlreadySet = hasCustomKey(activity)

        if (title != null) {
            binding.tvKeyTitle.text = title
        } else if (isKeyAlreadySet) {
            binding.tvKeyTitle.text = activity.getString(R.string.change_encryption_key)
        } else {
            binding.tvKeyTitle.text = activity.getString(R.string.set_custom_encryption_key)
        }

        if (subtitle != null) {
            binding.tvKeySubtitle.text = subtitle
        }

        if (isKeyAlreadySet) {
            binding.btnDeleteKey.visibility = View.VISIBLE
            binding.btnDeleteKey.setOnClickListener {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(activity.getString(R.string.delete_key))
                    .setMessage(activity.getString(R.string.delete_key_confirmation))
                    .setPositiveButton(activity.getString(R.string.delete_key)) { _, _ ->
                        clearCustomKey(activity)
                        Toast.makeText(activity, activity.getString(R.string.custom_encryption_key_cleared), Toast.LENGTH_SHORT).show()
                        bottomSheet.dismiss()
                        onDismissed()
                    }
                    .setNegativeButton(activity.getString(R.string.cancel), null)
                    .show()
            }
        } else {
            binding.btnDeleteKey.visibility = View.GONE
        }

        var keyWasSaved = false

        binding.btnSaveKey.setOnClickListener {
            val key = binding.etKeyInput.text?.toString()?.trim() ?: ""
            val confirm = binding.etConfirmKeyInput.text?.toString()?.trim() ?: ""

            binding.tilKeyInput.error = null
            binding.tilConfirmKeyInput.error = null

            if (key.isEmpty()) {
                binding.tilKeyInput.error = activity.getString(R.string.key_cannot_be_empty)
                return@setOnClickListener
            }

            if (key != confirm) {
                binding.tilConfirmKeyInput.error = activity.getString(R.string.keys_do_not_match)
                return@setOnClickListener
            }

            if (setCustomKey(activity, key)) {
                keyWasSaved = true
                bottomSheet.dismiss()
                DialogUtil.showPasswordBackupBottomSheet(
                    activity = activity,
                    password = key,
                    title = activity.getString(R.string.backup_encryption_password_title),
                    message = activity.getString(R.string.backup_encryption_password_desc),
                    onConfirmed = {
                        Toast.makeText(activity, activity.getString(R.string.custom_key_set_successfully), Toast.LENGTH_SHORT).show()
                        onKeySet(key)
                    }
                )
            } else {
                Toast.makeText(activity, activity.getString(R.string.failed_to_set_custom_key), Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnCancelKey.setOnClickListener {
            bottomSheet.dismiss()
        }

        bottomSheet.setOnDismissListener {
            if (!keyWasSaved) {
                onDismissed()
            }
        }

        bottomSheet.show()
    }

    // ==========================================
    // Migration Bottom Sheet & Execution
    // ==========================================

    fun showMigrationBottomSheet(
        activity: Activity,
        legacyFiles: List<File>,
        onMigrationComplete: () -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed || legacyFiles.isEmpty()) return

        val bottomSheet = BottomSheetDialog(activity)
        bottomSheet.expandFully()
        val view = activity.layoutInflater.inflate(R.layout.bottom_sheet_migration, null)
        bottomSheet.setContentView(view)

        view.findViewById<View>(R.id.btnMigrateNow).setOnClickListener {
            bottomSheet.dismiss()
            if (!hasCustomKey(activity)) {
                showSetKeyBottomSheet(
                    activity = activity,
                    title = activity.getString(R.string.encryption_key_required_title),
                    subtitle = activity.getString(R.string.encryption_key_required_message),
                    isForMigration = true,
                    onKeySet = {
                        startMigration(activity, legacyFiles, onMigrationComplete)
                    },
                    onDismissed = {
                        onMigrationComplete()
                    }
                )
            } else {
                startMigration(activity, legacyFiles, onMigrationComplete)
            }
        }

        view.findViewById<View>(R.id.btnLater).setOnClickListener {
            bottomSheet.dismiss()
        }

        bottomSheet.show()
    }

    fun startMigration(
        activity: Activity,
        legacyFiles: List<File>,
        onMigrationComplete: () -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val dialogBinding = MigrationProgressDialogBinding.inflate(activity.layoutInflater)
        val progressDialog = MaterialAlertDialogBuilder(activity)
            .setView(dialogBinding.root)
            .setCancelable(false)
            .create()

        dialogBinding.title.text = activity.getString(R.string.migrating_files)
        dialogBinding.subtitle.text = activity.getString(R.string.migrating_progress, 0, legacyFiles.size)
        dialogBinding.progressBar.isIndeterminate = false
        dialogBinding.progressBar.max = legacyFiles.size
        dialogBinding.progressBar.progress = 0
        progressDialog.show()

        val hiddenFileRepository = HiddenFileRepository(AppDatabase.getDatabase(activity).hiddenFileDao())

        CoroutineScope(Dispatchers.IO).launch {
            var successCount = 0
            var failCount = 0

            legacyFiles.forEachIndexed { index, file ->
                val meta = hiddenFileRepository.getHiddenFileByPath(file.absolutePath)
                val success = migrateFileToNewFormat(activity, file, meta)
                if (success) {
                    successCount++
                } else {
                    failCount++
                }

                withContext(Dispatchers.Main) {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        dialogBinding.subtitle.text = activity.getString(R.string.migrating_progress, index + 1, legacyFiles.size)
                        dialogBinding.progressBar.progress = index + 1
                    }
                }
            }

            withContext(Dispatchers.Main) {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    try {
                        progressDialog.dismiss()
                    } catch (_: Exception) {}
                    val message = if (failCount == 0) {
                        activity.getString(R.string.migration_completed)
                    } else {
                        activity.getString(R.string.migration_partial_result, successCount, failCount)
                    }
                    Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
                }
                onMigrationComplete()
            }
        }
    }
}
