package com.example.clonerx

import android.app.Application
import java.io.File

class ClonerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Crash hone par stack trace file mein save karo, taaki agli baar app kholne par dikh sake
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                File(filesDir, "last_crash.txt").writeText(android.util.Log.getStackTraceString(e))
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
        Hook.install()
    }
}
