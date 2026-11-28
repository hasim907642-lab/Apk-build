package com.example.clonerx

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.hardware.SensorManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore

class DeviceReport(val isReal: Boolean, val lines: List<String>) {
    fun summary() = (if (isReal) "✅ Real Android phone" else "⚠️ Emulator / unverified device") +
        "\n" + lines.joinToString("\n")
}

object DeviceCheck {

    fun run(ctx: Context): DeviceReport {
        val lines = ArrayList<String>()

        // 1) Emulator ke nishaan (Build info)
        val b = listOf(Build.FINGERPRINT, Build.MODEL, Build.HARDWARE, Build.PRODUCT,
            Build.MANUFACTURER, Build.BRAND, Build.DEVICE).joinToString("|").lowercase()
        val emuWords = listOf("generic", "emulator", "goldfish", "ranchu", "sdk_gphone",
            "android sdk built for", "genymotion", "vbox", "simulator")
        val emuHit = emuWords.firstOrNull { b.contains(it) }
        lines += "Build: ${Build.MANUFACTURER} ${Build.MODEL}" + if (emuHit != null) "  ✗ ($emuHit)" else "  ✓"

        // CPU info
        val soc = if (Build.VERSION.SDK_INT >= 31) " | SoC: ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else ""
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "?"
        val x86 = abi.startsWith("x86")   // aaj ke asli phones arm hote hain; x86 = PC/emulator
        lines += "CPU: ${Runtime.getRuntime().availableProcessors()} cores | $abi | ${Build.HARDWARE}$soc" +
            if (x86) "  ✗ (x86)" else "  ✓"

        // GPU info (OpenGL ES se asli renderer ka naam)
        val gpu = gpuInfo()
        val gpuWords = listOf("swiftshader", "llvmpipe", "emulator", "translator", "software", "virgl", "vmware")
        val gpuEmu = gpu == null || gpuWords.any { gpu.second.lowercase().contains(it) }
        lines += "GPU: " + (gpu?.let { "${it.first} / ${it.second}" } ?: "padh nahi paya") + if (gpuEmu) "  ✗" else "  ✓"

        // 2) Sensors (real phone mein accelerometer + gyroscope hote hain)
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val hasMotion = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null &&
            sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        lines += "Motion sensors: " + if (hasMotion) "✓" else "✗"

        // 3) SIM/telephony hardware
        val tele = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        lines += "Telephony: " + if (tele) "✓" else "✗ (WiFi-only tablet ho sakta hai)"

        // 4) Hardware-backed keystore (sabse mazboot local signal)
        val hw = hardwareBackedKey()
        lines += "Secure hardware (TEE/StrongBox): " + if (hw) "✓" else "✗"

        // 5) Google Play Store + GMS (Google Play Services)
        val vending = pkgVersion(ctx, "com.android.vending")
        lines += "Play Store: " + (vending?.let { "✓ v$it" } ?: "✗ nahi mila")
        val gms = pkgVersion(ctx, "com.google.android.gms")
        lines += "Google Play Services (GMS): " + (gms?.let { "✓ v$it" } ?: "✗ nahi mila")
        val installer = try {
            if (Build.VERSION.SDK_INT >= 30)
                ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
            else @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(ctx.packageName)
        } catch (e: Throwable) { null }
        lines += "Is app ka installer: ${installer ?: "sideload / unknown"}" +
            if (installer == "com.android.vending") "  ✓" else ""

        val real = emuHit == null && hasMotion && hw && !gpuEmu && !x86
        return DeviceReport(real, lines)
    }

    /** Package installed aur enabled ho to versionName, warna null. */
    private fun pkgVersion(ctx: Context, pkg: String): String? = try {
        val i = ctx.packageManager.getPackageInfo(pkg, 0)
        if (i.applicationInfo.enabled) (i.versionName ?: "?") else null
    } catch (e: Exception) { null }

    /** Offscreen EGL context banake GL_VENDOR / GL_RENDERER padhta hai. */
    private fun gpuInfo(): Pair<String, String>? = try {
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        EGL14.eglInitialize(d, ver, 0, ver, 1)
        val attr = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
        val cfgs = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(d, attr, 0, cfgs, 0, 1, IntArray(1), 0)
        val ctx = EGL14.eglCreateContext(d, cfgs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        val surf = EGL14.eglCreatePbufferSurface(d, cfgs[0],
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(d, surf, surf, ctx)
        val vendor = GLES20.glGetString(GLES20.GL_VENDOR)
        val renderer = GLES20.glGetString(GLES20.GL_RENDERER)
        EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(d, surf)
        EGL14.eglDestroyContext(d, ctx)
        EGL14.eglTerminate(d)
        if (vendor != null && renderer != null) vendor to renderer else null
    } catch (e: Throwable) { null }

    private fun hardwareBackedKey(): Boolean = try {
        val alias = "clonerx_probe"
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        kpg.initialize(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setAttestationChallenge(ByteArray(16) { it.toByte() })
                .build()
        )
        val pair = kpg.generateKeyPair()
        val info = KeyFactory.getInstance(pair.private.algorithm, "AndroidKeyStore")
            .getKeySpec(pair.private, KeyInfo::class.java)
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        info.isInsideSecureHardware
    } catch (e: Throwable) { false }
}
