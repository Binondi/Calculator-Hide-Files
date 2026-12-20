package devs.org.calculator.utils

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import java.io.File
import java.util.Locale
import kotlin.math.sqrt

object VoiceMemoBottomSheet {

    fun show(activity: Activity, onRecorded: (File) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        val sheet = BottomSheetDialog(activity)
        val density = activity.resources.displayMetrics.density
        val pad = (24 * density).toInt()

        val onSurface = MaterialColors.getColor(
            activity,
            com.google.android.material.R.attr.colorOnSurface,
            0xFF000000.toInt()
        )
        val onVariant = MaterialColors.getColor(
            activity,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            0xFF666666.toInt()
        )
        val primaryColor = MaterialColors.getColor(
            activity,
            androidx.appcompat.R.attr.colorPrimary,
            0xFF22C55E.toInt()
        )
        val trackColor = MaterialColors.getColor(
            activity,
            com.google.android.material.R.attr.colorSurfaceContainerHighest,
            0xFF333333.toInt()
        )

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad, pad, pad)
        }

        val titleTv = TextView(activity).apply {
            text = "Record Voice Memo"
            textSize = 20f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(onSurface)
        }
        val statusTv = TextView(activity).apply {
            text = "Tap Start to record directly into this vault folder"
            textSize = 13f
            setTextColor(onVariant)
            gravity = Gravity.CENTER
            setPadding(0, (6 * density).toInt(), 0, (16 * density).toInt())
        }
        val waveformView = VoiceWaveformView(activity, primaryColor, trackColor).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (64 * density).toInt()
            ).apply {
                bottomMargin = (14 * density).toInt()
            }
        }
        val timerTv = TextView(activity).apply {
            text = "00:00"
            textSize = 36f
            setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            setTextColor(onSurface)
            setPadding(0, 0, 0, (20 * density).toInt())
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val cancelBtn = MaterialButton(
            activity,
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = "Cancel"
            layoutParams = LinearLayout.LayoutParams(0, (48 * density).toInt(), 1f).apply {
                marginEnd = (8 * density).toInt()
            }
        }
        val actionBtn = MaterialButton(activity).apply {
            text = "Start Recording"
            layoutParams = LinearLayout.LayoutParams(0, (48 * density).toInt(), 1.4f).apply {
                marginStart = (8 * density).toInt()
            }
        }
        btnRow.addView(cancelBtn)
        btnRow.addView(actionBtn)

        root.addView(titleTv)
        root.addView(statusTv)
        root.addView(waveformView)
        root.addView(timerTv)
        root.addView(btnRow)
        sheet.setContentView(root)

        var recorder: MediaRecorder? = null
        var outputFile: File? = null
        var isRecording = false
        var startMs = 0L
        val handler = Handler(Looper.getMainLooper())
        val ticker = object : Runnable {
            override fun run() {
                if (!isRecording) return
                val sec = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
                timerTv.text = String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)
                val rawAmp = try { recorder?.maxAmplitude ?: 0 } catch (_: Exception) { 0 }
                // Normalize with sqrt curve so soft speech visibly moves the bars
                val norm = sqrt((rawAmp / 32767f).coerceIn(0f, 1f))
                waveformView.pushAmplitude(norm)
                handler.postDelayed(this, 60L)
            }
        }

        fun releaseRecorder(deleteTemp: Boolean) {
            isRecording = false
            handler.removeCallbacks(ticker)
            waveformView.reset()
            try { recorder?.stop() } catch (_: Exception) {}
            try { recorder?.release() } catch (_: Exception) {}
            recorder = null
            if (deleteTemp) {
                outputFile?.delete()
                outputFile = null
            }
        }

        actionBtn.setOnClickListener {
            if (!isRecording) {
                try {
                    val temp = File(activity.cacheDir, "VoiceMemo_${System.currentTimeMillis()}.m4a")
                    val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        MediaRecorder(activity)
                    } else {
                        @Suppress("DEPRECATION")
                        MediaRecorder()
                    }
                    mr.setAudioSource(MediaRecorder.AudioSource.MIC)
                    mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    mr.setAudioEncodingBitRate(128000)
                    mr.setAudioSamplingRate(44100)
                    mr.setOutputFile(temp.absolutePath)
                    mr.prepare()
                    mr.start()

                    recorder = mr
                    outputFile = temp
                    isRecording = true
                    startMs = System.currentTimeMillis()
                    statusTv.text = "Recording... Tap Stop & Save when finished"
                    actionBtn.text = "Stop & Save"
                    sheet.setCancelable(false)
                    handler.post(ticker)
                } catch (e: Exception) {
                    releaseRecorder(deleteTemp = true)
                    Toast.makeText(activity, "Could not start recording: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } else {
                val saved = outputFile
                releaseRecorder(deleteTemp = false)
                sheet.dismiss()
                if (saved != null && saved.exists() && saved.length() > 0L) {
                    onRecorded(saved)
                } else {
                    saved?.delete()
                    Toast.makeText(activity, "Recording was empty", Toast.LENGTH_SHORT).show()
                }
            }
        }

        cancelBtn.setOnClickListener {
            releaseRecorder(deleteTemp = true)
            sheet.dismiss()
        }

        val lifecycleOwner = activity as? androidx.lifecycle.LifecycleOwner
        val destroyObserver = object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                releaseRecorder(deleteTemp = true)
                try { sheet.dismiss() } catch (_: Exception) {}
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(destroyObserver)

        sheet.setOnDismissListener {
            lifecycleOwner?.lifecycle?.removeObserver(destroyObserver)
            if (isRecording) {
                releaseRecorder(deleteTemp = true)
            }
        }

        sheet.show()
    }

    private class VoiceWaveformView(
        context: Context,
        private val activeColor: Int,
        private val idleColor: Int
    ) : View(context) {
        private val barCount = 32
        private val levels = FloatArray(barCount)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var isActive = false

        fun pushAmplitude(normalized: Float) {
            isActive = true
            System.arraycopy(levels, 1, levels, 0, barCount - 1)
            levels[barCount - 1] = normalized.coerceIn(0.06f, 1f)
            invalidate()
        }

        fun reset() {
            isActive = false
            levels.fill(0f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val step = w / barCount
            val barWidth = (step * 0.55f).coerceAtLeast(3f)
            val cy = h / 2f
            val maxHalf = h * 0.44f
            val minHalf = h * 0.06f
            val radius = barWidth / 2f

            for (i in 0 until barCount) {
                val lvl = levels[i]
                val cx = i * step + step / 2f
                val half = minHalf + lvl * (maxHalf - minHalf)
                rect.set(cx - barWidth / 2f, cy - half, cx + barWidth / 2f, cy + half)
                paint.color = if (isActive && lvl > 0.07f) activeColor else idleColor
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
        }
    }
}
