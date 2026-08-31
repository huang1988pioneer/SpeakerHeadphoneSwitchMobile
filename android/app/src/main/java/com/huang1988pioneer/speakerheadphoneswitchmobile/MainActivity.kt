package com.huang1988pioneer.speakerheadphoneswitchmobile

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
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
    private lateinit var currentDetail: TextView
    private lateinit var toggleButton: Button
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
        val headerCopy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headerCopy.addView(label("音訊路由", 27f, colors.textPrimary, Typeface.BOLD))
        headerCopy.addView(
            label(
                "先靜音、切換，再恢復本 App 音訊",
                14f,
                colors.textSecondary,
                Typeface.NORMAL,
            ).also { it.setPadding(0, dp(4), 0, 0) },
        )
        header.addView(headerCopy, LinearLayout.LayoutParams(0, -2, 1f))
        val badge = label("MOBILE", 11f, colors.accentStrong, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
            background = rounded(colors.accentSoft, colors.accent, 1)
            setPadding(dp(11), dp(7), dp(11), dp(7))
        }
        header.addView(badge, LinearLayout.LayoutParams(-2, -2))
        content.addView(header)

        content.addView(spacer(18))
        val currentCard = card()
        val currentCaption = label("目前路由（本 App）", 12f, colors.textMuted, Typeface.BOLD)
        currentCard.addView(currentCaption)
        currentName = label("讀取中…", 23f, colors.textPrimary, Typeface.BOLD).apply {
            setPadding(0, dp(8), 0, 0)
        }
        currentCard.addView(currentName)
        currentDetail = label("正在讀取手機音訊輸出裝置", 13f, colors.textSecondary, Typeface.NORMAL).apply {
            setPadding(0, dp(5), 0, 0)
        }
        currentCard.addView(currentDetail)
        content.addView(currentCard)

        content.addView(spacer(14))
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
        content.addView(toggleButton, LinearLayout.LayoutParams(-1, dp(54)))

        content.addView(spacer(14))
        val statusCard = card()
        val statusHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusTitle = label("準備中", 15f, colors.info, Typeface.BOLD)
        statusHeading.addView(statusTitle, LinearLayout.LayoutParams(0, -2, 1f))
        val live = label("LIVE", 10f, colors.textMuted, Typeface.BOLD).apply {
            letterSpacing = 0.1f
        }
        statusHeading.addView(live)
        statusCard.addView(statusHeading)
        statusDetail = label("正在讀取手機音訊輸出裝置…", 13f, colors.textSecondary, Typeface.NORMAL).apply {
            setPadding(0, dp(7), 0, 0)
        }
        statusCard.addView(statusDetail)
        content.addView(statusCard)

        content.addView(spacer(22))
        content.addView(label("預設裝置（本 App）", 17f, colors.textPrimary, Typeface.BOLD))
        content.addView(
            label(
                "可把已連線的裝置指定給四個角色；下次快速切換會優先使用這些偏好。",
                13f,
                colors.textSecondary,
                Typeface.NORMAL,
            ).also { it.setPadding(0, dp(5), 0, dp(10)) },
        )
        defaultsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(defaultsContainer)

        content.addView(spacer(22))
        content.addView(label("可用輸出", 17f, colors.textPrimary, Typeface.BOLD))
        content.addView(
            label("點選裝置即可套用；外接裝置需保持連線。", 13f, colors.textSecondary, Typeface.NORMAL)
                .also { it.setPadding(0, dp(5), 0, dp(10)) },
        )
        routesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(routesContainer)

        content.addView(spacer(16))
        refreshButton = secondaryButton("重新掃描裝置") {
            controller.refresh()
        }
        content.addView(refreshButton, LinearLayout.LayoutParams(-1, dp(46)))

        content.addView(spacer(10))
        val systemButton = secondaryButton("開啟系統音訊設定") {
            openSystemAudioSettings()
        }
        content.addView(systemButton, LinearLayout.LayoutParams(-1, dp(46)))

        content.addView(spacer(26))
        content.addView(label("安全切換流程", 17f, colors.textPrimary, Typeface.BOLD))
        content.addView(spacer(9))
        addStep(content, "01", "音訊閘門降到 0%", "只降低本 App 的播放閘門，不改手機主音量。")
        addStep(content, "02", "套用目標路由", "等待 AudioTrack／通訊路由回報實際裝置。")
        addStep(content, "03", "恢復到 33%", "讀回成功後才顯示完成；失敗會嘗試復原。")

        content.addView(spacer(16))
        val note = card(colors.surfaceMuted, colors.line)
        note.addView(label("平台限制", 14f, colors.warning, Typeface.BOLD))
        note.addView(
            label(
                "Android 不允許一般 App 強制搬移 Spotify、YouTube 等其他 App 的輸出。這個工具只控制自己的音訊 session；若要切換整支手機，請使用系統輸出切換器。",
                13f,
                colors.textSecondary,
                Typeface.NORMAL,
            ).also { it.setPadding(0, dp(7), 0, 0) },
        )
        content.addView(note)

        content.addView(spacer(20))
        content.addView(
            label(
                "SpeakerHeadphoneSwitchMobile · Android 8.0+",
                11f,
                colors.textMuted,
                Typeface.NORMAL,
            ).apply { gravity = Gravity.CENTER },
        )
        return scroll
    }

    private fun render(snapshot: RouteSnapshot) {
        val current = snapshot.current
        currentName.text = current?.name ?: "尚未偵測"
        currentDetail.text = current?.kind?.displayName ?: "請重新掃描音訊輸出裝置"

        val target = snapshot.toggleTarget
        toggleButton.text = when {
            snapshot.isBusy -> "切換中…"
            target != null -> "切換到 ${target.kind.shortName}"
            else -> "目前沒有可切換的外接裝置"
        }
        toggleButton.isEnabled = !snapshot.isBusy && target != null
        toggleButton.alpha = if (toggleButton.isEnabled) 1f else 0.52f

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
                    isClickable = !snapshot.isBusy
                    isFocusable = isClickable
                    background = rounded(colors.surfaceElevated, colors.line, 1)
                    setPadding(dp(11), dp(7), dp(11), dp(7))
                    setOnClickListener { controller.clearDefault(default.slot) }
                }
                row.addView(clear, LinearLayout.LayoutParams(-2, dp(36)))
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
            isClickable = !busy && route.isSelectable && !route.isCurrent
            isFocusable = isClickable
            alpha = if (route.isSelectable) 1f else 0.5f
            contentDescription = if (route.isCurrent) {
                "${route.name}，目前使用中"
            } else {
                "切換到 ${route.name}"
            }
            setOnClickListener { if (!route.isCurrent) controller.select(route.id) }
        }
        val icon = label(routeIcon(route.kind), 24f, colors.accentStrong, Typeface.NORMAL).apply {
            gravity = Gravity.CENTER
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
                text = if (assigned) "預設✓" else "設為預設"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (assigned) colors.accentStrong else colors.textSecondary)
                gravity = Gravity.CENTER
                isClickable = !busy
                isFocusable = isClickable
                background = rounded(
                    if (assigned) colors.accentSoft else colors.surfaceElevated,
                    if (assigned) colors.accent else colors.line,
                    1,
                )
                setPadding(dp(8), dp(7), dp(8), dp(7))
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
            row.addView(defaultButton, LinearLayout.LayoutParams(-2, dp(36)).apply {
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

    private fun addStep(parent: LinearLayout, number: String, title: String, detail: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(4), 0, dp(4))
        }
        val badge = label(number, 11f, colors.background, Typeface.BOLD).apply {
            gravity = Gravity.CENTER
            background = rounded(colors.accent, Color.TRANSPARENT, 0)
        }
        row.addView(badge, LinearLayout.LayoutParams(dp(34), dp(30)))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        copy.addView(label(title, 14f, colors.textPrimary, Typeface.BOLD))
        copy.addView(
            label(detail, 12f, colors.textSecondary, Typeface.NORMAL)
                .also { it.setPadding(0, dp(3), 0, 0) },
        )
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        parent.addView(row)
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

    private fun routeIcon(kind: RouteKind): String = when (kind) {
        RouteKind.SPEAKER -> "◖))"
        RouteKind.WIRED_HEADPHONES -> "⌁"
        RouteKind.BLUETOOTH_SPEAKER -> "◉"
        RouteKind.BLUETOOTH_HEADPHONES -> "♢"
        RouteKind.OTHER -> "•"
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
        val background = Color.rgb(0x0B, 0x11, 0x20)
        val surface = Color.rgb(0x11, 0x1C, 0x33)
        val surfaceElevated = Color.rgb(0x17, 0x26, 0x42)
        val surfaceMuted = Color.rgb(0x1B, 0x2B, 0x49)
        val line = Color.rgb(0x2A, 0x3B, 0x5D)
        val textPrimary = Color.rgb(0xF8, 0xFA, 0xFC)
        val textSecondary = Color.rgb(0xB8, 0xC4, 0xD9)
        val textMuted = Color.rgb(0x82, 0x91, 0xA9)
        val accent = Color.rgb(0xF5, 0xB5, 0x44)
        val accentStrong = Color.rgb(0xFF, 0xD1, 0x66)
        val accentSoft = Color.rgb(0x3B, 0x31, 0x20)
        val success = Color.rgb(0x56, 0xD6, 0xA0)
        val warning = Color.rgb(0xFF, 0xCF, 0x70)
        val error = Color.rgb(0xFF, 0x8C, 0x8C)
        val info = Color.rgb(0x7D, 0xD3, 0xFC)
    }

    companion object {
        private const val REQUEST_BLUETOOTH = 2001
    }
}
