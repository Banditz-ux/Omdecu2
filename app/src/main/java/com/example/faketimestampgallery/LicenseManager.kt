package com.example.faketimestampgallery

import android.content.Context
import android.provider.Settings
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object LicenseManager {

    private const val PREFS_NAME = "fake_ts_license_prefs"
    private const val KEY_SAVED_LICENSE = "saved_license_key"
    private const val KEY_IS_VERIFIED = "is_verified"

    // Ganti dengan URL Web App Google Apps Script kamu
    private const val SCRIPT_URL = "https://script.google.com/macros/s/AKfycbxtRdg1-6OU2bmMu76dRzJnPG7XmMIF23sQf0euAZTFPtSofDC3Ni3o5rO6ZGnLbtFgDg/exec"

    private val executor = Executors.newSingleThreadExecutor()

    data class LicenseResult(
        val valid: Boolean,
        val message: String
    )

    fun getDeviceId(context: Context): String {
        return Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown_device"
    }

    fun getSavedLicenseKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SAVED_LICENSE, "") ?: ""
    }

    fun isLocallyVerified(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_IS_VERIFIED, false) && getSavedLicenseKey(context).isNotBlank()
    }

    fun checkLicense(
        context: Context,
        licenseKey: String,
        activateIfUnbound: Boolean,
        onComplete: (LicenseResult) -> Unit
    ) {
        val cleanKey = licenseKey.trim()
        val devId = getDeviceId(context)

        executor.execute {
            try {
                val url = URL(SCRIPT_URL)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }

                val payload = JSONObject().apply {
                    put("action", if (activateIfUnbound) "activate" else "verify")
                    put("license_key", cleanKey)
                    put("device_id", devId)
                }

                OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val code = conn.responseCode
                val responseText = if (code in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                }
                conn.disconnect()

                val json = JSONObject(responseText)
                val valid = json.optBoolean("valid", false)
                val message = json.optString("message", "Respon lisensi tidak valid")

                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                if (valid) {
                    prefs.edit()
                        .putString(KEY_SAVED_LICENSE, cleanKey)
                        .putBoolean(KEY_IS_VERIFIED, true)
                        .apply()
                } else {
                    prefs.edit()
                        .putBoolean(KEY_IS_VERIFIED, false)
                        .apply()
                }

                onComplete(LicenseResult(valid, message))
            } catch (e: Exception) {
                val fallback = isLocallyVerified(context) && getSavedLicenseKey(context) == cleanKey
                if (fallback) {
                    onComplete(LicenseResult(true, "Mode offline: lisensi lokal aktif"))
                } else {
                    onComplete(LicenseResult(false, "Gagal terhubung ke server: ${e.message}"))
                }
            }
        }
    }
}
