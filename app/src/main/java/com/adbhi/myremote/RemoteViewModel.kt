package com.adbhi.myremote

import android.app.Application
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLException

data class FoundTv(val name: String, val host: String)
data class TvApp(val label: String, val pkg: String, val link: String)

enum class Screen { Setup, Remote }
enum class Tab { Remote, Kids }

val APPS = listOf(
    TvApp("YouTube", "com.google.android.youtube.tv", "https://www.youtube.com"),
    TvApp("YT Kids", "com.google.android.youtube.tvkids", "market://launch?id=com.google.android.youtube.tvkids"),
    TvApp("Netflix", "com.netflix.ninja", "https://www.netflix.com/title"),
    TvApp("Prime", "com.amazon.amazonvideo.livingroom", "https://app.primevideo.com"),
    TvApp("Hotstar", "in.startv.hotstar", "market://launch?id=in.startv.hotstar"),
    TvApp("Play Store", "com.android.vending", "market://launch?id=com.android.vending"),
)

class RemoteViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("remote", Context.MODE_PRIVATE)
    private val kidsPrefs = app.getSharedPreferences("kids", Context.MODE_PRIVATE)
    private val identity = Identity.load(app)
    private val ssl = identity.sslContext()

    // ---------- remote state ----------
    var screen by mutableStateOf(if (prefs.getString("host", null) != null) Screen.Remote else Screen.Setup)
    var tab by mutableStateOf(Tab.Remote)
    var tvName by mutableStateOf(prefs.getString("name", "My TV") ?: "My TV")
    /** The HQ Launcher page on the TV (theme and wallpaper), if a TV is paired. */
    val tvLookUrl: String? get() = prefs.getString("host", null)?.let { "http://$it:8765" }
    var status by mutableStateOf("Connecting…")
    var connected by mutableStateOf(false)
    var tvOn by mutableStateOf(true)
    var volume by mutableStateOf(-1)
    var volumeMax by mutableStateOf(100)
    var muted by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)

    // ---------- setup / pairing ----------
    val devices = mutableStateListOf<FoundTv>()
    var pairingTv by mutableStateOf<FoundTv?>(null)
    var pairBusy by mutableStateOf(false)
    var pinError by mutableStateOf<String?>(null)

    // ---------- kids mode ----------
    var kidsOn by mutableStateOf(kidsPrefs.getBoolean("on", false))
    var kidsPin by mutableStateOf(kidsPrefs.getString("pin", null))
    var limitMin by mutableStateOf(kidsPrefs.getInt("limit", 120))
    var bedtimeOn by mutableStateOf(kidsPrefs.getBoolean("bedOn", true))
    var bedtimeMin by mutableStateOf(kidsPrefs.getInt("bed", 20 * 60 + 30))
    var volCapOn by mutableStateOf(kidsPrefs.getBoolean("capOn", true))
    var volCap by mutableStateOf(kidsPrefs.getInt("cap", 25))
    val blocked = mutableStateListOf<String>().apply {
        addAll(kidsPrefs.getStringSet("blocked", setOf("com.netflix.ninja", "com.google.android.youtube.tv")) ?: emptySet())
    }
    var usedSec by mutableStateOf(0)
    var extraMin by mutableStateOf(0)
    var blockedToday by mutableStateOf(0)
    var lockReason by mutableStateOf<String?>(null)
    var kidsUnlocked by mutableStateOf(false)  // parent typed the PIN this session

    private var session: RemoteSession? = null
    private var sessionGen = 0
    private var pairing: Pairing? = null
    private var retries = 0
    private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var discovery: NsdManager.DiscoveryListener? = null
    private var multicast: WifiManager.MulticastLock? = null

    init {
        loadToday()
        if (screen == Screen.Remote) connect() else startDiscovery()
        viewModelScope.launch {
            while (true) {
                delay(15_000)
                kidsTick(15)
            }
        }
    }

    private fun main(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.Main) { block() }
    }

    // ================= connection =================
    fun connect() {
        val host = prefs.getString("host", null) ?: return
        session?.close()
        connected = false
        status = "Connecting…"
        val gen = ++sessionGen
        session = RemoteSession(ssl, host, viewModelScope, object : RemoteSession.Listener {
            override fun onReady(isOn: Boolean) { if (gen == sessionGen) handleReady(isOn) }
            override fun onClosed(error: Throwable?, wasReady: Boolean) { if (gen == sessionGen) handleClosed(error, wasReady) }
            override fun onVolume(level: Int, max: Int, muted: Boolean) { if (gen == sessionGen) handleVolume(level, max, muted) }
            override fun onCurrentApp(pkg: String) { if (gen == sessionGen) handleApp(pkg) }
        }).also { it.connect() }
    }

    private fun handleReady(isOn: Boolean) = main {
        connected = true
        retries = 0
        tvOn = isOn
        status = if (isOn) "Connected" else "TV is in standby"
        if (isOn) enforceLockOnPowerOn()
    }

    private fun handleClosed(error: Throwable?, wasReady: Boolean) = main {
        connected = false
        if (screen != Screen.Remote) return@main
        if (error is SSLException && !wasReady) {
            status = "This phone isn't paired yet"
            message = "Pair this phone with your TV again."
            forgetTv()
            return@main
        }
        if (retries < 6) {
            retries++
            status = "Reconnecting…"
            viewModelScope.launch {
                delay(2500)
                if (!connected && screen == Screen.Remote) connect()
            }
        } else {
            status = "Can't reach the TV · tap to retry"
        }
    }

    private fun handleVolume(level: Int, max: Int, muted: Boolean) = main {
        volume = level
        volumeMax = if (max > 0) max else 100
        this.muted = muted
        if (kidsOn && volCapOn && level > volCap) {
            session?.key(Keys.VOL_DOWN)
        }
    }

    private fun handleApp(pkg: String) = main {
        if (kidsOn && pkg in blocked) {
            session?.key(Keys.HOME)
            blockedToday++
            saveToday()
            val label = APPS.firstOrNull { it.pkg == pkg }?.label ?: "That app"
            message = "$label is blocked in Kids mode"
        }
    }

    fun key(code: Int) {
        if (code == Keys.POWER && kidsOn && lockReason != null && !tvOn) {
            message = "Kids mode: enter the parent PIN to add time"
            return
        }
        session?.key(code)
        if (!connected) tapRetry()
    }

    fun openApp(app: TvApp) {
        if (kidsOn && app.pkg in blocked) {
            message = "${app.label} is blocked in Kids mode"
            return
        }
        session?.openApp(app.link)
    }

    fun sendText(t: String) = session?.text(t)

    fun tapRetry() {
        if (!connected) {
            retries = 0
            connect()
        }
    }

    // ================= discovery + pairing =================
    fun startDiscovery() {
        stopDiscovery()
        try {
            val wifi = getApplication<Application>().applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicast = wifi.createMulticastLock("myremote").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) {}
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String, c: Int) {}
            override fun onStopDiscoveryFailed(t: String, c: Int) {}
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onServiceFound(s: NsdServiceInfo) { resolve(s, 0) }
        }
        discovery = l
        try {
            nsd.discoverServices("_androidtvremote2._tcp", NsdManager.PROTOCOL_DNS_SD, l)
        } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    private fun resolve(s: NsdServiceInfo, attempt: Int) {
        try {
            nsd.resolveService(s, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) {
                    if (attempt < 5) viewModelScope.launch { delay(400L * (attempt + 1)); resolve(s, attempt + 1) }
                }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host?.hostAddress ?: return
                    main { if (devices.none { it.host == host }) devices.add(FoundTv(info.serviceName, host)) }
                }
            })
        } catch (_: Exception) {}
    }

    fun stopDiscovery() {
        discovery?.let { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {} }
        discovery = null
        try { multicast?.release() } catch (_: Exception) {}
        multicast = null
    }

    fun addManual(ip: String) {
        val host = ip.trim()
        if (host.isEmpty()) return
        val tv = FoundTv("TV at $host", host)
        if (devices.none { it.host == host }) devices.add(tv)
        beginPair(tv)
    }

    fun beginPair(tv: FoundTv) {
        pairingTv = tv
        pinError = null
        pairBusy = true
        viewModelScope.launch {
            try {
                val p = Pairing(ssl, identity.cert)
                pairing = p
                p.start(tv.host, "My Remote (${Build.MODEL})")
            } catch (e: Exception) {
                pairingTv = null
                message = "Couldn't reach ${tv.name}. Is it on the same Wi-Fi?"
            } finally {
                pairBusy = false
            }
        }
    }

    fun submitPin(pin: String) {
        val tv = pairingTv ?: return
        pairBusy = true
        pinError = null
        viewModelScope.launch {
            try {
                pairing?.finish(pin)
                prefs.edit().putString("host", tv.host).putString("name", tv.name).apply()
                tvName = tv.name
                pairingTv = null
                stopDiscovery()
                screen = Screen.Remote
                retries = 0
                connect()
            } catch (e: WrongPinException) {
                pinError = "That code doesn't match. Check the TV and try again."
            } catch (e: Exception) {
                pinError = "Pairing stopped. Tap Cancel and try again."
            } finally {
                pairBusy = false
            }
        }
    }

    fun cancelPair() {
        pairing?.close()
        pairing = null
        pairingTv = null
    }

    fun forgetTv() {
        sessionGen++
        session?.close()
        session = null
        connected = false
        prefs.edit().remove("host").apply()
        devices.clear()
        screen = Screen.Setup
        startDiscovery()
    }

    // ================= kids mode =================
    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun loadToday() {
        if (kidsPrefs.getString("day", "") == today()) {
            usedSec = kidsPrefs.getInt("used", 0)
            extraMin = kidsPrefs.getInt("extra", 0)
            blockedToday = kidsPrefs.getInt("hits", 0)
        } else {
            usedSec = 0; extraMin = 0; blockedToday = 0
            lockReason = null
            saveToday()
        }
    }

    private fun saveToday() {
        kidsPrefs.edit().putString("day", today()).putInt("used", usedSec)
            .putInt("extra", extraMin).putInt("hits", blockedToday).apply()
    }

    private fun saveKids() {
        kidsPrefs.edit()
            .putBoolean("on", kidsOn).putString("pin", kidsPin).putInt("limit", limitMin)
            .putBoolean("bedOn", bedtimeOn).putInt("bed", bedtimeMin)
            .putBoolean("capOn", volCapOn).putInt("cap", volCap)
            .putStringSet("blocked", blocked.toSet())
            .apply()
    }

    private fun isBedtime(): Boolean {
        if (!bedtimeOn) return false
        val c = Calendar.getInstance()
        val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        return now >= bedtimeMin || now < 6 * 60
    }

    private fun kidsTick(seconds: Int) {
        if (kidsPrefs.getString("day", "") != today()) loadToday()
        if (!kidsOn || !connected || !tvOn) return
        usedSec += seconds
        saveToday()
        when {
            isBedtime() -> lockTv("It's bedtime")
            usedSec >= (limitMin + extraMin) * 60 -> lockTv("Today's TV time is used up")
        }
    }

    private fun lockTv(reason: String) {
        lockReason = reason
        if (tvOn) {
            session?.key(Keys.POWER)
            tvOn = false
        }
    }

    private fun enforceLockOnPowerOn() {
        if (!kidsOn) return
        if (isBedtime()) lockTv("It's bedtime")
        else if (usedSec >= (limitMin + extraMin) * 60) lockTv("Today's TV time is used up")
        else lockReason = null
    }

    fun checkPin(pin: String): Boolean = kidsPin != null && pin == kidsPin

    fun setPin(pin: String) {
        kidsPin = pin
        kidsUnlocked = true
        saveKids()
    }

    fun setKidsMode(on: Boolean) {
        kidsOn = on
        if (!on) lockReason = null
        saveKids()
        if (on) enforceLockOnPowerOn()
    }

    fun addTime(minutes: Int) {
        extraMin += minutes
        lockReason = null
        saveToday()
        if (!tvOn) {
            session?.key(Keys.POWER)
            tvOn = true
        }
    }

    fun changeLimit(delta: Int) { limitMin = (limitMin + delta).coerceIn(15, 600); saveKids() }
    fun changeBedtime(delta: Int) { bedtimeMin = ((bedtimeMin + delta) % 1440 + 1440) % 1440; saveKids() }
    fun toggleBedtime() { bedtimeOn = !bedtimeOn; saveKids() }
    fun changeCap(delta: Int) { volCap = (volCap + delta).coerceIn(5, 100); saveKids() }
    fun toggleCap() { volCapOn = !volCapOn; saveKids() }
    fun toggleBlocked(pkg: String) {
        if (pkg in blocked) blocked.remove(pkg) else blocked.add(pkg)
        saveKids()
    }

    override fun onCleared() {
        session?.close()
        stopDiscovery()
        super.onCleared()
    }
}
