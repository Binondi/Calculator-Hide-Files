package devs.org.calculator.utils

import org.json.JSONObject
import java.io.File

/**
 * Room-free per-folder metadata store (`.vault_meta.json`) that persists each hidden
 * file's original name and original device path on disk alongside the hidden file.
 */
object VaultMetadataStore {

    const val META_FILE_NAME = ".vault_meta.json"
    private val lock = Any()

    data class FileOriginMetadata(
        val originalName: String,
        val originalPath: String?
    )

    fun saveMetadata(hiddenFile: File, originalName: String?, originalPath: String?) {
        val parent = hiddenFile.parentFile ?: return
        val safeName = originalName?.takeIf { it.isNotBlank() } ?: hiddenFile.name
        synchronized(lock) {
            val root = readFolderJson(parent)
            val entry = JSONObject().apply {
                put("originalName", safeName)
                if (!originalPath.isNullOrBlank()) {
                    put("originalPath", originalPath)
                }
            }
            root.put(hiddenFile.name, entry)
            writeFolderJson(parent, root)
        }
    }

    fun getMetadata(hiddenFile: File): FileOriginMetadata? {
        val parent = hiddenFile.parentFile ?: return null
        synchronized(lock) {
            val root = readFolderJson(parent)
            val entry = root.optJSONObject(hiddenFile.name) ?: return null
            val origName = entry.optString("originalName", "").takeIf { it.isNotBlank() } ?: return null
            val origPath = entry.optString("originalPath", "").takeIf { it.isNotBlank() }
            return FileOriginMetadata(originalName = origName, originalPath = origPath)
        }
    }

    fun renameKey(oldFile: File, newFile: File) {
        val oldParent = oldFile.parentFile ?: return
        val newParent = newFile.parentFile ?: return
        synchronized(lock) {
            val oldRoot = readFolderJson(oldParent)
            val entry = oldRoot.optJSONObject(oldFile.name) ?: return
            oldRoot.remove(oldFile.name)
            writeFolderJson(oldParent, oldRoot)

            val newRoot = if (oldParent.absolutePath == newParent.absolutePath) {
                oldRoot
            } else {
                readFolderJson(newParent)
            }
            newRoot.put(newFile.name, entry)
            writeFolderJson(newParent, newRoot)
        }
    }

    fun copyKey(sourceFile: File, destFile: File) {
        val meta = getMetadata(sourceFile) ?: return
        saveMetadata(destFile, meta.originalName, meta.originalPath)
    }

    fun removeMetadata(hiddenFile: File) {
        val parent = hiddenFile.parentFile ?: return
        synchronized(lock) {
            val metaFile = File(parent, META_FILE_NAME)
            if (!metaFile.exists()) return
            val root = readFolderJson(parent)
            if (root.has(hiddenFile.name)) {
                root.remove(hiddenFile.name)
                writeFolderJson(parent, root)
            }
        }
    }

    private fun readFolderJson(folder: File): JSONObject {
        val metaFile = File(folder, META_FILE_NAME)
        if (!metaFile.exists()) return JSONObject()
        return try {
            val text = metaFile.readText()
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun writeFolderJson(folder: File, root: JSONObject) {
        try {
            if (!folder.exists()) folder.mkdirs()
            val metaFile = File(folder, META_FILE_NAME)
            if (root.length() == 0) {
                if (metaFile.exists()) metaFile.delete()
            } else {
                metaFile.writeText(root.toString())
            }
        } catch (_: Exception) {
        }
    }
}

