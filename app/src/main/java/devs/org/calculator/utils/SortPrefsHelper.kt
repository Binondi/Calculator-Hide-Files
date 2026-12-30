package devs.org.calculator.utils

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import devs.org.calculator.R
import devs.org.calculator.databinding.BottomSheetFilterSortBinding
import java.io.File

object SortPrefsHelper {
    const val KEY_FOLDER_SORT = "folder_sort_order"
    const val KEY_FILE_SORT = "file_sort_order"
    const val KEY_FILE_IS_LIST = "file_is_list"
    const val KEY_NOTES_SORT = "notes_sort_order"
    const val KEY_NOTES_IS_LIST = "notes_is_list"
    const val KEY_HIDE_FAB_ON_SCROLL = "hide_fab_on_scroll"
    const val KEY_HIDE_HOME_FAB_ON_SCROLL = "hide_home_fab_on_scroll"
    const val KEY_SHOW_VAULT_STORAGE = "show_vault_storage_card"
    const val KEY_SHOW_VAULT_TRASH = "show_vault_trash_card"

    const val SORT_NAME_ASC = "name_asc"
    const val SORT_NAME_DESC = "name_desc"
    const val SORT_DATE_DESC = "date_desc"
    const val SORT_DATE_ASC = "date_asc"
    const val SORT_ITEMS_DESC = "items_desc"
    const val SORT_ITEMS_ASC = "items_asc"
    const val SORT_SIZE_DESC = "size_desc"
    const val SORT_SIZE_ASC = "size_asc"

    private enum class Field { NAME, DATE, ITEMS, SIZE }

    fun sortFolders(context: Context, folders: List<File>): List<File> {
        val sort = PrefsUtil(context).getString(KEY_FOLDER_SORT, SORT_NAME_ASC)
        return when (sort) {
            SORT_NAME_DESC -> folders.sortedByDescending { it.name.lowercase() }
            SORT_DATE_DESC -> folders.sortedByDescending { it.lastModified() }
            SORT_DATE_ASC -> folders.sortedBy { it.lastModified() }
            SORT_ITEMS_DESC -> folders.sortedByDescending { countVisibleItems(it) }
            SORT_ITEMS_ASC -> folders.sortedBy { countVisibleItems(it) }
            else -> folders.sortedBy { it.name.lowercase() }
        }
    }

    private fun countVisibleItems(folder: File): Int {
        return folder.listFiles()?.count { it.isFile && !it.name.startsWith(".") } ?: 0
    }

    fun sortFiles(context: Context, files: List<File>): List<File> {
        val sort = PrefsUtil(context).getString(KEY_FILE_SORT, SORT_DATE_DESC)
        return when (sort) {
            SORT_NAME_ASC -> files.sortedBy { it.name.lowercase() }
            SORT_NAME_DESC -> files.sortedByDescending { it.name.lowercase() }
            SORT_DATE_ASC -> files.sortedBy { it.lastModified() }
            SORT_SIZE_DESC -> files.sortedByDescending { it.length() }
            SORT_SIZE_ASC -> files.sortedBy { it.length() }
            else -> files.sortedByDescending { it.lastModified() }
        }
    }

    fun sortNotes(context: Context, notes: List<File>): List<File> {
        val sort = PrefsUtil(context).getString(KEY_NOTES_SORT, SORT_DATE_DESC)
        return when (sort) {
            SORT_NAME_ASC -> notes.sortedBy { it.nameWithoutExtension.lowercase() }
            SORT_NAME_DESC -> notes.sortedByDescending { it.nameWithoutExtension.lowercase() }
            SORT_DATE_ASC -> notes.sortedBy { it.lastModified() }
            else -> notes.sortedByDescending { it.lastModified() }
        }
    }

    data class FileViewCustomization(
        val initialCornerRadius: Int,
        val initialSpanCount: Int,
        val initialShowFileName: Boolean,
        val initialHideFabOnScroll: Boolean = true,
        val onCornerRadiusChanged: (Int) -> Unit,
        val onSpanCountChanged: (Int) -> Unit,
        val onShowFileNameChanged: (Boolean) -> Unit,
        val onHideFabOnScrollChanged: ((Boolean) -> Unit)? = null
    )

    data class VaultCardsCustomization(
        val initialShowStorage: Boolean,
        val initialShowTrash: Boolean,
        val initialHideFabsOnScroll: Boolean = true,
        val onShowStorageChanged: (Boolean) -> Unit,
        val onShowTrashChanged: (Boolean) -> Unit,
        val onHideFabsOnScrollChanged: ((Boolean) -> Unit)? = null
    )

    fun showFilterDropdown(
        context: Context,
        anchor: View,
        isList: Boolean,
        currentSort: String,
        sortOptions: List<Pair<String, String>>,
        showLayoutToggle: Boolean = true,
        viewCustomization: FileViewCustomization? = null,
        vaultCardsCustomization: VaultCardsCustomization? = null,
        onViewModeChanged: (Boolean) -> Unit = {},
        onSortChanged: (String) -> Unit
    ) {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) return

        val sheet = BottomSheetDialog(context)
        sheet.expandFully()
        val b = BottomSheetFilterSortBinding.inflate(LayoutInflater.from(context))
        sheet.setContentView(b.root)

        val hasItems = sortOptions.any { it.first == SORT_ITEMS_ASC || it.first == SORT_ITEMS_DESC }
        val hasSize = sortOptions.any { it.first == SORT_SIZE_ASC || it.first == SORT_SIZE_DESC }
        val metricField = when {
            hasItems -> Field.ITEMS
            hasSize -> Field.SIZE
            else -> null
        }

        var selectedField = when {
            currentSort.startsWith("name") -> Field.NAME
            currentSort.startsWith("items") && metricField == Field.ITEMS -> Field.ITEMS
            currentSort.startsWith("size") && metricField == Field.SIZE -> Field.SIZE
            else -> Field.DATE
        }
        var isDesc = currentSort.endsWith("desc")

        val colorPrimaryContainer = MaterialColors.getColor(
            b.root, com.google.android.material.R.attr.colorPrimaryContainer
        )
        val colorOnPrimaryContainer = MaterialColors.getColor(
            b.root, com.google.android.material.R.attr.colorOnPrimaryContainer
        )
        val colorSurfaceHighest = MaterialColors.getColor(
            b.root, com.google.android.material.R.attr.colorSurfaceContainerHighest
        )
        val colorOnSurfaceVariant = MaterialColors.getColor(
            b.root, com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val colorOnSurface = MaterialColors.getColor(
            b.root, com.google.android.material.R.attr.colorOnSurface
        )

        fun updateLayoutButtons(listSelected: Boolean) {
            b.btnLayoutList.icon = if (listSelected) ContextCompat.getDrawable(context, R.drawable.ic_check) else null
            b.btnLayoutGrid.icon = if (!listSelected) ContextCompat.getDrawable(context, R.drawable.ic_check) else null
        }

        if (showLayoutToggle) {
            b.layoutSection.visibility = View.VISIBLE
            b.toggleLayoutGroup.check(if (isList) R.id.btnLayoutList else R.id.btnLayoutGrid)
            updateLayoutButtons(isList)
            b.toggleLayoutGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
                if (!isChecked) return@addOnButtonCheckedListener
                val nextList = checkedId == R.id.btnLayoutList
                updateLayoutButtons(nextList)
                onViewModeChanged(nextList)
            }
        } else {
            b.layoutSection.visibility = View.GONE
        }

        if (metricField != null) {
            b.sortFieldMetric.visibility = View.VISIBLE
            b.tvSortMetric.text = if (metricField == Field.ITEMS) "Items" else "Size"
        } else {
            b.sortFieldMetric.visibility = View.GONE
        }

        fun updateSortUi() {
            val entries = listOf(
                Triple(Field.NAME, b.circleSortName to b.ivSortName, b.tvSortName),
                Triple(Field.DATE, b.circleSortDate to b.ivSortDate, b.tvSortDate),
                Triple(metricField, b.circleSortMetric to b.ivSortMetric, b.tvSortMetric)
            )
            entries.forEach { (field, cardAndIcon, label) ->
                if (field == null) return@forEach
                val active = field == selectedField
                cardAndIcon.first.setCardBackgroundColor(
                    if (active) colorPrimaryContainer else colorSurfaceHighest
                )
                cardAndIcon.second.imageTintList = ColorStateList.valueOf(
                    if (active) colorOnPrimaryContainer else colorOnSurfaceVariant
                )
                label.setTextColor(if (active) colorOnSurface else colorOnSurfaceVariant)
            }

            when (selectedField) {
                Field.NAME -> {
                    b.btnOrderAsc.text = "Ascending"
                    b.btnOrderDesc.text = "Descending"
                }
                Field.DATE -> {
                    b.btnOrderAsc.text = "Oldest"
                    b.btnOrderDesc.text = "Newest"
                }
                Field.ITEMS -> {
                    b.btnOrderAsc.text = "Least"
                    b.btnOrderDesc.text = "Most"
                }
                Field.SIZE -> {
                    b.btnOrderAsc.text = "Smallest"
                    b.btnOrderDesc.text = "Largest"
                }
            }
        }

        fun emitSort() {
            val key = when (selectedField) {
                Field.NAME -> if (isDesc) SORT_NAME_DESC else SORT_NAME_ASC
                Field.DATE -> if (isDesc) SORT_DATE_DESC else SORT_DATE_ASC
                Field.ITEMS -> if (isDesc) SORT_ITEMS_DESC else SORT_ITEMS_ASC
                Field.SIZE -> if (isDesc) SORT_SIZE_DESC else SORT_SIZE_ASC
            }
            onSortChanged(key)
        }

        b.toggleOrderGroup.check(if (isDesc) R.id.btnOrderDesc else R.id.btnOrderAsc)
        updateSortUi()

        b.sortFieldName.setOnClickListener {
            if (selectedField != Field.NAME) {
                selectedField = Field.NAME
                isDesc = false
                b.toggleOrderGroup.check(R.id.btnOrderAsc)
                updateSortUi()
                emitSort()
            }
        }
        b.sortFieldDate.setOnClickListener {
            if (selectedField != Field.DATE) {
                selectedField = Field.DATE
                isDesc = true
                b.toggleOrderGroup.check(R.id.btnOrderDesc)
                updateSortUi()
                emitSort()
            }
        }
        b.sortFieldMetric.setOnClickListener {
            val mf = metricField ?: return@setOnClickListener
            if (selectedField != mf) {
                selectedField = mf
                isDesc = true
                b.toggleOrderGroup.check(R.id.btnOrderDesc)
                updateSortUi()
                emitSort()
            }
        }

        b.toggleOrderGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val nextDesc = checkedId == R.id.btnOrderDesc
            if (nextDesc != isDesc) {
                isDesc = nextDesc
                emitSort()
            }
        }

        if (viewCustomization != null) {
            b.viewCustomizationSection.visibility = View.VISIBLE
            b.cornerRadiusSlider.value = viewCustomization.initialCornerRadius.toFloat().coerceIn(0f, 50f)
            b.showFileNameSwitch.isChecked = viewCustomization.initialShowFileName
            when (viewCustomization.initialSpanCount) {
                2 -> b.spanCountToggleGroup.check(R.id.span2)
                4 -> b.spanCountToggleGroup.check(R.id.span4)
                else -> b.spanCountToggleGroup.check(R.id.span3)
            }
            b.cornerRadiusSlider.addOnChangeListener { _, value, _ ->
                viewCustomization.onCornerRadiusChanged(value.toInt())
            }
            b.spanCountToggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
                if (isChecked) {
                    val newSpan = when (checkedId) {
                        R.id.span2 -> 2
                        R.id.span4 -> 4
                        else -> 3
                    }
                    viewCustomization.onSpanCountChanged(newSpan)
                }
            }
            b.showFileNameSwitch.setOnCheckedChangeListener { _, isChecked ->
                viewCustomization.onShowFileNameChanged(isChecked)
            }
            if (viewCustomization.onHideFabOnScrollChanged != null) {
                b.hideFabOnScrollSwitch.visibility = View.VISIBLE
                b.hideFabOnScrollSwitch.isChecked = viewCustomization.initialHideFabOnScroll
                b.hideFabOnScrollSwitch.setOnCheckedChangeListener { _, isChecked ->
                    viewCustomization.onHideFabOnScrollChanged.invoke(isChecked)
                }
            } else {
                b.hideFabOnScrollSwitch.visibility = View.GONE
            }
        } else {
            b.viewCustomizationSection.visibility = View.GONE
        }

        if (vaultCardsCustomization != null) {
            b.vaultCardsSection.visibility = View.VISIBLE
            b.showVaultStorageSwitch.isChecked = vaultCardsCustomization.initialShowStorage
            b.showVaultTrashSwitch.isChecked = vaultCardsCustomization.initialShowTrash
            b.showVaultStorageSwitch.setOnCheckedChangeListener { _, isChecked ->
                vaultCardsCustomization.onShowStorageChanged(isChecked)
            }
            b.showVaultTrashSwitch.setOnCheckedChangeListener { _, isChecked ->
                vaultCardsCustomization.onShowTrashChanged(isChecked)
            }
            if (vaultCardsCustomization.onHideFabsOnScrollChanged != null) {
                b.hideHomeFabsOnScrollSwitch.visibility = View.VISIBLE
                b.hideHomeFabsOnScrollSwitch.isChecked = vaultCardsCustomization.initialHideFabsOnScroll
                b.hideHomeFabsOnScrollSwitch.setOnCheckedChangeListener { _, isChecked ->
                    vaultCardsCustomization.onHideFabsOnScrollChanged.invoke(isChecked)
                }
            } else {
                b.hideHomeFabsOnScrollSwitch.visibility = View.GONE
            }
        } else {
            b.vaultCardsSection.visibility = View.GONE
        }

        sheet.show()
    }
}
