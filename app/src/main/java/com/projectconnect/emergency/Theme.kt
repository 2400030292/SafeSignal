package com.projectconnect.emergency

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Indigo = Color(0xFF283593)
val IndigoDark = Color(0xFF1A237E)
val Alert = Color(0xFFD32F2F)
val Ok = Color(0xFF2E7D32)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Indigo, onPrimary = Color.White,
            secondary = Alert, tertiary = Ok,
            surface = Color(0xFFF5F6FA), background = Color(0xFFF5F6FA),
            primaryContainer = Color(0xFFE8EAF6), onPrimaryContainer = IndigoDark
        ),
        shapes = Shapes(
            small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
        ),
        content = content
    )
}

@Composable
fun Header(title: String, subtitle: String = "") {
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(IndigoDark, Color(0xFF5C6BC0))))
            .statusBarsPadding().padding(20.dp)
    ) {
        Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (subtitle.isNotEmpty()) Text(subtitle, color = Color(0xFFC5CAE9), fontSize = 14.sp)
    }
}

@Composable
fun DemoBanner() {
    if (Backend.demo) Text(
        "DEMO MODE: fake data, nothing is really sent (Firebase not connected yet)",
        Modifier.fillMaxWidth().background(Color(0xFFFFE082)).padding(6.dp),
        fontSize = 12.sp, fontWeight = FontWeight.Bold
    )
}
