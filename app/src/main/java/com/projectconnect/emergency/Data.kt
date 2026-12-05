package com.projectconnect.emergency

import android.app.Application
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await

/** Must match the region in functions/index.js */
const val REGION = "asia-south1"

object Role {
    const val NONE = ""
    const val FACULTY = "faculty"
    const val STUDENT = "student"
}

class Prefs private constructor(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var role: String
        get() = sp.getString("role", Role.NONE) ?: Role.NONE
        set(v) = sp.edit().putString("role", v).apply()
    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) = sp.edit().putString("name", v).apply()
    var group: String
        get() = sp.getString("group", "") ?: ""
        set(v) = sp.edit().putString("group", v).apply()
    var facultyCode: String
        get() = sp.getString("fcode", "") ?: ""
        set(v) = sp.edit().putString("fcode", v).apply()
    var registered: Boolean
        get() = sp.getBoolean("registered", false)
        set(v) = sp.edit().putBoolean("registered", v).apply()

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
 * If Firebase is not configured (no google-services.json) it runs in DEMO mode with fake data.
 */
object Backend {
    var demo = true
        private set

   fun init(ctx: Context) {
    demo = BuildConfig.DEBUG ||
        FirebaseApp.getApps(ctx.applicationContext).isEmpty()
}

    suspend fun token(): String =
        if (demo) "demo-token" else FirebaseMessaging.getInstance().token.await()

    suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?> {
        if (demo) return demoCall(name, data)
        val r = FirebaseFunctions.getInstance(REGION).getHttpsCallable(name).call(data).await()
        @Suppress("UNCHECKED_CAST")
        return (r.data as? Map<String, Any?>) ?: emptyMap()
    }

    // ---- demo data -------------------------------------------------------
    private val names = listOf("Aarav", "Diya", "Karthik", "Meera", "Rahul", "Sneha", "Vikram", "Anjali", "Irfan", "Pooja")
    private val demoAlerts = mutableListOf<Map<String, Any?>>(
        mapOf("id" to "demo0", "message" to "Assignment 3 is due tomorrow 9 AM.\n\nLocation: Gandhi Nagar, Chennai",
            "group" to "ALL", "createdAt" to System.currentTimeMillis() - 86_400_000L,
            "total" to 120, "sent" to 118, "failed" to 2, "seenCount" to 97)
    )

    private suspend fun demoCall(name: String, data: Map<String, Any?>): Map<String, Any?> {
        delay(600)
        return when (name) {
            "listGroups" -> mapOf("total" to 120, "groups" to listOf(
                mapOf("name" to "CSE-A", "count" to 42), mapOf("name" to "CSE-B", "count" to 38),
                mapOf("name" to "ECE-A", "count" to 40)))
            "sendAlert" -> {
                val id = "demo${demoAlerts.size}"
                demoAlerts.add(mapOf("id" to id, "message" to data["message"], "group" to data["group"],
                    "createdAt" to System.currentTimeMillis(), "total" to 120, "sent" to 118, "failed" to 2,
                    "seenCount" to 0))
                mapOf("alertId" to id, "total" to 120, "sent" to 118, "failed" to 2)
            }
            "listAlerts" -> mapOf("alerts" to demoAlerts.reversed())
            "getAlertStatus" -> {
                val a = demoAlerts.firstOrNull { it["id"] == data["alertId"] } ?: demoAlerts.first()
                mapOf("id" to a["id"], "message" to a["message"], "total" to 120, "sent" to 118, "failed" to 2,
                    "seen" to names.take(6), "unseen" to names.drop(6))
            }
            else -> mapOf("ok" to true) // registerStudent, ackAlert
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
