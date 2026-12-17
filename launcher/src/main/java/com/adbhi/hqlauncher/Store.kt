package com.adbhi.hqlauncher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalTime

/** One skin: the same layout, different colours. */
data class Skin(
    val id: String,
    val name: String,
    val bg: Color,
    val surface: Color,
    val line: Color,
    val accent: Color,
    val accent2: Color,
    val ink: Color,
    val muted: Color,
    val hud: Boolean = false,
)

val SKINS = listOf(
    Skin("neon", "Neon", Color(0xFF010307), Color(0xFF06111A), Color(0xFF0F3A50), Color(0xFF22D3FF), Color(0xFF7DF9FF), Color(0xFFE8FBFF), Color(0xFF8DB9CA), hud = true),
    Skin("midnight", "Midnight", Color(0xFF07080A), Color(0xFF12141A), Color(0xFF272B33), Color(0xFFF2B33D), Color(0xFF9AA4B5), Color(0xFFF1F2F4), Color(0xFFB4BAC4)),
    Skin("crimson", "Crimson", Color(0xFF090506), Color(0xFF170B0E), Color(0xFF33171C), Color(0xFFE3263A), Color(0xFFF1F2F4), Color(0xFFF4F1F1), Color(0xFFC4B5B7)),
    Skin("forge", "Forge", Color(0xFF0A0605), Color(0xFF1A0E0B), Color(0xFF3A1C15), Color(0xFFD9301F), Color(0xFFE9B949), Color(0xFFF6F1E8), Color(0xFFCDBFAE)),
)

fun skinById(id: String?): Skin = SKINS.firstOrNull { it.id == id } ?: SKINS[0]

/**
 * Everything the launcher remembers. Any change bumps [rev], so the screen redraws,
 * even when the change comes from the phone page (another thread).
 */
object Store {
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    val rev = mutableIntStateOf(0)

    private val DEFAULT_PINS = listOf(
        "com.google.android.youtube.tv",
        "com.netflix.ninja",
        "com.amazon.amazonvideo.livingroom",
        "in.startv.hotstar",
        "com.google.android.youtube.tvkids",
        "com.android.vending",
    )
    private val DEFAULT_KIDS = setOf("com.google.android.youtube.tvkids")

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("hq", Context.MODE_PRIVATE)
        dir = ctx.filesDir
    }

    private fun bump() { rev.intValue = rev.intValue + 1 }

    // ---- look ----
    var skinId: String
        get() = prefs.getString("skin", "neon") ?: "neon"
        set(v) { prefs.edit().putString("skin", v).apply(); bump() }
    val skin: Skin get() = skinById(skinId)

    fun wallFile(skinId: String, kids: Boolean): File = File(dir, "wall_${skinId}${if (kids) "_kids" else ""}.jpg")

    fun saveWallpaper(skinId: String, kids: Boolean, bytes: ByteArray): Boolean {
        val bmp = decodeScaled(bytes, 1920) ?: return false
        FileOutputStream(wallFile(skinId, kids)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bmp.recycle()
        bump()
        return true
    }

    fun clearWallpaper(skinId: String, kids: Boolean) {
        wallFile(skinId, kids).delete(); bump()
    }

    fun loadWallpaper(skinId: String, kids: Boolean): Bitmap? {
        val f = wallFile(skinId, kids)
        if (!f.exists()) return null
        return try { BitmapFactory.decodeFile(f.absolutePath) } catch (e: Throwable) { null }
    }

    private fun decodeScaled(bytes: ByteArray, maxW: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= maxW) sample *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        if (raw.width <= maxW) return raw
        val h = raw.height * maxW / raw.width
        val scaled = Bitmap.createScaledBitmap(raw, maxW, h, true)
        if (scaled != raw) raw.recycle()
        return scaled
    }

    // ---- home row ----
    var pinned: List<String>
        get() = prefs.getString("pins", null)?.split(',')?.filter { it.isNotBlank() } ?: DEFAULT_PINS
        set(v) { prefs.edit().putString("pins", v.joinToString(",")).apply(); bump() }

    fun togglePin(pkg: String): Boolean {
        val now = pinned.toMutableList()
        val added = if (pkg in now) { now.remove(pkg); false } else { now.add(pkg); true }
        pinned = now
        return added
    }

    // ---- kids mode ----
    var kidsActive: Boolean
        get() = prefs.getBoolean("kidsActive", false)
        set(v) { prefs.edit().putBoolean("kidsActive", v).apply(); bump() }

    var pin: String?
        get() = prefs.getString("pin", null)
        set(v) { prefs.edit().putString("pin", v).apply(); bump() }

    var kidsApps: Set<String>
        get() = prefs.getStringSet("kidsApps", null)?.toSet() ?: DEFAULT_KIDS
        set(v) { prefs.edit().putStringSet("kidsApps", v).apply(); bump() }

    fun toggleKidsApp(pkg: String) {
        val s = kidsApps.toMutableSet()
        if (!s.add(pkg)) s.remove(pkg)
        kidsApps = s
    }

    var limitMin: Int
        get() = prefs.getInt("limit", 120)
        set(v) { prefs.edit().putInt("limit", v.coerceIn(15, 600)).apply(); bump() }

    var bedOn: Boolean
        get() = prefs.getBoolean("bedOn", true)
        set(v) { prefs.edit().putBoolean("bedOn", v).apply(); bump() }

    /** Bedtime, minutes after midnight. Locked from then until 6 AM. */
    var bedMin: Int
        get() = prefs.getInt("bed", 20 * 60 + 30)
        set(v) { prefs.edit().putInt("bed", ((v % 1440) + 1440) % 1440).apply(); bump() }

    private fun rollDay() {
        val today = LocalDate.now().toString()
        if (prefs.getString("day", null) != today) {
            prefs.edit().putString("day", today).putInt("usedSec", 0).putInt("extra", 0).apply()
        }
    }

    val usedMin: Int get() { rollDay(); return prefs.getInt("usedSec", 0) / 60 }
    val extraMin: Int get() { rollDay(); return prefs.getInt("extra", 0) }
    val leftMin: Int get() = (limitMin + extraMin - usedMin).coerceAtLeast(0)

    fun addUsage(sec: Int) {
        rollDay()
        val before = leftMin
        prefs.edit().putInt("usedSec", prefs.getInt("usedSec", 0) + sec).apply()
        if (leftMin != before) bump()
    }

    fun addExtra(min: Int) {
        rollDay()
        prefs.edit().putInt("extra", extraMin + min).apply(); bump()
    }

    fun isBedtime(): Boolean {
        if (!bedOn) return false
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        val bed = bedMin
        val wake = 6 * 60
        return if (bed > wake) now >= bed || now < wake else now in bed until wake
    }

    /** True when the kids' TV time is over (only while kids mode is on). */
    fun isLocked(): Boolean = kidsActive && (leftMin <= 0 || isBedtime())
}

fun fmtMin(m: Int): String = if (m >= 60) "${m / 60} hr ${m % 60} min" else "$m min"

fun fmtClock(min: Int): String {
    val h = min / 60
    val mm = min % 60
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "%d:%02d %s".format(h12, mm, if (h < 12) "AM" else "PM")
}
