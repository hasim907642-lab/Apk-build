package com.example.clonerx

import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import dalvik.system.DexClassLoader
import java.io.File
import java.util.zip.ZipFile

class Guest(
    val pkg: String,
    val info: PackageInfo,
    val loader: DexClassLoader,
    val resources: Resources,
    val launcherClass: String?,
    val apkPath: String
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
            val ctx = GuestContext(host.applicationContext, this, false)
            val cls = info.applicationInfo.className ?: "android.app.Application"
            val app = loader.loadClass(cls).getDeclaredConstructor().newInstance() as Application
            Application::class.java.getDeclaredMethod("attach", Context::class.java)
                .apply { isAccessible = true }
                .invoke(app, ctx)
            ctx.app = app
            application = app
            app.onCreate()
        } catch (e: Throwable) {
            val c = if (e is java.lang.reflect.InvocationTargetException) (e.targetException ?: e) else e
            Hook.warnings += "guestApp(${c.javaClass.name}: ${c.message} at " +
                c.stackTrace.take(4).joinToString(" < ") + ") "
        }
        return application
    }
}

object GuestManager {
    private val guests = HashMap<String, Guest>()

    fun get(pkg: String): Guest = guests[pkg] ?: error("Guest not installed: $pkg")

    /** Source app ki base.apk + split APKs copy karta hai, native libs (.so) nikalta hai, phir load karta hai. */
    fun install(ctx: Context, pkg: String): Guest {
        guests[pkg]?.let { return it }
        val pm = ctx.packageManager
        val src = pm.getApplicationInfo(pkg, 0)

        val dir = File(ctx.filesDir, "guests/$pkg").apply { mkdirs() }
        val srcApks = listOf(src.sourceDir) + (src.splitSourceDirs?.toList() ?: emptyList())
        val apks = srcApks.mapIndexed { i, path ->
            File(dir, if (i == 0) "base.apk" else "split$i.apk").also {
                if (!it.exists()) {
                    File(path).copyTo(it)
                    it.setReadOnly() // Android 14+: writable dex load nahi hota
                }
            }
        }

        // Bade apps/games ki .so files aksar split APK (config.arm64_v8a) mein hoti hain
        val libDir = File(dir, "lib").apply { mkdirs() }
        extractLibs(apks, libDir)

        val base = apks[0]
        val info = pm.getPackageArchiveInfo(base.path, PackageManager.GET_ACTIVITIES)
            ?: error("APK parse nahi hua")
        val ai = info.applicationInfo
        ai.sourceDir = base.path
        ai.publicSourceDir = base.path
        val splits = apks.drop(1).map { it.path }.toTypedArray()
        if (splits.isNotEmpty()) {
            ai.splitSourceDirs = splits
            ai.splitPublicSourceDirs = splits
        }
        ai.nativeLibraryDir = libDir.path
        ai.dataDir = File(dir, "data").apply { mkdirs() }.path

        val res = pm.getResourcesForApplication(ai)
        val libPath = listOfNotNull(libDir.path, src.nativeLibraryDir).joinToString(File.pathSeparator)
        val loader = GuestClassLoader(base.path, libPath, ctx.classLoader)
        val launcher = pm.getLaunchIntentForPackage(pkg)?.component?.className

        return Guest(pkg, info, loader, res, launcher, base.path).also { guests[pkg] = it }
    }

    /** Phone ke pehle supported ABI (jaise arm64-v8a) ki saari lib ki .so files nikalta hai. */
    private fun extractLibs(apks: List<File>, out: File) {
        for (abi in Build.SUPPORTED_ABIS) {
            val prefix = "lib/$abi/"
            var found = false
            for (apk in apks) {
                ZipFile(apk).use { z ->
                    for (e in z.entries().toList()) {
                        if (e.isDirectory || !e.name.startsWith(prefix) || !e.name.endsWith(".so")) continue
                        found = true
                        val target = File(out, e.name.removePrefix(prefix))
                        if (target.exists() && target.length() == e.size) continue
                        z.getInputStream(e).use { input ->
                            target.outputStream().use { o -> input.copyTo(o) }
                        }
                        target.setReadOnly()
                    }
                }
            }
            if (found) return
        }
    }
}
