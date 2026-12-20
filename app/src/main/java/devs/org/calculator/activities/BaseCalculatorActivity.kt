package devs.org.calculator.activities

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors
import devs.org.calculator.utils.PrefsUtil
import devs.org.calculator.utils.TelegramAnimations

abstract class BaseCalculatorActivity : AppCompatActivity() {

    protected val prefs: PrefsUtil by lazy { PrefsUtil(this) }
    private var isDynamicThemeEnabledAtStart = true
    private var currentThemeModeAtStart = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    private var currentPaletteAtStart = "green"

    override fun onCreate(savedInstanceState: Bundle?) {
        currentPaletteAtStart = devs.org.calculator.utils.ColorThemeHelper.getCurrentPalette(this)
        isDynamicThemeEnabledAtStart = prefs.getBoolean("dynamic_theme", true)
        if (isDynamicThemeEnabledAtStart && currentPaletteAtStart == devs.org.calculator.utils.ColorThemeHelper.PALETTE_GREEN) {
            DynamicColors.applyToActivityIfAvailable(this)
        }
        devs.org.calculator.utils.ColorThemeHelper.applyPalette(this)
        currentThemeModeAtStart = prefs.getInt("theme_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            TelegramAnimations.applyOpenActivityTransition(this)
            TelegramAnimations.applyCloseActivityTransition(this)
        }
    }

    override fun startActivity(intent: Intent?, options: Bundle?) {
        super.startActivity(intent, options)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            TelegramAnimations.applyOpenActivityTransition(this)
        }
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            TelegramAnimations.applyCloseActivityTransition(this)
        }
    }

    override fun onResume() {
        super.onResume()

        val currentDynamicTheme = prefs.getBoolean("dynamic_theme", true)
        val currentThemeMode = prefs.getInt("theme_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        val currentPalette = devs.org.calculator.utils.ColorThemeHelper.getCurrentPalette(this)
        if (currentDynamicTheme != isDynamicThemeEnabledAtStart ||
            currentThemeMode != currentThemeModeAtStart ||
            currentPalette != currentPaletteAtStart
        ) {
            isDynamicThemeEnabledAtStart = currentDynamicTheme
            currentThemeModeAtStart = currentThemeMode
            currentPaletteAtStart = currentPalette
            recreate()
        }
    }

}
