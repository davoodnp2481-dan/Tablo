package com.industrial.simulator.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Navy = Color(0xFF1F3A4D)
val NavyDark = Color(0xFF263847)
val Amber = Color(0xFFFFC107)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Navy, secondary = Amber, onSecondary = Color.Black),
        content = content,
    )
}
