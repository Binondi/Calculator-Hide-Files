package devs.org.calculator.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import devs.org.calculator.R
import devs.org.calculator.database.AppDatabase
import devs.org.calculator.database.HiddenFileRepository
import devs.org.calculator.databinding.ActivitySettingsBinding
import devs.org.calculator.databinding.BottomSheetProFeaturesBinding
import devs.org.calculator.databinding.MigrationProgressDialogBinding
import devs.org.calculator.utils.DialogUtil
import devs.org.calculator.utils.FileManager
import devs.org.calculator.utils.PrefsUtil
import devs.org.calculator.utils.SecurityUtils
import devs.org.calculator.utils.TelegramAnimations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsActivity : BaseActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var DEV_GITHUB_URL = ""
    private var GITHUB_URL = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdge()
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        DEV_GITHUB_URL = getString(R.string.github_profile)
        GITHUB_URL = getString(R.string.calculator_hide_files, DEV_GITHUB_URL)
        setupUI()
        loadSettings()
        setupListeners()
    }

    private fun setupUI() {
        binding.topAppBar.setNavigationOnClickListener {
            finish()
        }
    }


    private fun loadSettings() {
        val hasKey = SecurityUtils.hasCustomKey(this)
        binding.customKeyTitleText.text = if (hasKey) {
            getString(R.string.change_encryption_key)
        } else {
            getString(R.string.set_custom_encryption_key)
        }
        binding.customKeyDescriptionText.text = if (hasKey) {
            getString(R.string.key_configured_subtitle)
        } else {
            getString(R.string.no_key_configured)
        }

        val hideAction = prefs.getHideFileAction()
        binding.hideFileActionSummaryText.text = when (hideAction) {
            PrefsUtil.HIDE_ACTION_MOVE -> getString(R.string.hide_file_action_move)
            PrefsUtil.HIDE_ACTION_COPY -> getString(R.string.hide_file_action_copy)
            else -> getString(R.string.hide_file_action_ask)
        }
        binding.screenshotRestrictionSwitch.isChecked = prefs.getBoolean("screenshot_restriction", true)
        binding.encryptionSwitch.isChecked = prefs.getBoolean("encryption", false) && hasKey
        binding.gotomain.isChecked = prefs.getBoolean("is_vault_enabled", true)

        val isShakeEnabled = prefs.isShakeToCloseEnabled()
        binding.shakeToCloseSwitch.isChecked = isShakeEnabled
        binding.shakeOptionsContainer.visibility = if (isShakeEnabled) View.VISIBLE else View.GONE

        val sensitivity = prefs.getShakeSensitivity()
        binding.shakeSensitivitySlider.value = sensitivity.toFloat()
        updateShakeSensitivityLabel(sensitivity)

        binding.shakeVibrateSwitch.isChecked = prefs.isShakeVibrateEnabled()
        updateUI()
    }

    private fun updateShakeSensitivityLabel(level: Int) {
        val label = when (level) {
            1 -> getString(R.string.shake_sensitivity_hard)
            2 -> getString(R.string.shake_sensitivity_firm)
            3 -> getString(R.string.shake_sensitivity_normal)
            4 -> getString(R.string.shake_sensitivity_gentle)
            5 -> getString(R.string.shake_sensitivity_light)
            else -> getString(R.string.shake_sensitivity_normal)
        }
        binding.tvShakeSensitivityValue.text = label
    }

    private fun setupListeners() {
        binding.encryptionSwitch.setOnClickListener {
            val isChecked = binding.encryptionSwitch.isChecked
            if (isChecked) {
                if (!SecurityUtils.hasCustomKey(this)) {
                    binding.encryptionSwitch.isChecked = false
                    SecurityUtils.showSetKeyBottomSheet(
                        activity = this,
                        title = getString(R.string.encryption_key_required_title),
                        subtitle = getString(R.string.encryption_key_required_message),
                        onKeySet = {
                            binding.encryptionSwitch.isChecked = true
                            prefs.setBoolean("encryption", true)
                            updateUI()
                        },
                        onDismissed = {
                            binding.encryptionSwitch.isChecked = false
                            prefs.setBoolean("encryption", false)
                            updateUI()
                        }
                    )
                } else {
                    prefs.setBoolean("encryption", true)
                }
            } else {
                prefs.setBoolean("encryption", false)
            }
        }
        binding.changePassLayout.setOnClickListener {
            startActivity(Intent(this, SetupPasswordActivity::class.java))
        }

        binding.screenshotRestrictionSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.setBoolean("screenshot_restriction", isChecked)
            if (isChecked) {
                enableScreenshotRestriction()
            } else {
                disableScreenshotRestriction()
            }
        }

        binding.shakeToCloseSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.setShakeToCloseEnabled(isChecked)
            binding.shakeOptionsContainer.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        binding.shakeSensitivitySlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val level = value.toInt()
                prefs.setShakeSensitivity(level)
                updateShakeSensitivityLabel(level)
            }
        }

        binding.shakeVibrateSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.setShakeVibrateEnabled(isChecked)
        }
        binding.gotomain.setOnCheckedChangeListener { _, isChecked ->
            prefs.setBoolean("is_vault_enabled", isChecked)
        }

        binding.customKeyStatusLayout.setOnClickListener {
            SecurityUtils.showSetKeyBottomSheet(
                activity = this,
                onKeySet = {
                    updateUI()
                },
                onDismissed = {
                    updateUI()
                }
            )
        }

        binding.migrateEncryptionLayout.setOnClickListener {
            val hiddenDir = File(Environment.getExternalStorageDirectory(), FileManager.HIDDEN_DIR)
            lifecycleScope.launch(Dispatchers.IO) {
                val legacyFiles = SecurityUtils.findLegacyFiles(hiddenDir)
                withContext(Dispatchers.Main) {
                    if (legacyFiles.isEmpty()) {
                        Toast.makeText(this@SettingsActivity, getString(R.string.no_legacy_files_to_migrate), Toast.LENGTH_SHORT).show()
                    } else {
                        SecurityUtils.showMigrationBottomSheet(this@SettingsActivity, legacyFiles)
                    }
                }
            }
        }

        binding.layoutHowItWorks.setOnClickListener {
            val intent = Intent(this, OnboardingActivity::class.java)
            intent.putExtra(OnboardingActivity.EXTRA_FROM_SETTINGS, true)
            startActivity(intent)
        }

        binding.layoutSourceCode.setOnClickListener {
            DEV_GITHUB_URL = getString(R.string.github_profile)
            GITHUB_URL = getString(R.string.calculator_hide_files, DEV_GITHUB_URL)
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL)))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
        }

        binding.layoutDonate.setOnClickListener {
            DialogUtil.showDonateBottomSheet(this)
        }

        binding.layoutHideFileAction.setOnClickListener {
            showHideFileActionDialog()
        }

        // Pro feature teaser cards -> show Pro Features Showcase bottom sheet
        listOf(
            binding.layoutProLicense,
            binding.layoutDecoyVault,
            binding.layoutStealthTrigger,
            binding.layoutIntruderLog,
            binding.layoutPasswordManager,
            binding.layoutAppDisguise,
            binding.layoutSecretTrash,
            binding.layoutExportBackup,
            binding.layoutImportBackup
        ).forEach { view ->
            view.setOnClickListener {
                showProFeaturesShowcaseSheet()
            }
        }
    }

    private fun showProFeaturesShowcaseSheet() {
        if (isFinishing || isDestroyed) return
        val sheet = BottomSheetDialog(this)
        sheet.setOnShowListener {
            val bottomSheet = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }
        val b = BottomSheetProFeaturesBinding.inflate(layoutInflater)
        sheet.setContentView(b.root)

        TelegramAnimations.applyPressBounce(b.btnGetPro, 0.94f)
        b.btnGetPro.setOnClickListener {
            sheet.dismiss()
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://calculatorhideapp.vercel.app/pro.html")))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
        }
        sheet.show()
    }

    private fun showHideFileActionDialog() {
        val items = arrayOf(
            getString(R.string.hide_file_action_ask),
            getString(R.string.hide_file_action_move),
            getString(R.string.hide_file_action_copy)
        )
        val currentAction = prefs.getHideFileAction()

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.hide_file_action_title))
            .setSingleChoiceItems(items, currentAction) { dialog, which ->
                prefs.setHideFileAction(which)
                updateUI()
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun enableScreenshotRestriction() {
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
    }

    private fun disableScreenshotRestriction() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun updateUI() {
        val hasKey = SecurityUtils.hasCustomKey(this)
        binding.customKeyTitleText.text = if (hasKey) {
            getString(R.string.change_encryption_key)
        } else {
            getString(R.string.set_custom_encryption_key)
        }
        binding.encryptionSwitch.isChecked = prefs.getBoolean("encryption", false) && hasKey
        binding.customKeyDescriptionText.text = if (hasKey) {
            getString(R.string.key_configured_subtitle)
        } else {
            getString(R.string.no_key_configured)
        }

        val hideAction = prefs.getHideFileAction()
        binding.hideFileActionSummaryText.text = when (hideAction) {
            PrefsUtil.HIDE_ACTION_MOVE -> getString(R.string.hide_file_action_move)
            PrefsUtil.HIDE_ACTION_COPY -> getString(R.string.hide_file_action_copy)
            else -> getString(R.string.hide_file_action_ask)
        }

        // Show Pro teaser cards in Vault Settings
        binding.cardProLicense.visibility = View.VISIBLE
        listOf(
            binding.proWrapDecoy,
            binding.proWrapStealth,
            binding.proWrapIntruder,
            binding.proWrapPasswords,
            binding.proWrapDisguise,
            binding.proWrapTrash,
            binding.proWrapExport,
            binding.proWrapImport
        ).forEach { it.visibility = View.VISIBLE }

        // Hide Migrate Encryption if there are no legacy files to migrate
        val hiddenDir = File(Environment.getExternalStorageDirectory(), FileManager.HIDDEN_DIR)
        lifecycleScope.launch(Dispatchers.IO) {
            val hasLegacy = SecurityUtils.findLegacyFiles(hiddenDir).isNotEmpty()
            withContext(Dispatchers.Main) {
                val vis = if (hasLegacy) View.VISIBLE else View.GONE
                binding.dividerMigrateEncryption.visibility = vis
                binding.migrateEncryptionLayout.visibility = vis
            }
        }
    }
}
