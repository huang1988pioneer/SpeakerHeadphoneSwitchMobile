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
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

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
    @Volatile private var lastStatus = RouteStatus("就緒", "點選裝置切換輸出，或使用星號指定預設裝置。")
    private var preferredRouteId: String? = null
    private var routeDevices: Map<String, AudioDeviceInfo> = emptyMap()
    private var routeTrack: AudioTrack? = null
    private var previousAudioMode: Int? = null
    private var communicationRouteActive = false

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
        refresh()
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
        worker.shutdownNow()
        releaseRouteTrack()
        listener = null
    }

    fun refresh() {
        if (!started.get()) return
        val snapshot = buildSnapshot(lastStatus, busy)
        mainHandler.post { listener?.onSnapshot(snapshot) }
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

    fun alignVolume() {
        if (busy) return
        val target = preferences.getInt("target", 50)
        busy = true
        publish(RouteStatus("正在對齊音量", "本 App 目標音量 $target%", StatusLevel.PROGRESS), true)
        worker.execute {
            val ok = writeGate(ensureRouteTrack(), target)
            busy = false
            publish(if (ok) RouteStatus("音量已對齊", "本 App 音量已設為 $target%。", StatusLevel.SUCCESS)
                else RouteStatus("音量設定失敗", "請重新掃描後再試。", StatusLevel.ERROR), false)
        }
    }

    fun toggle() {
        if (busy) return
        val snapshot = buildSnapshot(lastStatus, busy)
        val target = snapshot.toggleTarget
        if (target == null) {
            publish(
                RouteStatus(
                    "沒有可切換的外接裝置",
                    "請先插入有線耳機，或連接藍牙喇叭／藍牙耳機，再重新掃描。",
                    StatusLevel.WARNING,
                ),
                busy = false,
            )
            return
        }
        select(target.id)
    }

    fun select(routeId: String) {
        if (busy) return
        val snapshot = buildSnapshot(lastStatus, busy)
        val target = snapshot.routes.firstOrNull { it.id == routeId && it.isSelectable }
        if (target == null) {
            publish(
                RouteStatus("路由已不存在", "裝置可能剛剛中斷，請重新掃描後再試。", StatusLevel.WARNING),
                busy = false,
            )
            return
        }

        val original = snapshot.current
        busy = true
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
            val previous = gatePercent ?: 0
            if (!writeGate(track, 0)) {
                busy = false
                publish(RouteStatus("切換已停止", "無法將本 App 音量降至 0%。", StatusLevel.ERROR), false)
                return@execute
            }
            Thread.sleep(40)

            publish(
                RouteStatus(
                    "步驟 2 / 3",
                    "正在切換至「${target.name}」…",
                    StatusLevel.PROGRESS,
                ),
                busy = true,
            )

            val applied = applyRoute(target)
            val verified = applied && waitUntilRouted(target)
            if (verified) {
                publish(RouteStatus("步驟 3 / 3", "正在設定本 App 音量至 ${snapshot.targetPercent}%。",
                    StatusLevel.PROGRESS), true)
            }
            if (!verified || !writeGate(track, snapshot.targetPercent) || !isRoutedTo(target)) {
                val muted = writeGate(track, 0)
                val restored = muted && original != null && applyRoute(original) && waitUntilRouted(original)
                val message = if (restored && writeGate(track, previous)) "已恢復原本輸出與音量。"
                    else "無法確認復原結果，請檢查音訊設定。"
                busy = false
                publish(RouteStatus("切換未完成", "無法套用「${target.name}」或目標音量。$message",
                    StatusLevel.ERROR), false)
                return@execute
            }
            busy = false
            publish(
                RouteStatus(
                    "切換完成",
                    "目前已使用「${target.name}」。只影響本 App，不會改變其他 App 的輸出。",
                    StatusLevel.SUCCESS,
                ),
                busy = false,
            )
        }
    }

    /** Save a device as one of the four app-local default roles. */
    fun setDefault(slot: DefaultRouteSlot, routeId: String) {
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
                "「${route.name}」現在是本 App 的${slot.title}。不會改變其他 App 或手機系統的預設輸出。",
                StatusLevel.SUCCESS,
            ),
            busy = busy,
        )
    }

    fun clearDefault(slot: DefaultRouteSlot) {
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
        val targetDevice = synchronized(lock) { routeDevices[target.id] }
            ?: findDeviceForRoute(target)
        var applied = false
        val track = ensureRouteTrack()

        if (targetDevice != null) {
            try {
                applied = track?.setPreferredDevice(targetDevice) == true
            } catch (_: Exception) {
                applied = false
            }
        }

        if (Build.VERSION.SDK_INT >= 31 && targetDevice != null) {
            try {
                if (audioManager.mode == AudioManager.MODE_NORMAL) {
                    previousAudioMode = AudioManager.MODE_NORMAL
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                }
                if (audioManager.setCommunicationDevice(targetDevice)) {
                    communicationRouteActive = true
                    applied = true
                }
            } catch (_: SecurityException) {
                // MODIFY_AUDIO_SETTINGS or a device profile may reject this path.
            } catch (_: IllegalArgumentException) {
                // A2DP-only devices are not valid communication devices.
            }
        }

        if (!applied) {
            try {
                @Suppress("DEPRECATION")
                if (target.kind == RouteKind.SPEAKER) {
                    audioManager.isSpeakerphoneOn = true
                } else {
                    audioManager.isSpeakerphoneOn = false
                }
                // On pre-31 devices an external route is selected by the system once
                // speakerphone is disabled; verification below is still mandatory.
                applied = target.kind == RouteKind.SPEAKER || targetDevice != null
            } catch (_: SecurityException) {
                applied = false
            }
        }

        if (applied) {
            preferredRouteId = target.id
        }
        return applied
    }

    private fun waitUntilRouted(target: AudioRoute): Boolean {
        repeat(8) {
            if (isRoutedTo(target)) return true
            Thread.sleep(50)
        }
        return isRoutedTo(target)
    }

    private fun isRoutedTo(target: AudioRoute): Boolean {
        val expected = synchronized(lock) { routeDevices[target.id] }
        val routed = try {
            routeTrack?.routedDevice
        } catch (_: Exception) {
            null
        }
        if (routed != null) return expected != null && sameDevice(expected, routed)

        if (Build.VERSION.SDK_INT >= 31 && expected != null) {
            try {
                val communication = audioManager.communicationDevice
                if (communication != null && sameDevice(expected, communication)) return true
            } catch (_: Exception) {
                // Fall through to the legacy speaker check.
            }
        }

        if (target.kind == RouteKind.SPEAKER) {
            @Suppress("DEPRECATION")
            return audioManager.isSpeakerphoneOn ||
                (routed?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        }
        return false
    }

    private fun ensureRouteTrack(): AudioTrack? {
        synchronized(lock) {
            routeTrack?.let { return it }
            return try {
                val sampleRate = 44_100
                val channelMask = AudioFormat.CHANNEL_OUT_MONO
                val encoding = AudioFormat.ENCODING_PCM_16BIT
                val minimum = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
                val bufferBytes = max(minimum, sampleRate * 2)
                val format = AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .setEncoding(encoding)
                    .build()
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                val silence = ShortArray(sampleRate)
                if (track.write(silence, 0, silence.size) < 0) {
                    track.release()
                    return null
                }
                track.setLoopPoints(0, silence.size, -1)
                if (!writeGate(track, 0)) {
                    track.release()
                    return null
                }
                track.play()
                routeTrack = track
                track
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun releaseRouteTrack() {
        synchronized(lock) {
            try {
                routeTrack?.stop()
            } catch (_: Exception) {
                // Track may already be stopped by the audio server.
            }
            routeTrack?.release()
            routeTrack = null
            if (Build.VERSION.SDK_INT >= 31 && communicationRouteActive) {
                try {
                    audioManager.clearCommunicationDevice()
                } catch (_: Exception) {
                    // The OS clears it when the process exits.
                }
                communicationRouteActive = false
            }
            previousAudioMode?.let {
                try {
                    audioManager.mode = it
                } catch (_: Exception) {
                    // Restoring the mode is best effort.
                }
            }
            previousAudioMode = null
        }
    }

    private fun findDeviceForRoute(route: AudioRoute): AudioDeviceInfo? {
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { device ->
            routeId(device) == route.id ||
                (route.kind == RouteKind.SPEAKER && device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        }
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
            val route = routeFromDevice(device)
            if (!routeMap.containsKey(route.id)) {
                routeMap[route.id] = route
                deviceMap[route.id] = device
            }
        }

        // The built-in speaker can be absent from getDevices while an audio
        // focus transition is in progress; keep it visible as a safe target.
        if (routeMap.none { it.value.kind == RouteKind.SPEAKER }) {
            routeMap[BUILTIN_SPEAKER_ID] = AudioRoute(
                id = BUILTIN_SPEAKER_ID,
                name = "手機喇叭",
                kind = RouteKind.SPEAKER,
                deviceType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            )
        }

        synchronized(lock) {
            routeDevices = deviceMap
        }

        val defaults = DefaultRouteSlot.entries.map { slot ->
            val savedName = preferences.getString(defaultNameKey(slot), null)
            val savedId = preferences.getString(defaultIdKey(slot), null)
            val resolved = routeMap.values.firstOrNull { route ->
                route.kind == slot.acceptedKind &&
                    (route.id == savedId || (savedName != null && route.name.equals(savedName, ignoreCase = true)))
            }
            DefaultRoute(slot = slot, route = resolved, savedName = savedName)
        }

        val routedDevice = try {
            routeTrack?.routedDevice
        } catch (_: Exception) {
            null
        }
        val communicationDevice = if (Build.VERSION.SDK_INT >= 31) {
            try {
                audioManager.communicationDevice
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        val activeDevice = routedDevice ?: communicationDevice
        var currentId = activeDevice?.let { routeId(it) } ?: preferredRouteId
        if (currentId == null) {
            @Suppress("DEPRECATION")
            if (audioManager.isSpeakerphoneOn) currentId = routeMap.values.firstOrNull {
                it.kind == RouteKind.SPEAKER
            }?.id
        }
        if (currentId == null && routeMap.size == 1) currentId = routeMap.keys.first()

        val currentBase = routeMap[currentId]
            ?: routeMap.values.firstOrNull { it.kind == RouteKind.SPEAKER }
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

    private fun kindKey(device: AudioDeviceInfo): String {
        val address = if (Build.VERSION.SDK_INT >= 28) {
            runCatching { device.address }.getOrNull()
        } else null
        return "kind." + (address?.takeIf { it.isNotBlank() }
            ?: safeProductName(device).trim().ifBlank { routeId(device) })
    }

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
        return if (device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
            BUILTIN_SPEAKER_ID
        } else {
            "device:${device.id}:${device.type}"
        }
    }

    private fun sameDevice(first: AudioDeviceInfo, second: AudioDeviceInfo): Boolean {
        return first.id == second.id && first.type == second.type
    }

    private fun publish(status: RouteStatus, busy: Boolean) {
        lastStatus = status
        val snapshot = buildSnapshot(status, busy)
        mainHandler.post { listener?.onSnapshot(snapshot) }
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
