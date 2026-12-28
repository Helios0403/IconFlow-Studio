package studio.iconflow

import android.content.*
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.*
import androidx.core.graphics.createBitmap
import android.graphics.drawable.*
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.util.DisplayMetrics
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import java.text.Collator

interface IconSource {
    val changes: kotlinx.coroutines.flow.Flow<Unit>
    fun list():List<AppIcon>
    fun layers(app:AppIcon,n:Int):Layers
}

class Catalog(context: Context): IconSource {
    private val pm = context.packageManager
    private val launcher = context.getSystemService(LauncherApps::class.java)
    override val changes = callbackFlow {
        val callback = object : LauncherApps.Callback() {
            override fun onPackageAdded(p: String, u: UserHandle) { trySend(Unit) }
            override fun onPackageRemoved(p: String, u: UserHandle) { trySend(Unit) }
            override fun onPackageChanged(p: String, u: UserHandle) { trySend(Unit) }
            override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, replacing: Boolean) { trySend(Unit) }
            override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, replacing: Boolean) { trySend(Unit) }
        }
        launcher.registerCallback(callback)
        trySend(Unit)
        awaitClose { launcher.unregisterCallback(callback) }
    }

    @Suppress("DEPRECATION")
    override fun list(): List<AppIcon> {
        val labels = linkedMapOf<ComponentName,String>()
        runCatching { launcher.getActivityList(null, Process.myUserHandle()) }.getOrNull()?.forEach {
            labels[it.componentName] = it.label.toString()
        }
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0).forEach {
            val a = it.activityInfo
            labels[ComponentName(a.packageName, a.name)] = it.loadLabel(pm).toString()
        }
        val order = Collator.getInstance()
        return labels.mapNotNull { (c,label) ->
            runCatching {
                val info = pm.getPackageInfo(c.packageName, 0)
                val version = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
                AppIcon(c.flattenToString(),label,version,info.lastUpdateTime)
            }.getOrNull()
        }.sortedWith { a,b -> order.compare(a.label,b.label) }
    }

    @Suppress("DEPRECATION")
    override fun layers(app: AppIcon, n: Int): Layers {
        val c = requireNotNull(ComponentName.unflattenFromString(app.id))
        val icon = runCatching {
            val activity = pm.getActivityInfo(c, 0)
            pm.getResourcesForApplication(activity.applicationInfo!!).getDrawableForDensity(
                activity.iconResource, DisplayMetrics.DENSITY_XXXHIGH, null)
        }.getOrNull() ?: runCatching { pm.getActivityIcon(c) }.getOrElse { pm.getApplicationIcon(app.pkg) }
        val adaptive = icon as? AdaptiveIconDrawable
        val original = render(icon, n)
        val mono = if (Build.VERSION.SDK_INT >= 33) adaptive?.monochrome else null
        return Layers(original,adaptive?.foreground?.let { render(it,n,true) },
            adaptive?.background?.let { render(it,n,true) }, mono?.let { render(it,n,true) })
    }

    private fun render(d: Drawable, n: Int, layer: Boolean = false): Bitmap {
        val image = createBitmap(n,n)
        val originalBounds = d.copyBounds()
        val w = d.intrinsicWidth.coerceAtLeast(1)
        val h = d.intrinsicHeight.coerceAtLeast(1)
        val scale = n.toFloat()/maxOf(w,h)
        val dx = if (layer) -n/4 else (n-w*scale).toInt()/2
        val dy = if (layer) -n/4 else (n-h*scale).toInt()/2
        try {
            d.setBounds(dx,dy,n-dx,n-dy)
            d.draw(Canvas(image))
        } finally { d.bounds = originalBounds }
        return image
    }
}
