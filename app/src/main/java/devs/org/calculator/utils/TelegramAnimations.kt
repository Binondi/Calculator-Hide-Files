package devs.org.calculator.utils

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import devs.org.calculator.R
import kotlin.math.abs

/**
 * Telegram-inspired smooth cubic-bezier animations, tactile press bounce,
 * staggered list entrances, and activity/sheet transitions.
 */
object TelegramAnimations {

    /** Telegram's signature fast-start, silky-deceleration curve (EaseOutQuint). */
    val EASE_OUT_QUINT: Interpolator = PathInterpolator(0.19f, 1f, 0.22f, 1f)

    /** Subtle springy overshoot for FABs, badges, and press releases. */
    val EASE_OUT_OVERSHOOT: Interpolator = PathInterpolator(0.175f, 0.885f, 0.32f, 1.15f)

    /** Smooth symmetric ease for crossfades and state toggles. */
    val EASE_IN_OUT: Interpolator = PathInterpolator(0.42f, 0f, 0.58f, 1f)

    const val DURATION_SHORT = 160L
    const val DURATION_MEDIUM = 260L
    const val DURATION_LONG = 320L

    /**
     * Attaches a Telegram-style tactile scale-down on press and spring-back on release.
     * Does not consume touch events so normal click/long-click listeners continue working.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun applyPressBounce(view: View, scaleDown: Float = 0.94f) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(scaleDown)
                        .scaleY(scaleDown)
                        .setDuration(85L)
                        .setInterpolator(EASE_OUT_QUINT)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(190L)
                        .setInterpolator(EASE_OUT_OVERSHOOT)
                        .start()
                }
            }
            false
        }
    }

    /**
     * Applies [applyPressBounce] to all clickable child views inside a [ViewGroup] recursively.
     */
    fun applyPressBounceToChildren(root: ViewGroup, scaleDown: Float = 0.94f) {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is ViewGroup) {
                if (child.isClickable) {
                    applyPressBounce(child, scaleDown)
                }
                applyPressBounceToChildren(child, scaleDown)
            } else if (child.isClickable) {
                applyPressBounce(child, scaleDown)
            }
        }
    }

    /**
     * Smoothly reveals a view with fade + subtle vertical slide or scale.
     */
    fun showViewAnimated(
        view: View,
        duration: Long = DURATION_MEDIUM,
        translateYDp: Float = 10f,
        useScale: Boolean = false
    ) {
        if (view.visibility == View.VISIBLE && view.alpha >= 0.99f && view.scaleX >= 0.99f) return
        view.animate().cancel()
        val density = view.resources.displayMetrics.density
        view.alpha = 0f
        if (translateYDp != 0f) {
            view.translationY = translateYDp * density
        }
        if (useScale) {
            view.scaleX = 0.86f
            view.scaleY = 0.86f
        }
        view.visibility = View.VISIBLE
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(duration)
            .setInterpolator(if (useScale) EASE_OUT_OVERSHOOT else EASE_OUT_QUINT)
            .withEndAction(null)
            .start()
    }

    /**
     * Smoothly hides a view with fade + subtle vertical slide or scale.
     */
    fun hideViewAnimated(
        view: View,
        duration: Long = DURATION_SHORT,
        translateYDp: Float = 8f,
        useScale: Boolean = false,
        gone: Boolean = true
    ) {
        if (view.visibility != View.VISIBLE) return
        view.animate().cancel()
        val density = view.resources.displayMetrics.density
        val animator = view.animate()
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(EASE_OUT_QUINT)
        if (translateYDp != 0f) {
            animator.translationY(translateYDp * density)
        }
        if (useScale) {
            animator.scaleX(0.86f).scaleY(0.86f)
        }
        animator.withEndAction {
            view.visibility = if (gone) View.GONE else View.INVISIBLE
            view.alpha = 1f
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
        }.start()
    }

    /**
     * Smoothly animates selection badge, translucent overlay, and optional card inset/stroke
     * in grid/list adapters (Telegram / Google Photos style).
     */
    fun animateSelectionState(
        badgeView: View?,
        overlayView: View?,
        isSelected: Boolean,
        animate: Boolean = true,
        overlayTargetAlpha: Float = 0.18f,
        cardView: com.google.android.material.card.MaterialCardView? = null,
        selectedScale: Float = 0.94f
    ) {
        val density = (cardView ?: badgeView ?: overlayView)?.resources?.displayMetrics?.density ?: 1f

        if (cardView != null) {
            val targetStrokeWidth = if (isSelected) (2.5f * density).toInt() else (1f * density).toInt()
            val strokeColorAttr = if (isSelected) {
                androidx.appcompat.R.attr.colorPrimary
            } else {
                com.google.android.material.R.attr.colorOutlineVariant
            }
            val typedValue = android.util.TypedValue()
            if (cardView.context.theme.resolveAttribute(strokeColorAttr, typedValue, true)) {
                cardView.strokeColor = typedValue.data
            }
            cardView.strokeWidth = targetStrokeWidth

            val targetScale = if (isSelected) selectedScale else 1f
            if (animate) {
                cardView.animate().cancel()
                cardView.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .setDuration(200L)
                    .setInterpolator(EASE_OUT_QUINT)
                    .start()
            } else {
                cardView.scaleX = targetScale
                cardView.scaleY = targetScale
            }
        }

        if (!animate) {
            badgeView?.visibility = if (isSelected) View.VISIBLE else View.GONE
            badgeView?.alpha = if (isSelected) 1f else 0f
            badgeView?.scaleX = if (isSelected) 1f else 0.55f
            badgeView?.scaleY = if (isSelected) 1f else 0.55f
            overlayView?.visibility = if (isSelected) View.VISIBLE else View.GONE
            overlayView?.alpha = if (isSelected) overlayTargetAlpha else 0f
            return
        }

        if (isSelected) {
            badgeView?.let { badge ->
                badge.animate().cancel()
                if (badge.visibility != View.VISIBLE) {
                    badge.alpha = 0f
                    badge.scaleX = 0.55f
                    badge.scaleY = 0.55f
                    badge.visibility = View.VISIBLE
                }
                badge.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .setInterpolator(EASE_OUT_OVERSHOOT)
                    .withEndAction(null)
                    .start()
            }
            overlayView?.let { overlay ->
                overlay.animate().cancel()
                if (overlay.visibility != View.VISIBLE) {
                    overlay.alpha = 0f
                    overlay.visibility = View.VISIBLE
                }
                overlay.animate()
                    .alpha(overlayTargetAlpha)
                    .setDuration(180L)
                    .setInterpolator(EASE_OUT_QUINT)
                    .withEndAction(null)
                    .start()
            }
        } else {
            badgeView?.let { badge ->
                if (badge.visibility == View.VISIBLE) {
                    badge.animate().cancel()
                    badge.animate()
                        .alpha(0f)
                        .scaleX(0.55f)
                        .scaleY(0.55f)
                        .setDuration(140L)
                        .setInterpolator(EASE_OUT_QUINT)
                        .withEndAction {
                            badge.visibility = View.GONE
                            badge.alpha = 1f
                            badge.scaleX = 1f
                            badge.scaleY = 1f
                        }
                        .start()
                }
            }
            overlayView?.let { overlay ->
                if (overlay.visibility == View.VISIBLE) {
                    overlay.animate().cancel()
                    overlay.animate()
                        .alpha(0f)
                        .setDuration(140L)
                        .setInterpolator(EASE_OUT_QUINT)
                        .withEndAction {
                            overlay.visibility = View.GONE
                            overlay.alpha = overlayTargetAlpha
                        }
                        .start()
                }
            }
        }
    }

    /**
     * Staggered entrance animation for RecyclerView items when first appearing.
     * Uses alpha and translationY only so it never leaves scaleX/scaleY stuck if
     * RecyclerView's ItemAnimator interrupts it during incremental list updates.
     * Returns the updated [lastAnimatedPosition].
     */
    fun animateRecyclerItemEntrance(
        itemView: View,
        position: Int,
        lastAnimatedPosition: Int
    ): Int {
        itemView.scaleX = 1f
        itemView.scaleY = 1f
        if (position <= lastAnimatedPosition) return lastAnimatedPosition
        val density = itemView.resources.displayMetrics.density
        val delay = (position.coerceAtMost(8) * 24L)
        itemView.animate().cancel()
        itemView.alpha = 0f
        itemView.translationY = 16f * density
        itemView.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delay)
            .setDuration(DURATION_MEDIUM)
            .setInterpolator(EASE_OUT_QUINT)
            .withEndAction {
                itemView.animate().setStartDelay(0L)
            }
            .start()
        return position
    }

    /**
     * Creates a tuned [RecyclerView.ItemAnimator] with Telegram-smooth timing.
     */
    fun createTelegramItemAnimator(): DefaultItemAnimator {
        return object : DefaultItemAnimator() {
            override fun endAnimation(item: RecyclerView.ViewHolder) {
                super.endAnimation(item)
                item.itemView.scaleX = 1f
                item.itemView.scaleY = 1f
                item.itemView.alpha = 1f
                item.itemView.translationY = 0f
            }
        }.apply {
            addDuration = 240L
            removeDuration = 180L
            moveDuration = 240L
            changeDuration = 200L
        }
    }

    /**
     * Smooth ViewPager2 transformer with subtle scale and fade depth.
     */
    fun createTelegramPageTransformer(): ViewPager2.PageTransformer {
        return ViewPager2.PageTransformer { page, position ->
            val absPos = abs(position)
            if (absPos >= 1f) {
                page.alpha = 0f
            } else {
                page.alpha = 1f - absPos * 0.25f
                val scale = 0.94f + (1f - absPos) * 0.06f
                page.scaleX = scale
                page.scaleY = scale
            }
        }
    }

    @Suppress("DEPRECATION")
    fun applyOpenActivityTransition(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_OPEN,
                R.anim.telegram_slide_in_right,
                R.anim.telegram_slide_out_left
            )
        } else {
            activity.overridePendingTransition(
                R.anim.telegram_slide_in_right,
                R.anim.telegram_slide_out_left
            )
        }
    }

    @Suppress("DEPRECATION")
    fun applyCloseActivityTransition(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                R.anim.telegram_slide_in_left,
                R.anim.telegram_slide_out_right
            )
        } else {
            activity.overridePendingTransition(
                R.anim.telegram_slide_in_left,
                R.anim.telegram_slide_out_right
            )
        }
    }
}

