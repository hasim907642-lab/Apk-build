package com.example.clonerx

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import dalvik.system.DexClassLoader
import java.io.File

class Guest(
    val pkg: String,
    val info: android.content.pm.PackageInfo,
    val loader: DexClassLoader,
    val resources: Resources,
    val launcherClass: String?
) {
    fun themeFor(cls: String?): Int {
        val t = info.activities?.firstOrNull { it.name == cls }?.theme ?: 0
        return if (t != 0) t else info.applicationInfo.theme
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
