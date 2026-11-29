package devs.org.calculator.activities

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import devs.org.calculator.R
import devs.org.calculator.adapters.HistoryAdapter
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.databinding.ActivityCalculationHistoryBinding
import devs.org.calculator.utils.DialogUtil
import devs.org.calculator.utils.TelegramAnimations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class CalculationHistoryActivity : BaseCalculatorActivity() {
    private lateinit var binding: ActivityCalculationHistoryBinding
    private val historyDao by lazy { AppDatabase.getDatabase(this).calculationHistoryDao() }
    private lateinit var historyAdapter: HistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCalculationHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdge()
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        setupToolbar()
        setupRecyclerView()
        observeHistory()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.inflateMenu(R.menu.history_menu)
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.clear_history) {
                showClearHistoryDialog()
                true
            } else {
                false
            }
        }
    }

    private fun setupRecyclerView() {
        historyAdapter = HistoryAdapter { history ->
            // for now i am not using it
        }
        binding.historyRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@CalculationHistoryActivity)
            itemAnimator = TelegramAnimations.createTelegramItemAnimator()
            adapter = historyAdapter
        }
    }

    private fun observeHistory() {
        lifecycleScope.launch {
            historyDao.getAllHistory().collectLatest { history ->
                if (history.isEmpty()) {
                    TelegramAnimations.showViewAnimated(binding.emptyState, duration = 240L, translateYDp = 10f)
                    TelegramAnimations.hideViewAnimated(binding.historyRecyclerView, duration = 150L, translateYDp = 0f)
                } else {
                    TelegramAnimations.hideViewAnimated(binding.emptyState, duration = 150L, translateYDp = 0f)
                    TelegramAnimations.showViewAnimated(binding.historyRecyclerView, duration = 240L, translateYDp = 8f)
                    historyAdapter.submitList(history)
                }
            }
        }
    }

    private fun showClearHistoryDialog() {
        DialogUtil(this).showMaterialDialog(
            title = getString(R.string.clear_history),
            message = getString(R.string.are_you_sure_you_want_to_clear_history),
            positiveButtonText = getString(R.string.delete),
            negativeButtonText = getString(R.string.cancel),
            callback = object : DialogUtil.DialogCallback {
                override fun onPositiveButtonClicked() {
                    lifecycleScope.launch(Dispatchers.IO) {
                        historyDao.clearHistory()
                    }
                }
                override fun onNegativeButtonClicked() {}
            }
        )
    }
}
