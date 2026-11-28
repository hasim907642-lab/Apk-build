package com.example.clonerx

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private lateinit var infoView: TextView
    private var reportText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != packageName }
            .sortedBy { it.second }

        val list = ListView(this)
        reportText = DeviceCheck.run(this).summary()

        infoView = TextView(this).apply { setTextIsSelectable(true) }
        val resultView = TextView(this).apply { setPadding(0, 16, 0, 0) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(infoView)
            addView(Button(this@MainActivity).apply {
                text = "Play Integrity check"
                setOnClickListener {
                    resultView.text = "Check ho raha hai..."
                    IntegrityCheck.run(this@MainActivity) { msg -> runOnUiThread { resultView.text = msg } }
                }
            })
            addView(resultView)
        }
        list.addHeaderView(header, null, false)
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1,
            apps.map { "${it.second}\n${it.first}" })
        list.setOnItemClickListener { _, _, i, _ ->
            val k = i - list.headerViewsCount
            if (k >= 0) clone(apps[k].first)
        }
        setContentView(list)
        title = "Clone karne ke liye app chuno"
    }

    override fun onResume() {
        super.onResume()
        refreshInfo()
    }

    private fun refreshInfo() {
        var t = reportText + "\nHook engine: " + Hook.status
        if (Hook.warnings.isNotEmpty()) t += "\nWarnings: " + Hook.warnings
        crashText()?.let { t += "\n\n" + it }
        infoView.text = t
    }

    /** Pichhla crash (agar hua ho) - Caused by lines ke saath. */
    private fun crashText(): String? {
        val f = File(filesDir, "last_crash.txt")
        if (!f.exists()) return null
        val lines = f.readText().lines()
        val shown = (lines.take(12) + lines.filter { it.startsWith("Caused by") }).joinToString("\n")
        val time = java.text.SimpleDateFormat("dd MMM HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date(f.lastModified()))
        return "Last crash ($time):\n$shown"
    }

    private fun clone(pkg: String) {
        try {
            val g = GuestManager.install(this, pkg)
            val cls = g.launcherClass ?: error("Launcher activity nahi mili")
            startActivity(Intent().apply {
                component = ComponentName(this@MainActivity, StubActivity::class.java)
                putExtra(EXTRA_PKG, pkg)
                putExtra(EXTRA_CLS, cls)
            })
        } catch (e: Throwable) {
            Toast.makeText(this, "Fail: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
