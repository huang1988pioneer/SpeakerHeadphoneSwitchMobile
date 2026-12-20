package com.huang1988pioneer.speakerheadphoneswitchmobile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android route implementation.
 *
 * A normal application cannot change the global output used by other apps.  We
 * therefore pin this app's silent media track to the selected device and, on
 * Android 12+, also request the communication device.  Keeping a real track
 * alive makes route verification observable instead of treating a successful
 * API call as proof that the audio path changed.
 */
class AudioRouteController(private val context: Context) {
    interface Listener {
        fun onSnapshot(snapshot: RouteSnapshot)
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "audio-route-worker").apply { isDaemon = true }
    }
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val started = AtomicBoolean(false)

    @Volatile
    private var listener: Listener? = null
    @Volatile
    private var busy = false
    @Volatile private var gatePercent: Int? = null
    @Volatile private var lastStatus = RouteStatus.Idle
    private var routeDevices: Map<String, AudioDeviceInfo> = emptyMap()
    @Volatile private var routeTrack: AudioTrack? = null
    private val routingListener = AudioRouting.OnRoutingChangedListener { refresh() }
    private var communicationRouteActive = false
    @Volatile private var visible = false
    private var lastOutput: String? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refresh()
        }
    }

    private val legacyRouteReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            refresh()
        }
    }

    fun start(listener: Listener) {
        this.listener = listener
        if (started.compareAndSet(false, true)) {
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_HEADSET_PLUG)
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            }
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    context.registerReceiver(legacyRouteReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    context.registerReceiver(legacyRouteReceiver, filter)
                }
            } catch (_: Exception) {
                // Device callbacks remain available on supported Android versions.
            }
        }
        resume()
    }

    fun resume() {
        if (!started.get()) return
        visible = true
        worker.execute {
            val track = ensureRouteTrack()
            if (track == null || runCatching { track.play() }.isFailure) {
                releaseRouteTrack()
                publish(RouteStatus("無法啟用音訊", "請重新掃描或檢查系統音訊設定。", StatusLevel.ERROR), false)
            } else refresh()
        }
    }

    fun pause() {
        visible = false
        worker.execute {
            runCatching { routeTrack?.pause() }
            releaseCommunicationRoute()
        }
    }

    fun close() {
        if (started.compareAndSet(true, false)) {
            try {
                audioManager.unregisterAudioDeviceCallback(deviceCallback)
            } catch (_: Exception) {
                // Already unregistered by the framework.
            }
            try {
                context.unregisterReceiver(legacyRouteReceiver)
            } catch (_: Exception) {
                // Receiver was not registered (or the activity was recreated).
            }
        }
        visible = false
        listener = null
        // Release on the route worker, never midway through a write or a verification.
        worker.execute { releaseRouteTrack() }
        worker.shutdown()
    }

    fun refresh() {
        if (!started.get() || !visible) return
        mainHandler.post {
            if (!visible) return@post
            val snapshot = buildSnapshot(lastStatus, busy)
            val output = snapshot.current?.id
            if (!busy && output != lastOutput && lastStatus.level == StatusLevel.SUCCESS && lastOutput != null) {
                lastStatus = RouteStatus("輸出已變更", snapshot.current?.name ?: "等待系統回報播放裝置")
            }
            lastOutput = output
            listener?.onSnapshot(snapshot.copy(status = lastStatus))
        }
    }

    fun rescan() {
        if (busy) return
        if (routeTrack?.playState != AudioTrack.PLAYSTATE_PLAYING) resume()
        publish(RouteStatus("已重新掃描", "裝置清單已更新。"), false)
    }

    fun setTarget(value: Int) {
        if (busy) return
        preferences.edit().putInt("target", value.coerceIn(0, 100)).apply()
    }

    fun preferBluetooth(speaker: Boolean, enabled: Boolean) {
        if (busy) return
        preferences.edit().putBoolean(if (speaker) "btSpeaker" else "btHeadphones", enabled).apply()
        refresh()
    }

    fun classifyBluetooth(route: AudioRoute, kind: RouteKind?) {
        if (busy) return
        val device = synchronized(lock) { routeDevices[route.id] } ?: return
        preferences.edit().putString(kindKey(device), kind?.name).apply()
        refresh()
    }

    private fun writeGate(track: AudioTrack?, percent: Int): Boolean {
        val accepted = try {
            track?.setVolume(percent / 100f) == AudioTrack.SUCCESS
        } catch (_: IllegalStateException) {
            false
        }
        if (accepted) gatePercent = percent
        return accepted
    }

    fun preview() {
        if (busy || !visible) return
        val snapshot = buildSnapshot(lastStatus, false)
        val output = snapshot.current ?: return
        val level = snapshot.targetPercent
        if (level == 0) return
        publish(RouteStatus("試聽中", "「${output.name}」 · 目標音量 $level%", StatusLevel.PROGRESS), true)
        worker.execute {
            val played = runCatching { playPreview(output, level) }.getOrDefault(false)
            publish(if (played) RouteStatus("試聽結束", "已保留原本的 App 音量。", StatusLevel.SUCCESS)
                else RouteStatus("已停止試聽", "未能確認輸出裝置，請重新掃描。", StatusLevel.WARNING), false)
        }
    }

    private fun playPreview(output: AudioRoute, level: Int): Boolean {
        val device = synchronized(lock) { routeDevices[output.id] } ?: return false
        val samples = PreviewTone.samples()
        val player = createTrack(samples) ?: return false
        try {
            if (!player.setPreferredDevice(device) || !isRoutedTo(output)) return false
            player.play()
            val deadline = android.os.SystemClock.elapsedRealtime() + 1800
            var audible = false
            while (visible && android.os.SystemClock.elapsedRealtime() < deadline) {
                val head = player.playbackHeadPosition
                if (head >= samples.size) return audible
                if (!isRoutedTo(output)) return false
                val routed = player.routedDevice
                if (routed != null && sameDevice(device, routed)) {
                    if (!audible) {
                        if (head >= PreviewTone.leadFrames ||
                            player.setVolume(level / 100f) != AudioTrack.SUCCESS) return false
                        audible = true
                    }
                } else if (audible || head >= PreviewTone.leadFrames) return false
                Thread.sleep(15)
            }
            return false
        } finally {
            player.release()
        }
    }

    fun alignVolume() {
        if (busy) return
        val target = preferences.getInt("target", 50)
        publish(RouteStatus("正在對齊音量", "本 App 目標音量 $target%", StatusLevel.PROGRESS), true)
        worker.execute {
            val ok = writeGate(ensureRouteTrack(), target)
            publish(if (ok) RouteStatus("音量已對齊", "本 App 音量已設為 $target%。", StatusLevel.SUCCESS)
                else RouteStatus("音量設定失敗", "請重新掃描後再試。", StatusLevel.ERROR), false)
        }
    }

    fun select(routeId: String) {
        if (busy || !started.get() || !visible) return
        val snapshot = buildSnapshot(lastStatus, busy)
        val target = snapshot.routes.firstOrNull { it.id == routeId && it.isSelectable && !it.isCurrent }
        if (target == null) {
            publish(
                RouteStatus("路由已不存在", "裝置可能剛剛中斷，請重新掃描後再試。", StatusLevel.WARNING),
                busy = false,
            )
            return
        }

        val original = snapshot.current
        publish(
            RouteStatus(
                "步驟 1 / 3",
                "先將本 App 音訊閘門降到 0%，不更動手機系統音量。",
                StatusLevel.PROGRESS,
            ),
            busy = true,
        )

        worker.execute {
            val track = ensureRouteTrack()
            val result = switchOutput(
                original, target, gatePercent ?: 0, snapshot.targetPercent,
                writeVolume = { writeGate(track, it) },
                route = { destination ->
                    if (destination == target) {
                        Thread.sleep(40)
                        publish(RouteStatus("步驟 2 / 3", "切換至「${target.name}」…", StatusLevel.PROGRESS), true)
                    }
                    applyRoute(destination) && waitUntilRouted(destination)
                },
                confirmed = ::isRoutedTo,
                beforeGain = {
                    publish(RouteStatus("步驟 3 / 3", "設定本 App 音量至 ${snapshot.targetPercent}%。",
                        StatusLevel.PROGRESS), true)
                },
            )
            val status = when (result) {
                SwitchResult.COMPLETED -> RouteStatus("切換完成", "本 App 音量 ${snapshot.targetPercent}%", StatusLevel.SUCCESS)
                SwitchResult.STOPPED -> RouteStatus("已停止切換", "無法將本 App 音量降至 0%。", StatusLevel.ERROR)
                SwitchResult.RESTORED -> RouteStatus("切換未完成", "已恢復原本輸出與音量。", StatusLevel.ERROR)
                SwitchResult.UNCONFIRMED -> RouteStatus("切換未完成", "無法確認輸出或音量，請檢查系統設定。", StatusLevel.ERROR)
            }
            publish(status, false)
        }
    }

    /** Save a device as one of the four app-local default roles. */
    fun setDefault(slot: DefaultRouteSlot, routeId: String) {
        if (busy) return
        val snapshot = buildSnapshot(lastStatus, busy)
        val route = snapshot.routes.firstOrNull { it.id == routeId }
        if (route == null || route.kind != slot.acceptedKind) {
            publish(
                RouteStatus(
                    "無法設定預設裝置",
                    "「${slot.title}」只能指定${slot.acceptedKind.displayName}。",
                    StatusLevel.WARNING,
                ),
                busy = busy,
            )
            return
        }

        preferences.edit()
            .putString(defaultIdKey(slot), route.id)
            .putString(defaultNameKey(slot), route.name)
            .apply()
        publish(
            RouteStatus(
                "已設定${slot.title}",
                route.name,
                StatusLevel.SUCCESS,
            ),
            busy = busy,
        )
    }

    fun clearDefault(slot: DefaultRouteSlot) {
        if (busy) return
        preferences.edit()
            .remove(defaultIdKey(slot))
            .remove(defaultNameKey(slot))
            .apply()
        publish(
            RouteStatus("已清除${slot.title}", "下次切換會使用其他可用裝置。", StatusLevel.INFO),
            busy = busy,
        )
    }

    private fun applyRoute(target: AudioRoute): Boolean {
        if (!started.get() || !visible) return false
        val device = synchronized(lock) { routeDevices[target.id] } ?: return false
        if (!runCatching { routeTrack?.setPreferredDevice(device) == true }.getOrDefault(false)) {
            return false
        }
        // Communication routing is optional. It never proves where media is playing.
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching {
                if (communicationRouteActive) {
                    audioManager.clearCommunicationDevice()
                    communicationRouteActive = false
                }
                if (audioManager.availableCommunicationDevices.any { sameDevice(it, device) }) {
                    communicationRouteActive = audioManager.setCommunicationDevice(device)
                }
            }
        }
        return true
    }

    private fun waitUntilRouted(target: AudioRoute): Boolean {
        repeat(24) {
            if (!started.get() || !visible) return false
            if (isRoutedTo(target)) return true
            Thread.sleep(50)
        }
        return isRoutedTo(target)
    }

    private fun isRoutedTo(target: AudioRoute): Boolean {
        if (!visible) return false
        val expected = synchronized(lock) { routeDevices[target.id] } ?: return false
        val actual = runCatching { routeTrack?.routedDevice }.getOrNull() ?: return false
        return sameDevice(expected, actual)
    }

    private fun createTrack(samples: ShortArray): AudioTrack? {
        val format = AudioFormat.Builder()
            .setSampleRate(PreviewTone.rate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(format)
            .setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        val ready = runCatching {
            track.write(samples, 0, samples.size) == samples.size && track.setVolume(0f) == AudioTrack.SUCCESS
        }.getOrDefault(false)
        if (!ready) track.release()
        return track.takeIf { ready }
    }

    // All track creation, playback and release are serialized by the worker.
    private fun ensureRouteTrack(): AudioTrack? {
        routeTrack?.let { return it }
        val track = runCatching { createTrack(ShortArray(PreviewTone.rate)) }.getOrNull() ?: return null
        try {
            check(track.setLoopPoints(0, PreviewTone.rate, -1) == AudioTrack.SUCCESS)
            track.addOnRoutingChangedListener(routingListener, mainHandler)
            gatePercent = 0
            routeTrack = track
            return track
        } catch (_: RuntimeException) {
            track.release()
            return null
        }
    }

    private fun releaseCommunicationRoute() {
        if (Build.VERSION.SDK_INT >= 31 && communicationRouteActive) {
            runCatching { audioManager.clearCommunicationDevice() }
            communicationRouteActive = false
        }
    }

    private fun releaseRouteTrack() {
        routeTrack?.removeOnRoutingChangedListener(routingListener)
        routeTrack?.release()
        routeTrack = null
        gatePercent = null
        releaseCommunicationRoute()
    }

    private fun buildSnapshot(status: RouteStatus, isBusy: Boolean): RouteSnapshot {
        val devices = try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        } catch (_: Exception) {
            emptyList()
        }

        val deviceMap = LinkedHashMap<String, AudioDeviceInfo>()
        val routeMap = LinkedHashMap<String, AudioRoute>()
        devices.forEach { device ->
            if (!AudioRouteClassifier.isPlaybackOutput(device.type)) return@forEach
            val route = routeFromDevice(device)
            if (!routeMap.containsKey(route.id)) {
                routeMap[route.id] = route
                deviceMap[route.id] = device
            }
        }

        synchronized(lock) {
            routeDevices = deviceMap
        }

        val defaults = DefaultRouteSlot.entries.map { slot ->
            val savedName = preferences.getString(defaultNameKey(slot), null)
            val savedId = preferences.getString(defaultIdKey(slot), null)
            slot.resolve(routeMap.values, savedId, savedName)
        }

        val routedDevice = try {
            routeTrack?.routedDevice
        } catch (_: Exception) {
            null
        }
        val currentBase = routedDevice?.let { device -> routeMap[routeId(device)] }
        val current = currentBase?.copy(isCurrent = true)
        val routes = routeMap.values
            .map { route -> route.copy(isCurrent = route.id == current?.id) }
            .sortedWith(compareBy<AudioRoute> { if (it.kind == RouteKind.SPEAKER) -1 else 0 }
                .thenBy { AudioRouteClassifier.sortPriority(it.kind) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })

        return RouteSnapshot(
            current = current,
            routes = routes,
            defaults = defaults,
            isBusy = isBusy,
            status = status,
            gatePercent = gatePercent,
            targetPercent = preferences.getInt("target", 50),
            bluetoothSpeaker = preferences.getBoolean("btSpeaker", false),
            bluetoothHeadphones = preferences.getBoolean("btHeadphones", false),
        )
    }

    private fun bluetoothAddress(device: AudioDeviceInfo): String? {
        if (Build.VERSION.SDK_INT < 28) return null
        return runCatching { device.address }.getOrNull()?.takeUnless {
            it.isBlank() || it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00"
        }
    }

    private fun kindKey(device: AudioDeviceInfo): String =
        "kind." + (bluetoothAddress(device) ?: safeProductName(device).trim().ifBlank { routeId(device) })

    private fun routeFromDevice(device: AudioDeviceInfo): AudioRoute {
        val detected = AudioRouteClassifier.classify(device.type, safeProductName(device))
        val kind = if (detected == RouteKind.BLUETOOTH_HEADPHONES || detected == RouteKind.BLUETOOTH_SPEAKER) {
            when (preferences.getString(kindKey(device), null)) {
                RouteKind.BLUETOOTH_SPEAKER.name -> RouteKind.BLUETOOTH_SPEAKER
                RouteKind.BLUETOOTH_HEADPHONES.name -> RouteKind.BLUETOOTH_HEADPHONES
                else -> detected
            }
        } else detected
        val fallbackName = when (kind) {
            RouteKind.SPEAKER -> "手機喇叭"
            RouteKind.WIRED_HEADPHONES -> "有線耳機"
            RouteKind.BLUETOOTH_SPEAKER -> "藍牙喇叭"
            RouteKind.BLUETOOTH_HEADPHONES -> "藍牙耳機"
            RouteKind.OTHER -> "其他音訊輸出"
        }
        val productName = safeProductName(device).trim()
        return AudioRoute(
            id = routeId(device),
            name = productName.ifBlank { fallbackName },
            kind = kind,
            deviceType = device.type,
        )
    }

    private fun safeProductName(device: AudioDeviceInfo): String {
        return try {
            device.productName?.toString().orEmpty()
        } catch (_: SecurityException) {
            ""
        }
    }

    private fun routeId(device: AudioDeviceInfo): String {
        when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> return BUILTIN_SPEAKER_ID
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER ->
                bluetoothAddress(device)?.let { return "bt:$it:${device.type}" }
            else -> Unit
        }
        return "device:${device.id}:${device.type}"
    }

    private fun sameDevice(first: AudioDeviceInfo, second: AudioDeviceInfo): Boolean {
        return first.id == second.id && first.type == second.type
    }

    private fun publish(status: RouteStatus, busy: Boolean) {
        lastStatus = status
        this.busy = busy
        val snapshot = buildSnapshot(status, busy)
        mainHandler.post {
            if (visible && (busy || lastStatus == status)) {
                lastOutput = snapshot.current?.id
                listener?.onSnapshot(snapshot)
            }
        }
    }

    companion object {
        private const val PREFERENCES_NAME = "audio_route_preferences"
        private const val BUILTIN_SPEAKER_ID = "builtin-speaker"

        private fun defaultIdKey(slot: DefaultRouteSlot): String =
            "default_route_${slot.name.lowercase()}_id"

        private fun defaultNameKey(slot: DefaultRouteSlot): String =
            "default_route_${slot.name.lowercase()}_name"
    }
}
