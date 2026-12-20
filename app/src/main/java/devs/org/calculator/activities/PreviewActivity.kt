package devs.org.calculator.activities

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.format.Formatter
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import devs.org.calculator.R
import devs.org.calculator.adapters.ImagePreviewAdapter
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.database.HiddenFileRepository
import devs.org.calculator.databinding.ActivityPreviewBinding
import devs.org.calculator.utils.DialogUtil
import devs.org.calculator.utils.FileManager
import devs.org.calculator.utils.SecurityUtils
import devs.org.calculator.utils.VaultMetadataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PreviewActivity : BaseActivity() {

    private lateinit var binding: ActivityPreviewBinding
    private var currentPosition: Int = 0
    private var files: MutableList<File> = mutableListOf()
    private lateinit var type: String
    private lateinit var folder: String
    private lateinit var filetype: FileManager.FileType
    private lateinit var adapter: ImagePreviewAdapter
    private lateinit var fileManager: FileManager
    private val dialogUtil = DialogUtil(this)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hiddenFileRepository: HiddenFileRepository by lazy {
        HiddenFileRepository(AppDatabase.getDatabase(this).hiddenFileDao())
    }
    private var areControlsVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdge()
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topBarContainer.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                (4 * resources.displayMetrics.density).toInt()
            )
            val baseMargin = (24 * resources.displayMetrics.density).toInt()
            val lp = binding.bottomBarCard.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null) {
                lp.bottomMargin = baseMargin + systemBars.bottom
                lp.leftMargin = (20 * resources.displayMetrics.density).toInt() + systemBars.left
                lp.rightMargin = (20 * resources.displayMetrics.density).toInt() + systemBars.right
                binding.bottomBarCard.layoutParams = lp
            }
            insets
        }
        fileManager = FileManager(this, this)

        currentPosition = intent.getIntExtra("position", 0)
        type = intent.getStringExtra("type") ?: "IMAGE"
        folder = intent.getStringExtra("folder") ?: ""

        setupFileType()
        loadFiles()
        setupImagePreview()
        setupToolbarMenu()
        setupClickListeners()
        setupPageChangeCallback()
        setupBackPressed()
    }

    private fun setupBackPressed() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!areControlsVisible) {
                    setControlsVisible(true, animate = true)
                } else {
                    finish()
                }
            }
        })
    }

    override fun onPause() {
        super.onPause()
        if (::adapter.isInitialized) {
            adapter.releaseAllResources()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::adapter.isInitialized) {
            adapter.releaseAllResources(destroy = true)
        }
    }

    private fun setupFileType() {
        when (type) {
            "IMAGE" -> {
                filetype = FileManager.FileType.IMAGE
                binding.toolBar.title = getString(R.string.preview_images)
            }

            "VIDEO" -> {
                filetype = FileManager.FileType.VIDEO
                binding.toolBar.title = getString(R.string.preview_videos)
            }

            "AUDIO" -> {
                filetype = FileManager.FileType.AUDIO
                binding.toolBar.title = getString(R.string.preview_audios)
            }

            else -> {
                filetype = FileManager.FileType.DOCUMENT
                binding.toolBar.title = getString(R.string.preview_documents)
            }
        }
    }

    private fun loadFiles() {
        try {
            val filesList = devs.org.calculator.utils.SortPrefsHelper.sortFiles(
                this,
                fileManager.getFilesInHiddenDirFromFolder(filetype, folder = folder)
            )
            files = filesList.toMutableList()

            val selectedPath = intent.getStringExtra("selected_file_path")
            if (!selectedPath.isNullOrBlank()) {
                val idx = files.indexOfFirst { it.absolutePath == selectedPath }
                if (idx >= 0) {
                    currentPosition = idx
                }
            }
            if (currentPosition >= files.size) {
                currentPosition = 0
            }
        } catch (e: Exception) {
            e.printStackTrace()
            files = mutableListOf()
        }
    }

    private fun setupImagePreview() {
        if (files.isEmpty()) {
            finish()
            return
        }

        adapter = ImagePreviewAdapter(
            context = this,
            lifecycleOwner = this,
            onToggleControls = { toggleControls() },
            onFullscreenClick = { toggleOrientation() }
        )
        adapter.images = files
        binding.viewPager.adapter = adapter
        if (currentPosition < files.size) {
            binding.viewPager.setCurrentItem(currentPosition, false)
        }
        adapter.onPageSelected(currentPosition)

        updateFileInfo()
    }

    private fun setupPageChangeCallback() {
        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                if (currentPosition != position) {
                    adapter.onItemScrolledAway(currentPosition)
                }
                currentPosition = position
                adapter.onPageSelected(position)
                updateFileInfo()
            }
        })
    }

    private fun updateFileInfo() {
        if (files.isNotEmpty() && currentPosition < files.size) {
            val fileUri = Uri.fromFile(files[currentPosition])
            val fileName = FileManager.FileName(this).getFileNameFromUri(fileUri) ?: "Unknown"
            binding.toolBar.subtitle = "${currentPosition + 1} / ${files.size}"
        }
    }

    private fun setupClickListeners() {
        binding.toolBar.setNavigationOnClickListener {
            finish()
        }

        binding.delete.setOnClickListener {
            handleDeleteFile()
        }

        binding.unHide.setOnClickListener {
            performFileUnHiding()
        }
    }

    private fun handleDeleteFile() {
        if (files.isEmpty() || currentPosition >= files.size) return

        val currentFile = files[currentPosition]
        val fileUri = FileManager.FileManager().getContentUriImage(this, currentFile)

        if (fileUri != null) {
            dialogUtil.showMaterialDialog(
                getString(R.string.delete_file),
                getString(R.string.are_you_sure_to_delete_this_file_permanently),
                getString(R.string.delete_permanently),
                getString(R.string.cancel),
                object : DialogUtil.DialogCallback {
                    override fun onPositiveButtonClicked() {
                        lifecycleScope.launch {
                            try {
                                val hiddenFile =
                                    hiddenFileRepository.getHiddenFileByPath(currentFile.absolutePath)
                                hiddenFile?.let {
                                    hiddenFileRepository.deleteHiddenFile(it)
                                }

                                fileManager.deletePhotoFromExternalStorage(fileUri)
                                removeFileFromList(currentPosition)
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }

                    override fun onNegativeButtonClicked() {}

                    override fun onNaturalButtonClicked() {}
                }
            )
        }
    }

    private fun performFileUnHiding() {
        if (files.isEmpty() || currentPosition >= files.size) return
        val file = files[currentPosition]

        dialogUtil.showMaterialDialog(
            getString(R.string.un_hide_file),
            getString(R.string.are_you_sure_you_want_to_un_hide_this_file),
            getString(R.string.un_hide),
            getString(R.string.cancel),
            object : DialogUtil.DialogCallback {
                override fun onPositiveButtonClicked() {
                    lifecycleScope.launch {
                        var allUnhidden = true
                        var unhiddenSuccess = false
                        try {
                            unhiddenSuccess = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                val hiddenFile = hiddenFileRepository.getHiddenFileByPath(file.absolutePath)
                                val headerMeta = if (file.name.endsWith(FileManager.ENCRYPTED_EXTENSION)) {
                                    SecurityUtils.readMetadataFromEncryptedFile(this@PreviewActivity, file)
                                } else null
                                val isEncrypted = hiddenFile?.isEncrypted == true || file.name.endsWith(FileManager.ENCRYPTED_EXTENSION)

                                val storedMeta = devs.org.calculator.utils.VaultMetadataStore.getMetadata(file)
                                val originalName = storedMeta?.originalName?.takeIf { it.isNotBlank() }
                                    ?: hiddenFile?.fileName?.takeIf { it.isNotBlank() }
                                    ?: headerMeta?.originalFileName?.takeIf { it.isNotBlank() }
                                val originalPath = storedMeta?.originalPath

                                if (isEncrypted) {
                                    val originalExtension = hiddenFile?.originalExtension ?: headerMeta?.originalExtension ?: ".jpg"
                                    val safeTempName = originalName?.let { File(it).name }?.takeIf { it.isNotBlank() }
                                    val decryptedFile = if (safeTempName != null) {
                                        File(file.parentFile, safeTempName)
                                    } else {
                                        SecurityUtils.changeFileExtension(file, originalExtension)
                                    }

                                    if (SecurityUtils.decryptFile(this@PreviewActivity, file, decryptedFile)) {
                                        if (decryptedFile.exists() && decryptedFile.length() > 0) {
                                            val fileUri = FileManager.FileManager()
                                                .getContentUriImage(this@PreviewActivity, decryptedFile)
                                            if (fileUri != null) {
                                                val result = fileManager.copyFileToNormalDir(fileUri, originalName, originalPath)
                                                if (result != null) {
                                                    hiddenFile?.let {
                                                        hiddenFileRepository.deleteHiddenFile(it)
                                                    }
                                                    devs.org.calculator.utils.VaultMetadataStore.removeMetadata(file)
                                                    file.delete()
                                                    decryptedFile.delete()
                                                    true
                                                } else {
                                                    decryptedFile.delete()
                                                    false
                                                }
                                            } else {
                                                decryptedFile.delete()
                                                false
                                            }
                                        } else {
                                            decryptedFile.delete()
                                            false
                                        }
                                    } else {
                                        if (decryptedFile.exists()) {
                                            decryptedFile.delete()
                                        }
                                        false
                                    }
                                } else {
                                    val fileUri = FileManager.FileManager().getContentUriImage(this@PreviewActivity, file)
                                    if (fileUri != null) {
                                        val result = fileManager.copyFileToNormalDir(fileUri, originalName, originalPath)
                                        if (result != null) {
                                            hiddenFile?.let {
                                                hiddenFileRepository.deleteHiddenFile(it)
                                            }
                                            devs.org.calculator.utils.VaultMetadataStore.removeMetadata(file)
                                            file.delete()
                                            true
                                        } else {
                                            false
                                        }
                                    } else {
                                        false
                                    }
                                }
                            }
                            if (unhiddenSuccess) {
                                removeFileFromList(currentPosition)
                            } else {
                                allUnhidden = false
                            }
                        } catch (_: Exception) {
                            allUnhidden = false
                        }

                        mainHandler.post {
                            val message = if (allUnhidden) {
                                getString(R.string.file_unhidden_successfully)
                            } else {
                                getString(R.string.something_went_wrong)
                            }

                            Toast.makeText(this@PreviewActivity, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                override fun onNegativeButtonClicked() {}

                override fun onNaturalButtonClicked() {}
            }
        )


    }

    private fun removeFileFromList(position: Int) {
        if (position < 0 || position >= files.size) return
        adapter.releaseAllResources()
        files.removeAt(position)

        if (files.isEmpty()) {
            adapter.submitFiles(emptyList()) {
                finish()
            }
            return
        }

        val targetPosition = if (position >= files.size) {
            files.size - 1
        } else {
            position
        }

        adapter.submitFiles(ArrayList(files)) {
            currentPosition = targetPosition
            binding.viewPager.setCurrentItem(targetPosition, true)
            updateFileInfo()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun toggleControls() {
        setControlsVisible(!areControlsVisible, animate = true)
    }

    private fun setControlsVisible(visible: Boolean, animate: Boolean) {
        areControlsVisible = visible
        if (::adapter.isInitialized) {
            adapter.setControlsVisible(visible, animate)
        }

        val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        windowInsetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        if (visible) {
            windowInsetsController.show(WindowInsetsCompat.Type.systemBars())

            if (animate) {
                binding.topBarContainer.visibility = View.VISIBLE
                binding.topBarContainer.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(250)
                    .setListener(null)
                    .start()

                binding.bottomBarCard.visibility = View.VISIBLE
                binding.bottomBarCard.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(250)
                    .setListener(null)
                    .start()
            } else {
                binding.topBarContainer.visibility = View.VISIBLE
                binding.topBarContainer.translationY = 0f
                binding.topBarContainer.alpha = 1f

                binding.bottomBarCard.visibility = View.VISIBLE
                binding.bottomBarCard.translationY = 0f
                binding.bottomBarCard.alpha = 1f
            }
        } else {
            windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())

            if (animate) {
                val topDistance = if (binding.topBarContainer.height > 0) {
                    -binding.topBarContainer.height.toFloat()
                } else {
                    -300f
                }
                binding.topBarContainer.animate()
                    .translationY(topDistance)
                    .alpha(0f)
                    .setDuration(250)
                    .withEndAction {
                        if (!areControlsVisible) {
                            binding.topBarContainer.visibility = View.GONE
                        }
                    }
                    .start()

                val bottomDistance = if (binding.bottomBarCard.height > 0) {
                    binding.bottomBarCard.height.toFloat() + 200f
                } else {
                    300f
                }
                binding.bottomBarCard.animate()
                    .translationY(bottomDistance)
                    .alpha(0f)
                    .setDuration(250)
                    .withEndAction {
                        if (!areControlsVisible) {
                            binding.bottomBarCard.visibility = View.GONE
                        }
                    }
                    .start()
            } else {
                binding.topBarContainer.visibility = View.GONE
                binding.bottomBarCard.visibility = View.GONE
            }
        }
    }

    private fun toggleOrientation() {
        val currentOrientation = resources.configuration.orientation
        requestedOrientation = if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun setupToolbarMenu() {
        val menu = binding.toolBar.menu
        menu.clear()

        val editIcon = ContextCompat.getDrawable(this, R.drawable.ic_edit)?.mutate()?.apply {
            setTint(Color.WHITE)
        }
        menu.add(0, 1001, 0, "Rename").apply {
            icon = editIcon
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }

        val infoIcon = ContextCompat.getDrawable(this, R.drawable.ic_info)?.mutate()?.apply {
            setTint(Color.WHITE)
        }
        menu.add(0, 1002, 1, "Info").apply {
            icon = infoIcon
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }

        binding.toolBar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1001 -> {
                    showRenameDialog()
                    true
                }
                1002 -> {
                    showFileInfoBottomSheet()
                    true
                }
                else -> false
            }
        }
    }

    private data class ResolvedFileMeta(
        val displayName: String,
        val baseName: String,
        val extension: String,
        val isEncrypted: Boolean,
        val originalPath: String?,
        val importTimeMs: Long
    )

    private suspend fun resolveFileMeta(file: File): ResolvedFileMeta = withContext(Dispatchers.IO) {
        val hiddenFile = hiddenFileRepository.getHiddenFileByPath(file.absolutePath)
        val storedMeta = VaultMetadataStore.getMetadata(file)
        val isEncrypted = hiddenFile?.isEncrypted == true || file.name.endsWith(FileManager.ENCRYPTED_EXTENSION)
        val headerMeta = if (file.name.endsWith(FileManager.ENCRYPTED_EXTENSION)) {
            try {
                SecurityUtils.readMetadataFromEncryptedFile(this@PreviewActivity, file)
            } catch (_: Exception) {
                null
            }
        } else null

        val rawDisplayName = storedMeta?.originalName?.takeIf { it.isNotBlank() }
            ?: hiddenFile?.fileName?.takeIf { it.isNotBlank() }
            ?: headerMeta?.originalFileName?.takeIf { it.isNotBlank() }
            ?: if (isEncrypted && file.name.endsWith(FileManager.ENCRYPTED_EXTENSION)) {
                val base = file.name.removeSuffix(FileManager.ENCRYPTED_EXTENSION)
                val ext = (hiddenFile?.originalExtension ?: headerMeta?.originalExtension).orEmpty()
                if (ext.isNotBlank() && !base.endsWith(ext, ignoreCase = true)) "$base$ext" else base
            } else {
                file.name
            }

        val extFromHeader = hiddenFile?.originalExtension?.takeIf { it.isNotBlank() }
            ?: headerMeta?.originalExtension?.takeIf { it.isNotBlank() }
        val normalizedHeaderExt = extFromHeader?.let { if (it.startsWith(".")) it else ".$it" }

        val dotIdx = rawDisplayName.lastIndexOf('.')
        val baseName: String
        val extension: String
        if (dotIdx > 0 && dotIdx < rawDisplayName.length - 1) {
            baseName = rawDisplayName.substring(0, dotIdx)
            extension = rawDisplayName.substring(dotIdx)
        } else if (isEncrypted && !normalizedHeaderExt.isNullOrBlank()) {
            baseName = rawDisplayName.removeSuffix(FileManager.ENCRYPTED_EXTENSION)
            extension = normalizedHeaderExt
        } else {
            baseName = rawDisplayName
            extension = ""
        }

        val finalDisplayName = if (extension.isNotEmpty() && !rawDisplayName.endsWith(extension, ignoreCase = true)) {
            "$baseName$extension"
        } else {
            rawDisplayName
        }

        ResolvedFileMeta(
            displayName = finalDisplayName,
            baseName = baseName,
            extension = extension,
            isEncrypted = isEncrypted,
            originalPath = storedMeta?.originalPath,
            importTimeMs = hiddenFile?.dateAdded ?: file.lastModified()
        )
    }

    private fun showRenameDialog() {
        if (files.isEmpty() || currentPosition >= files.size) return
        val file = files[currentPosition]
        val dp = resources.displayMetrics.density

        lifecycleScope.launch {
            val meta = resolveFileMeta(file)
            if (isFinishing || isDestroyed) return@launch

            val container = LinearLayout(this@PreviewActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((20 * dp).toInt(), (12 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
            }

            val inputLayout = TextInputLayout(this@PreviewActivity).apply {
                hint = "File name"
                if (meta.extension.isNotEmpty()) {
                    suffixText = meta.extension
                    helperText = "File extension (${meta.extension}) cannot be changed"
                } else {
                    helperText = "Enter a new name for this file"
                }
                boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            }

            val editText = TextInputEditText(this@PreviewActivity).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setText(meta.baseName)
                setSelection(meta.baseName.length)
                maxLines = 1
            }
            inputLayout.addView(editText)
            container.addView(inputLayout)

            MaterialAlertDialogBuilder(this@PreviewActivity)
                .setTitle("Rename File")
                .setView(container)
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton("Rename") { _, _ ->
                    val rawNewBase = editText.text?.toString()?.trim().orEmpty()
                    if (rawNewBase.isEmpty()) {
                        Toast.makeText(this@PreviewActivity, "File name cannot be empty", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    if (rawNewBase.any { it in charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|') }) {
                        Toast.makeText(this@PreviewActivity, "Name contains invalid characters", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    if (rawNewBase == meta.baseName) return@setPositiveButton

                    val newDisplayName = rawNewBase + meta.extension
                    performFileRename(file, meta, rawNewBase, newDisplayName)
                }
                .show()
        }
    }

    private fun performFileRename(
        oldFile: File,
        meta: ResolvedFileMeta,
        newBaseName: String,
        newDisplayName: String
    ) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val parent = oldFile.parentFile ?: return@withContext Result.failure<File>(Exception("Invalid folder"))
                val targetFileName = if (oldFile.name.endsWith(FileManager.ENCRYPTED_EXTENSION)) {
                    "$newBaseName${FileManager.ENCRYPTED_EXTENSION}"
                } else {
                    newDisplayName
                }
                val newFile = File(parent, targetFileName)

                if (newFile.absolutePath == oldFile.absolutePath) {
                    VaultMetadataStore.saveMetadata(oldFile, newDisplayName, meta.originalPath)
                    return@withContext Result.success(oldFile)
                }
                if (newFile.exists()) {
                    return@withContext Result.failure(Exception("A file with that name already exists"))
                }

                val renamed = oldFile.renameTo(newFile)
                if (!renamed) {
                    return@withContext Result.failure(Exception("Could not rename file"))
                }

                try {
                    VaultMetadataStore.renameKey(oldFile, newFile)
                    VaultMetadataStore.saveMetadata(newFile, newDisplayName, meta.originalPath)

                    val oldEntity = hiddenFileRepository.getHiddenFileByPath(oldFile.absolutePath)
                    if (oldEntity != null) {
                        hiddenFileRepository.deleteHiddenFile(oldEntity)
                        hiddenFileRepository.insertHiddenFile(
                            oldEntity.copy(
                                filePath = newFile.absolutePath,
                                fileName = newDisplayName,
                                encryptedFileName = newFile.name
                            )
                        )
                    }
                } catch (_: Exception) {
                }

                Result.success(newFile)
            }

            result.onSuccess { newFile ->
                if (currentPosition in files.indices) {
                    files[currentPosition] = newFile
                    adapter.submitFiles(ArrayList(files)) {
                        if (currentPosition in files.indices) {
                            binding.viewPager.setCurrentItem(currentPosition, false)
                            updateFileInfo()
                        }
                    }
                }
                Toast.makeText(this@PreviewActivity, "Renamed to $newDisplayName", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(this@PreviewActivity, err.message ?: "Rename failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showFileInfoBottomSheet() {
        if (files.isEmpty() || currentPosition >= files.size) return
        val file = files[currentPosition]

        lifecycleScope.launch {
            val infoRows = withContext(Dispatchers.IO) {
                val meta = resolveFileMeta(file)
                val folderName = file.parentFile?.name ?: "Vault"
                val extNoDot = meta.extension.removePrefix(".").lowercase(Locale.ROOT)
                val mimeType = if (extNoDot.isNotEmpty()) {
                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(extNoDot)
                } else {
                    null
                } ?: when (type) {
                    "IMAGE" -> "image/*"
                    "VIDEO" -> "video/*"
                    "AUDIO" -> "audio/*"
                    else -> "application/octet-stream"
                }

                val encryptionText = if (meta.isEncrypted) {
                    "AES-256-GCM (CHFE)"
                } else {
                    "Not Encrypted"
                }

                val dateFormat = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
                val importTimeText = dateFormat.format(Date(meta.importTimeMs))
                val sizeText = Formatter.formatFileSize(this@PreviewActivity, file.length())

                val pixelsText = getMediaResolution(file, meta.isEncrypted, mimeType)

                listOf(
                    "File Name" to meta.displayName,
                    "Folder Name" to folderName,
                    "File Extension" to (meta.extension.ifEmpty { "None" }),
                    "MIME Type" to mimeType,
                    "Encryption" to encryptionText,
                    "Import Time" to importTimeText,
                    "Size" to sizeText,
                    "Pixels" to pixelsText
                )
            }

            if (isFinishing || isDestroyed) return@launch

            val dp = resources.displayMetrics.density
            val sheet = BottomSheetDialog(this@PreviewActivity)
            val cardColor = MaterialColors.getColor(
                this@PreviewActivity,
                com.google.android.material.R.attr.colorSurfaceContainer,
                Color.parseColor("#F3F3F3")
            )
            val onSurfaceColor = MaterialColors.getColor(
                this@PreviewActivity,
                com.google.android.material.R.attr.colorOnSurface,
                Color.BLACK
            )
            val onSurfaceVariant = MaterialColors.getColor(
                this@PreviewActivity,
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                Color.DKGRAY
            )
            val outlineColor = MaterialColors.getColor(
                this@PreviewActivity,
                com.google.android.material.R.attr.colorOutlineVariant,
                Color.LTGRAY
            )

            val root = LinearLayout(this@PreviewActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((20 * dp).toInt(), (12 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt())
            }

            val handle = View(this@PreviewActivity).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = 4 * dp
                    setColor(outlineColor)
                }
                layoutParams = LinearLayout.LayoutParams((36 * dp).toInt(), (4 * dp).toInt()).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = (16 * dp).toInt()
                }
            }
            root.addView(handle)

            val title = TextView(this@PreviewActivity).apply {
                text = "File Info"
                textSize = 20f
                setTextColor(onSurfaceColor)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding((4 * dp).toInt(), 0, 0, (14 * dp).toInt())
            }
            root.addView(title)

            val scroll = ScrollView(this@PreviewActivity)
            val card = com.google.android.material.card.MaterialCardView(this@PreviewActivity).apply {
                radius = 18 * dp
                cardElevation = 0f
                strokeWidth = (1 * dp).toInt()
                strokeColor = outlineColor
                setCardBackgroundColor(cardColor)
            }
            val list = LinearLayout(this@PreviewActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((16 * dp).toInt(), (4 * dp).toInt(), (16 * dp).toInt(), (4 * dp).toInt())
            }

            infoRows.forEachIndexed { index, (label, value) ->
                val row = LinearLayout(this@PreviewActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, (12 * dp).toInt(), 0, (12 * dp).toInt())
                }
                val labelView = TextView(this@PreviewActivity).apply {
                    text = label
                    textSize = 13.5f
                    setTextColor(onSurfaceVariant)
                    layoutParams = LinearLayout.LayoutParams((116 * dp).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                val valueView = TextView(this@PreviewActivity).apply {
                    text = value
                    textSize = 13.5f
                    setTextColor(onSurfaceColor)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextIsSelectable(true)
                    gravity = Gravity.START
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = (12 * dp).toInt()
                    }
                }
                row.addView(labelView)
                row.addView(valueView)
                list.addView(row)

                if (index < infoRows.lastIndex) {
                    val divider = View(this@PreviewActivity).apply {
                        setBackgroundColor(outlineColor)
                        alpha = 0.4f
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            (1 * dp).toInt().coerceAtLeast(1)
                        )
                    }
                    list.addView(divider)
                }
            }

            card.addView(list)
            scroll.addView(card)
            root.addView(scroll)
            sheet.setContentView(root)
            sheet.show()
        }
    }

    private fun getMediaResolution(file: File, isEncrypted: Boolean, mimeType: String): String {
        if (!mimeType.startsWith("image/") && !mimeType.startsWith("video/")) {
            return "N/A"
        }
        if (isEncrypted) {
            // In-memory fast path (zero temp file written to disk)
            if (mimeType.startsWith("image/")) {
                val bytes = SecurityUtils.decryptBytesToMemory(this, file)
                if (bytes != null) {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    return if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth} × ${opts.outHeight} px" else "N/A"
                }
            } else if (mimeType.startsWith("video/")) {
                val ds = SecurityUtils.openEncryptedMediaDataSource(this, file)
                if (ds != null) {
                    val retriever = MediaMetadataRetriever()
                    return try {
                        retriever.setDataSource(ds)
                        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        if (w > 0 && h > 0) "$w × $h px" else "N/A"
                    } catch (_: Exception) {
                        "N/A"
                    } finally {
                        try { retriever.release() } catch (_: Exception) {}
                        try { ds.close() } catch (_: Exception) {}
                    }
                }
            }
            return try {
                val temp = File.createTempFile("info_", ".tmp", cacheDir)
                try {
                    val ok = SecurityUtils.decryptFile(this, file, temp)
                    if (!ok || !temp.exists() || temp.length() == 0L) {
                        "N/A"
                    } else {
                        readDimensionsFromPlainFile(temp, mimeType)
                    }
                } finally {
                    temp.delete()
                }
            } catch (_: Exception) {
                "N/A"
            }
        }
        return readDimensionsFromPlainFile(file, mimeType)
    }

    private fun readDimensionsFromPlainFile(file: File, mimeType: String): String {
        return try {
            if (mimeType.startsWith("image/")) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    "${opts.outWidth} × ${opts.outHeight} px"
                } else {
                    "N/A"
                }
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    if (w > 0 && h > 0) "$w × $h px" else "N/A"
                } finally {
                    retriever.release()
                }
            }
        } catch (_: Exception) {
            "N/A"
        }
    }
}
