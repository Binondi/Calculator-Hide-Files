package devs.org.calculator.utils

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.appcompat.app.AlertDialog
import androidx.core.app.ActivityCompat
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import devs.org.calculator.CalculatorApp
import devs.org.calculator.R
import devs.org.calculator.callbacks.FileProcessCallback
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.database.HiddenFileEntity
import devs.org.calculator.database.HiddenFileRepository
import devs.org.calculator.databinding.EncryptionProgressDialogBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class FileManager(private val context: Context, private val lifecycleOwner: LifecycleOwner) {
    private val intentSenderLauncher: ActivityResultLauncher<IntentSenderRequest>? =
        if (lifecycleOwner is androidx.activity.ComponentActivity &&
            !lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        ) {
            lifecycleOwner.registerForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
            ) { _ -> }
        } else {
            null
        }
    val intent = Intent()
    val hiddenFileRepository: HiddenFileRepository by lazy {
        HiddenFileRepository(AppDatabase.getDatabase(context).hiddenFileDao())
    }

    companion object {
        const val HIDDEN_DIR = ".CalculatorHide"
        const val IMAGES_DIR = "images"
        const val VIDEOS_DIR = "videos"
        const val AUDIO_DIR = "audio"
        const val DOCS_DIR = "documents"
        const val NOTES_DIR = "notes"
        const val ENCRYPTED_EXTENSION = ".enc"

        fun getFileType(file: File): FileType {
            val extension = file.extension.lowercase()
            return when (extension) {
                "jpg", "jpeg", "jpe", "jfif", "pjpeg", "pjp",
                "png", "gif", "bmp", "dib", "webp",
                "heic", "heif", "avif",
                "tif", "tiff", "ico",
                "dng", "raw", "cr2", "nef", "arw", "rw2", "orf", "sr2" -> FileType.IMAGE
                "mp4", "avi", "mkv", "mov", "wmv", "flv", "webm", "3gp" -> FileType.VIDEO
                "mp3", "wav", "flac", "aac", "ogg", "m4a", "opus", "wma", "amr", "3ga", "mid", "midi" -> FileType.AUDIO
                "txt" -> FileType.NOTE
                "pdf" -> FileType.PDF
                else -> FileType.DOCUMENT
            }
        }

        fun isGifFile(
            file: File,
            displayName: String? = null,
            extensionOverride: String? = null
        ): Boolean {
            val ext = extensionOverride
                ?.trim()
                ?.removePrefix(".")
                ?.lowercase()
                ?.takeIf { it.isNotEmpty() }
                ?: displayName?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotEmpty() }
                ?: file.name.removeSuffix(ENCRYPTED_EXTENSION).substringAfterLast('.', "").lowercase()
            return ext == "gif"
        }

        fun resolveExtensionFromUri(context: Context, uri: Uri, mimeType: String?): String {
            val fromMimeMap = mimeType?.let {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(it)
            }?.takeIf { it.isNotBlank() }
            if (fromMimeMap != null) return fromMimeMap.lowercase()

            val fromKnownMime = when (mimeType?.lowercase()) {
                "image/jpeg", "image/pjpeg" -> "jpg"
                "image/png" -> "png"
                "image/gif" -> "gif"
                "image/webp" -> "webp"
                "image/heic", "image/heic-sequence" -> "heic"
                "image/heif", "image/heif-sequence" -> "heif"
                "image/avif" -> "avif"
                "image/bmp", "image/x-ms-bmp" -> "bmp"
                "image/tiff", "image/tif" -> "tiff"
                "image/x-icon", "image/vnd.microsoft.icon" -> "ico"
                "image/x-adobe-dng" -> "dng"
                else -> null
            }
            if (fromKnownMime != null) return fromKnownMime

            val nameFromUri = try {
                FileName(context).getFileNameFromUri(uri)
            } catch (_: Exception) {
                null
            }
            return nameFromUri?.substringAfterLast('.', "")?.lowercase()
                ?.takeIf { it.isNotBlank() && it != nameFromUri.lowercase() }
                ?: ""
        }
    }

    private var progressDialog: AlertDialog? = null

    init {
        lifecycleOwner.lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                dismissProgressDialog()
            }
        })
    }

    private fun showProgressDialog(titleResId: Int) {
        val act = context as? Activity
        if (act != null && (act.isFinishing || act.isDestroyed)) return
        dismissProgressDialog()
        val binding = EncryptionProgressDialogBinding.inflate(LayoutInflater.from(context))
        binding.title.text = context.getString(titleResId)
        progressDialog = MaterialAlertDialogBuilder(context)
            .setView(binding.root)
            .setCancelable(false)
            .create()
        progressDialog?.show()
    }

    private fun dismissProgressDialog() {
        try {
            if (progressDialog?.isShowing == true) {
                progressDialog?.dismiss()
            }
        } catch (_: Exception) {
        }
        progressDialog = null
    }


    fun getHiddenDirectory(): File {
        val dir = File(Environment.getExternalStorageDirectory(), HIDDEN_DIR)
        if (!dir.exists()) {
            val created = dir.mkdirs()
            if (!created) {
                throw RuntimeException(
                    context.getString(
                        R.string.failed_to_create_hidden_directory,
                        dir.absolutePath
                    ))
            }
            val nomediaFile = File(dir, ".nomedia")
            if (!nomediaFile.exists()) {
                nomediaFile.createNewFile()
            }
        }
        return dir
    }

    fun getFilesInHiddenDirFromFolder(type: FileType, folder: String): List<File> {
        val typeDir = File(folder)
        if (!typeDir.exists()) {
            typeDir.mkdirs()
            File(typeDir, ".nomedia").createNewFile()
        }
        return typeDir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") } ?: emptyList()
    }

    private fun copyFileToHiddenDir(
        uri: Uri,
        folderName: File,
        currentDir: File? = null,
        deleteOriginal: Boolean = true
    ): File? {
        return try {
            val contentResolver = context.contentResolver

            // Get the target directory (i am using the current opened folder as target folder)
            val targetDir = folderName
            
            // Ensure target directory exists and has .nomedia file
            if (!targetDir.exists()) {
                targetDir.mkdirs()
                File(targetDir, ".nomedia").createNewFile()
            }

            // Create unique target file to avoid millisecond collisions
            val mimeType = contentResolver.getType(uri)
            val extension = resolveExtensionFromUri(context, uri, mimeType)
            val extSuffix = if (extension.isNotEmpty()) ".$extension" else ""
            val baseTs = System.currentTimeMillis()
            var fileName = "${baseTs}${extSuffix}"
            var targetFile = File(targetDir, fileName)
            var counter = 1
            while (targetFile.exists() || File(targetDir, "${targetFile.name}$ENCRYPTED_EXTENSION").exists()) {
                fileName = "${baseTs}_${counter++}${extSuffix}"
                targetFile = File(targetDir, fileName)
            }

            // Copy file using DocumentFile
            contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            // Verify copy success
            if (!targetFile.exists()) {
                throw Exception("File copy failed — target file does not exist.")
            }

            // Allow 0 KB files; create placeholder if needed
            if (targetFile.length() == 0L) {
                Log.w("FileManager", "Copied 0 KB file: ${targetFile.name}")
                if (!targetFile.exists()) targetFile.createNewFile()
            }


            // Media scan the new file to hide it
            val mediaScanIntent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
            mediaScanIntent.data = Uri.fromFile(targetDir)
            context.sendBroadcast(mediaScanIntent)

            val fileNameHelper = FileName(context)
            val originalName = fileNameHelper.getFileNameFromUri(uri) ?: targetFile.name
            val originalPath = fileNameHelper.getOriginalPathFromUri(uri)
            VaultMetadataStore.saveMetadata(targetFile, originalName, originalPath)

            if (deleteOriginal) {
                lifecycleOwner.lifecycleScope.launch {
                    deletePhotoFromExternalStorage(uri)
                }
            }
            targetFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    fun copyFileToNormalDir(
        uri: Uri,
        originalName: String? = null,
        originalPath: String? = null
    ): File? {
        return try {
            val contentResolver = context.contentResolver

            val originalParent = originalPath
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it).parentFile }
                ?.takeIf { it.exists() || it.mkdirs() }

            val targetDir = originalParent
                ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            targetDir.mkdirs()

            val mimeType = contentResolver.getType(uri)
            val fallbackExt = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: ""
            val rawDesiredName = originalName?.takeIf { it.isNotBlank() }
                ?: originalPath?.takeIf { it.isNotBlank() }?.let { File(it).name }
                ?: if (fallbackExt.isNotEmpty()) "${System.currentTimeMillis()}.$fallbackExt" else "${System.currentTimeMillis()}"
            val desiredName = File(rawDesiredName).name.ifBlank { "${System.currentTimeMillis()}" }

            var targetFile = File(targetDir, desiredName)
            if (targetFile.exists()) {
                val base = targetFile.nameWithoutExtension
                val ext = targetFile.extension
                var counter = 1
                while (targetFile.exists()) {
                    val numbered = if (ext.isNotEmpty()) "${base}_$counter.$ext" else "${base}_$counter"
                    targetFile = File(targetDir, numbered)
                    counter++
                }
            }

            // Copy file using DocumentFile
            contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            // Verify copy success
            if (!targetFile.exists()) {
                throw Exception("File copy failed")
            }

            // Media scan the new file to hide it
            val mediaScanIntent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
            mediaScanIntent.data = Uri.fromFile(targetDir)
            context.sendBroadcast(mediaScanIntent)

            lifecycleOwner.lifecycleScope.launch {
                deletePhotoFromExternalStorage(uri)
            }
            targetFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    suspend fun deletePhotoFromExternalStorage(photoUri: Uri) {
        withContext(Dispatchers.IO) {
            try {
                // First try to delete using DocumentFile
                val documentFile = DocumentFile.fromSingleUri(context, photoUri)
                if (documentFile?.exists() == true && documentFile.canWrite()) {
                    documentFile.delete()
                    return@withContext
                }

                // If DocumentFile approach fails, try content resolver
                try {
                    context.contentResolver.delete(photoUri, null, null)
                } catch (e: SecurityException) {
                    // Handle security exception for Android 10 and above
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val intentSender = when {
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                                MediaStore.createDeleteRequest(context.contentResolver, listOf(photoUri)).intentSender
                            }
                            else -> {
                                val recoverableSecurityException = e as? RecoverableSecurityException
                                recoverableSecurityException?.userAction?.actionIntent?.intentSender
                            }
                        }
                        intentSender?.let { sender ->
                            withContext(Dispatchers.Main) {
                                (context.applicationContext as? CalculatorApp)?.isWaitingForResult = true
                                if (intentSenderLauncher != null) {
                                    intentSenderLauncher.launch(
                                        IntentSenderRequest.Builder(sender).build()
                                    )
                                } else if (context is Activity) {
                                    context.startIntentSenderForResult(sender, 1001, null, 0, 0, 0)
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        "Error hiding/un-hiding file: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }



    class FileName(private val context: Context) {
        fun getFileNameFromUri(uri: Uri): String? {
            val contentResolver = context.contentResolver
            var fileName: String? = null

            if (uri.scheme == "content") {
                val cursor = contentResolver.query(uri, null, null, null, null)
                cursor?.use {
                    if (it.moveToFirst()) {
                        val nameIndex = it.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                        if (nameIndex != -1) {
                            fileName = it.getString(nameIndex)
                        }
                    }
                }
            } else if (uri.scheme == "file") {
                fileName = File(uri.path ?: "").name
            }

            return fileName
        }

        fun getOriginalPathFromUri(uri: Uri): String? {
            if (uri.scheme == "file") {
                return uri.path
            }
            if (uri.scheme != "content") return null

            return try {
                if (DocumentsContract.isDocumentUri(context, uri)) {
                    val docId = DocumentsContract.getDocumentId(uri)
                    when (uri.authority) {
                        "com.android.externalstorage.documents" -> {
                            val parts = docId.split(":", limit = 2)
                            if (parts.size == 2) {
                                val type = parts[0]
                                val relPath = parts[1]
                                if ("primary".equals(type, ignoreCase = true)) {
                                    return File(Environment.getExternalStorageDirectory(), relPath).absolutePath
                                } else {
                                    val sdCandidate = File("/storage/$type/$relPath")
                                    if (sdCandidate.exists() || sdCandidate.parentFile?.exists() == true) {
                                        return sdCandidate.absolutePath
                                    }
                                }
                            }
                        }
                        "com.android.providers.downloads.documents" -> {
                            if (docId.startsWith("raw:")) {
                                val rawPath = docId.removePrefix("raw:")
                                if (rawPath.isNotBlank()) return rawPath
                            }
                            val numericId = docId.removePrefix("msf:").removePrefix("msd:").toLongOrNull()
                            if (numericId != null) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    queryMediaStorePath(
                                        ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, numericId)
                                    )?.let { return it }
                                }
                                queryMediaStorePath(
                                    ContentUris.withAppendedId(
                                        Uri.parse("content://downloads/public_downloads"),
                                        numericId
                                    )
                                )?.let { return it }
                                queryMediaStorePath(
                                    MediaStore.Files.getContentUri("external"),
                                    "${MediaStore.MediaColumns._ID}=?",
                                    arrayOf(numericId.toString())
                                )?.let { return it }
                            }
                        }
                        "com.android.providers.media.documents" -> {
                            val parts = docId.split(":", limit = 2)
                            if (parts.size == 2) {
                                val contentUri = when (parts[0]) {
                                    "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                                    "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                                    "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                                    else -> MediaStore.Files.getContentUri("external")
                                }
                                queryMediaStorePath(
                                    contentUri,
                                    "${MediaStore.MediaColumns._ID}=?",
                                    arrayOf(parts[1])
                                )?.let { return it }
                            }
                        }
                    }
                }
                queryMediaStorePath(uri)
            } catch (_: Exception) {
                null
            }
        }

        private fun queryMediaStorePath(
            uri: Uri,
            selection: String? = null,
            selectionArgs: Array<String>? = null
        ): String? {
            return try {
                val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    arrayOf(
                        MediaStore.MediaColumns.DATA,
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        MediaStore.MediaColumns.DISPLAY_NAME
                    )
                } else {
                    arrayOf(MediaStore.MediaColumns.DATA)
                }
                context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) return null
                    val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (dataIdx != -1) {
                        val dataPath = cursor.getString(dataIdx)
                        if (!dataPath.isNullOrBlank()) return dataPath
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                        val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                        val rel = if (relIdx != -1) cursor.getString(relIdx) else null
                        val name = if (nameIdx != -1) cursor.getString(nameIdx) else null
                        if (!rel.isNullOrBlank() && !name.isNullOrBlank()) {
                            return File(Environment.getExternalStorageDirectory(), "$rel$name").absolutePath
                        }
                    }
                    null
                }
            } catch (_: Exception) {
                null
            }
        }

    }
    class FileManager{
        fun getContentUriImage(context: Context, file: File): Uri? {

            // Query MediaStore for the file
            val projection = arrayOf(MediaStore.MediaColumns._ID)
            val selection = "${MediaStore.MediaColumns.DATA} = ?"
            val selectionArgs = arrayOf(file.absolutePath)
            val queryUri = MediaStore.Files.getContentUri("external")

            context.contentResolver.query(queryUri, projection, selection, selectionArgs, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    return Uri.withAppendedPath(queryUri, id.toString())
                }
            }

            // If the file is not found in MediaStore, fallback to FileProvider for hidden files
            return if (file.exists()) {
                FileProvider.getUriForFile(context, "devs.org.calculator.fileprovider", file)
            } else {
                null
            }
        }

    }


    fun askPermission(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    (activity.applicationContext as? CalculatorApp)?.isWaitingForResult = true
                    activity.startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(activity, "Unable to open settings. Please grant permission manually.", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            // For Android 10 and below
            (activity.application as? CalculatorApp)?.isWaitingForResult = true
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE),
                6767
            )
        }
    }

    suspend fun processMultipleFiles(
        uriList: List<Uri>,
        targetFolder: File,
        callback: FileProcessCallback,
        currentDir: File? = null,
        deleteOriginal: Boolean = true
    ) {
        withContext(Dispatchers.IO) {
            val copiedFiles = mutableListOf<File>()
            for (uri in uriList) {
                try {
                    val file = copyFileToHiddenDir(uri, targetFolder, currentDir, deleteOriginal)
                    file?.let { copiedFiles.add(it) }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            delay(500)
            
            withContext(Dispatchers.Main) {
                if (copiedFiles.isNotEmpty()) {
                    callback.onFilesProcessedSuccessfully(copiedFiles)
                } else {
                    callback.onFileProcessFailed()
                }
            }
        }
    }

    fun getFileType(file: File): FileType = Companion.getFileType(file)


    enum class FileType(val dirName: String) {
        IMAGE(IMAGES_DIR),
        VIDEO(VIDEOS_DIR),
        AUDIO(AUDIO_DIR),
        DOCUMENT(DOCS_DIR),
        NOTE(NOTES_DIR),
        PDF(DOCS_DIR),
        ALL("all")
    }

    fun performEncryption(selectedFiles: List<File>,onEncryptionEnded :(MutableMap<File, File>)-> Unit) {
        showProgressDialog(R.string.encrypting_files)
        lifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            var successCount = 0
            var failCount = 0
            val encryptedFiles = mutableMapOf<File, File>()

            try {
                for (file in selectedFiles) {
                    try {
                        val hiddenFile = hiddenFileRepository.getHiddenFileByPath(file.absolutePath)
                        if (hiddenFile?.isEncrypted == true) continue
                        val originalExtension = ".${file.extension.lowercase()}"
                        val fileType = getFileType(file)
                        val encryptedFile = SecurityUtils.changeFileExtension(file, ENCRYPTED_EXTENSION)
                        val originDisplayName = VaultMetadataStore.getMetadata(file)?.originalName?.takeIf { it.isNotBlank() } ?: file.name
                        val metadata = SecurityUtils.EncryptedFileMetadata(
                            originalFileName = originDisplayName,
                            originalExtension = originalExtension,
                            fileType = fileType
                        )
                        if (SecurityUtils.encryptFile(context, file, encryptedFile, metadata)) {
                            if (encryptedFile.exists()) {
                                VaultMetadataStore.renameKey(file, encryptedFile)
                                if (hiddenFile == null){
                                    hiddenFileRepository.insertHiddenFile(
                                        HiddenFileEntity(
                                            filePath = encryptedFile.absolutePath,
                                            isEncrypted = true,
                                            encryptedFileName = encryptedFile.name,
                                            fileType = fileType,
                                            fileName = file.name,
                                            originalExtension = originalExtension
                                        )
                                    )
                                }else{
                                    hiddenFileRepository.updateEncryptionStatus(
                                        filePath = hiddenFile.filePath,
                                        newFilePath = encryptedFile.absolutePath,
                                        encryptedFileName = encryptedFile.name,
                                        isEncrypted = true
                                    )
                                }
                                if (file.delete()) {
                                    encryptedFiles[file] = encryptedFile
                                    successCount++
                                } else {
                                    failCount++
                                }
                            } else {
                                failCount++
                            }
                        } else {
                            failCount++
                        }
                    } catch (e: Exception) {
                        failCount++
                    }
                }
            } finally {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                    dismissProgressDialog()
                }
            }

            withContext(Dispatchers.Main) {
                when {
                    successCount > 0 && failCount == 0 -> {
                        Toast.makeText(context, "Files encrypted successfully", Toast.LENGTH_SHORT).show()
                        onEncryptionEnded(encryptedFiles)
                    }
                    successCount > 0 && failCount > 0 -> {
                        Toast.makeText(context, "Some files could not be encrypted", Toast.LENGTH_SHORT).show()
                        onEncryptionEnded(encryptedFiles)
                    }
                    else -> {
                        Toast.makeText(context, "Failed to encrypt files", Toast.LENGTH_SHORT).show()
                        onEncryptionEnded(encryptedFiles)
                    }
                }
            }
        }
    }

    fun performDecryption(
        selectedFiles: List<File>,
        forcedType: FileType? = null,
        forcedExtension: String? = null,
        onDecryptionEnded: (MutableMap<File, File>) -> Unit
    ) {
        showProgressDialog(R.string.decrypting_files)
        lifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            var successCount = 0
            var failCount = 0
            val decryptedFiles = mutableMapOf<File, File>()

            for (file in selectedFiles) {
                try {
                    val hiddenFile = hiddenFileRepository.getHiddenFileByPath(file.absolutePath)
                    val headerMeta = if (file.name.endsWith(ENCRYPTED_EXTENSION)) {
                        SecurityUtils.readMetadataFromEncryptedFile(context, file)
                    } else null
                    
                    val extension = hiddenFile?.originalExtension ?: headerMeta?.originalExtension ?: forcedExtension ?: when (forcedType) {
                        FileType.IMAGE -> ".jpg"
                        FileType.VIDEO -> ".mp4"
                        FileType.AUDIO -> ".mp3"
                        FileType.DOCUMENT -> ".pdf"
                        FileType.NOTE -> ".txt"
                        else -> ".txt"
                    }
                    val typeToUse = hiddenFile?.fileType ?: headerMeta?.fileType ?: forcedType ?: FileType.DOCUMENT
                    val targetName = headerMeta?.originalFileName

                    if (hiddenFile?.isEncrypted == true || (file.name.endsWith(ENCRYPTED_EXTENSION) && hiddenFile == null)) {
                        val parentDir = file.parentFile ?: file.parent?.let { File(it) }
                        val safeTargetName = targetName?.takeIf { it.isNotBlank() }?.let { File(it).name }
                        var decryptedFile = if (!safeTargetName.isNullOrBlank()) {
                            File(parentDir, safeTargetName)
                        } else {
                            SecurityUtils.changeFileExtension(file, extension)
                        }
                        if (decryptedFile.exists()) {
                            val base = decryptedFile.nameWithoutExtension
                            val ext = decryptedFile.extension
                            var counter = 1
                            while (decryptedFile.exists()) {
                                val nextName = if (ext.isNotEmpty()) "${base}_$counter.$ext" else "${base}_$counter"
                                decryptedFile = File(parentDir, nextName)
                                counter++
                            }
                        }
                        if (SecurityUtils.decryptFile(context, file, decryptedFile)) {
                            if (decryptedFile.exists() && decryptedFile.length() > 0) {
                                if (file.delete()) {
                                    VaultMetadataStore.renameKey(file, decryptedFile)
                                    if (hiddenFile != null) {
                                        hiddenFileRepository.updateEncryptionStatus(
                                            filePath = file.absolutePath,
                                            newFilePath = decryptedFile.absolutePath,
                                            encryptedFileName = decryptedFile.name,
                                            isEncrypted = false
                                        )
                                    } else {
                                        hiddenFileRepository.insertHiddenFile(
                                            HiddenFileEntity(
                                                filePath = decryptedFile.absolutePath,
                                                fileName = decryptedFile.name,
                                                encryptedFileName = file.name,
                                                fileType = typeToUse,
                                                originalExtension = extension,
                                                isEncrypted = false
                                            )
                                        )
                                    }
                                    decryptedFiles[file] = decryptedFile
                                    successCount++
                                } else {
                                    decryptedFile.delete()
                                    failCount++
                                }
                            } else {
                                if (decryptedFile.exists()) decryptedFile.delete()
                                failCount++
                            }
                        } else {
                            if (decryptedFile.exists()) decryptedFile.delete()
                            failCount++
                        }
                    } else {
                        // Already decrypted or not encrypted
                        failCount++
                    }
                } catch (e: Exception) {
                    failCount++
                }
            }

            withContext(Dispatchers.Main) {
                dismissProgressDialog()
                when {
                    successCount > 0 && failCount == 0 -> {
                        Toast.makeText(context, context.getString(R.string.decrypted_count_files, successCount), Toast.LENGTH_SHORT).show()
                    }
                    successCount > 0 && failCount > 0 -> {
                        Toast.makeText(context, context.getString(R.string.decrypted_count_files_failed_to_decrypt, successCount, failCount), Toast.LENGTH_LONG).show()
                    }
                    failCount > 0 -> {
                        Toast.makeText(context, context.getString(R.string.failed_to_decrypt_count_files, failCount), Toast.LENGTH_SHORT).show()
                    }
                }
                onDecryptionEnded(decryptedFiles)
            }
        }
    }


}
