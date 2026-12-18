package devs.org.calculator.activities

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import devs.org.calculator.R
import devs.org.calculator.databinding.ActivityChangePasswordBinding
import devs.org.calculator.databinding.ActivitySetupPasswordBinding
import devs.org.calculator.utils.DialogUtil
import devs.org.calculator.utils.TelegramAnimations

class SetupPasswordActivity : BaseCalculatorActivity() {
    private var setupBinding: ActivitySetupPasswordBinding? = null
    private var changeBinding: ActivityChangePasswordBinding? = null
    private var hasPassword = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupFlagSecure()
        hasPassword = prefs.hasPassword()
        enableEdgeToEdge()

        if (hasPassword) {
            val binding2 = ActivityChangePasswordBinding.inflate(layoutInflater)
            changeBinding = binding2
            setContentView(binding2.root)
            setViewPadding(binding2.root)
            setupChangePasswordListeners(binding2)
        } else {
            val binding = ActivitySetupPasswordBinding.inflate(layoutInflater)
            setupBinding = binding
            setContentView(binding.root)
            binding.toolbar.navigationIcon = null
            binding.etSecurityQuestion.isFocusable = true
            setViewPadding(binding.root)
            setupSecurityQuestions(binding)
            setupCreatePasswordListeners(binding)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!hasPassword) {
                    finishAffinity()
                } else {
                    finish()
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        setupFlagSecure()
    }

    private fun setupFlagSecure() {
        if (prefs.getBoolean("screenshot_restriction", true)) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun setupSecurityQuestions(binding: ActivitySetupPasswordBinding) {
        val questions = arrayOf(
            getString(R.string.what_is_your_pet_name),
            getString(R.string.what_is_your_birth_city),
            getString(R.string.what_is_your_favorite_book),
            getString(R.string.what_is_your_mother_maiden_name),
            getString(R.string.what_is_your_favorite_color),
            getString(R.string.custom_question)
        )
        val adapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, questions)
        binding.etSecurityQuestion.setAdapter(adapter)
        binding.etSecurityQuestion.inputType = android.text.InputType.TYPE_NULL

        binding.etSecurityQuestion.isFocusable = false
        binding.etSecurityQuestion.isFocusableInTouchMode = false
        binding.etSecurityQuestion.isCursorVisible = false
        binding.etSecurityQuestion.keyListener = null

        binding.etSecurityQuestion.setOnItemClickListener { _, _, position, _ ->
            if (questions[position] == getString(R.string.custom_question)) {
                binding.etSecurityQuestion.setText("")
                binding.etSecurityQuestion.isFocusable = true
                binding.etSecurityQuestion.isFocusableInTouchMode = true
                binding.etSecurityQuestion.isCursorVisible = true
                binding.etSecurityQuestion.keyListener = android.text.method.TextKeyListener.getInstance()

                binding.etSecurityQuestion.requestFocus()

                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(binding.etSecurityQuestion, InputMethodManager.SHOW_IMPLICIT)
            } else {
                binding.etSecurityQuestion.isFocusable = false
                binding.etSecurityQuestion.isFocusableInTouchMode = false
                binding.etSecurityQuestion.isCursorVisible = false
                binding.etSecurityQuestion.keyListener = null

                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(binding.etSecurityQuestion.windowToken, 0)
            }
        }
    }

    private fun setViewPadding(view: android.view.View) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                maxOf(systemBars.bottom, ime.bottom)
            )
            insets
        }
    }

    private fun setupCreatePasswordListeners(binding: ActivitySetupPasswordBinding) {
        binding.pinOtpPassword.setBoxCount(6)
        binding.pinOtpConfirm.setBoxCount(6)
        binding.pinOtpPassword.onPinComplete = {
            binding.pinOtpConfirm.requestPinFocus()
        }
        binding.sliderPinLength.addOnChangeListener { _, value, _ ->
            val len = value.toInt()
            binding.tvPinLengthLabel.text = "PIN Length: $len digits"
            binding.pinOtpPassword.setBoxCount(len)
            binding.pinOtpConfirm.setBoxCount(len)
        }

        binding.tabLayout.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab?) {
                if (tab?.position == 0) {
                    TelegramAnimations.hideViewAnimated(binding.securityStepContainer, duration = 150L, translateYDp = 8f)
                    TelegramAnimations.showViewAnimated(binding.pinStepContainer, duration = 220L, translateYDp = -8f)
                } else {
                    TelegramAnimations.hideViewAnimated(binding.pinStepContainer, duration = 150L, translateYDp = -8f)
                    TelegramAnimations.showViewAnimated(binding.securityStepContainer, duration = 220L, translateYDp = 8f)
                }
            }

            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}
            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}
        })

        binding.btnNextStep.setOnClickListener {
            val requiredLen = binding.sliderPinLength.value.toInt()
            val password = binding.pinOtpPassword.pin.trim()
            val confirmPassword = binding.pinOtpConfirm.pin.trim()

            if (password.length < requiredLen) {
                binding.pinOtpPassword.setError("Enter $requiredLen digits")
                return@setOnClickListener
            }
            if (password == "123456") {
                binding.pinOtpPassword.setError("123456 is reserved and cannot be used")
                return@setOnClickListener
            }
            if (confirmPassword.length < requiredLen) {
                binding.pinOtpConfirm.setError("Enter $requiredLen digits")
                return@setOnClickListener
            }
            if (password != confirmPassword) {
                binding.pinOtpConfirm.setError(getString(R.string.passwords_don_t_match))
                return@setOnClickListener
            }
            binding.tabLayout.getTabAt(1)?.select()
        }

        binding.btnPrevStep.setOnClickListener {
            binding.tabLayout.getTabAt(0)?.select()
        }

        binding.btnSavePassword.setOnClickListener {
            val password = binding.pinOtpPassword.pin.trim()
            val confirmPassword = binding.pinOtpConfirm.pin.trim()
            val securityQuestion = binding.etSecurityQuestion.text.toString().trim()
            val securityAnswer = binding.etSecurityAnswer.text.toString().trim()

            if (password.isEmpty()) {
                binding.tabLayout.getTabAt(0)?.select()
                binding.pinOtpPassword.setError(getString(R.string.enter_password))
                return@setOnClickListener
            }
            if (password == "123456") {
                binding.tabLayout.getTabAt(0)?.select()
                binding.pinOtpPassword.setError("123456 is reserved and cannot be used")
                return@setOnClickListener
            }
            if (confirmPassword.isEmpty()) {
                binding.tabLayout.getTabAt(0)?.select()
                binding.pinOtpConfirm.setError(getString(R.string.confirm_password))
                return@setOnClickListener
            }
            if (password != confirmPassword) {
                binding.tabLayout.getTabAt(0)?.select()
                binding.pinOtpConfirm.setError(getString(R.string.passwords_don_t_match))
                return@setOnClickListener
            }
            if (securityQuestion.isEmpty()) {
                binding.etSecurityQuestion.error = getString(R.string.enter_security_question)
                return@setOnClickListener
            }
            if (securityAnswer.isEmpty()) {
                binding.etSecurityAnswer.error = getString(R.string.enter_security_answer)
                return@setOnClickListener
            }
            prefs.savePassword(password)
            prefs.saveSecurityQA(securityQuestion, securityAnswer)
            prefs.setSeenOnboarding(true)
            Toast.makeText(this, getString(R.string.password_set_successfully), Toast.LENGTH_SHORT).show()
            if (isTaskRoot) {
                startActivity(Intent(this, MainActivity::class.java))
            }
            finish()
        }
        binding.toolbar.setNavigationOnClickListener {
            finishAffinity()
        }
    }

    private fun setupChangePasswordListeners(binding2: ActivityChangePasswordBinding) {
        binding2.pinOtpOldPassword.setFlexibleLength(true)
        binding2.pinOtpNewPassword.setBoxCount(6)
        binding2.sliderNewPinLength.addOnChangeListener { _, value, _ ->
            val len = value.toInt()
            binding2.tvNewPinLengthLabel.text = "New PIN Length: $len digits"
            binding2.pinOtpNewPassword.setBoxCount(len)
        }

        binding2.btnChangePassword.setOnClickListener {
            val requiredLen = binding2.sliderNewPinLength.value.toInt()
            val oldPassword = binding2.pinOtpOldPassword.pin.trim()
            val newPassword = binding2.pinOtpNewPassword.pin.trim()
            if (oldPassword.isEmpty()) {
                binding2.pinOtpOldPassword.setError(getString(R.string.this_field_can_t_be_empty))
                return@setOnClickListener
            }
            if (newPassword.length < requiredLen) {
                binding2.pinOtpNewPassword.setError("Enter $requiredLen digits")
                return@setOnClickListener
            }
            if (newPassword == "123456") {
                binding2.pinOtpNewPassword.setError("123456 is reserved and cannot be used")
                return@setOnClickListener
            }

            if (prefs.validatePassword(oldPassword)) {
                if (oldPassword != newPassword) {
                    prefs.savePassword(newPassword)
                    Toast.makeText(this,
                        getString(R.string.password_reset_successfully), Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    Toast.makeText(this,
                        getString(R.string.old_password_and_new_password_not_be_same), Toast.LENGTH_SHORT).show()
                    binding2.pinOtpNewPassword.setError(getString(R.string.old_password_and_new_password_not_be_same))
                }
            } else {
                Toast.makeText(this, getString(R.string.wrong_password_entered), Toast.LENGTH_SHORT).show()
                binding2.pinOtpOldPassword.setError(getString(R.string.old_password_not_matching))
            }
        }
        binding2.btnResetPassword.setOnClickListener {
            if (prefs.getSecurityQuestion() != null) {
                showSecurityQuestionDialog(prefs.getSecurityQuestion().toString())
            } else {
                Toast.makeText(this, getString(R.string.this_field_can_t_be_empty), Toast.LENGTH_SHORT).show()
            }
        }
        binding2.toolbar.setNavigationOnClickListener {
            finish()
        }

        setupChangeTabsAndSecurityQuestion(binding2)
    }

    private fun setupChangeTabsAndSecurityQuestion(binding2: ActivityChangePasswordBinding) {
        val questions = arrayOf(
            getString(R.string.what_is_your_pet_name),
            getString(R.string.what_is_your_birth_city),
            getString(R.string.what_is_your_favorite_book),
            getString(R.string.what_is_your_mother_maiden_name),
            getString(R.string.what_is_your_favorite_color),
            getString(R.string.custom_question)
        )
        val adapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, questions)
        binding2.etSecurityQuestion.setAdapter(adapter)
        binding2.etSecurityQuestion.inputType = android.text.InputType.TYPE_NULL
        binding2.etSecurityQuestion.isFocusable = false
        binding2.etSecurityQuestion.isFocusableInTouchMode = false
        binding2.etSecurityQuestion.isCursorVisible = false
        binding2.etSecurityQuestion.keyListener = null

        prefs.getSecurityQuestion()?.let { currentQ ->
            binding2.etSecurityQuestion.setText(currentQ, false)
        }

        binding2.etSecurityQuestion.setOnItemClickListener { _, _, position, _ ->
            if (questions[position] == getString(R.string.custom_question)) {
                binding2.etSecurityQuestion.setText("")
                binding2.etSecurityQuestion.isFocusable = true
                binding2.etSecurityQuestion.isFocusableInTouchMode = true
                binding2.etSecurityQuestion.isCursorVisible = true
                binding2.etSecurityQuestion.keyListener = android.text.method.TextKeyListener.getInstance()
                binding2.etSecurityQuestion.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(binding2.etSecurityQuestion, InputMethodManager.SHOW_IMPLICIT)
            } else {
                binding2.etSecurityQuestion.isFocusable = false
                binding2.etSecurityQuestion.isFocusableInTouchMode = false
                binding2.etSecurityQuestion.isCursorVisible = false
                binding2.etSecurityQuestion.keyListener = null
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(binding2.etSecurityQuestion.windowToken, 0)
            }
        }

        binding2.tabLayout.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab?) {
                if (tab?.position == 0) {
                    binding2.tvTitle.text = getString(R.string.change_password)
                    binding2.tvSubtitle.text = getString(R.string.change_pin_subtitle)
                    TelegramAnimations.hideViewAnimated(binding2.cardSecurityQuestion, duration = 150L, translateYDp = 8f)
                    TelegramAnimations.showViewAnimated(binding2.cardContainer, duration = 220L, translateYDp = -8f)
                } else {
                    binding2.tvTitle.text = "Security Question"
                    binding2.tvSubtitle.text = "Update your recovery security question and answer"
                    TelegramAnimations.hideViewAnimated(binding2.cardContainer, duration = 150L, translateYDp = -8f)
                    TelegramAnimations.showViewAnimated(binding2.cardSecurityQuestion, duration = 220L, translateYDp = 8f)
                }
            }

            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}
            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}
        })

        binding2.btnSaveSecurityQuestion.setOnClickListener {
            val pin = binding2.etVerifyPinForSecQ.text?.toString()?.trim().orEmpty()
            val question = binding2.etSecurityQuestion.text?.toString()?.trim().orEmpty()
            val answer = binding2.etSecurityAnswer.text?.toString()?.trim().orEmpty()

            if (!prefs.validatePassword(pin)) {
                binding2.etVerifyPinForSecQ.error = getString(R.string.wrong_password_entered)
                return@setOnClickListener
            }
            if (question.isEmpty()) {
                binding2.etSecurityQuestion.error = getString(R.string.enter_security_question)
                return@setOnClickListener
            }
            if (answer.isEmpty()) {
                binding2.etSecurityAnswer.error = getString(R.string.enter_security_answer)
                return@setOnClickListener
            }

            prefs.saveSecurityQA(question, answer)
            Toast.makeText(this, "Security question updated", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun showSecurityQuestionDialog(securityQuestion: String) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_security_question, null)

        val questionTextView: TextView = dialogView.findViewById(R.id.security_question)
        questionTextView.text = securityQuestion
        val inputEditText = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.text_input_edit_text)

        DialogUtil(this).showMaterialDialog(
            title = getString(R.string.answer_the_security_question),
            message = "",
            positiveButtonText = getString(R.string.verify),
            negativeButtonText = getString(R.string.cancel),
            view = dialogView,
            callback = object : DialogUtil.DialogCallback {
                override fun onPositiveButtonClicked() {
                    val userAnswer = inputEditText.text?.toString()?.trim() ?: ""

                    if (userAnswer.isEmpty()) {
                        Toast.makeText(this@SetupPasswordActivity,
                            getString(R.string.answer_cannot_be_empty), Toast.LENGTH_SHORT).show()
                    } else {
                        if (prefs.validateSecurityAnswer(userAnswer)) {
                            prefs.resetPassword()
                            Toast.makeText(this@SetupPasswordActivity,
                                getString(R.string.password_successfully_reset), Toast.LENGTH_SHORT).show()
                            val intent = Intent(this@SetupPasswordActivity, SetupPasswordActivity::class.java)
                            startActivity(intent)
                            finish()
                        } else {
                            Toast.makeText(this@SetupPasswordActivity, getString(R.string.invalid_answer), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                override fun onNegativeButtonClicked() {}
            }
        )
    }
}
