package com.huang1988pioneer.speakerheadphoneswitchmobile

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
    private var currentVolume = "尚未啟用"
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

    @Suppress("DEPRECATION") // Keep the same dark system bars on API 26–34.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = colors.background
        window.navigationBarColor = colors.background
        window.decorView.systemUiVisibility = 0

        controller = AudioRouteController(this)
        setContentView(buildContent())
        ensureBluetoothPermissionAndStart()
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
            setPadding(dp(20), dp(22), dp(20), dp(28))
        }
        scroll.addView(content, ViewGroup.LayoutParams(-1, -1))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("音訊輸出", 27f, colors.textPrimary, Typeface.BOLD),
            LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(secondaryButton("系統音訊設定") { openSystemAudioSettings() })
        content.addView(header)
        content.addView(spacer(18))

        val currentCard = card().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(colors.accentSoft, colors.surface)).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), UiColors.line)
            }
        }
        currentCard.addView(label("本 App 目前輸出", 13f, colors.textSecondary, Typeface.NORMAL))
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
            setPadding(0, dp(10), 0, dp(16))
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
            setPadding(dp(18), 0, dp(18), 0)
            stateListAnimator = null
            setOnClickListener { controller.toggle() }
        }
        currentCard.addView(toggleButton, LinearLayout.LayoutParams(-1, -2))

        content.addView(spacer(14))
        val statusCard = card()
        val statusHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusTitle = label("準備中", 15f, colors.info, Typeface.BOLD)
        statusHeading.addView(statusTitle, LinearLayout.LayoutParams(0, -2, 1f))
        statusCard.addView(statusHeading)
        statusDetail = label("正在讀取手機音訊輸出裝置…", 13f, colors.textSecondary, Typeface.NORMAL).apply {
            setPadding(0, dp(7), 0, 0)
        }
        statusCard.addView(statusDetail)
        content.addView(statusCard)
        fallback = label("", 13f, colors.warning, Typeface.NORMAL)
        content.addView(fallback)

        content.addView(spacer(14))
        val volume = card()
        volumeLabel = label("", 14f, colors.textPrimary, Typeface.BOLD)
        volume.addView(volumeLabel)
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
        volume.addView(align)
        content.addView(volume)

        content.addView(spacer(18))
        val devices = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        devices.addView(label("可用輸出", 17f, colors.textPrimary, Typeface.BOLD),
            LinearLayout.LayoutParams(0, -2, 1f))
        refreshButton = secondaryButton("重新掃描") { controller.refresh() }
        devices.addView(refreshButton)
        content.addView(devices)
        content.addView(spacer(10))
        routesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(routesContainer)

        content.addView(spacer(18))
        val preferences = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val disclosure = Button(this).apply {
            text = "預設裝置  ﹀"
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(colors.textPrimary)
            background = rounded(colors.surface, colors.line, 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                val expand = preferences.visibility == View.GONE
                preferences.visibility = if (expand) View.VISIBLE else View.GONE
                text = if (expand) "預設裝置  ︿" else "預設裝置  ﹀"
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
        volumeLabel.text = "本 App 音量 $currentVolume  ·  目標 $value%"
        align.text = "對齊音量至 $value%"
        safety.text = "靜音  →  確認輸出裝置  →  設為 $value%"
    }

    private fun render(snapshot: RouteSnapshot) {
        val current = snapshot.current
        currentName.text = current?.name ?: "尚未偵測"
        currentIcon.setImageResource(routeIcon(current?.kind ?: RouteKind.OTHER))
        currentIcon.contentDescription = current?.kind?.displayName

        val target = snapshot.toggleTarget
        toggleButton.text = when {
            snapshot.isBusy -> "切換中…"
            target != null -> "切換到 ${target.kind.shortName}"
            else -> "目前沒有可切換的外接裝置"
        }
        toggleButton.isEnabled = !snapshot.isBusy && target != null
        toggleButton.alpha = if (toggleButton.isEnabled) 1f else 0.52f

        currentVolume = snapshot.gatePercent?.let { "$it%" } ?: "尚未啟用"
        if (!volumeSlider.isPressed) {
            volumeSlider.progress = snapshot.targetPercent
            showTarget(snapshot.targetPercent)
        }
        volumeSlider.isEnabled = !snapshot.isBusy
        align.isEnabled = !snapshot.isBusy
        fallback.visibility = if (snapshot.offlineDefaults.isEmpty()) View.GONE else View.VISIBLE
        fallback.text = snapshot.offlineDefaults.joinToString("、") { it.savedName.orEmpty() } +
            " 未連線，將自動選擇可用裝置。"
        statusTitle.text = snapshot.status.title
        statusTitle.setTextColor(statusColor(snapshot.status.level))
        statusDetail.text = snapshot.status.detail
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
        snapshot.routes.filter {
            it.kind == RouteKind.BLUETOOTH_HEADPHONES || it.kind == RouteKind.BLUETOOTH_SPEAKER
        }.forEach { route ->
            defaultsContainer.addView(secondaryButton("${route.name} · ${route.kind.displayName} ▾") {
                android.app.AlertDialog.Builder(this).setTitle("藍牙裝置種類")
                    .setItems(arrayOf("自動判斷", "藍牙喇叭", "藍牙耳機")) { _, index ->
                        controller.classifyBluetooth(route, listOf(null, RouteKind.BLUETOOTH_SPEAKER,
                            RouteKind.BLUETOOTH_HEADPHONES)[index])
                    }.show()
            }.apply { isEnabled = !snapshot.isBusy })
        }
        snapshot.defaults.forEachIndexed { index, default ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(13), dp(10), dp(10), dp(10))
                background = rounded(colors.surface, colors.line, 1)
            }
            val copy = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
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
            defaultsContainer.addView(row)
            if (index != snapshot.defaults.lastIndex) defaultsContainer.addView(spacer(7))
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
            setPadding(dp(14), dp(12), dp(12), dp(12))
            background = rounded(
                if (route.isCurrent) colors.accentSoft else colors.surface,
                if (route.isCurrent) colors.accent else colors.line,
                if (route.isCurrent) 2 else 1,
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
        row.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
        }
        copy.addView(label(route.name, 15f, colors.textPrimary, Typeface.BOLD))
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
        row.addView(state)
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
            minHeight = dp(46)
            stateListAnimator = null
            setOnClickListener { action() }
        }
    }

    private fun card(
        fill: Int = colors.surface,
        stroke: Int = colors.line,
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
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
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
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
        val surfaceMuted = Color.parseColor("#1C1E21")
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
