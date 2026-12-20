package devs.org.calculator.utils

import android.app.Activity
import android.graphics.Color
import android.os.StatFs
import android.text.format.Formatter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import com.google.android.material.progressindicator.LinearProgressIndicator
import devs.org.calculator.databinding.BottomSheetStorageUsageBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object VaultStorageBottomSheet {

    private data class CatStats(
        val label: String,
        val color: Int,
        var bytes: Long = 0L,
        var count: Int = 0
    )

    fun show(activity: Activity, vaultRoot: File) {
        if (activity.isFinishing || activity.isDestroyed) return
        val sheet = BottomSheetDialog(activity)
        val b = BottomSheetStorageUsageBinding.inflate(activity.layoutInflater)
        sheet.setContentView(b.root)
        b.tvStoragePath.text = vaultRoot.absolutePath
        b.btnCloseStorage.setOnClickListener { sheet.dismiss() }
        sheet.show()

        val owner = activity as? LifecycleOwner ?: return
        owner.lifecycleScope.launch(Dispatchers.IO) {
            val images = CatStats("Images", Color.parseColor("#22C55E"))
            val videos = CatStats("Videos", Color.parseColor("#3B82F6"))
            val audio = CatStats("Audio & Voice Memos", Color.parseColor("#F59E0B"))
            val docs = CatStats("Documents", Color.parseColor("#A855F7"))
            val notes = CatStats("Notes", Color.parseColor("#06B6D4"))

            var totalBytes = 0L
            var totalFiles = 0

            val dao = devs.org.calculator.database.AppDatabase.getDatabase(activity).hiddenFileDao()
            if (vaultRoot.exists()) {
                vaultRoot.walkTopDown()
                    .filter { it.isFile && it.name != ".nomedia" && it.name != VaultMetadataStore.META_FILE_NAME }
                    .forEach { f ->
                    val sz = f.length()
                    totalBytes += sz
                    totalFiles++
                    val rel = try { f.relativeTo(vaultRoot).path.replace('\\', '/') } catch (_: Exception) { f.name }
                    when {
                        rel.startsWith("notes/") || f.extension.equals("txt", true) -> {
                            notes.bytes += sz; notes.count++
                        }
                        else -> {
                            val type = if (f.extension.equals("enc", true)) {
                                dao.getHiddenFileByPath(f.absolutePath)?.fileType
                                    ?: SecurityUtils.readMetadataFromEncryptedFile(activity, f)?.fileType
                                    ?: FileManager.FileType.DOCUMENT
                            } else {
                                FileManager.getFileType(f)
                            }
                            when (type) {
                                FileManager.FileType.IMAGE -> { images.bytes += sz; images.count++ }
                                FileManager.FileType.VIDEO -> { videos.bytes += sz; videos.count++ }
                                FileManager.FileType.AUDIO -> { audio.bytes += sz; audio.count++ }
                                FileManager.FileType.NOTE -> { notes.bytes += sz; notes.count++ }
                                else -> { docs.bytes += sz; docs.count++ }
                            }
                        }
                    }
                }
            }

            val statDir = if (vaultRoot.exists()) vaultRoot else activity.filesDir
            val stat = StatFs(statDir.absolutePath)
            val deviceTotal = stat.totalBytes.coerceAtLeast(1L)
            val deviceFree = stat.availableBytes
            val deviceUsedPct = (((deviceTotal - deviceFree) * 100L) / deviceTotal).toInt().coerceIn(0, 100)

            val allCats = listOf(images, videos, audio, docs, notes)

            withContext(Dispatchers.Main) {
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                b.tvTotalVaultUsed.text = Formatter.formatFileSize(activity, totalBytes)
                b.tvTotalFilesCount.text = "$totalFiles file${if (totalFiles == 1) "" else "s"} inside vault"
                b.progressDeviceStorage.progress = deviceUsedPct
                b.tvDeviceFreeSpace.text =
                    "Device free: ${Formatter.formatFileSize(activity, deviceFree)} of ${Formatter.formatFileSize(activity, deviceTotal)} ($deviceUsedPct% used)"

                b.categoriesContainer.removeAllViews()
                val density = activity.resources.displayMetrics.density
                val onSurface = MaterialColors.getColor(b.root, com.google.android.material.R.attr.colorOnSurface)
                val onVariant = MaterialColors.getColor(b.root, com.google.android.material.R.attr.colorOnSurfaceVariant)
                val denom = totalBytes.coerceAtLeast(1L)

                allCats.forEachIndexed { idx, cat ->
                    val pct = ((cat.bytes * 100L) / denom).toInt().coerceIn(0, 100)
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        if (idx > 0) {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = (14 * density).toInt() }
                        }
                    }
                    val header = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    val nameTv = TextView(activity).apply {
                        text = "${cat.label} (${cat.count})"
                        textSize = 13.5f
                        setTextColor(onSurface)
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val sizeTv = TextView(activity).apply {
                        text = "${Formatter.formatFileSize(activity, cat.bytes)} • ${String.format(Locale.US, "%d%%", pct)}"
                        textSize = 12.5f
                        setTextColor(onVariant)
                    }
                    header.addView(nameTv)
                    header.addView(sizeTv)

                    val bar = LinearProgressIndicator(activity).apply {
                        max = 100
                        progress = pct
                        trackCornerRadius = (4 * density).toInt()
                        trackThickness = (6 * density).toInt()
                        setIndicatorColor(cat.color)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = (6 * density).toInt() }
                    }

                    row.addView(header)
                    row.addView(bar)
                    b.categoriesContainer.addView(row)
                }
            }
        }
    }
}

