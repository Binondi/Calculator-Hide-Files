package devs.org.calculator.utils

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.view.LayoutInflater
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import devs.org.calculator.databinding.BottomSheetImportFolderInfoBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object FolderImporter {

    const val PREF_HIDE_IMPORT_INFO = "import_folder_hide_info"
    const val PREF_IMPORT_FOLDER_USED = "import_folder_used"

    fun hasUsedImportFolder(context: Context): Boolean =
        PrefsUtil(context).getBoolean(PREF_IMPORT_FOLDER_USED, false)

    fun markImportFolderUsed(context: Context) {
        PrefsUtil(context).setBoolean(PREF_IMPORT_FOLDER_USED, true)
    }

    fun showImportInfoOrLaunch(
        context: Context,
        onExplorePro: (() -> Unit)? = null,
        onProceed: () -> Unit
    ) {
        val prefs = PrefsUtil(context)
        if (prefs.getBoolean(PREF_HIDE_IMPORT_INFO, false)) {
            onProceed()
            return
        }

        val sheet = BottomSheetDialog(context)
        val binding = BottomSheetImportFolderInfoBinding.inflate(LayoutInflater.from(context))
        sheet.setContentView(binding.root)

        if (onExplorePro != null) {
            binding.btnExplorePro.visibility = android.view.View.VISIBLE
            binding.btnExplorePro.setOnClickListener {
                sheet.dismiss()
                onExplorePro()
            }
        } else {
            binding.btnExplorePro.visibility = android.view.View.GONE
        }

        binding.btnClose.setOnClickListener {
            if (binding.cbNeverShowAgain.isChecked) {
                prefs.setBoolean(PREF_HIDE_IMPORT_INFO, true)
            }
            sheet.dismiss()
        }

        binding.btnContinue.setOnClickListener {
            if (binding.cbNeverShowAgain.isChecked) {
                prefs.setBoolean(PREF_HIDE_IMPORT_INFO, true)
            }
            sheet.dismiss()
            onProceed()
        }

        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.show()
    }

    data class ImportResult(
        val success: Boolean,
        val folderName: String = "",
        val fileCount: Int = 0,
        val skippedSubfolders: Int = 0,
        val usedInstantMove: Boolean = false,
        val errorMessage: String? = null
    )

    fun resolveTreeUriToFile(treeUri: Uri): File? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri) ?: return null
            val parts = docId.split(":", limit = 2)
            val volume = parts[0]
            val relPath = if (parts.size > 1) parts[1] else ""
            if ("primary".equals(volume, ignoreCase = true)) {
                val base = Environment.getExternalStorageDirectory()
                if (relPath.isBlank()) base else File(base, relPath)
            } else {
                val sdDir = File("/storage/$volume", relPath)
                if (sdDir.exists() && sdDir.isDirectory) sdDir else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun validateSourceAndDest(
        sourceDir: File,
        destParentDir: File,
        vaultRootDir: File
    ): String? {
        if (!sourceDir.exists() || !sourceDir.isDirectory) {
            return "Selected folder could not be accessed."
        }
        val sourceCanonical = try {
            sourceDir.canonicalPath
        } catch (_: Exception) {
            sourceDir.absolutePath
        }
        val storageRootCanonical = try {
            Environment.getExternalStorageDirectory().canonicalPath
        } catch (_: Exception) {
            Environment.getExternalStorageDirectory().absolutePath
        }
        val vaultCanonical = try {
            vaultRootDir.canonicalPath
        } catch (_: Exception) {
            vaultRootDir.absolutePath
        }
        val destCanonical = try {
            destParentDir.canonicalPath
        } catch (_: Exception) {
            destParentDir.absolutePath
        }

        if (sourceCanonical == storageRootCanonical) {
            return "Cannot import internal storage root."
        }
        val androidData = "$storageRootCanonical/Android/data"
        val androidObb = "$storageRootCanonical/Android/obb"
        if (sourceCanonical.startsWith(androidData) || sourceCanonical.startsWith(androidObb)) {
            return "Cannot import restricted Android system folders."
        }
        if (sourceCanonical == vaultCanonical || sourceCanonical.startsWith("$vaultCanonical/")) {
            return "Selected folder is already inside the vault."
        }
        if (vaultCanonical.startsWith("$sourceCanonical/") || destCanonical.startsWith("$sourceCanonical/")) {
            return "Cannot move a parent folder into the vault."
        }
        return null
    }

    suspend fun importFolder(
        context: Context,
        sourceDir: File,
        destParentDir: File,
        vaultRootDir: File,
        includeSubfolders: Boolean
    ): ImportResult = withContext(Dispatchers.IO) {
        val validationError = validateSourceAndDest(sourceDir, destParentDir, vaultRootDir)
        if (validationError != null) {
            return@withContext ImportResult(success = false, errorMessage = validationError)
        }

        if (!destParentDir.exists()) {
            destParentDir.mkdirs()
        }

        val destDir = resolveUniqueFolder(destParentDir, sourceDir.name)

        if (includeSubfolders) {
            importEntireFolderWithSubfolders(context, sourceDir, destDir)
        } else {
            importFolderSkippingSubfolders(context, sourceDir, destDir)
        }
    }

    private fun importEntireFolderWithSubfolders(
        context: Context,
        sourceDir: File,
        destDir: File
    ): ImportResult {
        return try {
            val originalEntries = mutableListOf<Triple<String, String, String>>()
            val pathsToScan = mutableListOf<String>()

            sourceDir.walkTopDown().forEach { entry ->
                if (entry.isFile && entry.name != ".nomedia" && entry.name != VaultMetadataStore.META_FILE_NAME) {
                    val relPath = entry.relativeTo(sourceDir).path
                    originalEntries.add(Triple(relPath, entry.name, entry.absolutePath))
                    pathsToScan.add(entry.absolutePath)
                }
            }

            val usedInstantMove = sourceDir.renameTo(destDir)
            if (!usedInstantMove) {
                val copied = sourceDir.copyRecursively(destDir, overwrite = false)
                if (!copied || !destDir.exists()) {
                    return ImportResult(success = false, errorMessage = "Failed to copy folder to vault.")
                }
                sourceDir.deleteRecursively()
            }

            destDir.walkTopDown()
                .filter { it.isDirectory }
                .forEach { dir ->
                    try {
                        val nomedia = File(dir, ".nomedia")
                        if (!nomedia.exists()) nomedia.createNewFile()
                    } catch (_: Exception) {
                    }
                }

            originalEntries.forEach { (relPath, origName, origPath) ->
                val movedFile = File(destDir, relPath)
                if (movedFile.exists()) {
                    VaultMetadataStore.saveMetadata(movedFile, origName, origPath)
                }
            }

            if (pathsToScan.isNotEmpty()) {
                MediaScannerConnection.scanFile(context, pathsToScan.toTypedArray(), null, null)
            }

            ImportResult(
                success = true,
                folderName = destDir.name,
                fileCount = originalEntries.size,
                skippedSubfolders = 0,
                usedInstantMove = usedInstantMove
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ImportResult(success = false, errorMessage = e.message ?: "Failed to import folder.")
        }
    }

    private fun importFolderSkippingSubfolders(
        context: Context,
        sourceDir: File,
        destDir: File
    ): ImportResult {
        return try {
            val children = sourceDir.listFiles() ?: emptyArray()
            val directFiles = children.filter {
                it.isFile && it.name != ".nomedia" && it.name != VaultMetadataStore.META_FILE_NAME
            }
            val skippedSubfolders = children.count { it.isDirectory && !it.name.startsWith(".") }

            if (!destDir.exists() && !destDir.mkdirs()) {
                return ImportResult(success = false, errorMessage = "Could not create folder in vault.")
            }
            try {
                val nomedia = File(destDir, ".nomedia")
                if (!nomedia.exists()) nomedia.createNewFile()
            } catch (_: Exception) {
            }

            var movedCount = 0
            var allInstant = true
            val pathsToScan = mutableListOf<String>()

            directFiles.forEach { srcFile ->
                val targetFile = resolveUniqueFile(destDir, srcFile.name)
                val origName = srcFile.name
                val origPath = srcFile.absolutePath

                val moved = srcFile.renameTo(targetFile)
                if (moved) {
                    VaultMetadataStore.saveMetadata(targetFile, origName, origPath)
                    pathsToScan.add(origPath)
                    movedCount++
                } else {
                    allInstant = false
                    try {
                        srcFile.copyTo(targetFile, overwrite = false)
                        if (targetFile.exists() && targetFile.length() == srcFile.length()) {
                            VaultMetadataStore.saveMetadata(targetFile, origName, origPath)
                            srcFile.delete()
                            pathsToScan.add(origPath)
                            movedCount++
                        } else {
                            if (targetFile.exists()) targetFile.delete()
                        }
                    } catch (_: Exception) {
                        if (targetFile.exists()) targetFile.delete()
                    }
                }
            }

            val remaining = sourceDir.listFiles()?.filter { it.name != ".nomedia" }.orEmpty()
            if (remaining.isEmpty()) {
                sourceDir.deleteRecursively()
            }

            if (pathsToScan.isNotEmpty()) {
                MediaScannerConnection.scanFile(context, pathsToScan.toTypedArray(), null, null)
            }

            ImportResult(
                success = true,
                folderName = destDir.name,
                fileCount = movedCount,
                skippedSubfolders = skippedSubfolders,
                usedInstantMove = allInstant
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ImportResult(success = false, errorMessage = e.message ?: "Failed to import folder.")
        }
    }

    private fun resolveUniqueFolder(parent: File, desiredName: String): File {
        val safeBase = desiredName.trim().ifEmpty { "ImportedFolder" }
        var candidate = File(parent, safeBase)
        var counter = 1
        while (candidate.exists()) {
            candidate = File(parent, "${safeBase}_$counter")
            counter++
        }
        return candidate
    }

    private fun resolveUniqueFile(parent: File, desiredName: String): File {
        val safeName = File(desiredName).name.ifBlank { "${System.currentTimeMillis()}" }
        var candidate = File(parent, safeName)
        if (!candidate.exists()) return candidate
        val base = candidate.nameWithoutExtension
        val ext = candidate.extension
        var counter = 1
        while (candidate.exists()) {
            val next = if (ext.isNotEmpty()) "${base}_$counter.$ext" else "${base}_$counter"
            candidate = File(parent, next)
            counter++
        }
        return candidate
    }
}

