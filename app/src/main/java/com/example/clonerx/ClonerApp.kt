package com.example.clonerx

import android.app.Application

class ClonerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Hook.install()
    }
}
