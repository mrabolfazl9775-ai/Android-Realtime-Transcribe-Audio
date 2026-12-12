package com.example.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.example.MainActivity
import com.example.R
import com.example.data.model.EngineMode
import com.example.data.model.UiLanguage
import com.example.data.model.UserSettings
import com.example.localization.stringsFor
import kotlin.math.abs

/**
 * Dual-window overlay controller modeled after XRecorder:
 * 1) Always-available edge-snapping Floating Control Orb + expandable Quick Menu (never disappears when subtitles are off).
 * 2) Independent Live Subtitle Window that only shows when floatingOverlayEnabled == true.
 */
class FloatingCaptionOverlay(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val vazirRegular: Typeface? by lazy {
        runCatching { ResourcesCompat.getFont(context, R.font.vazirmatn) }.getOrNull()
    }
    private val vazirBold: Typeface? by lazy {
        runCatching { ResourcesCompat.getFont(context, R.font.vazirmatn_bold) }.getOrNull()
    }

    // --- Window 1: Floating Control Orb + Expandable XRecorder Menu ---
    private var dockRoot: LinearLayout? = null
    private var orbButton: LinearLayout? = null
    private var orbStatusDot: View? = null
    private var menuPanel: LinearLayout? = null
    private var menuPauseItem: TextView? = null
    private var menuSubtitlesItem: TextView? = null
    private var menuModeItem: TextView? = null
    private var menuOpenItem: TextView? = null
    private var menuStopItem: TextView? = null
    private var dockParams: WindowManager.LayoutParams? = null
    private var isDockAttached = false
    private var isMenuExpanded = false
    private var snappedLeft = false

    // --- Window 2: Independent Floating Subtitle Card ---
    private var subtitleRoot: LinearLayout? = null
    private var subtitleHeaderBadge: TextView? = null
    private var subtitleCloseBtn: TextView? = null
    private var subtitleOriginalTv: TextView? = null
    private var subtitleTranslatedTv: TextView? = null
    private var subtitleParams: WindowManager.LayoutParams? = null
    private var isSubtitleAttached = false

    private val autoDimRunnable = Runnable {
        if (!isMenuExpanded && isDockAttached) {
            orbButton?.animate()?.alpha(0.62f)?.setDuration(250)?.start()
        }
    }

    fun showOrUpdate(
        settings: UserSettings,
        original: String,
        translated: String,
        status: TunnelStatus
    ) {
        if (status == TunnelStatus.IDLE) {
            hideAll()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            hideAll()
            return
        }

        mainHandler.post {
            // 1. Always maintain XRecorder control orb while tunnel is active/paused/connecting
            if (!isDockAttached) {
                attachDockOrb(settings)
            }
            updateDockAppearance(settings, status)

            // 2. Subtitle window is strictly independent: hiding subtitles leaves orb + audio intact
            if (settings.floatingOverlayEnabled &&
                (status == TunnelStatus.ACTIVE || status == TunnelStatus.PAUSED)
            ) {
                if (!isSubtitleAttached) {
                    attachSubtitleWindow(settings)
                }
                updateSubtitleContent(settings, original, translated, status)
            } else {
                hideSubtitleWindowInternal()
            }
        }
    }

    fun hideAll() {
        mainHandler.post {
            mainHandler.removeCallbacks(autoDimRunnable)
            hideSubtitleWindowInternal()
            hideDockInternal()
        }
    }

    fun hideSubtitleOnly() {
        mainHandler.post {
            hideSubtitleWindowInternal()
        }
    }

    private fun hideDockInternal() {
        if (isDockAttached && dockRoot != null) {
            runCatching { windowManager.removeView(dockRoot) }
        }
        dockRoot = null
        orbButton = null
        orbStatusDot = null
        menuPanel = null
        menuPauseItem = null
        menuSubtitlesItem = null
        menuModeItem = null
        menuOpenItem = null
        menuStopItem = null
        dockParams = null
        isDockAttached = false
        isMenuExpanded = false
    }

    private fun hideSubtitleWindowInternal() {
        if (isSubtitleAttached && subtitleRoot != null) {
            runCatching { windowManager.removeView(subtitleRoot) }
        }
        subtitleRoot = null
        subtitleHeaderBadge = null
        subtitleCloseBtn = null
        subtitleOriginalTv = null
        subtitleTranslatedTv = null
        subtitleParams = null
        isSubtitleAttached = false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDockOrb(settings: UserSettings) {
        val density = context.resources.displayMetrics.density
        val screenWidth = context.resources.displayMetrics.widthPixels
        val orbSize = (52 * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val orb = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(orbSize, orbSize)
        }

        val waveIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_stat_tunnel)
            setColorFilter(0xFFFFFFFF.toInt())
            val iconPx = (24 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(iconPx, iconPx)
        }

        val dot = View(context).apply {
            val dotPx = (7 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(dotPx, dotPx).apply {
                topMargin = (2 * density).toInt()
            }
        }

        orb.addView(waveIcon)
        orb.addView(dot)

        // Expandable XRecorder-style quick menu
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (10 * density).toInt()
            setPadding(pad, pad, pad, pad)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (8 * density).toInt()
                marginEnd = (8 * density).toInt()
            }
        }

        fun buildMenuBtn(actionIntent: () -> Unit): TextView {
            return TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(0xFFF3F6FC.toInt())
                typeface = vazirBold ?: Typeface.DEFAULT_BOLD
                setPadding(
                    (14 * density).toInt(),
                    (9 * density).toInt(),
                    (14 * density).toInt(),
                    (9 * density).toInt()
                )
                minWidth = (138 * density).toInt()
                setOnClickListener {
                    actionIntent()
                    collapseMenu()
                }
            }
        }

        val pauseItem = buildMenuBtn {
            val action = if (TunnelStateManager.state.value.status == TunnelStatus.PAUSED) {
                DubbingForegroundService.ACTION_RESUME
            } else {
                DubbingForegroundService.ACTION_PAUSE
            }
            context.startService(Intent(context, DubbingForegroundService::class.java).setAction(action))
        }

        val subtitlesItem = buildMenuBtn {
            context.startService(
                Intent(context, DubbingForegroundService::class.java)
                    .setAction(DubbingForegroundService.ACTION_TOGGLE_SUBTITLES)
            )
        }

        val modeItem = buildMenuBtn {
            context.startService(
                Intent(context, DubbingForegroundService::class.java)
                    .setAction(DubbingForegroundService.ACTION_TOGGLE_ENGINE_MODE)
            )
        }

        val openItem = buildMenuBtn {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(intent)
        }

        val stopItem = buildMenuBtn {
            context.startService(
                Intent(context, DubbingForegroundService::class.java)
                    .setAction(DubbingForegroundService.ACTION_STOP)
            )
        }.apply {
            setTextColor(0xFFFB7185.toInt())
        }

        menu.addView(pauseItem)
        menu.addView(subtitlesItem)
        menu.addView(modeItem)
        menu.addView(openItem)
        menu.addView(stopItem)

        root.addView(menu)
        root.addView(orb)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val marginEdge = (12 * density).toInt()
        snappedLeft = false
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - orbSize - marginEdge
            y = (context.resources.displayMetrics.heightPixels * 0.36f).toInt()
        }

        var startX = 0
        var startY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var dragging = false

        orb.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mainHandler.removeCallbacks(autoDimRunnable)
                    orb.animate().alpha(1f).setDuration(120).start()
                    startX = params.x
                    startY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchStartX
                    val dy = event.rawY - touchStartY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        if (isMenuExpanded) {
                            collapseMenu()
                        }
                    }
                    if (dragging) {
                        val maxX = (screenWidth - orbSize).coerceAtLeast(0)
                        val maxY = (context.resources.displayMetrics.heightPixels - orbSize - (40 * density).toInt()).coerceAtLeast(0)
                        params.x = (startX + dx).toInt().coerceIn(0, maxX)
                        params.y = (startY + dy).toInt().coerceIn((28 * density).toInt(), maxY)
                        runCatching { windowManager.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) {
                        toggleMenu(root, orb, menu, params, screenWidth, orbSize, marginEdge)
                    } else {
                        snapOrbToNearestEdge(root, params, screenWidth, orbSize, marginEdge)
                    }
                    scheduleAutoDim()
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(root, params)
            dockRoot = root
            orbButton = orb
            orbStatusDot = dot
            menuPanel = menu
            menuPauseItem = pauseItem
            menuSubtitlesItem = subtitlesItem
            menuModeItem = modeItem
            menuOpenItem = openItem
            menuStopItem = stopItem
            dockParams = params
            isDockAttached = true
            isMenuExpanded = false
            updateDockAppearance(settings, TunnelStateManager.state.value.status)
            scheduleAutoDim()
        }.onFailure {
            isDockAttached = false
        }
    }

    private fun toggleMenu(
        root: LinearLayout,
        orb: LinearLayout,
        menu: LinearLayout,
        params: WindowManager.LayoutParams,
        screenWidth: Int,
        orbSize: Int,
        marginEdge: Int
    ) {
        isMenuExpanded = !isMenuExpanded
        if (isMenuExpanded) {
            root.removeAllViews()
            if (snappedLeft) {
                root.addView(orb)
                root.addView(menu)
                params.x = marginEdge
            } else {
                root.addView(menu)
                root.addView(orb)
            }
            menu.visibility = View.VISIBLE
            runCatching {
                windowManager.updateViewLayout(root, params)
                if (!snappedLeft) {
                    root.post {
                        val width = root.width.takeIf { it > 0 } ?: (orbSize + (180 * context.resources.displayMetrics.density).toInt())
                        params.x = (screenWidth - width - marginEdge).coerceAtLeast(marginEdge)
                        runCatching { windowManager.updateViewLayout(root, params) }
                    }
                }
            }
        } else {
            collapseMenu()
        }
    }

    private fun collapseMenu() {
        if (!isMenuExpanded) return
        isMenuExpanded = false
        val menu = menuPanel ?: return
        val root = dockRoot ?: return
        val params = dockParams ?: return
        val density = context.resources.displayMetrics.density
        val screenWidth = context.resources.displayMetrics.widthPixels
        val orbSize = (52 * density).toInt()
        val marginEdge = (12 * density).toInt()
        menu.visibility = View.GONE
        params.x = if (snappedLeft) marginEdge else (screenWidth - orbSize - marginEdge)
        runCatching { windowManager.updateViewLayout(root, params) }
        scheduleAutoDim()
    }

    private fun snapOrbToNearestEdge(
        root: LinearLayout,
        params: WindowManager.LayoutParams,
        screenWidth: Int,
        orbSize: Int,
        marginEdge: Int
    ) {
        val midX = params.x + orbSize / 2
        snappedLeft = midX < screenWidth / 2
        val targetX = if (snappedLeft) marginEdge else (screenWidth - orbSize - marginEdge)
        ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 210L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            start()
        }
    }

    private fun scheduleAutoDim() {
        mainHandler.removeCallbacks(autoDimRunnable)
        mainHandler.postDelayed(autoDimRunnable, 3500L)
    }

    private fun updateDockAppearance(settings: UserSettings, status: TunnelStatus) {
        val density = context.resources.displayMetrics.density
        val accentColor = settings.resolvedAccent().primaryHex.toInt()
        val statusColor = when (status) {
            TunnelStatus.ACTIVE -> 0xFF22C55E.toInt()
            TunnelStatus.PAUSED, TunnelStatus.CONNECTING -> 0xFFFBBF24.toInt()
            TunnelStatus.ERROR -> 0xFFF43F5E.toInt()
            TunnelStatus.IDLE -> accentColor
        }

        orbButton?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xEB0E1424.toInt())
            setStroke((2.2f * density).toInt(), statusColor)
        }
        orbStatusDot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(statusColor)
        }

        menuPanel?.background = GradientDrawable().apply {
            cornerRadius = 18f * density
            setColor(0xF20D1322.toInt())
            setStroke((1.2f * density).toInt(), ColorUtils.setAlphaComponent(accentColor, 175))
        }

        val strings = stringsFor(settings.resolvedUiLanguage())
        val isRtl = settings.resolvedUiLanguage() == UiLanguage.FA
        val direction = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        menuPanel?.layoutDirection = direction

        menuPauseItem?.text = if (status == TunnelStatus.PAUSED) "▶  ${strings.resumeTunnel}" else "⏸  ${strings.pauseTunnel}"
        menuSubtitlesItem?.text = if (settings.floatingOverlayEnabled) "💬  ${strings.floatingSubtitlesOn}" else "🚫  ${strings.floatingSubtitlesOff}"
        menuModeItem?.text = if (settings.resolvedEngineMode() == EngineMode.FAST_LIVE) {
            "⚡  ${strings.fastLiveMode}"
        } else {
            "🎙  ${strings.highAccuracyMode}"
        }
        menuOpenItem?.text = "📱  ${strings.floatingOpenApp}"
        menuStopItem?.text = "⏹  ${strings.floatingStop}"

        listOf(menuPauseItem, menuSubtitlesItem, menuModeItem, menuOpenItem, menuStopItem).forEach { tv ->
            tv?.typeface = vazirBold ?: Typeface.DEFAULT_BOLD
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachSubtitleWindow(settings: UserSettings) {
        val density = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padH = (16 * density).toInt()
            val padV = (11 * density).toInt()
            setPadding(padH, padV, padH, padV)
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val badgeTv = TextView(context).apply {
            text = "صدا‌تانل"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = vazirBold ?: Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val closeTv = TextView(context).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(0xFFCBD5E1.toInt())
            setPadding((10 * density).toInt(), (2 * density).toInt(), (6 * density).toInt(), (2 * density).toInt())
            setOnClickListener {
                context.startService(
                    Intent(context, DubbingForegroundService::class.java)
                        .setAction(DubbingForegroundService.ACTION_TOGGLE_SUBTITLES)
                )
            }
        }

        headerRow.addView(badgeTv)
        headerRow.addView(closeTv)

        val origTv = TextView(context).apply {
            setTextColor(0xFFB4C2DB.toInt())
            maxLines = 2
            typeface = vazirRegular ?: Typeface.DEFAULT
            setPadding(0, (4 * density).toInt(), 0, (2 * density).toInt())
        }

        val transTv = TextView(context).apply {
            setTextColor(0xFFFFFFFF.toInt())
            maxLines = 3
            typeface = vazirBold ?: Typeface.DEFAULT_BOLD
            setPadding(0, (2 * density).toInt(), 0, 0)
        }

        container.addView(headerRow)
        container.addView(origTv)
        container.addView(transTv)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            (context.resources.displayMetrics.widthPixels * 0.90f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (76 * density).toInt()
        }

        var initialY = 0
        var initialTouchY = 0f
        container.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    // Bottom gravity: dragging up decreases rawY, so increases bottom offset y
                    params.y = (initialY - (event.rawY - initialTouchY)).toInt().coerceAtLeast(24)
                    runCatching { windowManager.updateViewLayout(container, params) }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(container, params)
            subtitleRoot = container
            subtitleHeaderBadge = badgeTv
            subtitleCloseBtn = closeTv
            subtitleOriginalTv = origTv
            subtitleTranslatedTv = transTv
            subtitleParams = params
            isSubtitleAttached = true
        }.onFailure {
            isSubtitleAttached = false
        }
    }

    private fun updateSubtitleContent(
        settings: UserSettings,
        original: String,
        translated: String,
        status: TunnelStatus
    ) {
        val density = context.resources.displayMetrics.density
        val alpha = (settings.overlayOpacity.toFloat().coerceIn(0.3f, 1.0f) * 255).toInt()
        val accentColor = settings.resolvedAccent().primaryHex.toInt()
        val strings = stringsFor(settings.resolvedUiLanguage())

        subtitleRoot?.background = GradientDrawable().apply {
            cornerRadius = 20f * density
            setColor(ColorUtils.setAlphaComponent(0x0B101E, alpha))
            setStroke((1.3f * density).toInt(), ColorUtils.setAlphaComponent(accentColor, 175))
        }
        subtitleRoot?.layoutDirection = if (settings.resolvedUiLanguage() == UiLanguage.FA) {
            View.LAYOUT_DIRECTION_RTL
        } else {
            View.LAYOUT_DIRECTION_LTR
        }
        subtitleHeaderBadge?.apply {
            text = if (status == TunnelStatus.PAUSED) "${strings.appTitle} • ${strings.statusPaused}" else strings.appTitle
            setTextColor(accentColor)
            typeface = vazirBold ?: Typeface.DEFAULT_BOLD
        }

        val scale = settings.captionFontScale.toFloat().coerceIn(0.8f, 1.5f)
        subtitleOriginalTv?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f * scale)
            text = original
            visibility = if (original.isBlank()) View.GONE else View.VISIBLE
            typeface = vazirRegular ?: Typeface.DEFAULT
        }
        subtitleTranslatedTv?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f * scale)
            text = translated.ifBlank { strings.liveCaptionsTitle }
            typeface = vazirBold ?: Typeface.DEFAULT_BOLD
        }
    }
}
