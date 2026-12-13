package com.projectconnect.emergency

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Receives pushes from the Cloud Function (data-only, high priority). */
class FcmService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        if (d.isEmpty()) return
        showAlert(
            applicationContext,
            id = d["alertId"].orEmpty(),
            title = d["title"] ?: "Message from faculty",
            body = d["body"].orEmpty(),
            urgent = d["urgent"] == "1"
        )
    }

    override fun onNewToken(token: String) {
        val prefs = Prefs.get(applicationContext)
        if (prefs.role == Role.STUDENT && prefs.registered && prefs.phone.isNotBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    Backend.call("registerStudent", mapOf("phone" to prefs.phone, "token" to token))
                } catch (_: Exception) { }
            }
        }
    }
}
