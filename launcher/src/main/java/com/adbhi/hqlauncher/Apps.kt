package com.adbhi.hqlauncher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

/** An installed app, with its own banner (TV apps) or icon, straight from the TV. */
data class TvApp(
    val pkg: String,
    val label: String,
    val banner: ImageBitmap?,
    val icon: ImageBitmap?,
)

object Apps {
    fun load(ctx: Context): List<TvApp> {
        val pm = ctx.packageManager
        val found = LinkedHashMap<String, TvApp>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val query = Intent(Intent.ACTION_MAIN).addCategory(cat)
            val list = try { pm.queryIntentActivities(query, 0) } catch (e: Throwable) { emptyList() }
            for (ri in list) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName
                if (pkg == ctx.packageName || found.containsKey(pkg)) continue
                val banner = try { ai.loadBanner(pm) ?: ai.applicationInfo.loadBanner(pm) } catch (e: Throwable) { null }
                val icon = try { ai.loadIcon(pm) } catch (e: Throwable) { null }
                found[pkg] = TvApp(
                    pkg = pkg,
                    label = ri.loadLabel(pm)?.toString() ?: pkg,
                    banner = banner?.let { render(it, 320, 180) },
                    icon = icon?.let { render(it, 192, 192) },
                )
            }
        }
        return found.values.sortedBy { it.label.lowercase() }
    }

    private fun render(d: Drawable, w: Int, h: Int): ImageBitmap? = try {
        d.toBitmap(w, h).asImageBitmap()
    } catch (e: Throwable) { null }

    fun launch(ctx: Context, pkg: String): Boolean {
        val pm = ctx.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); true } catch (e: Throwable) { false }
    }

    fun startIntent(ctx: Context, vararg intents: Intent): Boolean {
        for (i in intents) {
            try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true
            } catch (e: Throwable) { }
        }
        return false
    }
}

class HqApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        WebControl.start(this)
        if (Store.kidsActive) KidsGuard.start(this)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // HqApp.onCreate has already run: Store ready, phone page and kids guard started.
        if (Build.VERSION.SDK_INT >= 26) Store.init(context.applicationContext)
    }
}
