package devs.org.calculator.activities

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import devs.org.calculator.R
import devs.org.calculator.adapters.FolderAdapter
import devs.org.calculator.adapters.ListFolderAdapter
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.database.HiddenFileRepository
import devs.org.calculator.databinding.ActivityHiddenBinding
import devs.org.calculator.databinding.MigrationProgressDialogBinding
import devs.org.calculator.utils.DialogUtil
import devs.org.calculator.utils.FileManager
import devs.org.calculator.utils.FileManager.Companion.HIDDEN_DIR
import devs.org.calculator.utils.FolderManager
import devs.org.calculator.utils.PrefsUtil
import devs.org.calculator.utils.SecurityUtils
import devs.org.calculator.utils.TelegramAnimations
import devs.org.calculator.utils.expandFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class HiddenActivity : BaseActivity() {

    private lateinit var binding: ActivityHiddenBinding
    private lateinit var fileManager: FileManager
    private lateinit var folderManager: FolderManager
    private lateinit var dialogUtil: DialogUtil
    private var folderAdapter: FolderAdapter? = null
    private var listFolderAdapter: ListFolderAdapter? = null
    private val hiddenDir = File(Environment.getExternalStorageDirectory(), HIDDEN_DIR)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var hasCheckedMigration = false
    private var hasCheckedDonate = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHiddenBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fileManager = FileManager(this, this)
        folderManager = FolderManager()
        dialogUtil = DialogUtil(this)
        enableEdgeToEdge()
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        setupToolbar()
        setupClickListeners()
        setupBackPressedHandler()

        fileManager.askPermission(this)

        refreshCurrentView()
    }

    override fun onResume() {
        super.onResume()
        refreshCurrentView()
        checkAndPromptMigration()
    }

    private fun checkAndPromptMigration() {
        if (hasCheckedMigration) return
        hasCheckedMigration = true

        lifecycleScope.launch(Dispatchers.IO) {
            val legacyFiles = SecurityUtils.findLegacyFiles(hiddenDir)
            if (legacyFiles.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    showMigrationBottomSheet(legacyFiles)
                }
            } else {
                withContext(Dispatchers.Main) {
                    checkAndPromptPrompts()
                }
            }
        }
    }

    private fun showMigrationBottomSheet(legacyFiles: List<File>) {
        SecurityUtils.showMigrationBottomSheet(this, legacyFiles) {
            refreshCurrentView()
            checkAndPromptPrompts()
        }
    }

    private fun checkAndPromptPrompts() {
        checkAndPromptDonate()
    }

    private fun checkAndPromptDonate() {
        if (hasCheckedDonate) return
        hasCheckedDonate = true

        val prefs = PrefsUtil(this)
        if (prefs.shouldShowDonateOnVaultOpen()) {
            mainHandler.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    dialogUtil.showDonateBottomSheet()
                }
            }, 500)
        }
    }

    private fun setupToolbar() {
        binding.toolBar.setNavigationOnClickListener {
            handleBackPress()
        }
        binding.toolBar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }
                R.id.edit -> {
                    editSelectedFolder()
                    true
                }
                R.id.delete -> {
                    deleteSelectedItems()
                    true
                }
                R.id.list -> {
                    showFolderFilterDropdown()
                    true
                }
                else -> false
            }
        }
        updateToolbarMenu()
    }

    private fun showFolderFilterDropdown() {
        val prefs = PrefsUtil(this)
        val anchor = binding.toolBar.findViewById<View>(R.id.list) ?: binding.toolBar
        devs.org.calculator.utils.SortPrefsHelper.showFilterDropdown(
            context = this,
            anchor = anchor,
            isList = prefs.getBoolean("isList", false),
            currentSort = prefs.getString(
                devs.org.calculator.utils.SortPrefsHelper.KEY_FOLDER_SORT,
                devs.org.calculator.utils.SortPrefsHelper.SORT_NAME_ASC
            ),
            sortOptions = listOf(
                devs.org.calculator.utils.SortPrefsHelper.SORT_NAME_ASC to "Name (Ascending)",
                devs.org.calculator.utils.SortPrefsHelper.SORT_NAME_DESC to "Name (Descending)",
                devs.org.calculator.utils.SortPrefsHelper.SORT_DATE_DESC to "Date Created (Newest)",
                devs.org.calculator.utils.SortPrefsHelper.SORT_DATE_ASC to "Date Created (Oldest)",
                devs.org.calculator.utils.SortPrefsHelper.SORT_ITEMS_DESC to "Items (Most)",
                devs.org.calculator.utils.SortPrefsHelper.SORT_ITEMS_ASC to "Items (Least)"
            ),
            vaultCardsCustomization = devs.org.calculator.utils.SortPrefsHelper.VaultCardsCustomization(
                initialShowStorage = prefs.getBoolean(devs.org.calculator.utils.SortPrefsHelper.KEY_SHOW_VAULT_STORAGE, true),
                initialShowTrash = prefs.getBoolean(devs.org.calculator.utils.SortPrefsHelper.KEY_SHOW_VAULT_TRASH, true),
                onShowStorageChanged = { show ->
                    prefs.setBoolean(devs.org.calculator.utils.SortPrefsHelper.KEY_SHOW_VAULT_STORAGE, show)
                    applyVaultCardsVisibility()
                },
                onShowTrashChanged = { show ->
                    prefs.setBoolean(devs.org.calculator.utils.SortPrefsHelper.KEY_SHOW_VAULT_TRASH, show)
                    applyVaultCardsVisibility()
                }
            ),
            onViewModeChanged = { newIsList ->
                prefs.setBoolean("isList", newIsList)
                refreshCurrentView()
            },
            onSortChanged = { newSort ->
                prefs.setString(devs.org.calculator.utils.SortPrefsHelper.KEY_FOLDER_SORT, newSort)
                refreshCurrentView()
            }
        )
    }

    private fun setupClickListeners() {
        TelegramAnimations.applyPressBounce(binding.addNotes, 0.92f)
        TelegramAnimations.applyPressBounce(binding.addFolder, 0.92f)
        TelegramAnimations.applyPressBounce(binding.deleteSelected, 0.92f)
        binding.recyclerView.itemAnimator = TelegramAnimations.createTelegramItemAnimator()

        binding.addNotes.setOnClickListener {
            startActivity(Intent(this, NotesActivity::class.java))
        }

        binding.addFolder.setOnClickListener {
            createNewFolder()
        }

        binding.deleteSelected.setOnClickListener {
            deleteSelectedItems()
        }

        binding.cardStorageBar.setOnClickListener {
            devs.org.calculator.utils.VaultStorageBottomSheet.show(this, hiddenDir)
        }

        binding.cardTrashBar.setOnClickListener {
            showProFeaturesShowcaseSheet()
        }
    }

    private fun showProFeaturesShowcaseSheet() {
        if (isFinishing || isDestroyed) return
        ProFeaturesActivity.open(this)
    }

    private fun refreshStorageBar() {
        lifecycleScope.launch(Dispatchers.IO) {
            var totalBytes = 0L
            if (hiddenDir.exists()) {
                hiddenDir.walkTopDown()
                    .filter { it.isFile && it.name != ".nomedia" && it.name != devs.org.calculator.utils.VaultMetadataStore.META_FILE_NAME }
                    .forEach { totalBytes += it.length() }
            }
            val statDir = if (hiddenDir.exists()) hiddenDir else filesDir
            val stat = android.os.StatFs(statDir.absolutePath)
            val deviceTotal = stat.totalBytes.coerceAtLeast(1L)
            val deviceFree = stat.availableBytes
            val vaultPct = ((totalBytes * 100L) / deviceTotal).toInt().coerceIn(0, 100)
            val barPct = if (totalBytes > 0L) vaultPct.coerceAtLeast(2) else 0
            val usedStr = android.text.format.Formatter.formatFileSize(this@HiddenActivity, totalBytes)
            val freeStr = android.text.format.Formatter.formatFileSize(this@HiddenActivity, deviceFree)

            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                binding.tvStorageBarStats.text = "$usedStr used • $freeStr free"
                binding.progressStorageBar.progress = barPct
                applyVaultCardsVisibility()
            }
        }
    }

    private fun applyVaultCardsVisibility() {
        val prefs = PrefsUtil(this)
        val showStorage = prefs.getBoolean(devs.org.calculator.utils.SortPrefsHelper.KEY_SHOW_VAULT_STORAGE, true)
        val showTrash = prefs.getBoolean(devs.org.calculator.utils.SortPrefsHelper.KEY_SHOW_VAULT_TRASH, true)
        binding.cardStorageBar.visibility = if (showStorage) View.VISIBLE else View.GONE
        binding.trashCardWrapper.visibility = if (showTrash) View.VISIBLE else View.GONE
        binding.vaultHeaderContainer.visibility = if (showStorage || showTrash) View.VISIBLE else View.GONE
    }

    private fun refreshCurrentView() {
        val isList = PrefsUtil(this).getBoolean("isList", false)
        if (isList) {
            listFoldersInHiddenDirectoryListStyle()
        } else {
            listFoldersInHiddenDirectory()
        }
        updateToolbarMenu()
        refreshStorageBar()
    }

    private fun listFoldersInHiddenDirectory() {
        try {
            if (!hiddenDir.exists()) {
                fileManager.getHiddenDirectory()
            }

            if (hiddenDir.exists() && hiddenDir.isDirectory) {
                val folders = devs.org.calculator.utils.SortPrefsHelper.sortFolders(
                    this,
                    folderManager.getFoldersInDirectory(hiddenDir)
                )
                if (folders.isNotEmpty()) {
                    showFolderList(folders)
                } else {
                    showEmptyState()
                }
            } else {
                showEmptyState()
            }
        } catch (_: Exception) {
            showEmptyState()
        }
    }

    private fun listFoldersInHiddenDirectoryListStyle() {
        try {
            if (!hiddenDir.exists()) {
                fileManager.getHiddenDirectory()
            }

            if (hiddenDir.exists() && hiddenDir.isDirectory) {
                val folders = devs.org.calculator.utils.SortPrefsHelper.sortFolders(
                    this,
                    folderManager.getFoldersInDirectory(hiddenDir)
                )
                if (folders.isNotEmpty()) {
                    showFolderListStyle(folders)
                } else {
                    showEmptyState()
                }
            } else {
                showEmptyState()
            }
        } catch (_: Exception) {
            showEmptyState()
        }
    }

    private fun showFolderList(folders: List<File>) {
        binding.noItems.visibility = View.GONE
        binding.recyclerView.visibility = View.VISIBLE
        listFolderAdapter = null

        binding.recyclerView.layoutManager = GridLayoutManager(this, 2)
        folderAdapter = FolderAdapter(
            onFolderClick = { clickedFolder ->
                startActivity(Intent(this, ViewFolderActivity::class.java).putExtra("folder", clickedFolder.toString()))
            },
            onFolderLongClick = {
                // Sync UI handled by onSelectionModeChanged
            },
            onSelectionModeChanged = { isSelectionMode ->
                handleFolderSelectionModeChange(isSelectionMode)
            },
            onSelectionCountChanged = { _ ->
                updateToolbarMenu()
            }
        )
        binding.recyclerView.adapter = folderAdapter
        folderAdapter?.submitList(folders)
        handleFolderSelectionModeChange(folderAdapter?.isInSelectionMode() == true)
    }

    private fun showFolderListStyle(folders: List<File>) {
        binding.noItems.visibility = View.GONE
        binding.recyclerView.visibility = View.VISIBLE
        folderAdapter = null

        binding.recyclerView.layoutManager = GridLayoutManager(this, 1)
        listFolderAdapter = ListFolderAdapter(
            onFolderClick = { clickedFolder ->
                startActivity(Intent(this, ViewFolderActivity::class.java).putExtra("folder", clickedFolder.toString()))
            },
            onFolderLongClick = {
                // Sync UI handled by onSelectionModeChanged
            },
            onSelectionModeChanged = { isSelectionMode ->
                handleFolderSelectionModeChange(isSelectionMode)
            },
            onSelectionCountChanged = { _ ->
                updateToolbarMenu()
            }
        )
        binding.recyclerView.adapter = listFolderAdapter
        listFolderAdapter?.submitList(folders)
        handleFolderSelectionModeChange(listFolderAdapter?.isInSelectionMode() == true)
    }

    private fun updateToolbarMenu() {
        val menu = binding.toolBar.menu
        val selectedCount = when {
            folderAdapter != null -> folderAdapter?.getSelectedItems()?.size ?: 0
            listFolderAdapter != null -> listFolderAdapter?.getSelectedItems()?.size ?: 0
            else -> 0
        }
        val isSelectionMode = when {
            folderAdapter != null -> folderAdapter?.isInSelectionMode() ?: false
            listFolderAdapter != null -> listFolderAdapter?.isInSelectionMode() ?: false
            else -> false
        }

        menu.findItem(R.id.edit)?.isVisible = selectedCount == 1
        menu.findItem(R.id.delete)?.isVisible = selectedCount > 0
        menu.findItem(R.id.list)?.isVisible = !isSelectionMode
        menu.findItem(R.id.settings)?.isVisible = !isSelectionMode
        
        binding.deleteSelected.visibility = if (isSelectionMode) View.VISIBLE else View.GONE
        binding.addFolder.visibility = if (isSelectionMode) View.GONE else View.VISIBLE
        binding.addNotes.visibility = if (isSelectionMode) View.GONE else View.VISIBLE
    }

    private fun showEmptyState() {
        binding.noItems.visibility = View.VISIBLE
        binding.recyclerView.visibility = View.GONE
    }

    private fun handleFolderSelectionModeChange(isSelectionMode: Boolean) {
        updateToolbarMenu()
    }

    private fun createNewFolder() {
        dialogUtil.createInputDialog(
            title = getString(R.string.enter_folder_name_to_create),
            hint = getString(R.string.enter_folder_name_to_create),
            positiveButtonText = getString(R.string.create),
            callback = object : DialogUtil.InputDialogCallback {
                override fun onPositiveButtonClicked(input: String) {
                    val newName = input.trim()
                    if (isValidFolderName(newName)) {
                        try {
                            folderManager.createFolder(hiddenDir, newName)
                            refreshCurrentView()
                        } catch (_: Exception) {
                            Toast.makeText(
                                this@HiddenActivity,
                                getString(R.string.failed_to_create_folder),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        Toast.makeText(
                            this@HiddenActivity,
                            getString(R.string.invalid_folder_name),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        )
    }

    private fun deleteSelectedItems() {
        val selectedFolders = when {
            folderAdapter != null -> folderAdapter?.getSelectedItems() ?: emptyList()
            listFolderAdapter != null -> listFolderAdapter?.getSelectedItems() ?: emptyList()
            else -> emptyList()
        }

        if (selectedFolders.isNotEmpty()) {
            dialogUtil.showMaterialDialog(
                getString(R.string.delete_items),
                "${getString(R.string.are_you_sure_you_want_to_delete_selected_items)}\n ${getString(R.string.folder_will_be_deleted_permanently)}",
                getString(R.string.delete),
                getString(R.string.cancel),
                object : DialogUtil.DialogCallback {
                    override fun onPositiveButtonClicked() {
                        performFolderDeletion(selectedFolders)
                    }
                    override fun onNegativeButtonClicked() {}
                    override fun onNaturalButtonClicked() {}
                }
            )
        }
    }

    private fun performFolderDeletion(selectedFolders: List<File>) {
        val filesToDeleteFromDb = selectedFolders.flatMap { folder ->
            if (folder.exists() && folder.isDirectory) {
                folder.walkTopDown().filter { it.isFile }.map { it.absolutePath }.toList()
            } else emptyList()
        }
        var allDeleted = true
        selectedFolders.forEach { folder ->
            if (!folderManager.deleteFolder(folder)) {
                allDeleted = false
            }
        }
        if (filesToDeleteFromDb.isNotEmpty()) {
            lifecycleScope.launch(Dispatchers.IO) {
                filesToDeleteFromDb.forEach { path ->
                    fileManager.hiddenFileRepository.getHiddenFileByPath(path)?.let { entity ->
                        fileManager.hiddenFileRepository.deleteHiddenFile(entity)
                    }
                }
            }
        }

        val message = if (allDeleted) {
            getString(R.string.folder_deleted_successfully)
        } else {
            getString(R.string.some_items_could_not_be_deleted)
        }

        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

        folderAdapter?.clearSelection()
        listFolderAdapter?.clearSelection()
        refreshCurrentView()
    }

    private fun editSelectedFolder() {
        val selectedFolders = when {
            folderAdapter != null -> folderAdapter?.getSelectedItems() ?: emptyList()
            listFolderAdapter != null -> listFolderAdapter?.getSelectedItems() ?: emptyList()
            else -> emptyList()
        }

        if (selectedFolders.size != 1) {
            Toast.makeText(this, getString(R.string.please_select_exactly_one_folder_to_edit), Toast.LENGTH_SHORT).show()
            return
        }

        showEditFolderDialog(selectedFolders[0])
    }

    private fun showEditFolderDialog(folder: File) {
        dialogUtil.createInputDialog(
            title = getString(R.string.rename_folder),
            hint = getString(R.string.rename_folder),
            initialText = folder.name,
            positiveButtonText = getString(R.string.rename),
            callback = object : DialogUtil.InputDialogCallback {
                override fun onPositiveButtonClicked(input: String) {
                    val newName = input.trim()
                    if (newName.isNotEmpty() && newName != folder.name) {
                        if (isValidFolderName(newName)) {
                            renameFolder(folder, newName)
                        } else {
                            Toast.makeText(this@HiddenActivity, getString(R.string.invalid_folder_name), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        )
    }

    private fun isValidFolderName(folderName: String): Boolean {
        val forbiddenChars = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
        return folderName.isNotBlank() &&
                folderName.none { it in forbiddenChars } &&
                !folderName.startsWith(".") &&
                folderName.length <= 255
    }

    private fun renameFolder(oldFolder: File, newName: String) {
        val parentDir = oldFolder.parentFile
        if (parentDir != null) {
            val newFolder = File(parentDir, newName)
            if (newFolder.exists()) {
                Toast.makeText(this, getString(R.string.folder_with_this_name_already_exists), Toast.LENGTH_SHORT).show()
                return
            }

            if (oldFolder.renameTo(newFolder)) {
                val oldPrefix = oldFolder.absolutePath + File.separator
                val newPrefix = newFolder.absolutePath + File.separator
                lifecycleScope.launch(Dispatchers.IO) {
                    newFolder.walkTopDown().filter { it.isFile }.forEach { newFile ->
                        val rel = newFile.absolutePath.removePrefix(newPrefix)
                        val oldPath = oldPrefix + rel
                        fileManager.hiddenFileRepository.getHiddenFileByPath(oldPath)?.let { entity ->
                            fileManager.hiddenFileRepository.updateEncryptionStatus(
                                oldPath,
                                newFile.absolutePath,
                                entity.encryptedFileName,
                                entity.isEncrypted
                            )
                        }
                    }
                }
                folderAdapter?.clearSelection()
                listFolderAdapter?.clearSelection()
                refreshCurrentView()
            } else {
                Toast.makeText(this, getString(R.string.failed_to_rename_folder), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupBackPressedHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackPress()
            }
        })
    }

    private fun handleBackPress() {
        if (folderAdapter?.onBackPressed() == true || listFolderAdapter?.onBackPressed() == true) {
            return
        }
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
    }
}
