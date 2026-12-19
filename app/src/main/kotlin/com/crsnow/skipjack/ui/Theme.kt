package com.crsnow.skipjack.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Skipjack blue: the fish's dark back over a silver belly.
private val Light = lightColorScheme(
    primary = Color(0xFF1E4F7A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2E4F5),
    onPrimaryContainer = Color(0xFF0A2540),
    secondaryContainer = Color(0xFFD2E4F5),
    onSecondaryContainer = Color(0xFF0A2540),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9CC7EE),
    onPrimary = Color(0xFF0A2540),
    primaryContainer = Color(0xFF1E4F7A),
    onPrimaryContainer = Color(0xFFD2E4F5),
    secondaryContainer = Color(0xFF1E4F7A),
    onSecondaryContainer = Color(0xFFD2E4F5),
)

@Composable
fun SkipjackTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
