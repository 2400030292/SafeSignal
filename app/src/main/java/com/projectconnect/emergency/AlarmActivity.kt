package com.projectconnect.emergency

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** Full-screen alert shown on the student's phone (flashes while the alarm is active). */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntent(intent)
        setContent { AlertScreen(onClose = { finish() }) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(i: Intent) {
        if (i.hasExtra(EX_BODY)) {
            AlertState.current.value = AlertInfo(
                i.getStringExtra(EX_ID).orEmpty(), i.getStringExtra(EX_TITLE).orEmpty(),
                i.getStringExtra(EX_BODY).orEmpty(), i.getBooleanExtra(EX_URGENT, false)
            )
        }
    }
}

@Composable
fun AlertScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info by AlertState.current.collectAsState()
    val active by AlertState.alarmActive.collectAsState()

    val transition = rememberInfiniteTransition(label = "flash")
    val flash by transition.animateColor(
        initialValue = Color(0xFFD50000), targetValue = Color(0xFFFFFFFF),
        animationSpec = infiniteRepeatable(tween(350), RepeatMode.Reverse), label = "c"
    )
    val bg = if (active) flash else Color(0xFF263238)
    val fg = if (!active || flash.green < 0.5f) Color.White else Color.Black

    Column(
        Modifier.fillMaxSize().background(bg).padding(20.dp).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(info?.title ?: "Alert", fontSize = 28.sp, fontWeight = FontWeight.Black, color = fg)
        Spacer(Modifier.height(16.dp))
        Text(
            info?.body ?: "", fontSize = 20.sp, color = fg,
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
        )
        if (active) Button(
            onClick = { AlertState.stopRequested = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color.Black, contentColor = Color.White)
        ) { Text("STOP ALARM", fontSize = 20.sp) }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                AlertState.stopRequested = true
                val id = info?.id.orEmpty()
                if (id.isEmpty()) onClose()
                else scope.launch {
                    try {
                        val phone = Prefs.get(ctx).phone
                        Backend.call("ackAlert", mapOf("alertId" to id, "phone" to phone))
                        Toast.makeText(ctx, "Faculty has been told you saw this", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "Could not send 'seen' (no internet?)", Toast.LENGTH_SHORT).show()
                    }
                    onClose()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("I GOT IT (SEEN)", fontSize = 20.sp) }
        TextButton(onClick = onClose) { Text("Close", color = fg) }
    }
}
