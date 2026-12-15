package com.aenua.lightsout.xr.bridge

import android.content.Context
import android.util.Log
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Thread-safe Kotlin Coroutine gateway to the embedded Python 3.12 core (`src.xr_bridge`).
 */
object PythonBridge {
    private const val TAG = "LightsOutPythonBridge"
    private val initLock = Any()

    @Volatile
    private var bridgeModule: PyObject? = null

    @Volatile
    private var runtimeInitialized = false

    fun ensureStarted(context: Context): PyObject {
        bridgeModule?.let { return it }
        synchronized(initLock) {
            bridgeModule?.let { return it }
            val appCtx = context.applicationContext
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(appCtx))
            }
            val py = Python.getInstance()
            val mod = py.getModule("src.xr_bridge")
            bridgeModule = mod

            if (!runtimeInitialized) {
                val dataDir = File(appCtx.filesDir, "lights_out_data").apply { mkdirs() }
                val payload = JSONObject().apply {
                    put("app_data_dir", dataDir.absolutePath)
                    put("seed_defaults", true)
                    put("enable_live_quotes", true)
                }
                val raw = mod.callAttr("call_json", "init_runtime", payload.toString()).toString()
                Log.i(TAG, "Python runtime initialized: $raw")
                runtimeInitialized = true
            }
            return mod
        }
    }

    suspend fun call(
        context: Context,
        action: String,
        payload: JSONObject = JSONObject(),
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val mod = ensureStarted(context)
            val rawJson = mod.callAttr("call_json", action, payload.toString()).toString()
            val root = JSONObject(rawJson)
            if (!root.optBoolean("ok", false)) {
                val errMsg = root.optString("error", "Python 内核调用异常 ($action)")
                throw IllegalStateException(errMsg)
            }
            root.optJSONObject("data") ?: JSONObject()
        }
    }
}
