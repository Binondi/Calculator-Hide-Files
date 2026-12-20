package devs.org.calculator.activities

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors
import devs.org.calculator.CalculatorApp
import devs.org.calculator.utils.PrefsUtil
import devs.org.calculator.utils.ShakeDetector
import devs.org.calculator.utils.TelegramAnimations

abstract class BaseActivity : AppCompatActivity() {

    protected val prefs: PrefsUtil by lazy { PrefsUtil(this) }
    private var isDynamicThemeEnabledAtStart = true
    private var currentThemeModeAtStart = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    private var currentPaletteAtStart = "green"
    private var shakeDetector: ShakeDetector? = null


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
        setupFlagSecure()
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
        setupFlagSecure()
        setupShakeDetector()
        val app = application as CalculatorApp
        if (!app.isVaultSessionActive && prefs.getBoolean("is_vault_enabled", true)) {
            val intent = Intent(this, MainActivity::class.java)
            intent.addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NEW_TASK
            )
            startActivity(intent)
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        shakeDetector?.stop()
    }

    private fun setupShakeDetector() {
        if (prefs.isShakeToCloseEnabled()) {
            if (shakeDetector == null) {
                shakeDetector = ShakeDetector(this) {
                    onShakeDetected()
                }
            }
            shakeDetector?.setSensitivity(prefs.getShakeSensitivity())
            shakeDetector?.start()
        } else {
            shakeDetector?.stop()
        }
    }

    private fun onShakeDetected() {
        if (!isFinishing && !isDestroyed) {
            if (prefs.isShakeVibrateEnabled()) {
                ShakeDetector.vibrate(this)
            }
            val app = application as CalculatorApp
            app.isVaultSessionActive = false
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            startActivity(intent)
            finishAffinity()
        }
    }

    protected fun setupFlagSecure() {
        if (prefs.getBoolean("screenshot_restriction", true)) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
