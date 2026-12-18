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

        binding.layoutReportIssue.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Binondi/Calculator-Hide-Files/issues")))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
        }

        binding.layoutHideFileAction.setOnClickListener {
            showHideFileActionDialog()
        }

        binding.layoutAppDisguise.setOnClickListener {
            showDisguisePickerTeaseSheet()
        }

        // Pro feature teaser cards -> show Pro Features Showcase bottom sheet
        listOf(
            binding.layoutProLicense,
            binding.layoutDecoyVault,
            binding.layoutStealthTrigger,
            binding.layoutIntruderLog,
            binding.layoutPasswordManager,
            binding.layoutSecretTrash,
            binding.layoutExportBackup,
            binding.layoutImportBackup,
            binding.layoutVaultLocation
        ).forEach { view ->
            view.setOnClickListener {
                showProFeaturesShowcaseSheet()
            }
        }
    }

    private data class TeaseDisguise(
        val id: String,
        val label: String,
        val subtitle: String,
        val howItWorks: String,
        val vaultAccess: String,
        val iconRes: Int,
        val bgColorRes: Int,
        val isActive: Boolean = false
    )

    private fun showDisguisePickerTeaseSheet() {
        if (isFinishing || isDestroyed) return
        val disguises = listOf(
            TeaseDisguise(
                id = "calc",
                label = "Calculator",
                subtitle = "Default scientific calculator",
                howItWorks = "Keeps the default Calculator icon, app name, and working scientific calculator screen.",
                vaultAccess = "• Enter your Vault PIN on the calculator keypad and press = to open your vault.",
                iconRes = R.mipmap.ic_launcher,
                bgColorRes = R.color.ic_launcher_background,
                isActive = true
            ),
            TeaseDisguise(
                id = "notes",
                label = "Quick Notes",
                subtitle = "Working notes & checklist app",
                howItWorks = "Changes your launcher icon & app name to Quick Notes. Opening the app launches a real working Notes app.",
                vaultAccess = "• Tap the search/secret trigger inside Quick Notes and enter your Vault PIN.",
                iconRes = R.mipmap.ic_launcher_notes,
                bgColorRes = R.color.disguise_notes_bg
            ),
            TeaseDisguise(
                id = "weather",
                label = "Weather",
                subtitle = "Working weather forecast app",
                howItWorks = "Changes your launcher icon & app name to Weather with live forecast UI.",
                vaultAccess = "• Long-press the city header or temperature and enter your Vault PIN.",
                iconRes = R.mipmap.ic_launcher_weather,
                bgColorRes = R.color.disguise_weather_bg
            ),
            TeaseDisguise(
                id = "calendar",
                label = "Calendar",
                subtitle = "Working monthly calendar app",
                howItWorks = "Changes your launcher icon & app name to Calendar with monthly events view.",
                vaultAccess = "• Long-press the month title and enter your Vault PIN.",
                iconRes = R.mipmap.ic_launcher_calendar,
                bgColorRes = R.color.disguise_calendar_bg
            ),
            TeaseDisguise(
                id = "converter",
                label = "Unit Converter",
                subtitle = "Working unit & currency converter",
                howItWorks = "Changes your launcher icon & app name to Unit Converter.",
                vaultAccess = "• Enter your Vault PIN in the converter input and press =.",
                iconRes = R.mipmap.ic_launcher_converter,
                bgColorRes = R.color.disguise_converter_bg
            )
        )

        val sheet = BottomSheetDialog(this)
        val b = devs.org.calculator.databinding.BottomSheetDisguisePickerBinding.inflate(layoutInflater)
        sheet.setContentView(b.root)

        val primaryContainer = com.google.android.material.color.MaterialColors.getColor(
            b.root, com.google.android.material.R.attr.colorPrimaryContainer
        )
        val onPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(
            b.root, com.google.android.material.R.attr.colorOnPrimaryContainer
        )
        val primary = com.google.android.material.color.MaterialColors.getColor(
            b.root, androidx.appcompat.R.attr.colorPrimary
        )

        disguises.forEach { d ->
            val item = devs.org.calculator.databinding.ItemDisguiseOptionBinding.inflate(
                layoutInflater, b.disguiseOptionsContainer, false
            )
            item.iconBadge.setCardBackgroundColor(androidx.core.content.ContextCompat.getColor(this, d.bgColorRes))
            item.ivOptionIcon.setImageResource(d.iconRes)
            item.tvOptionTitle.text = d.label
            item.tvOptionSubtitle.text = d.subtitle
            item.activePill.visibility = if (d.isActive) View.VISIBLE else View.GONE
            if (d.isActive) {
                item.cardDisguiseOption.setCardBackgroundColor(primaryContainer)
                item.cardDisguiseOption.strokeColor = primary
                item.cardDisguiseOption.strokeWidth = (2 * resources.displayMetrics.density).toInt()
                item.tvOptionTitle.setTextColor(onPrimaryContainer)
                item.tvOptionSubtitle.setTextColor(onPrimaryContainer)
            }
            TelegramAnimations.applyPressBounce(item.cardDisguiseOption, 0.97f)
            item.cardDisguiseOption.setOnClickListener {
                sheet.dismiss()
                showDisguisePreviewTeaseSheet(d)
            }
            b.disguiseOptionsContainer.addView(item.root)
        }

        b.btnClosePicker.setOnClickListener { sheet.dismiss() }
        sheet.show()
    }

    private fun showDisguisePreviewTeaseSheet(d: TeaseDisguise) {
        if (isFinishing || isDestroyed) return
        val sheet = BottomSheetDialog(this)
        val b = devs.org.calculator.databinding.BottomSheetDisguisePreviewBinding.inflate(layoutInflater)
        sheet.setContentView(b.root)

        b.ivDisguiseIcon.setImageResource(d.iconRes)
        b.ivDisguiseIcon.imageTintList = null
        b.tvDisguiseTitle.text = "${d.label} Disguise"
        b.tvDisguiseSubtitle.text = "Launcher icon & name: ${d.label}"
        b.tvHowItWorks.text = d.howItWorks
        b.tvVaultAccessSteps.text = d.vaultAccess
        b.btnApplyDisguise.text = if (d.isActive) "Keep ${d.label}" else "Apply Disguise"

        b.btnCancelDisguise.setOnClickListener { sheet.dismiss() }
        b.btnApplyDisguise.setOnClickListener {
            sheet.dismiss()
            if (!d.isActive) {
                showProFeaturesShowcaseSheet()
            }
        }
        sheet.show()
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
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://calculatorhidefiles.in/pro")))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
        }
        sheet.show()
    }

    private fun showHideFileActionDialog() {
        val options = listOf(
            getString(R.string.hide_file_action_ask) to "Prompt every time whether to delete or keep the original file",
            getString(R.string.hide_file_action_move) to "Automatically delete the original file from gallery after hiding",
            getString(R.string.hide_file_action_copy) to "Keep a copy of the original file in its original location"
        )
        DialogUtil(this).showOptionPickerBottomSheet(
            title = getString(R.string.hide_file_action_title),
            subtitle = "Choose what happens to the original file after hiding it",
            options = options,
            selectedIndex = prefs.getHideFileAction()
        ) { which ->
            prefs.setHideFileAction(which)
            updateUI()
        }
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
            binding.proWrapImport,
            binding.proWrapVaultLocation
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
