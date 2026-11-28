package com.example.clonerx

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Resources
import android.os.Bundle
import android.os.PersistableBundle
import org.lsposed.hiddenapibypass.HiddenApiBypass

const val EXTRA_PKG = "clonerx.pkg"
const val EXTRA_CLS = "clonerx.cls"

object Hook {
    /** UI par dikhane ke liye: hook chala ya nahi. */
    var status = "not installed"
    /** Reflection ya guest Application mein jo cheez fail hui, uska record. */
    var warnings = ""

    fun install() {
        status = try {
            HiddenApiBypass.addHiddenApiExemptions("L")
            val atClass = Class.forName("android.app.ActivityThread")
            val at = atClass.getMethod("currentActivityThread").invoke(null)
            val f = atClass.getDeclaredField("mInstrumentation").apply { isAccessible = true }
            f.set(at, GuestInstrumentation(f.get(at) as Instrumentation))
            "✓ installed"
        } catch (e: Throwable) {
            "✗ ${e.javaClass.simpleName}: ${e.message}"
        }
    }
}

/** Guest ko apna Resources/ClassLoader/Application/paths dene wala context. */
class GuestContext(
    base: Context,
    private val g: Guest,
    private val activityBase: Boolean
) : ContextWrapper(base) {
    var app: Context? = null

    override fun getResources(): Resources = g.resources
    override fun getAssets() = g.resources.assets
    override fun getClassLoader(): ClassLoader = g.loader
    override fun getApplicationContext(): Context = app ?: super.getApplicationContext()
    override fun getApplicationInfo(): ApplicationInfo = g.info.applicationInfo
    override fun getPackageCodePath(): String = g.apkPath
    override fun getPackageResourcePath(): String = g.apkPath
    override fun getPackageName(): String = g.pkg

    // Activity ke liye: host ki theme guest ki theme mein na ghule (resource ids alag hote hain)
    override fun getTheme(): Resources.Theme? = if (activityBase) null else super.getTheme()
}

class GuestInstrumentation(private val base: Instrumentation) : Instrumentation() {

    // Step 1: Stub ki jagah guest ki asli Activity banao
    override fun newActivity(cl: ClassLoader, className: String, intent: Intent): Activity {
        val pkg = intent.getStringExtra(EXTRA_PKG)
        val cls = intent.getStringExtra(EXTRA_CLS)
        if (pkg != null && cls != null) {
            val g = GuestManager.get(pkg)
            return g.loader.loadClass(cls).getDeclaredConstructor().newInstance() as Activity
        }
        return base.newActivity(cl, className, intent)
    }

    // Step 2: onCreate se pehle guest ke resources + theme + Application laga do
    override fun callActivityOnCreate(a: Activity, b: Bundle?) { prepare(a); super.callActivityOnCreate(a, b) }
    override fun callActivityOnCreate(a: Activity, b: Bundle?, c: PersistableBundle?) {
        prepare(a); super.callActivityOnCreate(a, b, c)
    }

    private fun reflectSet(c: Class<*>, name: String, target: Any, v: Any?) {
        try {
            c.getDeclaredField(name).apply { isAccessible = true }.set(target, v)
        } catch (e: Throwable) {
            Hook.warnings += "$name(${e.javaClass.simpleName}) "
        }
    }

    private fun prepare(a: Activity) {
        val pkg = a.intent.getStringExtra(EXTRA_PKG) ?: return
        val cls = a.intent.getStringExtra(EXTRA_CLS)
        val g = GuestManager.get(pkg)

        g.ensureApplication(a)
        if (g.application == null) {
            throw IllegalStateException("Guest Application nahi bana: " + Hook.warnings)
        }

        val ctx = GuestContext(a.baseContext, g, true)
        ctx.app = g.application
        reflectSet(ContextWrapper::class.java, "mBase", a, ctx)

        // ActivityThread ne onCreate se pehle setTheme() chala diya, isliye host ke Resources/Theme
        // cache ho chuke hain. Unhe guest ke Resources se badalna zaroori hai.
        val cw = android.view.ContextThemeWrapper::class.java
        reflectSet(cw, "mResources", a, g.resources)
        reflectSet(cw, "mTheme", a, null)
        reflectSet(cw, "mThemeResource", a, 0)
        g.application?.let { reflectSet(Activity::class.java, "mApplication", a, it) }

        a.setTheme(g.themeFor(cls))
    }
}
