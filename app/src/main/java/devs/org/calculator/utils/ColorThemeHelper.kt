package devs.org.calculator.utils

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.color.MaterialColors
import devs.org.calculator.R

object ColorThemeHelper {
    const val KEY_PALETTE = "color_palette"

    const val PALETTE_GREEN = "green"
    const val PALETTE_SLATE = "slate"
    const val PALETTE_AMBER = "amber"
    const val PALETTE_PURPLE = "purple"
    const val PALETTE_BLUE = "blue"
    const val PALETTE_ROSE = "rose"
    const val PALETTE_NOIR = "noir"

    data class PaletteDef(
        val key: String,
        val label: String,
        val description: String,
        val topColor: Int,
        val bottomLeftColor: Int,
        val bottomRightColor: Int,
        val checkBgColor: Int,
        val checkTint: Int = Color.WHITE
    )

    val palettes = listOf(
        PaletteDef(
            key = PALETTE_GREEN,
            label = "Emerald Green",
            description = "Default privacy green palette",
            topColor = Color.parseColor("#A8DCA0"),
            bottomLeftColor = Color.parseColor("#DCEFD9"),
            bottomRightColor = Color.parseColor("#6E999B"),
            checkBgColor = Color.parseColor("#2F5A2E"),
            checkTint = Color.parseColor("#E6F4E4")
        ),
        PaletteDef(
            key = PALETTE_SLATE,
            label = "Minimal Slate",
            description = "Clean sage and slate neutral",
            topColor = Color.parseColor("#C2CEC5"),
            bottomLeftColor = Color.parseColor("#E3EAE4"),
            bottomRightColor = Color.parseColor("#869A94"),
            checkBgColor = Color.parseColor("#3E504B"),
            checkTint = Color.WHITE
        ),
        PaletteDef(
            key = PALETTE_AMBER,
            label = "Sunset Amber",
            description = "Warm gold and olive palette",
            topColor = Color.parseColor("#F5C143"),
            bottomLeftColor = Color.parseColor("#F2EE89"),
            bottomRightColor = Color.parseColor("#779C62"),
            checkBgColor = Color.parseColor("#6E4F00"),
            checkTint = Color.parseColor("#FFF4D4")
        ),
        PaletteDef(
            key = PALETTE_PURPLE,
            label = "Royal Purple",
            description = "Soft violet and green accent",
            topColor = Color.parseColor("#A7E896"),
            bottomLeftColor = Color.parseColor("#EDE6FA"),
            bottomRightColor = Color.parseColor("#A987CA"),
            checkBgColor = Color.parseColor("#513375"),
            checkTint = Color.WHITE
        ),
        PaletteDef(
            key = PALETTE_BLUE,
            label = "Ocean Blue",
            description = "Cool blue Material 3 palette",
            topColor = Color.parseColor("#60A5FA"),
            bottomLeftColor = Color.parseColor("#DBEAFE"),
            bottomRightColor = Color.parseColor("#2563EB"),
            checkBgColor = Color.parseColor("#1E3A8A"),
            checkTint = Color.WHITE
        ),
        PaletteDef(
            key = PALETTE_ROSE,
            label = "Crimson Rose",
            description = "Bold rose accent palette",
            topColor = Color.parseColor("#FB7185"),
            bottomLeftColor = Color.parseColor("#FFE4E6"),
            bottomRightColor = Color.parseColor("#BE123C"),
            checkBgColor = Color.parseColor("#6F102B"),
            checkTint = Color.WHITE
        ),
        PaletteDef(
            key = PALETTE_NOIR,
            label = "B&W (Monochrome)",
            description = "Crisp white in light mode, pure black in dark mode",
            topColor = Color.parseColor("#E4E4E7"),
            bottomLeftColor = Color.parseColor("#71717A"),
            bottomRightColor = Color.parseColor("#18181B"),
            checkBgColor = Color.parseColor("#000000"),
            checkTint = Color.WHITE
        )
    )

    val options = palettes.map { it.key to (it.label to it.description) }

    fun getCurrentPalette(context: Context): String {
        return PrefsUtil(context).getString(KEY_PALETTE, PALETTE_GREEN)
    }

    fun isCustomPaletteActive(context: Context): Boolean {
        return getCurrentPalette(context) != PALETTE_GREEN
    }

    fun getPaletteLabel(context: Context): String {
        val key = getCurrentPalette(context)
        return palettes.firstOrNull { it.key == key }?.label ?: "Emerald Green"
    }

    fun applyPalette(activity: Activity) {
        val palette = getCurrentPalette(activity)
        when (palette) {
            PALETTE_SLATE -> activity.theme.applyStyle(R.style.ThemeOverlay_App_Slate, true)
            PALETTE_BLUE -> activity.theme.applyStyle(R.style.ThemeOverlay_App_Blue, true)
            PALETTE_PURPLE -> activity.theme.applyStyle(R.style.ThemeOverlay_App_Purple, true)
            PALETTE_AMBER -> activity.theme.applyStyle(R.style.ThemeOverlay_App_Amber, true)
            PALETTE_ROSE -> activity.theme.applyStyle(R.style.ThemeOverlay_App_Rose, true)
            PALETTE_NOIR -> activity.theme.applyStyle(R.style.ThemeOverlay_App_Noir, true)
            else -> Unit
        }
    }

    fun selectPalette(context: Context, key: String) {
        val prefs = PrefsUtil(context)
        prefs.setString(KEY_PALETTE, key)
        if (key != PALETTE_GREEN) {
            prefs.setBoolean("dynamic_theme", false)
        }
    }

    fun bindInlineSwatchStrip(
        activity: Activity,
        container: LinearLayout,
        onSelected: (String) -> Unit
    ) {
        container.removeAllViews()
        val dp = activity.resources.displayMetrics.density
        val current = getCurrentPalette(activity)
        val isDynamicOn = PrefsUtil(activity).getBoolean("dynamic_theme", true) && current == PALETTE_GREEN
        val tileBg = MaterialColors.getColor(
            activity,
            com.google.android.material.R.attr.colorSurfaceContainerHigh,
            Color.parseColor("#232623")
        )
        val selectedBorder = MaterialColors.getColor(
            activity,
            androidx.appcompat.R.attr.colorPrimary,
            Color.parseColor("#A8DCA0")
        )

        palettes.forEachIndexed { idx, def ->
            val isSelected = !isDynamicOn && def.key == current
            val swatch = PaletteSwatchView(
                context = activity,
                def = def,
                isSwatchSelected = isSelected,
                cardBgColor = tileBg,
                strokeColor = selectedBorder
            ).apply {
                contentDescription = def.label
                layoutParams = LinearLayout.LayoutParams((70 * dp).toInt(), (70 * dp).toInt()).apply {
                    if (idx < palettes.lastIndex) {
                        marginEnd = (10 * dp).toInt()
                    }
                }
                setOnClickListener {
                    val changed = getCurrentPalette(activity) != def.key || isDynamicOn
                    if (changed) {
                        val prefs = PrefsUtil(activity)
                        prefs.setString(KEY_PALETTE, def.key)
                        prefs.setBoolean("dynamic_theme", false)
                        onSelected(def.key)
                    }
                }
            }
            container.addView(swatch)
        }
    }

    fun showPalettePicker(activity: Activity, onSelected: () -> Unit) {
        val current = getCurrentPalette(activity)
        val selectedIdx = palettes.indexOfFirst { it.key == current }.coerceAtLeast(0)
        DialogUtil(activity).showOptionPickerBottomSheet(
            title = "App Color Theme",
            subtitle = "Selecting a custom theme turns off Dynamic Color",
            options = palettes.map { it.label to it.description },
            selectedIndex = selectedIdx
        ) { which ->
            val chosen = palettes[which].key
            selectPalette(activity, chosen)
            onSelected()
        }
    }

    private class PaletteSwatchView(
        context: Context,
        private val def: PaletteDef,
        private val isSwatchSelected: Boolean,
        private val cardBgColor: Int,
        private val strokeColor: Int
    ) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val cardRect = RectF()
        private val pieRect = RectF()
        private val checkPath = Path()
        private val dp = context.resources.displayMetrics.density

        init {
            isClickable = true
            isFocusable = true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val corner = 20f * dp

            cardRect.set(1.5f * dp, 1.5f * dp, w - 1.5f * dp, h - 1.5f * dp)
            paint.style = Paint.Style.FILL
            paint.color = cardBgColor
            canvas.drawRoundRect(cardRect, corner, corner, paint)

            if (isSwatchSelected) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f * dp
                paint.color = strokeColor
                canvas.drawRoundRect(cardRect, corner, corner, paint)
            }

            val radius = (minOf(w, h) * 0.34f)
            val cx = w / 2f
            val cy = h / 2f
            pieRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

            paint.style = Paint.Style.FILL
            paint.color = def.topColor
            canvas.drawArc(pieRect, 180f, 180f, true, paint)
            paint.color = def.bottomRightColor
            canvas.drawArc(pieRect, 0f, 90f, true, paint)
            paint.color = def.bottomLeftColor
            canvas.drawArc(pieRect, 90f, 90f, true, paint)

            if (isSwatchSelected) {
                val innerR = radius * 0.56f
                paint.color = def.checkBgColor
                canvas.drawCircle(cx, cy, innerR, paint)

                checkPath.reset()
                checkPath.moveTo(cx - innerR * 0.38f, cy + innerR * 0.02f)
                checkPath.lineTo(cx - innerR * 0.10f, cy + innerR * 0.30f)
                checkPath.lineTo(cx + innerR * 0.42f, cy - innerR * 0.26f)

                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.4f * dp
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = def.checkTint
                canvas.drawPath(checkPath, paint)
            }
        }
    }
}
