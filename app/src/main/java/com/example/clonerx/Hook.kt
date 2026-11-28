package com.example.clonerx

import android.app.Activity
import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Resources
import android.os.Bundle
import android.os.PersistableBundle
import org.lsposed.hiddenapibypass.HiddenApiBypass

const val EXTRA_PKG = "clonerx.pkg"
const val EXTRA_CLS = "clonerx.cls"

object Hook {
    /** UI par dikhane ke liye: hook chala ya nahi (Android 16 par debugging ke kaam aata hai). */
    var status = "not installed"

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

/** Guest ko apna Resources/ClassLoader dene wala context. */
class GuestContext(base: android.content.Context, private val res: Resources, private val cl: ClassLoader) :
    ContextWrapper(base) {
    override fun getResources() = res
    override fun getAssets() = res.assets
    override fun getClassLoader() = cl
    // Host app ki theme guest ke theme mein na ghule (resource ids alag hote hain)
    override fun getTheme(): Resources.Theme? = null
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

    // Step 2: onCreate se pehle guest ke resources + theme laga do
    override fun callActivityOnCreate(a: Activity, b: Bundle?) { prepare(a); super.callActivityOnCreate(a, b) }
    override fun callActivityOnCreate(a: Activity, b: Bundle?, c: PersistableBundle?) {
        prepare(a); super.callActivityOnCreate(a, b, c)
    }

    private fun prepare(a: Activity) {
        val pkg = a.intent.getStringExtra(EXTRA_PKG) ?: return
        val cls = a.intent.getStringExtra(EXTRA_CLS)
        val g = GuestManager.get(pkg)
        val f = ContextWrapper::class.java.getDeclaredField("mBase").apply { isAccessible = true }
        f.set(a, GuestContext(a.baseContext, g.resources, g.loader))
        // ActivityThread ne onCreate se pehle setTheme() chala diya, isliye host ke Resources/Theme
        // cache ho chuke hain. Unhe guest ke Resources se badalna zaroori hai.
        val cw = android.view.ContextThemeWrapper::class.java
        fun set(name: String, v: Any?) =
            cw.getDeclaredField(name).apply { isAccessible = true }.set(a, v)
        set("mResources", g.resources)
        set("mTheme", null)
        set("mThemeResource", 0)
        a.setTheme(g.themeFor(cls))
    }
}
