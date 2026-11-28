package com.example.clonerx

import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import dalvik.system.DexClassLoader
import java.io.File

class Guest(
    val pkg: String,
    val info: PackageInfo,
    val loader: DexClassLoader,
    val resources: Resources,
    val launcherClass: String?
) {
    var application: Application? = null

    fun themeFor(cls: String?): Int {
        val t = info.activities?.firstOrNull { it.name == cls }?.theme ?: 0
        return if (t != 0) t else info.applicationInfo.theme
    }

    /** Clone ka apna Application object banata hai (apps aksar getApplication()/applicationContext use karte hain). */
    @Synchronized
    fun ensureApplication(host: Context): Application? {
        application?.let { return it }
        try {
            val ctx = GuestContext(host.applicationContext, resources, loader, false)
            val cls = info.applicationInfo.className ?: "android.app.Application"
            val app = loader.loadClass(cls).getDeclaredConstructor().newInstance() as Application
            Application::class.java.getDeclaredMethod("attach", Context::class.java)
                .apply { isAccessible = true }
                .invoke(app, ctx)
            ctx.app = app
            application = app
            app.onCreate()
        } catch (e: Throwable) {
            Hook.warnings += "guestApp(${e.javaClass.simpleName}: ${e.cause?.message ?: e.message}) "
        }
        return application
    }
}

object GuestManager {
    private val guests = HashMap<String, Guest>()

    fun get(pkg: String): Guest = guests[pkg] ?: error("Guest not installed: $pkg")

    /** Source app ki base.apk ko private folder mein copy karke load karta hai (clone banana). */
    fun install(ctx: Context, pkg: String): Guest {
        guests[pkg]?.let { return it }
        val pm = ctx.packageManager
        val src = pm.getApplicationInfo(pkg, 0).sourceDir

        val dir = File(ctx.filesDir, "guests/$pkg").apply { mkdirs() }
        val apk = File(dir, "base.apk")
        if (!apk.exists()) {
            File(src).copyTo(apk)
            apk.setReadOnly() // Android 14+: writable dex load nahi hota
        }

        val info = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_ACTIVITIES)
            ?: error("APK parse nahi hua")
        info.applicationInfo.sourceDir = apk.path
        info.applicationInfo.publicSourceDir = apk.path

        val res = pm.getResourcesForApplication(info.applicationInfo)
        val loader = DexClassLoader(apk.path, null, null, ctx.classLoader)
        val launcher = pm.getLaunchIntentForPackage(pkg)?.component?.className

        return Guest(pkg, info, loader, res, launcher).also { guests[pkg] = it }
    }
}
