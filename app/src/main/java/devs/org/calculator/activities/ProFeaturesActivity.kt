package devs.org.calculator.activities

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import devs.org.calculator.R
import devs.org.calculator.databinding.ActivityProFeaturesBinding
import devs.org.calculator.utils.TelegramAnimations
import devs.org.calculator.utils.expandFully

class ProFeaturesActivity : BaseActivity() {

    private lateinit var binding: ActivityProFeaturesBinding

    private data class FeatureDetail(
        @DrawableRes val iconRes: Int,
        val title: String,
        val whatItDoes: String,
        val howItWorks: String
    )

    companion object {
        const val PRO_DOWNLOAD_URL = "https://calculatorhidefiles.in/pro"

        fun open(context: Context) {
            context.startActivity(Intent(context, ProFeaturesActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProFeaturesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdge()

        enableEdgeToEdge()
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        binding.toolBar.setNavigationOnClickListener { finish() }

        TelegramAnimations.applyPressBounce(binding.btnDownloadPro, 0.96f)
        binding.btnDownloadPro.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRO_DOWNLOAD_URL)))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
        }

        setupFeatureInfoSheets()

        val density = resources.displayMetrics.density
        for (i in 0 until binding.contentColumn.childCount) {
            val child = binding.contentColumn.getChildAt(i)
            child.alpha = 0f
            child.translationY = 18f * density
            child.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(i * 45L)
                .setDuration(280L)
                .setInterpolator(TelegramAnimations.EASE_OUT_QUINT)
                .start()
        }
    }

    private fun setupFeatureInfoSheets() {
        binding.rowAppDisguise.setOnClickListener {
            showFeatureInfoSheet(
                FeatureDetail(
                    iconRes = R.drawable.ic_disguise,
                    title = "App Disguise",
                    whatItDoes = "Changes the app's launcher icon, name, and home screen into a working everyday utility: Notes, Weather, Calendar, or Unit Converter.",
                    howItWorks = "Pick any disguise inside Vault Settings. Each disguise works like a real app and uses its own secret trigger (for example, entering your PIN in Notes or Unit Converter) to unlock your vault."
                )
            )
        }

        binding.rowDecoyVault.setOnClickListener {
            showFeatureInfoSheet(
                FeatureDetail(
                    iconRes = R.drawable.ic_privacy_tip,
                    title = "Decoy Vault",
                    whatItDoes = "Gives you a second, completely separate fake vault protected by its own PIN — ideal if someone asks you to unlock the app.",
                    howItWorks = "Set a Decoy PIN in Vault Settings. Entering your real PIN opens your private vault; entering the Decoy PIN opens a believable, isolated vault with its own folders and trash."
                )
            )
        }

        binding.rowIntruderSelfie.setOnClickListener {
            showFeatureInfoSheet(
                FeatureDetail(
                    iconRes = R.drawable.ic_camera,
                    title = "Intruder Selfie",
                    whatItDoes = "Records wrong unlock attempts, silently captures a front-camera photo after repeated failures, and alerts you with a red top banner when you next unlock.",
                    howItWorks = "Enable Intruder Log in Vault Settings and allow camera permission. Photos are stored privately inside the app with timestamps and are never shown in your decoy vault."
                )
            )
        }

        binding.rowSubfolders.setOnClickListener {
            showFeatureInfoSheet(
                FeatureDetail(
                    iconRes = R.drawable.ic_folder_add,
                    title = "Subfolders",
                    whatItDoes = "Lets you create folders inside folders with unlimited nesting to organize large collections neatly.",
                    howItWorks = "Open any vault folder, tap the + button, and choose Create Folder. You can navigate smoothly with breadcrumb headers and move files between any nested folders."
                )
            )
        }

        binding.rowSecretTrash.setOnClickListener {
            showFeatureInfoSheet(
                FeatureDetail(
                    iconRes = R.drawable.ic_delete,
                    title = "Secret Trash",
                    whatItDoes = "Protects against accidental deletion by moving deleted files and folders into an encrypted trash bin where you can restore them anytime.",
                    howItWorks = "Each item displays its remaining days before auto-deletion. Choose retention (7, 15, 30, 60 days, or Never) right from Trash. Decoy vault trash stays strictly isolated."
                )
            )
        }

        binding.rowCustomLocation.setOnClickListener {
            showFeatureInfoSheet(
                FeatureDetail(
                    iconRes = R.drawable.ic_storage,
                    title = "Custom Vault Location",
                    whatItDoes = "Lets you pick your own directory on device storage where the hidden .CalculatorHide folder is kept.",
                    howItWorks = "Select any allowed folder in Vault Settings (Android system folders are blocked for safety). Choose to move existing files right away or keep them in the original location and move them later."
                )
            )
        }

        binding.rowPasswordVault.setOnClickListener {
            showFeatureInfoSheet(
                FeatureDetail(
                    iconRes = R.drawable.ic_key,
                    title = "Password Vault",
                    whatItDoes = "Stores your website, app, and account logins securely offline right inside your vault.",
                    howItWorks = "All entries are encrypted locally using AES-256 with zero internet permission — your passwords never touch any cloud server or leave your phone."
                )
            )
        }

        binding.rowFolderBackup.setOnClickListener {
            showFeatureInfoSheet(
                FeatureDetail(
                    iconRes = R.drawable.ic_folder,
                    title = "Per-Folder Backup & Import",
                    whatItDoes = "Exports a single vault folder (and all files inside it) into one encrypted backup file you can restore later on your vault.",
                    howItWorks = "Long-press a folder and choose Export Folder Backup to save it with your encryption key. Tap the Import icon in the vault toolbar anytime to merge it back in."
                )
            )
        }
    }

    private fun showFeatureInfoSheet(detail: FeatureDetail) {
        if (isFinishing || isDestroyed) return
        val dp = resources.displayMetrics.density
        val sheet = BottomSheetDialog(this)
        sheet.expandFully()

        val onSurface = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOnSurface, Color.BLACK
        )
        val onSurfaceVariant = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY
        )
        val primary = MaterialColors.getColor(
            this, androidx.appcompat.R.attr.colorPrimary, Color.parseColor("#22C55E")
        )
        val primaryContainer = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorPrimaryContainer, Color.parseColor("#DCFCE7")
        )
        val onPrimaryContainer = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOnPrimaryContainer, Color.BLACK
        )
        val cardBg = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorSurfaceContainer, Color.parseColor("#F3F4F6")
        )
        val outline = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOutlineVariant, Color.LTGRAY
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((22 * dp).toInt(), (12 * dp).toInt(), (22 * dp).toInt(), (24 * dp).toInt())
        }

        val handle = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 4f * dp
                setColor(outline)
            }
            layoutParams = LinearLayout.LayoutParams((36 * dp).toInt(), (4 * dp).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (18 * dp).toInt()
            }
        }
        root.addView(handle)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val iconCard = MaterialCardView(this).apply {
            radius = 16f * dp
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(primaryContainer)
            layoutParams = LinearLayout.LayoutParams((48 * dp).toInt(), (48 * dp).toInt())
        }
        val iconView = ImageView(this).apply {
            setImageResource(detail.iconRes)
            setColorFilter(onPrimaryContainer)
            val p = (12 * dp).toInt()
            setPadding(p, p, p, p)
        }
        iconCard.addView(iconView)

        val titleTv = TextView(this).apply {
            text = detail.title
            textSize = 20f
            setTextColor(onSurface)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (14 * dp).toInt()
            }
        }
        header.addView(iconCard)
        header.addView(titleTv)
        root.addView(header)

        val whatLabel = TextView(this).apply {
            text = "WHAT IT DOES"
            textSize = 11f
            letterSpacing = 0.06f
            setTextColor(primary)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, (18 * dp).toInt(), 0, (4 * dp).toInt())
        }
        val whatBody = TextView(this).apply {
            text = detail.whatItDoes
            textSize = 14.5f
            setTextColor(onSurface)
            setLineSpacing(2f * dp, 1f)
        }
        root.addView(whatLabel)
        root.addView(whatBody)

        val howCard = MaterialCardView(this).apply {
            radius = 18f * dp
            cardElevation = 0f
            strokeWidth = (1 * dp).toInt()
            strokeColor = outline
            setCardBackgroundColor(cardBg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (16 * dp).toInt()
            }
        }
        val howInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (14 * dp).toInt(), (16 * dp).toInt(), (14 * dp).toInt())
        }
        val howLabel = TextView(this).apply {
            text = "HOW IT WORKS"
            textSize = 11f
            letterSpacing = 0.06f
            setTextColor(primary)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val howBody = TextView(this).apply {
            text = detail.howItWorks
            textSize = 13.5f
            setTextColor(onSurfaceVariant)
            setLineSpacing(2f * dp, 1f)
            setPadding(0, (5 * dp).toInt(), 0, 0)
        }
        howInner.addView(howLabel)
        howInner.addView(howBody)
        howCard.addView(howInner)
        root.addView(howCard)

        val closeBtn = MaterialButton(this).apply {
            text = "Got it"
            cornerRadius = (16 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * dp).toInt()
            ).apply {
                topMargin = (18 * dp).toInt()
            }
            setOnClickListener { sheet.dismiss() }
        }
        root.addView(closeBtn)

        sheet.setContentView(root)
        sheet.show()
    }
}
