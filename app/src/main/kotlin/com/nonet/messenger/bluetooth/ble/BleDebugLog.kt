package com.nonet.messenger.bluetooth.ble

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BleDebugLog {
    private var logFile: File? = null
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun init(context: Context) {
        logFile = File(context.filesDir, "ble_debug.log")
    }

    @Synchronized
    fun log(tag: String, msg: String) {
        Log.i(tag, msg)
        val file = logFile ?: return
        runCatching {
            if (file.exists() && file.length() > 64_000) {
                file.writeText("")
            }
            file.appendText("${fmt.format(Date())} [$tag] $msg\n")
        }
    }
}
