package devs.org.calculator.utils

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import devs.org.calculator.R
import devs.org.calculator.adapters.HistoryAdapter
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.databinding.BottomSheetCalculationHistoryBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

object CalculationHistoryBottomSheet {

    fun show(context: Context, lifecycleOwner: LifecycleOwner) {
        val historyDao = AppDatabase.getDatabase(context).calculationHistoryDao()
        val sheet = BottomSheetDialog(context)
        val binding = BottomSheetCalculationHistoryBinding.inflate(LayoutInflater.from(context))
        sheet.setContentView(binding.root)

        val maxListHeight = (context.resources.displayMetrics.heightPixels * 0.55f).toInt()
        binding.historyRecyclerView.layoutParams = binding.historyRecyclerView.layoutParams.apply {
            height = maxListHeight
        }

        val historyAdapter = HistoryAdapter { _ ->
            // Reserved for future item tap actions
        }
        binding.historyRecyclerView.apply {
            layoutManager = LinearLayoutManager(context)
            itemAnimator = TelegramAnimations.createTelegramItemAnimator()
            adapter = historyAdapter
        }

        binding.btnClearHistory.setOnClickListener {
            DialogUtil(context).showMaterialDialog(
                title = context.getString(R.string.clear_history),
                message = context.getString(R.string.are_you_sure_you_want_to_clear_history),
                positiveButtonText = context.getString(R.string.delete),
                negativeButtonText = context.getString(R.string.cancel),
                callback = object : DialogUtil.DialogCallback {
                    override fun onPositiveButtonClicked() {
                        lifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                            historyDao.clearHistory()
                        }
                    }

                    override fun onNegativeButtonClicked() {}
                }
            )
        }

        val collectJob = lifecycleOwner.lifecycleScope.launch {
            historyDao.getAllHistory().collectLatest { history ->
                if (history.isEmpty()) {
                    binding.btnClearHistory.visibility = View.GONE
                    binding.emptyState.visibility = View.VISIBLE
                    binding.historyRecyclerView.visibility = View.GONE
                    historyAdapter.submitList(emptyList())
                } else {
                    binding.btnClearHistory.visibility = View.VISIBLE
                    binding.emptyState.visibility = View.GONE
                    binding.historyRecyclerView.visibility = View.VISIBLE
                    historyAdapter.submitList(history)
                }
            }
        }

        sheet.setOnDismissListener {
            collectJob.cancel()
        }

        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.show()
    }
}

