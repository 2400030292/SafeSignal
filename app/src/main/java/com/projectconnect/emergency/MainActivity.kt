package com.projectconnect.emergency

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.projectconnect.emergency.Backend.int
import com.projectconnect.emergency.Backend.list
import com.projectconnect.emergency.Backend.str
import com.projectconnect.emergency.Backend.strings
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureChannels(this)
        setContent { AppTheme { Root() } }
    }
}

private fun openAlertScreen(ctx: Context) = ctx.startActivity(
    Intent(ctx, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
)

@Composable
fun Root() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    var role by remember { mutableStateOf(prefs.role) }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(role) {
        val want = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) want.add(Manifest.permission.POST_NOTIFICATIONS)
        if (role == Role.FACULTY) {
            want.add(Manifest.permission.ACCESS_FINE_LOCATION); want.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        val missing = want.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty() && role != Role.NONE) perms.launch(missing.toTypedArray())
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            DemoBanner()
            Box(Modifier.weight(1f)) {
                when (role) {
                    Role.STUDENT -> StudentScreen { prefs.role = Role.NONE; role = Role.NONE }
                    Role.FACULTY -> FacultyScreen { prefs.role = Role.NONE; role = Role.NONE }
                    else -> RolePicker { prefs.role = it; role = it }
                }
            }
        }
    }
}

@Composable
private fun RoleCard(title: String, text: String, onClick: () -> Unit) {
    Card(onClick = onClick, Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(3.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(20.dp)) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Indigo)
            Text(text, color = Color.DarkGray)
        }
    }
}

@Composable
fun RolePicker(onPick: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Header("Project Connect", "Class alerts that cannot be missed")
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Who are you?", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            RoleCard("I am a Student", "Receive alerts from my faculty on this phone.") { onPick(Role.STUDENT) }
            RoleCard("I am Faculty", "Send messages and alerts to students, see who has seen them.") { onPick(Role.FACULTY) }
        }
    }
}

// ---------------------------------------------------------------- STUDENT

@Composable
fun StudentScreen(onSwitchRole: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(prefs.name) }
    var group by remember { mutableStateOf(prefs.group) }
    var registered by remember { mutableStateOf(prefs.registered) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Header("Student", if (registered) "Registered: ${prefs.name} (${prefs.group})" else "Register once to get alerts")
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(group, { group = it }, label = { Text("Class / group (e.g. CSE-A)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(
                        enabled = !busy && name.isNotBlank() && group.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        onClick = {
                            busy = true; error = ""
                            scope.launch {
                                try {
                                    Backend.call("registerStudent", mapOf("name" to name.trim(), "group" to group.trim(), "token" to Backend.token()))
                                    prefs.name = name.trim(); prefs.group = group.trim().uppercase(); prefs.registered = true
                                    registered = true
                                } catch (e: Exception) { error = "Registration failed: ${e.message}. Check internet." }
                                busy = false
                            }
                        }
                    ) { Text(if (busy) "Please wait…" else if (registered) "Update registration" else "Register") }
                    if (error.isNotEmpty()) Text(error, color = Alert)
                }
            }

            if (registered) Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null, tint = Ok)
                    Spacer(Modifier.width(10.dp))
                    Text("You are all set. Alerts will reach you even when the app is closed.")
                }
            }

            OutlinedButton(
                onClick = {
                    showAlert(ctx, "", "URGENT: Prof. Kumar",
                        "Urgent: please report to the department immediately.\n\nLocation: Anna Nagar, Chennai", true)
                    openAlertScreen(ctx)
                },
                modifier = Modifier.fillMaxWidth().height(50.dp), border = BorderStroke(1.dp, Alert)
            ) { Text("Preview an URGENT alert on my phone", color = Alert) }

            Text("Tips: allow notifications and do not force-stop the app. On Xiaomi/Oppo/Vivo/Samsung set battery usage " +
                "for this app to 'Unrestricted'.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            TextButton(onClick = onSwitchRole) { Text("Switch role") }
        }
    }
}

// ---------------------------------------------------------------- FACULTY

@Composable
fun FacultyScreen(onSwitchRole: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf(prefs.facultyCode) }
    var name by remember { mutableStateOf(prefs.name) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }

    if (!loggedIn) {
        Column(Modifier.fillMaxSize()) {
            Header("Faculty login", "Only faculty with the code can send alerts")
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(name, { name = it }, label = { Text("Your name (shown to students)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(code, { code = it }, label = { Text("Faculty code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(enabled = !busy && code.isNotBlank() && name.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(50.dp), onClick = {
                                busy = true; error = ""
                                scope.launch {
                                    try {
                                        Backend.call("listGroups", mapOf("code" to code.trim()))
                                        prefs.facultyCode = code.trim(); prefs.name = name.trim()
                                        loggedIn = true
                                    } catch (e: Exception) { error = e.message ?: "Login failed" }
                                    busy = false
                                }
                            }) { Text(if (busy) "Checking…" else "Login") }
                        if (Backend.demo) Text("Demo mode: any code works.", style = MaterialTheme.typography.bodySmall)
                        if (error.isNotEmpty()) Text(error, color = Alert)
                    }
                }
                TextButton(onClick = onSwitchRole) { Text("Switch role") }
            }
        }
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Default.Notifications, null) }, label = { Text("Send") })
                NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Default.CheckCircle, null) }, label = { Text("History") })
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Header(if (tab == 0) "Send alert" else "History", "Logged in as ${prefs.name}")
            Box(Modifier.weight(1f)) {
                if (tab == 0) SendTab(prefs.facultyCode, prefs.name) else HistoryTab(prefs.facultyCode)
            }
            TextButton(onClick = onSwitchRole, Modifier.align(Alignment.CenterHorizontally)) { Text("Logout") }
        }
    }
}

private val templates = listOf(
    "Assignment due" to "Reminder: your assignment is due soon. Please submit on time.",
    "Class cancelled" to "Today's class is cancelled.",
    "Urgent meeting" to "Urgent: please report to the department immediately.",
    "Task update" to "New task posted. Please check and start working on it."
)

@Composable
fun SendTab(code: String, facultyName: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var total by remember { mutableIntStateOf(0) }
    var group by remember { mutableStateOf("ALL") }
    var message by remember { mutableStateOf("") }
    var urgent by remember { mutableStateOf(true) }
    var withLocation by remember { mutableStateOf(true) }
    var test by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val r = Backend.call("listGroups", mapOf("code" to code))
            total = r.int("total")
            groups = r.list("groups").associate { it.str("name") to it.int("count") }
        } catch (_: Exception) { }
    }

    fun send() {
        busy = true; result = ""
        scope.launch {
            try {
                val place = if (withLocation) currentPlaceName(ctx) else null
                val body = message.trim() + if (withLocation) "\n\nLocation: " + (place ?: "unavailable") else ""
                if (test) {
                    showAlert(ctx, "", "TEST: $facultyName", body, urgent)
                    openAlertScreen(ctx)
                    result = "TEST MODE: shown on this phone only. Nothing was sent.\n\n$body"
                } else {
                    val r = Backend.call("sendAlert", mapOf(
                        "code" to code, "group" to group, "message" to body, "urgent" to urgent, "from" to facultyName))
                    if (Backend.demo) { // let you see the student side on the same phone
                        showAlert(ctx, "", if (urgent) "URGENT: $facultyName" else "Message from $facultyName", body, urgent)
                        openAlertScreen(ctx)
                    }
                    result = "Sent to ${r.int("sent")} of ${r.int("total")} students" +
                        (if (r.int("failed") > 0) " (${r.int("failed")} failed)" else "") +
                        ". See the History tab for who has seen it.\n\n$body"
                }
            } catch (e: Exception) { result = "Failed: ${e.message}" }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = if (test) Color(0xFFFFF3E0) else Color(0xFFFFEBEE))) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (test) "TEST MODE" else "LIVE MODE", fontWeight = FontWeight.Bold)
                    Text(if (test) "Alert appears only on this phone." else "Students will really receive this.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(test, { test = it })
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Who gets it? ($total students)", fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(group == "ALL", { group = "ALL" }, label = { Text("ALL ($total)") })
                    groups.forEach { (g, n) -> FilterChip(group == g, { group = g }, label = { Text("$g ($n)") }) }
                }
                Text("2. Message", fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    templates.forEach { (t, m) -> AssistChip(onClick = { message = m }, label = { Text(t) }) }
                }
                OutlinedTextField(message, { message = it }, placeholder = { Text("Type your message…") },
                    minLines = 3, modifier = Modifier.fillMaxWidth())
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("3. Options", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (urgent) "Urgent alert" else "Normal message", fontWeight = FontWeight.Medium)
                        Text(if (urgent) "Flash + vibrate + loud alarm" else "Loud notification only",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(urgent, { urgent = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Add my location", fontWeight = FontWeight.Medium)
                        Text("Adds \"Location: area, city\" at the end", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(withLocation, { withLocation = it })
                }
            }
        }

        Button(
            enabled = !busy && message.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (test) Indigo else Alert),
            onClick = { if (test) send() else confirm = true }
        ) { Text(if (busy) "Working…" else if (test) "SEND TEST" else "SEND ALERT NOW", fontSize = 18.sp, fontWeight = FontWeight.Bold) }

        if (result.isNotEmpty()) Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8EAF6))) {
            Text(result, Modifier.padding(14.dp))
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Send to ${if (group == "ALL") "ALL students" else group}?") },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = { confirm = false; send() }) { Text("SEND NOW", color = Alert) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
    )
}

@Composable
fun HistoryTab(code: String) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var alerts by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var detail by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var loading by remember { mutableStateOf(true) }

    fun refresh() = scope.launch {
        loading = true
        try { alerts = Backend.call("listAlerts", mapOf("code" to code)).list("alerts") }
        catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_SHORT).show() }
        loading = false
    }
    LaunchedEffect(Unit) { refresh() }

    if (detail != null) {
        val d = detail!!
        Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = { detail = null }) { Text("< Back to list") }
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(14.dp)) {
                    Text(d.str("message"))
                    Spacer(Modifier.height(8.dp))
                    Text("Sent to ${d.int("sent")} of ${d.int("total")}  |  failed ${d.int("failed")}", fontWeight = FontWeight.Bold)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                Column(Modifier.padding(14.dp)) {
                    Text("Seen (${d.strings("seen").size})", color = Ok, fontWeight = FontWeight.Bold)
                    Text(d.strings("seen").joinToString(", ").ifEmpty { "-" })
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))) {
                Column(Modifier.padding(14.dp)) {
                    Text("Not seen yet (${d.strings("unseen").size})", color = Alert, fontWeight = FontWeight.Bold)
                    Text(d.strings("unseen").joinToString(", ").ifEmpty { "-" })
                }
            }
            OutlinedButton(onClick = {
                scope.launch {
                    try { detail = Backend.call("getAlertStatus", mapOf("code" to code, "alertId" to d.str("id"))) }
                    catch (_: Exception) { }
                }
            }) { Text("Refresh") }
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        OutlinedButton(onClick = { refresh() }) { Text(if (loading) "Loading…" else "Refresh") }
        if (!loading && alerts.isEmpty()) Text("No alerts sent yet.", Modifier.padding(16.dp))
        LazyColumn {
            items(alerts, key = { it.str("id") }) { a ->
                Card(
                    onClick = {
                        scope.launch {
                            try { detail = Backend.call("getAlertStatus", mapOf("code" to code, "alertId" to a.str("id"))) }
                            catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_SHORT).show() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        val t = (a["createdAt"] as? Number)?.toLong() ?: 0L
                        Text(DateFormat.getDateTimeInstance().format(Date(t)) + "   [${a.str("group")}]", fontWeight = FontWeight.Bold)
                        Text(a.str("message"), maxLines = 2, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        Text("Sent ${a.int("sent")}/${a.int("total")}   |   Seen ${a.int("seenCount")}",
                            style = MaterialTheme.typography.labelMedium, color = Indigo)
                    }
                }
            }
        }
    }
}
