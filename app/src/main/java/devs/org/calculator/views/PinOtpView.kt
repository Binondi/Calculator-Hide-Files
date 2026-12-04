package devs.org.calculator.views

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

/**
 * Material 3 OTP-style numeric PIN input view.
 * Supports 4 to 12 digits in 1 or 2 centered rows so boxes never clip off narrow screens.
 */
class PinOtpView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private var boxCount = 6
    private var maxDigits = 6
    private var flexibleExpand = false
    private var isMasked = true
    private var hasError = false

    private val hiddenInput: EditText
    private val rowsContainer: LinearLayout
    private val errorView: TextView
    private val boxes = mutableListOf<Pair<MaterialCardView, TextView>>()

    var onPinChanged: ((String) -> Unit)? = null
    var onPinComplete: ((String) -> Unit)? = null

    var pin: String
        get() = hiddenInput.text?.toString().orEmpty()
        set(value) {
            val digitsOnly = value.filter { it.isDigit() }.take(maxDigits)
            hiddenInput.setText(digitsOnly)
            hiddenInput.setSelection(digitsOnly.length)
            renderBoxes()
        }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        hiddenInput = EditText(context).apply {
            layoutParams = LayoutParams(1, 1)
            alpha = 0f
            isCursorVisible = false
            background = null
            inputType = InputType.TYPE_CLASS_NUMBER
            keyListener = DigitsKeyListener.getInstance("0123456789")
            filters = arrayOf(InputFilter.LengthFilter(maxDigits))
            imeOptions = EditorInfo.IME_ACTION_DONE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(hiddenInput)

        rowsContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        addView(rowsContainer)

        errorView = TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            }
            gravity = Gravity.CENTER
            textSize = 12f
            visibility = View.GONE
            setTextColor(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError))
        }
        addView(errorView)

        rebuildBoxes(boxCount)
        renderBoxes()

        setOnClickListener { requestPinFocus() }
        rowsContainer.setOnClickListener { requestPinFocus() }

        hiddenInput.setOnFocusChangeListener { _, _ -> renderBoxes() }
        hiddenInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (hasError) {
                    hasError = false
                    errorView.visibility = View.GONE
                }
                val raw = s?.toString().orEmpty()
                if (raw.length > maxDigits) {
                    val trimmed = raw.take(maxDigits)
                    hiddenInput.setText(trimmed)
                    hiddenInput.setSelection(trimmed.length)
                    return
                }
                val text = raw
                if (flexibleExpand && text.length > boxes.size && text.length <= maxDigits) {
                    rebuildBoxes(text.length)
                }
                renderBoxes()
                onPinChanged?.invoke(text)
                if (text.length == boxCount) {
                    onPinComplete?.invoke(text)
                }
            }
        })
    }

    fun setBoxCount(count: Int, lockToCount: Boolean = true) {
        val clamped = count.coerceIn(4, 12)
        boxCount = clamped
        maxDigits = if (lockToCount) clamped else 12
        flexibleExpand = !lockToCount
        hiddenInput.filters = arrayOf(InputFilter.LengthFilter(maxDigits))
        val current = pin.take(maxDigits)
        if (current != pin) {
            hiddenInput.setText(current)
            hiddenInput.setSelection(current.length)
        }
        rebuildBoxes(maxOf(clamped, current.length))
        renderBoxes()
    }

    fun setFlexibleLength(flexible: Boolean) {
        flexibleExpand = flexible
        maxDigits = if (flexible) 12 else boxCount
        hiddenInput.filters = arrayOf(InputFilter.LengthFilter(maxDigits))
        if (flexible && pin.length > boxes.size) {
            rebuildBoxes(pin.length.coerceAtMost(12))
            renderBoxes()
        }
    }

    fun requestPinFocus() {
        hiddenInput.requestFocus()
        hiddenInput.setSelection(hiddenInput.text?.length ?: 0)
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(hiddenInput, InputMethodManager.SHOW_IMPLICIT)
        postDelayed({
            requestRectangleOnScreen(android.graphics.Rect(0, 0, width, height), false)
        }, 180L)
        renderBoxes()
    }

    fun setMasked(masked: Boolean) {
        isMasked = masked
        renderBoxes()
    }

    fun isMasked(): Boolean = isMasked

    fun setError(message: String?) {
        if (message.isNullOrBlank()) {
            hasError = false
            errorView.visibility = View.GONE
        } else {
            hasError = true
            errorView.text = message
            errorView.visibility = View.VISIBLE
            animate().translationX(dp(6).toFloat()).setDuration(55L).withEndAction {
                animate().translationX(-dp(6).toFloat()).setDuration(55L).withEndAction {
                    animate().translationX(0f).setDuration(55L).start()
                }.start()
            }.start()
        }
        renderBoxes()
    }

    private fun rebuildBoxes(count: Int) {
        rowsContainer.removeAllViews()
        boxes.clear()

        val firstRowCount = if (count <= 6) count else (count + 1) / 2
        val secondRowCount = count - firstRowCount

        addRow(firstRowCount)
        if (secondRowCount > 0) {
            addRow(secondRowCount, topMarginDp = 8)
        }
    }

    private fun addRow(itemCount: Int, topMarginDp: Int = 0) {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(topMarginDp)
            }
        }
        val boxHeight = dp(48)
        for (i in 0 until itemCount) {
            val card = MaterialCardView(context).apply {
                layoutParams = LayoutParams(0, boxHeight, 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                radius = dp(12).toFloat()
                cardElevation = 0f
                isClickable = false
                isFocusable = false
            }
            val tv = TextView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                gravity = Gravity.CENTER
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
            }
            card.addView(tv)
            row.addView(card)
            boxes.add(card to tv)
        }
        rowsContainer.addView(row)
    }

    private fun renderBoxes() {
        val text = pin
        val focusedIndex = if (hiddenInput.hasFocus()) text.length.coerceAtMost(boxes.size - 1) else -1

        val primaryColor = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
        val errorColor = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError)
        val outlineColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
        val surfaceColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface)
        val filledBg = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimaryContainer)
        val filledTextColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimaryContainer)
        val normalTextColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)

        boxes.forEachIndexed { idx, (card, tv) ->
            val hasChar = idx < text.length
            val isActive = idx == focusedIndex

            tv.text = when {
                hasChar && isMasked -> "•"
                hasChar -> text[idx].toString()
                else -> ""
            }
            tv.setTextColor(if (hasChar) filledTextColor else normalTextColor)

            card.setCardBackgroundColor(if (hasChar) filledBg else surfaceColor)
            card.strokeWidth = if (hasError || isActive || hasChar) dp(2) else dp(1)
            card.strokeColor = when {
                hasError -> errorColor
                isActive || hasChar -> primaryColor
                else -> outlineColor
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
