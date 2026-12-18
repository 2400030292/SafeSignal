package com.projectconnect.emergency

import android.app.Application
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Replace with your Vercel deployment URL (e.g. https://project-connect.vercel.app) */
const val API_BASE_URL = "https://safesignal-eosin.vercel.app"

object Role {
    const val NONE = ""
    const val FACULTY = "faculty"
    const val STUDENT = "student"
}

data class SavedContact(val name: String, val phone: String)
data class SavedGroup(val name: String, val contacts: List<SavedContact>)

fun normalizePhone(raw: String): String {
    val d = raw.filter { it.isDigit() }
    return if (d.length > 10) d.takeLast(10) else d
}

class Prefs private constructor(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var role: String
        get() = sp.getString("role", Role.NONE) ?: Role.NONE
        set(v) = sp.edit().putString("role", v).apply()
    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) = sp.edit().putString("name", v).apply()
    var phone: String
        get() = sp.getString("phone", "") ?: ""
        set(v) = sp.edit().putString("phone", v).apply()
    var facultyCode: String
        get() = sp.getString("fcode", "") ?: ""
        set(v) = sp.edit().putString("fcode", v).apply()
    var registered: Boolean
        get() = sp.getBoolean("registered", false)
        set(v) = sp.edit().putBoolean("registered", v).apply()

    fun loadGroups(): List<SavedGroup> {
        val raw = sp.getString("groups_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val cArr = o.optJSONArray("contacts") ?: JSONArray()
                val contacts = (0 until cArr.length()).map { j ->
                    val c = cArr.getJSONObject(j)
                    SavedContact(c.optString("name"), c.optString("phone"))
                }
                SavedGroup(o.optString("name"), contacts)
            }
        } catch (_: Exception) { emptyList() }
    }

    fun saveGroups(groups: List<SavedGroup>) {
        val arr = JSONArray()
        groups.forEach { g ->
            val cArr = JSONArray()
            g.contacts.forEach { c ->
                cArr.put(JSONObject().put("name", c.name).put("phone", c.phone))
            }
            arr.put(JSONObject().put("name", g.name).put("contacts", cArr))
        }
        sp.edit().putString("groups_json", arr.toString()).apply()
    }

    companion object {
        @Volatile private var inst: Prefs? = null
        fun get(ctx: Context): Prefs = inst ?: synchronized(this) {
            inst ?: Prefs(ctx).also { inst = it }
        }
    }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Backend.init(this)
    }
}

/**
 * Thin wrapper over the Firebase Cloud Functions in /functions.
 * Set FORCE_DEMO = false when your friend deploys functions/index.js to Firebase.
 */
object Backend {
    private const val FORCE_DEMO = false
    var demo = false
        private set

    fun init(ctx: Context) {
        demo = FORCE_DEMO || FirebaseApp.getApps(ctx.applicationContext).isEmpty()
    }

    suspend fun token(): String =
        if (demo) "demo-token" else FirebaseMessaging.getInstance().token.await()

    suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?> {
        if (demo) return demoCall(name, data)
        return withContext(Dispatchers.IO) {
            val conn = (URL("$API_BASE_URL/api/$name").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
            }
            conn.outputStream.use { it.write(toJson(data).toString().toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            val json = if (body.isNotBlank()) JSONObject(body) else JSONObject()
            if (code !in 200..299) throw Exception(json.optString("error", "Server error $code"))
            fromJson(json)
        }
    }

    private fun toJson(map: Map<String, Any?>): JSONObject {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            when (v) {
                is List<*> -> obj.put(k, JSONArray(v))
                else -> obj.put(k, v)
            }
        }
        return obj
    }

    private fun fromJson(obj: JSONObject): Map<String, Any?> {
        val map = mutableMapOf<String, Any?>()
        obj.keys().forEach { k ->
            when (val v = obj.get(k)) {
                is JSONObject -> map[k] = fromJson(v)
                is JSONArray -> map[k] = (0 until v.length()).map { i ->
                    when (val item = v.get(i)) {
                        is JSONObject -> fromJson(item)
                        else -> item
                    }
                }
                JSONObject.NULL -> map[k] = null
                else -> map[k] = v
            }
        }
        return map
    }

    private val demoAlerts = mutableListOf<Map<String, Any?>>(
        mapOf("id" to "demo0", "message" to "Assignment 3 is due tomorrow 9 AM.\n\nLocation: Gandhi Nagar, Chennai",
            "group" to "CSE-A", "createdAt" to System.currentTimeMillis() - 86_400_000L,
            "total" to 42, "matched" to 40, "sent" to 40, "failed" to 0, "seenCount" to 35)
    )

    private suspend fun demoCall(name: String, data: Map<String, Any?>): Map<String, Any?> {
        delay(500)
        return when (name) {
            "verifyFaculty" -> mapOf("ok" to true)
            "sendAlertToPhones" -> {
                @Suppress("UNCHECKED_CAST")
                val phones = (data["phones"] as? List<String>) ?: emptyList()
                val id = "demo${demoAlerts.size}"
                demoAlerts.add(mapOf("id" to id, "message" to data["message"], "group" to data["groupName"],
                    "createdAt" to System.currentTimeMillis(), "total" to phones.size, "matched" to phones.size,
                    "sent" to phones.size, "failed" to 0, "seenCount" to 0))
                mapOf("alertId" to id, "total" to phones.size, "matched" to phones.size, "sent" to phones.size, "failed" to 0)
            }
            "listAlerts" -> mapOf("alerts" to demoAlerts.reversed())
            "getAlertStatus" -> {
                val a = demoAlerts.firstOrNull { it["id"] == data["alertId"] } ?: demoAlerts.first()
                mapOf("id" to a["id"], "message" to a["message"], "total" to a["total"], "matched" to a["matched"],
                    "sent" to a["sent"], "failed" to a["failed"],
                    "seen" to listOf("9876543210", "9876543211"), "unseen" to listOf("9876543212"))
            }
            else -> mapOf("ok" to true)
        }
    }

    fun Map<String, Any?>.int(key: String): Int = (this[key] as? Number)?.toInt() ?: 0
    fun Map<String, Any?>.str(key: String): String = this[key]?.toString() ?: ""
    @Suppress("UNCHECKED_CAST")
    fun Map<String, Any?>.list(key: String): List<Map<String, Any?>> =
        (this[key] as? List<Map<String, Any?>>) ?: emptyList()
    @Suppress("UNCHECKED_CAST")
    fun Map<String, Any?>.strings(key: String): List<String> =
        (this[key] as? List<Any?>)?.map { it.toString() } ?: emptyList()
}
