package devs.org.calculator.utils

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import devs.org.calculator.R
import devs.org.calculator.databinding.BottomSheetConfirmationBinding
import devs.org.calculator.databinding.BottomSheetCalenvaultPromoBinding
import devs.org.calculator.databinding.BottomSheetDonateBinding
import devs.org.calculator.databinding.BottomSheetHideFileActionBinding
import devs.org.calculator.databinding.BottomSheetInputBinding
import devs.org.calculator.databinding.BottomSheetPasswordBackupBinding
import devs.org.calculator.databinding.BottomSheetShakeFeatureBinding

class DialogUtil(private val context: Context) {

    private var activeDialog: Dialog? = null

    fun showMaterialDialog(
        title: String,
        message: String = "",
        positiveButtonText: String,
        negativeButtonText: String,
        callback: DialogCallback,
        view: View? = null
    ): Dialog? {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) {
            return null
        }

        dismissActiveDialog()

        val bottomSheet = BottomSheetDialog(context)
        bottomSheet.expandFully()
        val binding = BottomSheetConfirmationBinding.inflate(LayoutInflater.from(context))
        bottomSheet.setContentView(binding.root)

        binding.tvDialogTitle.text = title
        if (message.isBlank()) {
            binding.tvDialogMessage.visibility = View.GONE
        } else {
            binding.tvDialogMessage.text = message
            binding.tvDialogMessage.visibility = View.VISIBLE
        }

        if (view != null) {
            binding.customViewContainer.visibility = View.VISIBLE
            binding.customViewContainer.addView(view)
        } else {
            binding.customViewContainer.visibility = View.GONE
        }

        val isDestructive = title.contains("delete", ignoreCase = true) ||
                positiveButtonText.contains("delete", ignoreCase = true) ||
                title.contains("clear", ignoreCase = true)

        if (isDestructive) {
            binding.dialogIcon.setImageResource(R.drawable.ic_delete)
            val errorColor = androidx.core.content.ContextCompat.getColor(context, R.color.md_theme_error)
            val onErrorColor = androidx.core.content.ContextCompat.getColor(context, R.color.md_theme_onError)
            val errorContainerColor = androidx.core.content.ContextCompat.getColor(context, R.color.md_theme_errorContainer)
            binding.dialogIcon.imageTintList = ColorStateList.valueOf(errorColor)
            binding.dialogIconCard.setCardBackgroundColor(errorContainerColor)
            binding.btnPositive.backgroundTintList = ColorStateList.valueOf(errorColor)
            binding.btnPositive.setTextColor(onErrorColor)
        } else if (title.contains("permission", ignoreCase = true) || message.contains("permission", ignoreCase = true)) {
            binding.dialogIcon.setImageResource(R.drawable.ic_privacy_tip)
        } else if (title.contains("un-hide", ignoreCase = true) || title.contains("unhide", ignoreCase = true)) {
            binding.dialogIcon.setImageResource(R.drawable.ic_redo)
        }

        binding.btnPositive.text = positiveButtonText
        binding.btnPositive.setOnClickListener {
            bottomSheet.dismiss()
            callback.onPositiveButtonClicked()
        }

        binding.btnNegative.text = negativeButtonText
        binding.btnNegative.setOnClickListener {
            bottomSheet.dismiss()
            callback.onNegativeButtonClicked()
        }

        bottomSheet.setOnDismissListener {
            if (activeDialog == bottomSheet) {
                activeDialog = null
            }
        }

        activeDialog = bottomSheet
        bottomSheet.show()
        return bottomSheet
    }

    fun createInputDialog(
        title: String,
        hint: String,
        initialText: String = "",
        positiveButtonText: String = context.getString(R.string.create),
        callback: InputDialogCallback
    ): Dialog? {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) {
            return null
        }

        dismissActiveDialog()

        val bottomSheet = BottomSheetDialog(context)
        bottomSheet.expandFully()
        val binding = BottomSheetInputBinding.inflate(LayoutInflater.from(context))
        bottomSheet.setContentView(binding.root)

        binding.tvInputTitle.text = title
        binding.tilInputField.hint = hint
        if (initialText.isNotEmpty()) {
            binding.etInputField.setText(initialText)
            binding.etInputField.selectAll()
        }
        binding.btnPositiveInput.text = positiveButtonText

        binding.btnPositiveInput.setOnClickListener {
            val text = binding.etInputField.text?.toString()?.trim() ?: ""
            if (text.isNotEmpty()) {
                bottomSheet.dismiss()
                callback.onPositiveButtonClicked(text)
            }
        }

        binding.btnNegativeInput.setOnClickListener {
            bottomSheet.dismiss()
        }

        bottomSheet.setOnDismissListener {
            if (activeDialog == bottomSheet) {
                activeDialog = null
            }
        }

        activeDialog = bottomSheet
        bottomSheet.show()
        return bottomSheet
    }

    fun dismissActiveDialog() {
        try {
            activeDialog?.let {
                if (it.isShowing) {
                    it.dismiss()
                }
            }
        } catch (_: Exception) {}
        activeDialog = null
    }

    fun showOptionPickerBottomSheet(
        title: String,
        subtitle: String,
        options: List<Pair<String, String>>,
        selectedIndex: Int,
        onSelected: (Int) -> Unit
    ) {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) return
        dismissActiveDialog()
        val sheet = BottomSheetDialog(context)
        sheet.expandFully()
        val b = devs.org.calculator.databinding.BottomSheetOptionPickerBinding.inflate(LayoutInflater.from(context))
        sheet.setContentView(b.root)

        b.tvPickerTitle.text = title
        b.tvPickerSubtitle.text = subtitle
        val primaryColor = com.google.android.material.color.MaterialColors.getColor(
            b.root, androidx.appcompat.R.attr.colorPrimary
        )
        val outlineColor = com.google.android.material.color.MaterialColors.getColor(
            b.root, com.google.android.material.R.attr.colorOutlineVariant
        )
        val density = context.resources.displayMetrics.density

        options.forEachIndexed { index, (optTitle, optDesc) ->
            val itemB = devs.org.calculator.databinding.ItemOptionPickerBinding.inflate(
                LayoutInflater.from(context), b.optionsContainer, false
            )
            itemB.tvOptionTitle.text = optTitle
            itemB.tvOptionDesc.text = optDesc
            val isSelected = index == selectedIndex
            itemB.ivOptionCheck.visibility = if (isSelected) View.VISIBLE else View.GONE
            itemB.optionCard.strokeColor = if (isSelected) primaryColor else outlineColor
            itemB.optionCard.strokeWidth = ((if (isSelected) 2f else 1f) * density).toInt()
            TelegramAnimations.applyPressBounce(itemB.optionCard, 0.97f)
            itemB.optionCard.setOnClickListener {
                sheet.dismiss()
                onSelected(index)
            }
            b.optionsContainer.addView(itemB.root)
        }

        b.btnPickerCancel.setOnClickListener { sheet.dismiss() }
        sheet.setOnDismissListener { if (activeDialog == sheet) activeDialog = null }
        activeDialog = sheet
        sheet.show()
    }

    fun showDonateBottomSheet(onDismiss: (() -> Unit)? = null): BottomSheetDialog? {
        return Companion.showDonateBottomSheet(context, onDismiss)
    }

    interface DialogCallback {
        fun onPositiveButtonClicked()
        fun onNegativeButtonClicked()
        fun onNaturalButtonClicked() {}
    }

    interface InputDialogCallback {
        fun onPositiveButtonClicked(input: String)
    }

    companion object {
        fun showDonateBottomSheet(context: Context, onDismiss: (() -> Unit)? = null): BottomSheetDialog? {
            if (context is Activity && (context.isFinishing || context.isDestroyed)) {
                return null
            }

            val prefsUtil = PrefsUtil(context)
            val bottomSheet = BottomSheetDialog(context)
            bottomSheet.expandFully()
            val binding = BottomSheetDonateBinding.inflate(LayoutInflater.from(context))
            bottomSheet.setContentView(binding.root)

            prefsUtil.setDonateShown()

            val openUrl = { url: String ->
                prefsUtil.setDonateNeverShowAgain(true)
                try {
                    (context.applicationContext as? devs.org.calculator.CalculatorApp)?.isWaitingForResult = true
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    context.startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(context, "Could not open link", Toast.LENGTH_SHORT).show()
                }
            }

            binding.cardGitHubSponsors.setOnClickListener {
                openUrl(context.getString(R.string.github_sponsors_url))
            }

            binding.cardBuyMeACoffee.setOnClickListener {
                openUrl(context.getString(R.string.coffee_url))
            }

            binding.cardPayPal.setOnClickListener {
                openUrl(context.getString(R.string.paypal_url))
            }

            binding.cardKofi.setOnClickListener {
                openUrl(context.getString(R.string.ko_fi_url))
            }

            binding.cardUpi.setOnClickListener {
                prefsUtil.setDonateNeverShowAgain(true)
                val upiId = context.getString(R.string.upi_id)
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("UPI ID", upiId)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(context, context.getString(R.string.upi_copied_toast), Toast.LENGTH_SHORT).show()

                try {
                    (context.applicationContext as? devs.org.calculator.CalculatorApp)?.isWaitingForResult = true
                    val upiUri = Uri.parse("upi://pay?pa=$upiId&pn=Binondi%20Borthakur&cu=INR")
                    val intent = Intent(Intent.ACTION_VIEW, upiUri)
                    context.startActivity(intent)
                } catch (_: Exception) {
                    // Handled: clipboard copy is sufficient
                }
            }

            val currentNeverShow = prefsUtil.getBoolean(PrefsUtil.PREF_DONATE_NEVER_SHOW_AGAIN, false)
            binding.cbNeverShowAgain.isChecked = currentNeverShow

            binding.cbNeverShowAgain.setOnCheckedChangeListener { _, isChecked ->
                prefsUtil.setDonateNeverShowAgain(isChecked)
            }

            binding.btnMaybeLater.setOnClickListener {
                prefsUtil.setDonateNeverShowAgain(binding.cbNeverShowAgain.isChecked)
                bottomSheet.dismiss()
            }

            bottomSheet.setOnDismissListener {
                prefsUtil.setDonateNeverShowAgain(binding.cbNeverShowAgain.isChecked)
                onDismiss?.invoke()
            }

            bottomSheet.show()
            return bottomSheet
        }

        fun showShakeFeatureAnnouncement(context: Context, onDismiss: (() -> Unit)? = null): BottomSheetDialog? {
            if (context is Activity && (context.isFinishing || context.isDestroyed)) {
                return null
            }

            val prefsUtil = PrefsUtil(context)
            val bottomSheet = BottomSheetDialog(context)
            bottomSheet.expandFully()
            val binding = BottomSheetShakeFeatureBinding.inflate(LayoutInflater.from(context))
            bottomSheet.setContentView(binding.root)

            binding.btnEnableShake.setOnClickListener {
                prefsUtil.setShakeToCloseEnabled(true)
                prefsUtil.setSeenShakeAnnouncement(true)
                Toast.makeText(context, context.getString(R.string.shake_enabled_toast), Toast.LENGTH_LONG).show()
                bottomSheet.dismiss()
            }

            binding.btnMaybeLater.setOnClickListener {
                prefsUtil.setSeenShakeAnnouncement(true)
                bottomSheet.dismiss()
            }

            bottomSheet.setOnDismissListener {
                prefsUtil.setSeenShakeAnnouncement(true)
                onDismiss?.invoke()
            }

            bottomSheet.show()
            return bottomSheet
        }

        fun showCalenVaultPromoBottomSheet(
            context: Context,
            showNeverShowAgain: Boolean = true,
            onDismiss: (() -> Unit)? = null
        ): BottomSheetDialog? {
            if (context is Activity && (context.isFinishing || context.isDestroyed)) {
                return null
            }

            val prefsUtil = PrefsUtil(context)
            val bottomSheet = BottomSheetDialog(context)
            bottomSheet.expandFully()
            val binding = BottomSheetCalenvaultPromoBinding.inflate(LayoutInflater.from(context))
            bottomSheet.setContentView(binding.root)

            if (!showNeverShowAgain) {
                binding.cbNeverShowAgain.visibility = View.GONE
            } else {
                binding.cbNeverShowAgain.visibility = View.VISIBLE
                binding.cbNeverShowAgain.isChecked = prefsUtil.hasSeenCalenVaultPromoNeverShowAgain()
                binding.cbNeverShowAgain.setOnCheckedChangeListener { _, isChecked ->
                    prefsUtil.setCalenVaultPromoNeverShowAgain(isChecked)
                }
            }

            binding.btnViewCalenVault.setOnClickListener {
                if (showNeverShowAgain && binding.cbNeverShowAgain.isChecked) {
                    prefsUtil.setCalenVaultPromoNeverShowAgain(true)
                }
                val url = context.getString(R.string.calenvault_github_url)
                try {
                    (context.applicationContext as? devs.org.calculator.CalculatorApp)?.isWaitingForResult = true
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    context.startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                }
                bottomSheet.dismiss()
            }

            binding.btnMaybeLater.setOnClickListener {
                if (showNeverShowAgain && binding.cbNeverShowAgain.isChecked) {
                    prefsUtil.setCalenVaultPromoNeverShowAgain(true)
                }
                bottomSheet.dismiss()
            }

            bottomSheet.setOnDismissListener {
                if (showNeverShowAgain && binding.cbNeverShowAgain.isChecked) {
                    prefsUtil.setCalenVaultPromoNeverShowAgain(true)
                }
                onDismiss?.invoke()
            }

            bottomSheet.show()
            return bottomSheet
        }

        fun showPasswordBackupBottomSheet(
            activity: Activity,
            password: String,
            title: String? = null,
            message: String? = null,
            onConfirmed: () -> Unit = {}
        ): BottomSheetDialog? {
            if (activity.isFinishing || activity.isDestroyed) {
                return null
            }

            val bottomSheet = BottomSheetDialog(activity)
            bottomSheet.expandFully()
            val binding = BottomSheetPasswordBackupBinding.inflate(activity.layoutInflater)
            bottomSheet.setContentView(binding.root)

            if (title != null) {
                binding.tvBackupTitle.text = title
            }
            if (message != null) {
                binding.tvBackupSubtitle.text = message
            }

            var isPasswordVisible = true
            binding.tvPasswordValue.text = password

            binding.btnToggleVisibility.setOnClickListener {
                isPasswordVisible = !isPasswordVisible
                if (isPasswordVisible) {
                    binding.tvPasswordValue.text = password
                    binding.btnToggleVisibility.setImageResource(R.drawable.ic_visibility)
                } else {
                    binding.tvPasswordValue.text = "•".repeat(password.length.coerceAtLeast(6))
                    binding.btnToggleVisibility.setImageResource(R.drawable.ic_visibility_off)
                }
            }

            binding.btnCopyPassword.setOnClickListener {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Password", password)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(activity, activity.getString(R.string.password_copied_toast), Toast.LENGTH_SHORT).show()
            }

            binding.btnSharePassword.setOnClickListener {
                val shareText = activity.getString(R.string.share_password_template, password)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, activity.getString(R.string.share_password_subject))
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                (activity.application as? devs.org.calculator.CalculatorApp)?.isWaitingForResult = true
                activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.share_password)))
            }

            binding.btnConfirmSaved.setOnClickListener {
                bottomSheet.dismiss()
            }

            bottomSheet.setOnDismissListener {
                onConfirmed()
            }

            bottomSheet.show()
            return bottomSheet
        }

        fun showHideFileActionBottomSheet(
            activity: Activity,
            onActionSelected: (deleteOriginal: Boolean) -> Unit,
            onDismissed: () -> Unit = {}
        ): BottomSheetDialog? {
            if (activity.isFinishing || activity.isDestroyed) {
                return null
            }

            val bottomSheet = BottomSheetDialog(activity)
            bottomSheet.expandFully()
            val binding = BottomSheetHideFileActionBinding.inflate(activity.layoutInflater)
            bottomSheet.setContentView(binding.root)

            var isMoveSelected = true
            var isConfirmed = false

            fun updateSelectionUI() {
                val typedValuePrimary = TypedValue()
                val typedValueOutline = TypedValue()
                activity.theme.resolveAttribute(androidx.appcompat.R.attr.colorPrimary, typedValuePrimary, true)
                activity.theme.resolveAttribute(com.google.android.material.R.attr.colorOutlineVariant, typedValueOutline, true)

                if (isMoveSelected) {
                    binding.cardMove.strokeColor = typedValuePrimary.data
                    binding.cardMove.strokeWidth = (2 * activity.resources.displayMetrics.density).toInt()
                    binding.ivRadioMove.visibility = View.VISIBLE

                    binding.cardCopy.strokeColor = typedValueOutline.data
                    binding.cardCopy.strokeWidth = (1 * activity.resources.displayMetrics.density).toInt()
                    binding.ivRadioCopy.visibility = View.GONE
                } else {
                    binding.cardCopy.strokeColor = typedValuePrimary.data
                    binding.cardCopy.strokeWidth = (2 * activity.resources.displayMetrics.density).toInt()
                    binding.ivRadioCopy.visibility = View.VISIBLE

                    binding.cardMove.strokeColor = typedValueOutline.data
                    binding.cardMove.strokeWidth = (1 * activity.resources.displayMetrics.density).toInt()
                    binding.ivRadioMove.visibility = View.GONE
                }
            }

            binding.cardMove.setOnClickListener {
                isMoveSelected = true
                updateSelectionUI()
            }

            binding.cardCopy.setOnClickListener {
                isMoveSelected = false
                updateSelectionUI()
            }

            binding.btnConfirmAction.setOnClickListener {
                isConfirmed = true
                val prefsUtil = PrefsUtil(activity)
                if (binding.cbRememberChoice.isChecked) {
                    prefsUtil.setHideFileAction(
                        if (isMoveSelected) PrefsUtil.HIDE_ACTION_MOVE else PrefsUtil.HIDE_ACTION_COPY
                    )
                }
                bottomSheet.dismiss()
                onActionSelected(isMoveSelected)
            }

            binding.btnCancelAction.setOnClickListener {
                bottomSheet.dismiss()
            }

            bottomSheet.setOnDismissListener {
                if (!isConfirmed) {
                    onDismissed()
                }
            }

            bottomSheet.show()
            return bottomSheet
        }
    }
}

fun BottomSheetDialog.expandFully(onShow: ((DialogInterface) -> Unit)? = null) {
    behavior.state = BottomSheetBehavior.STATE_EXPANDED
    behavior.skipCollapsed = true
    behavior.isFitToContents = true

    setOnShowListener { dialog ->
        val d = dialog as? BottomSheetDialog ?: return@setOnShowListener
        val bottomSheetInternal = d.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        if (bottomSheetInternal != null) {
            var ctx: Context? = d.context
            while (ctx is android.content.ContextWrapper && ctx !is Activity) {
                ctx = ctx.baseContext
            }
            val themeCtx = ctx ?: d.context
            val bgColor = com.google.android.material.color.MaterialColors.getColor(
                themeCtx,
                com.google.android.material.R.attr.colorSurfaceContainerLow,
                androidx.core.content.ContextCompat.getColor(themeCtx, devs.org.calculator.R.color.md_theme_surfaceContainerLow)
            )
            androidx.core.view.ViewCompat.setBackgroundTintList(bottomSheetInternal, ColorStateList.valueOf(bgColor))

            val b = BottomSheetBehavior.from(bottomSheetInternal)
            b.state = BottomSheetBehavior.STATE_EXPANDED
            b.skipCollapsed = true
            b.isFitToContents = true
        }
        onShow?.invoke(dialog)
    }
}