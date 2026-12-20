package com.huang1988pioneer.speakerheadphoneswitchmobile

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.SeekBar
import android.widget.Switch
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Small, dependency-free Android UI for the route controller.
 *
 * The screen deliberately says "本 App" throughout: Android applications do
 * not have a public API for moving another application's global media output.
 */
class MainActivity : Activity(), AudioRouteController.Listener {
    private lateinit var controller: AudioRouteController
    private lateinit var currentName: TextView
    private lateinit var currentIcon: android.widget.ImageView
    private lateinit var toggleButton: Button
    private lateinit var currentCaption: TextView
    private lateinit var preview: Button
    private lateinit var targetLabel: TextView
    private lateinit var statusPanel: LinearLayout
    private var canPreview = false
    private var defaultsOpen = false
    private lateinit var volumeLabel: TextView
    private lateinit var volumeSlider: SeekBar
    private lateinit var align: Button
    private lateinit var safety: TextView
    private lateinit var fallback: TextView
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private lateinit var defaultsContainer: LinearLayout
    private lateinit var routesContainer: LinearLayout
    private lateinit var refreshButton: Button
    private var controllerStarted = false

    private val colors = UiColors
    private val largeText get() = resources.configuration.fontScale > 1.25f ||
        resources.configuration.screenWidthDp < 345

    @Suppress("DEPRECATION") // Keep the same dark system bars on API 26–34.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = colors.background
        window.navigationBarColor = colors.background
        window.decorView.systemUiVisibility = 0

        controller = AudioRouteController(this)
        defaultsOpen = savedInstanceState?.getBoolean("defaultsOpen") == true
        setContentView(buildContent())
        ensureBluetoothPermissionAndStart()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("defaultsOpen", defaultsOpen)
        super.onSaveInstanceState(outState)
    }

    override fun onRestart() {
        super.onRestart()
        controller.resume()
    }

    override fun onStop() {
        controller.pause()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (controllerStarted) controller.refresh()
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.close()
        super.onDestroy()
    }

    override fun onSnapshot(snapshot: RouteSnapshot) {
        // AudioRouteController posts listener callbacks on the main looper.
        render(snapshot)
    }

    private fun buildContent(): View {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(colors.background)
            if (Build.VERSION.SDK_INT >= 35) {
                setOnApplyWindowInsetsListener { view, insets ->
                    val types = android.view.WindowInsets.Type.systemBars() or
                        android.view.WindowInsets.Type.displayCutout()
                    val bars = insets.getInsets(types)
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    insets
                }
            }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val margin = maxOf(16, (resources.configuration.screenWidthDp - 540) / 2)
            setPadding(dp(margin), dp(12), dp(margin), dp(26))
        }
        scroll.addView(content, ViewGroup.LayoutParams(-1, -1))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("音訊輸出", 27f, colors.textPrimary, Typeface.BOLD),
            LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(secondaryButton("系統設定") { openSystemAudioSettings() }.apply {
            if (largeText) {
                text = ""
                minWidth = dp(48)
                minimumWidth = dp(48)
                setPadding(dp(14), dp(8), dp(14), dp(8))
            }
            icon(R.drawable.ic_tune)
            contentDescription = "開啟系統音訊設定"
        })
        content.addView(header)
        content.addView(spacer(12))

        val currentCard = card().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(colors.accentSoft, colors.surface)).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), UiColors.line)
            }
        }
        currentCaption = label("本 App 目前輸出", 13f, colors.accentStrong, Typeface.BOLD)
        currentCaption.gravity = Gravity.CENTER
        currentCard.addView(currentCaption)
        currentCard.addView(spacer(10))
        val display = LinearLayout(this).apply { gravity = Gravity.CENTER }
        display.addView(waveform(), LinearLayout.LayoutParams(0, dp(60), 1f))
        currentIcon = android.widget.ImageView(this).apply {
            setColorFilter(colors.accentStrong)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = rounded(0x20FFCA64, 0x70FFCA64, 1).apply { shape = GradientDrawable.OVAL }
        }
        display.addView(currentIcon, LinearLayout.LayoutParams(dp(72), dp(72)))
        display.addView(waveform().apply { scaleX = -1f }, LinearLayout.LayoutParams(0, dp(60), 1f))
        currentCard.addView(display, LinearLayout.LayoutParams(-1, -2))
        currentName = label("讀取中…", 23f, colors.textPrimary, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(13))
            if (!largeText) {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
        }
        currentCard.addView(currentName)
        content.addView(currentCard)

        toggleButton = Button(this).apply {
            setAllCaps(false)
            text = "掃描中…"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colors.background)
            background = rounded(colors.accent, Color.TRANSPARENT, 0)
            minHeight = dp(54)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(18), dp(8), dp(18), dp(8))
            stateListAnimator = null
            isEnabled = false
            foreground = ripple()
        }
        currentCard.addView(toggleButton, LinearLayout.LayoutParams(-1, -2))

        statusPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(12), dp(6), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        statusTitle = label("", 14f, colors.info, Typeface.BOLD)
        statusDetail = label("", 13f, colors.textSecondary, Typeface.NORMAL)
        statusPanel.addView(statusTitle)
        statusPanel.addView(statusDetail)
        content.addView(statusPanel)
        fallback = label("", 13f, colors.warning, Typeface.NORMAL).apply {
            setPadding(dp(6), dp(8), dp(6), 0)
        }
        content.addView(fallback)

        content.addView(spacer(14))
        val volume = card()
        val levels = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        volumeLabel = label("", 14f, colors.textSecondary, Typeface.NORMAL)
        targetLabel = label("", 16f, colors.accentStrong, Typeface.BOLD).apply { gravity = Gravity.END }
        levels.addView(volumeLabel, LinearLayout.LayoutParams(0, -2, 1f))
        levels.addView(targetLabel, LinearLayout.LayoutParams(0, -2, 1f))
        volume.addView(levels)
        volumeSlider = SeekBar(this).apply {
            max = 100
            contentDescription = "本 App 目標音量"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) {
                        showTarget(value)
                        controller.setTarget(value)
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        volume.addView(volumeSlider, LinearLayout.LayoutParams(-1, dp(48)))
        align = secondaryButton("") { controller.alignVolume() }
        val actions = LinearLayout(this).apply { isBaselineAligned = false }
        preview = secondaryButton("試聽") { controller.preview() }.apply {
            icon(R.drawable.ic_play)
        }
        if (largeText) {
            actions.orientation = LinearLayout.VERTICAL
            actions.addView(preview, LinearLayout.LayoutParams(-1, -2))
            actions.addView(spacer(8))
            actions.addView(align, LinearLayout.LayoutParams(-1, -2))
        } else {
            actions.addView(preview, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(10) })
            actions.addView(align, LinearLayout.LayoutParams(0, -1, 1.45f))
        }
        volume.addView(actions)
        content.addView(volume)

        content.addView(spacer(10))
        val devices = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        devices.addView(label("可用輸出", 17f, colors.textPrimary, Typeface.BOLD),
            LinearLayout.LayoutParams(0, -2, 1f))
        refreshButton = secondaryButton("重新掃描") { controller.rescan() }.apply {
            background = null
            setTextColor(colors.textSecondary)
            icon(R.drawable.ic_refresh)
        }
        devices.addView(refreshButton)
        content.addView(devices)
        content.addView(spacer(4))
        routesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(routesContainer)

        content.addView(spacer(14))
        val preferences = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (defaultsOpen) View.VISIBLE else View.GONE
        }
        val disclosure = Button(this).apply {
            text = "預設裝置"
            textSize = 16f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(colors.textPrimary)
            background = rounded(colors.surface, colors.line, 1)
            foreground = ripple()
            setPadding(dp(16), dp(14), dp(16), dp(14))
            fun updateArrow() {
                icon(if (defaultsOpen) R.drawable.ic_up else R.drawable.ic_down, end = true)
                contentDescription = if (defaultsOpen) "收合預設裝置" else "展開預設裝置"
            }
            updateArrow()
            setOnClickListener {
                defaultsOpen = !defaultsOpen
                preferences.visibility = if (defaultsOpen) View.VISIBLE else View.GONE
                updateArrow()
                if (defaultsOpen) post {
                    scroll.smoothScrollTo(0, top + content.paddingTop - dp(12))
                }
            }
        }
        content.addView(disclosure)
        preferences.addView(label("點選裝置旁的星號，快速切換時會優先使用該裝置。",
            13f, colors.textSecondary, Typeface.NORMAL).apply { setPadding(0, dp(10), 0, dp(10)) })
        defaultsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        preferences.addView(defaultsContainer)
        content.addView(preferences)
        content.addView(spacer(20))
        safety = label("", 13f, colors.textSecondary, Typeface.BOLD)
        content.addView(safety)
        content.addView(spacer(6))
        content.addView(label("只調整本 App 音訊，不影響系統音量或其他 App。",
            13f, colors.textMuted, Typeface.NORMAL))
        return scroll
    }

    private fun showTarget(value: Int) {
        targetLabel.text = getString(R.string.target_gain, value)
        preview.isEnabled = canPreview && value > 0
        preview.alpha = if (preview.isEnabled) 1f else 0.45f
        preview.contentDescription = if (value == 0) "目標音量為零，無法試聽" else "試聽目標音量 $value%"
        align.text = getString(R.string.align_gain, value)
        safety.text = getString(R.string.switch_sequence, value)
    }

    private fun render(snapshot: RouteSnapshot) {
        val current = snapshot.current
        currentCaption.text = current?.let { "本 App 輸出  ·  ${it.kind.displayName}" } ?: "本 App 輸出"
        currentName.text = current?.name ?: "等待確認輸出"
        currentIcon.setImageResource(routeIcon(current?.kind ?: RouteKind.OTHER))
        val target = snapshot.toggleTarget
        toggleButton.apply {
            isEnabled = !snapshot.isBusy
            alpha = if (isEnabled) 1f else 0.65f
            when {
                snapshot.isBusy -> {
                    text = snapshot.status.title
                    setCompoundDrawablesRelative(null, null, null, null)
                }
                target != null -> {
                    val name = if (target.kind == RouteKind.SPEAKER) target.kind.displayName else target.name
                    text = getString(R.string.switch_to, name)
                    icon(R.drawable.ic_swap)
                    setOnClickListener { controller.select(target.id) }
                }
                current == null -> {
                    text = "重新掃描裝置"
                    icon(R.drawable.ic_refresh)
                    setOnClickListener { controller.rescan() }
                }
                else -> {
                    text = "開啟藍牙設定"
                    icon(R.drawable.ic_bluetooth)
                    setOnClickListener { openBluetoothSettings() }
                }
            }
        }
        canPreview = current != null && !snapshot.isBusy
        volumeLabel.text = snapshot.gatePercent?.let { "本 App 音量 $it%" } ?: "音量未啟用"
        if (!volumeSlider.isPressed) {
            volumeSlider.progress = snapshot.targetPercent
            showTarget(snapshot.targetPercent)
        }
        volumeSlider.isEnabled = !snapshot.isBusy
        align.isEnabled = !snapshot.isBusy
        fallback.visibility = if (snapshot.offlineDefaults.isEmpty()) View.GONE else View.VISIBLE
        fallback.text = getString(R.string.offline_defaults,
            snapshot.offlineDefaults.joinToString("、") { it.savedName.orEmpty() })
        val status = snapshot.status
        statusPanel.visibility = if (status == RouteStatus.Idle) View.GONE else View.VISIBLE
        statusTitle.text = status.title
        statusDetail.visibility = if (status.level == StatusLevel.SUCCESS || status.detail.isEmpty()) View.GONE else View.VISIBLE
        statusTitle.setTextColor(statusColor(snapshot.status.level))
        if (status.level == StatusLevel.SUCCESS) {
            statusTitle.text = getString(R.string.success_status, status.title, status.detail)
        }
        statusDetail.text = status.detail
        refreshButton.isEnabled = !snapshot.isBusy
        refreshButton.alpha = if (refreshButton.isEnabled) 1f else 0.52f

        renderDefaults(snapshot)
        routesContainer.removeAllViews()
        if (snapshot.routes.isEmpty()) {
            routesContainer.addView(
                label("找不到音訊輸出裝置。請確認系統權限後重新掃描。", 13f, colors.textMuted, Typeface.NORMAL)
                    .apply { setPadding(dp(4), dp(10), dp(4), dp(10)) },
            )
        } else {
            snapshot.routes.forEachIndexed { index, route ->
                routesContainer.addView(routeRow(route, snapshot.isBusy, snapshot.defaults))
                if (index != snapshot.routes.lastIndex) routesContainer.addView(spacer(8))
            }
        }
    }

    private fun renderDefaults(snapshot: RouteSnapshot) {
        defaultsContainer.removeAllViews()
        fun preference(title: String, speaker: Boolean, checked: Boolean) {
            defaultsContainer.addView(Switch(this).apply {
                text = title
                isChecked = checked
                isEnabled = !snapshot.isBusy
                minHeight = dp(48)
                setOnCheckedChangeListener { _, value -> controller.preferBluetooth(speaker, value) }
            })
        }
        preference("喇叭優先使用藍牙", true, snapshot.bluetoothSpeaker)
        preference("耳機優先使用藍牙", false, snapshot.bluetoothHeadphones)
        val bluetooth = snapshot.routes.filter {
            it.kind == RouteKind.BLUETOOTH_HEADPHONES || it.kind == RouteKind.BLUETOOTH_SPEAKER
        }
        if (bluetooth.isNotEmpty()) {
            defaultsContainer.addView(label("藍牙裝置種類", 13f, colors.textMuted, Typeface.BOLD).apply {
                setPadding(0, dp(12), 0, dp(8))
            })
        }
        bluetooth.forEach { route ->
            defaultsContainer.addView(secondaryButton("${route.name} · ${route.kind.displayName}") {
                android.app.AlertDialog.Builder(this).setTitle("藍牙裝置種類")
                    .setItems(arrayOf("自動判斷", "藍牙喇叭", "藍牙耳機")) { _, index ->
                        controller.classifyBluetooth(route, listOf(null, RouteKind.BLUETOOTH_SPEAKER,
                            RouteKind.BLUETOOTH_HEADPHONES)[index])
                    }.show()
            }.apply {
                isEnabled = !snapshot.isBusy
                icon(R.drawable.ic_down, end = true)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            })
            defaultsContainer.addView(spacer(8))
        }
        defaultsContainer.addView(label("優先使用的裝置", 13f, colors.textMuted, Typeface.BOLD).apply {
            setPadding(0, dp(12), 0, dp(8))
        })
        val group = card()
        group.setPadding(dp(14), dp(3), dp(10), dp(3))
        defaultsContainer.addView(group)
        snapshot.defaults.forEachIndexed { index, default ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                minimumHeight = dp(60)
            }
            row.addView(android.widget.ImageView(this).apply {
                setImageResource(routeIcon(default.slot.acceptedKind))
                setColorFilter(if (default.route == null) colors.textMuted else colors.accentStrong)
            }, LinearLayout.LayoutParams(dp(23), dp(23)))
            val copy = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(6), 0)
            }
            copy.addView(label(default.slot.title, 14f, colors.textPrimary, Typeface.BOLD))
            val value = default.route?.name
                ?: default.savedName?.let { "$it（未連線）" }
                ?: "尚未指定"
            copy.addView(
                label(
                    value,
                    12f,
                    if (default.route != null) colors.textSecondary else colors.textMuted,
                    Typeface.NORMAL,
                ).also { it.setPadding(0, dp(3), 0, 0) },
            )
            row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            if (default.route != null || default.savedName != null) {
                val clear = TextView(this).apply {
                    text = "清除"
                    contentDescription = "清除${default.slot.title}"
                    foreground = ripple()
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(colors.textMuted)
                    gravity = Gravity.CENTER
                    isEnabled = !snapshot.isBusy
                    isFocusable = isEnabled
                    background = rounded(colors.surfaceElevated, colors.line, 1)
                    setPadding(0, 0, 0, 0)
                    setOnClickListener { controller.clearDefault(default.slot) }
                }
                row.addView(clear, LinearLayout.LayoutParams(dp(48), dp(48)))
            }
            group.addView(row)
            if (index != snapshot.defaults.lastIndex) {
                group.addView(View(this).apply { setBackgroundColor(colors.line) },
                    LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(35) })
            }
        }
    }

    private fun routeRow(
        route: AudioRoute,
        busy: Boolean,
        defaults: List<DefaultRoute>,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            foreground = ripple()
            background = rounded(
                if (route.isCurrent) colors.accentSoft else colors.surface,
                if (route.isCurrent) colors.accent else colors.line,
                1,
            )
            isEnabled = !busy && route.isSelectable && !route.isCurrent
            isFocusable = isEnabled
            alpha = if (route.isSelectable) 1f else 0.5f
            contentDescription = if (route.isCurrent) {
                "${route.name}，目前使用中"
            } else {
                "切換到 ${route.name}"
            }
            setOnClickListener { if (!route.isCurrent) controller.select(route.id) }
        }
        val icon = android.widget.ImageView(this).apply {
            setImageResource(routeIcon(route.kind))
            setColorFilter(if (route.isCurrent) colors.accentStrong else colors.textSecondary)
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }
        if (!largeText) row.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(if (largeText) 0 else dp(10), 0, dp(6), 0)
        }
        copy.addView(label(route.name, 15f, colors.textPrimary, Typeface.BOLD).apply {
            if (!largeText) {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
        })
        copy.addView(
            label(route.kind.displayName, 12f, colors.textSecondary, Typeface.NORMAL)
                .also { it.setPadding(0, dp(3), 0, 0) },
        )
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        val slot = defaultSlot(route.kind)
        if (slot != null) {
            val assigned = defaults.firstOrNull { it.slot == slot }?.route?.id == route.id
            val defaultButton = TextView(this).apply {
                text = if (assigned) "★" else "☆"
                textSize = 23f
                foreground = ripple()
                setTextColor(if (assigned) colors.accentStrong else colors.textSecondary)
                gravity = Gravity.CENTER
                isEnabled = !busy
                isFocusable = true
                contentDescription = if (assigned) {
                    "清除${slot.title}"
                } else {
                    "將${route.name}設為${slot.title}"
                }
                setOnClickListener {
                    if (assigned) controller.clearDefault(slot)
                    else controller.setDefault(slot, route.id)
                }
            }
            row.addView(defaultButton, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginEnd = dp(6)
            })
        }
        val state = label(
            if (route.isCurrent) "使用中" else if (route.isSelectable) "切換" else "",
            12f,
            if (route.isCurrent) colors.accentStrong else colors.textMuted,
            Typeface.BOLD,
        )
        if (largeText) copy.addView(state) else row.addView(state)
        return row
    }

    private fun waveform(): View = object : View(this@MainActivity) {
        private val bars = intArrayOf(4, 10, 6, 16, 24, 12, 8, 22, 38, 18, 30, 50, 26, 12)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.accent
            strokeCap = Paint.Cap.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            val pitch = width / (bars.size + 3f)
            paint.strokeWidth = minOf(dp(3).toFloat(), pitch * 0.6f)
            bars.forEachIndexed { index, value ->
                paint.alpha = 50 + index * 13
                val x = pitch * (index + 1)
                val half = dp(value) / 2f
                canvas.drawLine(x, height / 2f - half, x, height / 2f + half, paint)
            }
        }
    }

    private fun secondaryButton(text: String, action: () -> Unit): Button {
        return Button(this).apply {
            setAllCaps(false)
            this.text = text
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colors.textPrimary)
            background = rounded(colors.surfaceElevated, colors.line, 1)
            minHeight = dp(48)
            foreground = ripple()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            stateListAnimator = null
            setOnClickListener { action() }
        }
    }

    private fun ripple() = RippleDrawable(ColorStateList.valueOf(0x24FFFFFF), null,
        rounded(Color.WHITE, Color.TRANSPARENT, 0))

    private fun TextView.icon(resId: Int, end: Boolean = false) {
        val icon = getDrawable(resId)?.mutate()?.apply { setTint(currentTextColor) }
        compoundDrawablePadding = dp(6)
        setCompoundDrawablesRelativeWithIntrinsicBounds(if (end) null else icon, null, if (end) icon else null, null)
    }

    private fun card(
        fill: Int = colors.surface,
        stroke: Int = colors.line,
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(fill, stroke, 1)
        }
    }

    private fun label(text: String, size: Float, color: Int, style: Int): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            typeface = Typeface.create(Typeface.DEFAULT, style)
        }
    }

    private fun spacer(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(heightDp))
    }

    private fun rounded(fill: Int, stroke: Int, strokeWidth: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(15).toFloat()
            if (strokeWidth > 0) setStroke(dp(strokeWidth), stroke)
        }
    }

    private fun statusColor(level: StatusLevel): Int = when (level) {
        StatusLevel.SUCCESS -> colors.success
        StatusLevel.WARNING -> colors.warning
        StatusLevel.ERROR -> colors.error
        StatusLevel.PROGRESS -> colors.accentStrong
        StatusLevel.INFO -> colors.info
    }

    private fun routeIcon(kind: RouteKind): Int = when (kind) {
        RouteKind.SPEAKER -> R.drawable.ic_volume
        RouteKind.WIRED_HEADPHONES, RouteKind.BLUETOOTH_HEADPHONES -> R.drawable.ic_headphones
        RouteKind.BLUETOOTH_SPEAKER -> R.drawable.ic_speaker
        RouteKind.OTHER -> android.R.drawable.ic_menu_help
    }

    private fun defaultSlot(kind: RouteKind): DefaultRouteSlot? = when (kind) {
        RouteKind.SPEAKER -> DefaultRouteSlot.SPEAKER
        RouteKind.WIRED_HEADPHONES -> DefaultRouteSlot.WIRED_HEADPHONES
        RouteKind.BLUETOOTH_SPEAKER -> DefaultRouteSlot.BLUETOOTH_SPEAKER
        RouteKind.BLUETOOTH_HEADPHONES -> DefaultRouteSlot.BLUETOOTH_HEADPHONES
        RouteKind.OTHER -> null
    }

    private fun ensureBluetoothPermissionAndStart() {
        val local = getSharedPreferences("permissionPrompts", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 31 && !local.getBoolean("bluetooth", false) &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            local.edit().putBoolean("bluetooth", true).apply()
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_BLUETOOTH)
            // Start anyway; the controller gracefully handles a denied name lookup.
        }
        startController()
    }

    private fun startController() {
        if (controllerStarted) return
        controllerStarted = true
        controller.start(this)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_BLUETOOTH) controller.refresh()
    }

    private fun openBluetoothSettings() {
        try {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            openSystemAudioSettings()
        }
    }

    private fun openSystemAudioSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                // AOSP and OEM builds normally expose at least one of these.
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private object UiColors {
        val background = Color.parseColor("#101113")
        val surface = Color.parseColor("#1C1E21")
        val surfaceElevated = Color.parseColor("#25272B")
        val line = Color.parseColor("#393A3D")
        val textPrimary = Color.rgb(0xF8, 0xFA, 0xFC)
        val textSecondary = Color.parseColor("#C2C3C7")
        val textMuted = Color.parseColor("#A1A3AA")
        val accent = Color.parseColor("#FFCA64")
        val accentStrong = Color.rgb(0xFF, 0xD1, 0x66)
        val accentSoft = Color.parseColor("#372D1F")
        val success = Color.rgb(0x56, 0xD6, 0xA0)
        val warning = Color.rgb(0xFF, 0xCF, 0x70)
        val error = Color.rgb(0xFF, 0x8C, 0x8C)
        val info = Color.rgb(0x7D, 0xD3, 0xFC)
    }

    companion object {
        private const val REQUEST_BLUETOOTH = 2001
    }
}
