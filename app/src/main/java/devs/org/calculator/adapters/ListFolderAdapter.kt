package devs.org.calculator.adapters

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import devs.org.calculator.R
import devs.org.calculator.utils.TelegramAnimations
import java.io.File

class ListFolderAdapter(
    private val onFolderClick: (File) -> Unit,
    private val onFolderLongClick: (File) -> Unit,
    private val onSelectionModeChanged: (Boolean) -> Unit,
    private val onSelectionCountChanged: (Int) -> Unit
) : ListAdapter<File, ListFolderAdapter.FolderViewHolder>(FolderDiffCallback()) {

    private val selectedItems = mutableSetOf<Int>()
    private var isSelectionMode = false
    private var lastAnimatedPosition = -1

    inner class FolderViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val folderNameTextView: TextView = itemView.findViewById(R.id.folderName)
        private val selectedView: View? = itemView.findViewById(R.id.selected)
        private val selectedLayer: View = itemView.findViewById(R.id.selectedLayer)
        private val cardView: com.google.android.material.card.MaterialCardView? = itemView.findViewById(R.id.cardView)

        fun bind(folder: File, onFolderClick: (File) -> Unit, onFolderLongClick: (File) -> Unit, isSelected: Boolean) {
            folderNameTextView.text = folder.name

            TelegramAnimations.animateSelectionState(
                badgeView = selectedView,
                overlayView = selectedLayer,
                isSelected = isSelected,
                animate = true,
                overlayTargetAlpha = 0.12f,
                cardView = cardView,
                selectedScale = 0.98f
            )

            itemView.setOnClickListener { 
                if (isSelectionMode) {
                    toggleSelection(adapterPosition)
                } else {
                    onFolderClick(folder)
                }
            }
            
            itemView.setOnLongClickListener {
                if (!isSelectionMode) {
                    enterSelectionMode()
                    onFolderLongClick(folder)
                    toggleSelection(adapterPosition)
                }
                true
            }
        }

        private fun toggleSelection(position: Int) {
            if (selectedItems.contains(position)) {
                selectedItems.remove(position)
                if (selectedItems.isEmpty()) {
                    exitSelectionMode()
                }
            } else {
                selectedItems.add(position)
            }
            onSelectionCountChanged(selectedItems.size)
            notifyItemChanged(position)
        }
    }

    private fun enterSelectionMode() {
        isSelectionMode = true
        onSelectionModeChanged(true)
    }

    private fun exitSelectionMode() {
        isSelectionMode = false
        onSelectionModeChanged(false)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_folder_list_style, parent, false)
        TelegramAnimations.applyPressBounce(view, 0.97f)
        return FolderViewHolder(view)
    }

    override fun onBindViewHolder(holder: FolderViewHolder, position: Int) {
        val folder = getItem(position)
        holder.bind(folder, onFolderClick, onFolderLongClick, selectedItems.contains(position))
        lastAnimatedPosition = TelegramAnimations.animateRecyclerItemEntrance(holder.itemView, position, lastAnimatedPosition)
    }

    fun getSelectedItems(): List<File> {
        return selectedItems.mapNotNull { position ->
            if (position < itemCount) getItem(position) else null
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    fun clearSelection() {
        val wasInSelectionMode = isSelectionMode
        selectedItems.clear()
        if (wasInSelectionMode) {
            exitSelectionMode()
        }
        onSelectionCountChanged(0)
        notifyDataSetChanged()
    }

    fun onBackPressed(): Boolean {
        return if (isInSelectionMode()) {
            clearSelection()
            true
        } else {
            false
        }
    }

    fun isInSelectionMode(): Boolean {
        return isSelectionMode
    }

    private class FolderDiffCallback : DiffUtil.ItemCallback<File>() {
        override fun areItemsTheSame(oldItem: File, newItem: File): Boolean {
            return oldItem.absolutePath == newItem.absolutePath
        }

        override fun areContentsTheSame(oldItem: File, newItem: File): Boolean {
            return oldItem.name == newItem.name
        }
    }
}