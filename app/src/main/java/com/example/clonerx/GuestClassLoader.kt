package com.example.clonerx

import dalvik.system.DexClassLoader

/**
 * Child-first loader: pehle clone ki apni classes, phir host ki.
 * Isse host ki Google Play Services wali classes clone ki classes se na takraayen.
 */
class GuestClassLoader(dex: String, lib: String?, parent: ClassLoader) :
    DexClassLoader(dex, null, lib, parent) {

    private val system = listOf(
        "java.", "javax.", "android.", "dalvik.", "libcore.", "sun.",
        "com.android.", "org.json.", "org.w3c.", "org.xml.", "org.xmlpull."
    )

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        synchronized(getClassLoadingLock(name)) {
            findLoadedClass(name)?.let { return it }
            if (system.none { name.startsWith(it) }) {
                try {
                    return findClass(name)
                } catch (_: ClassNotFoundException) {
                }
            }
            return super.loadClass(name, resolve)
        }
    }
}
