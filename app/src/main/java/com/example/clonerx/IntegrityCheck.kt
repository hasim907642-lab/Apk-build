package com.example.clonerx

import android.content.Context
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.IntegrityTokenRequest
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object IntegrityConfig {
    const val CLOUD_PROJECT_NUMBER = 0L            // TODO: Google Cloud "Project number"
    const val SERVER_URL = "https://YOUR-SERVER"   // TODO: https URL jahan server/verify_server.py chal raha ho
}

/**
 * Flow: server se nonce -> Play Integrity token -> token server ko -> server Google se decode karwata hai.
 * Verdict sirf server par bharosemand hota hai; app khud apna verdict verify nahi kar sakta.
 */
object IntegrityCheck {

    fun run(ctx: Context, done: (String) -> Unit) {
        if (IntegrityConfig.CLOUD_PROJECT_NUMBER == 0L || IntegrityConfig.SERVER_URL.contains("YOUR-SERVER")) {
            done("Pehle IntegrityConfig mein project number aur server URL bharo.")
            return
        }
        Thread {
            try {
                val nonce = http("GET", "/nonce", null).trim()
                val req = IntegrityTokenRequest.builder()
                    .setNonce(nonce)
                    .setCloudProjectNumber(IntegrityConfig.CLOUD_PROJECT_NUMBER)
                    .build()
                IntegrityManagerFactory.create(ctx).requestIntegrityToken(req)
                    .addOnSuccessListener { r ->
                        Thread {
                            done(try {
                                http("POST", "/verify",
                                    JSONObject().put("token", r.token()).put("nonce", nonce).toString())
                            } catch (e: Throwable) { "Server error: ${e.message}" })
                        }.start()
                    }
                    .addOnFailureListener { e -> done("Token nahi mila: ${e.message}") }
            } catch (e: Throwable) {
                done("Error: ${e.message}")
            }
        }.start()
    }

    private fun http(method: String, path: String, body: String?): String {
        val c = URL(IntegrityConfig.SERVER_URL + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val s = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        return s.bufferedReader().use { it.readText() }
    }
}
