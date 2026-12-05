package devs.org.calculator.activities

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import devs.org.calculator.R
import devs.org.calculator.databinding.ActivityNotesBinding
import devs.org.calculator.databinding.ItemNoteBinding
import devs.org.calculator.utils.DialogUtil
import devs.org.calculator.utils.FileManager
import devs.org.calculator.utils.PrefsUtil
import devs.org.calculator.utils.SortPrefsHelper
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class NotesActivity : BaseActivity() {
    private lateinit var binding: ActivityNotesBinding
    private lateinit var notesAdapter: NotesAdapter
    private lateinit var notesDir: File

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNotesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        enableEdgeToEdge()
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val fileManager = FileManager(this, this)
        try {
            notesDir = File(fileManager.getHiddenDirectory(), FileManager.NOTES_DIR)
            if (!notesDir.exists()) notesDir.mkdirs()
        } catch (_: Exception) {
            android.widget.Toast.makeText(
                this,
                getString(R.string.storage_permission_is_required_for_the_app_to_function_properly),
                android.widget.Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }

        setupToolbar()
        setupRecyclerView()

        binding.addNoteFab.setOnClickListener {
            startActivity(Intent(this, EditNotesActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNotes()
    }

    private fun setupToolbar() {
        binding.toolBar.setNavigationOnClickListener {
            finish()
        }
        binding.toolBar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_notes_filter) {
                showNotesFilterDropdown()
                true
            } else false
        }
    }

    private fun showNotesFilterDropdown() {
        val prefs = PrefsUtil(this)
        val anchor = binding.toolBar.findViewById<View>(R.id.action_notes_filter) ?: binding.toolBar
        SortPrefsHelper.showFilterDropdown(
            context = this,
            anchor = anchor,
            isList = prefs.getBoolean(SortPrefsHelper.KEY_NOTES_IS_LIST, true),
            currentSort = prefs.getString(SortPrefsHelper.KEY_NOTES_SORT, SortPrefsHelper.SORT_DATE_DESC),
            sortOptions = listOf(
                SortPrefsHelper.SORT_DATE_DESC to "Date (Newest)",
                SortPrefsHelper.SORT_DATE_ASC to "Date (Oldest)",
                SortPrefsHelper.SORT_NAME_ASC to "Title (A–Z)",
                SortPrefsHelper.SORT_NAME_DESC to "Title (Z–A)"
            ),
            onViewModeChanged = { newIsList ->
                prefs.setBoolean(SortPrefsHelper.KEY_NOTES_IS_LIST, newIsList)
                applyNotesLayoutManager()
            },
            onSortChanged = { newSort ->
                prefs.setString(SortPrefsHelper.KEY_NOTES_SORT, newSort)
                refreshNotes()
            }
        )
    }

    private fun applyNotesLayoutManager() {
        val isList = PrefsUtil(this).getBoolean(SortPrefsHelper.KEY_NOTES_IS_LIST, true)
        binding.notesRecyclerView.layoutManager = if (isList) {
            LinearLayoutManager(this@NotesActivity)
        } else {
            StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
        }
    }

    private fun setupRecyclerView() {
        notesAdapter = NotesAdapter(
            onNoteClick = { file ->
                val intent = Intent(this, EditNotesActivity::class.java)
                intent.putExtra("note_path", file.absolutePath)
                startActivity(intent)
            },
            onNoteLongClick = { showDeleteConfirmDialog(it) }
        )
        binding.notesRecyclerView.apply {
            adapter = notesAdapter
        }
        applyNotesLayoutManager()
    }

    private fun refreshNotes() {
        val rawNotes = notesDir.listFiles()?.filter { it.extension == "txt" } ?: emptyList()
        val notes = SortPrefsHelper.sortNotes(this, rawNotes)
        if (notes.isEmpty()) {
            binding.emptyNotesState.visibility = View.VISIBLE
            binding.notesRecyclerView.visibility = View.GONE
        } else {
            binding.emptyNotesState.visibility = View.GONE
            binding.notesRecyclerView.visibility = View.VISIBLE
            notesAdapter.submitList(notes)
        }
    }

    private fun showDeleteConfirmDialog(file: File) {
        DialogUtil(this).showMaterialDialog(
            title = getString(R.string.delete_note),
            message = getString(R.string.are_you_sure_you_want_to_delete_this_secret_note),
            positiveButtonText = getString(R.string.delete),
            negativeButtonText = getString(R.string.cancel),
            callback = object : DialogUtil.DialogCallback {
                override fun onPositiveButtonClicked() {
                    file.delete()
                    refreshNotes()
                }
                override fun onNegativeButtonClicked() {}
            }
        )
    }

    inner class NotesAdapter(
        private val onNoteClick: (File) -> Unit,
        private val onNoteLongClick: (File) -> Unit
    ) : RecyclerView.Adapter<NotesAdapter.NoteViewHolder>() {

        private var notes = listOf<File>()

        fun submitList(newList: List<File>) {
            notes = newList
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NoteViewHolder {
            val binding = ItemNoteBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return NoteViewHolder(binding)
        }

        override fun onBindViewHolder(holder: NoteViewHolder, position: Int) {
            holder.bind(notes[position])
        }

        override fun getItemCount() = notes.size

        inner class NoteViewHolder(private val binding: ItemNoteBinding) : RecyclerView.ViewHolder(binding.root) {
            fun bind(file: File) {
                binding.noteTitle.text = file.nameWithoutExtension
                binding.noteContent.text = try { file.readText() } catch (_: Exception) { "" }
                binding.noteDate.text = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()).format(Date(file.lastModified()))

                binding.root.setOnClickListener { onNoteClick(file) }
                binding.root.setOnLongClickListener {
                    onNoteLongClick(file)
                    true
                }
            }
        }
    }
}
