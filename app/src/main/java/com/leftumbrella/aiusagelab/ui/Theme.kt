package com.leftumbrella.aiusagelab.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.leftumbrella.aiusagelab.R
import com.leftumbrella.aiusagelab.usage.Platform

private val light = lightColorScheme(
    primary = Color(0xFF006A57),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7F4EA),
    onPrimaryContainer = Color(0xFF055848),
    background = Color(0xFFF3F5F7),
    surface = Color.White,
    surfaceContainer = Color(0xFFEAF0F1),
    surfaceContainerHigh = Color(0xFFF2F5F6),
    onBackground = Color(0xFF161E22),
    onSurface = Color(0xFF161E22),
    onSurfaceVariant = Color(0xFF58646D),
    outline = Color(0xFF78848C),
    outlineVariant = Color(0xFFE4EAEC),
    error = Color(0xFFB23929),
)
private val dark = darkColorScheme(
    primary = Color(0xFF77DFBE),
    onPrimary = Color(0xFF093F33),
    primaryContainer = Color(0xFF134C40),
    onPrimaryContainer = Color(0xFFA1F4D6),
    background = Color(0xFF101416),
    surface = Color(0xFF1B2125),
    surfaceContainer = Color(0xFF293135),
    surfaceContainerHigh = Color(0xFF252F33),
    onBackground = Color(0xFFE7EFF0),
    onSurface = Color(0xFFE7EFF0),
    onSurfaceVariant = Color(0xFFB0BDC3),
    outline = Color(0xFF92A1A8),
    outlineVariant = Color(0xFF333E42),
    error = Color(0xFFFFB4A7),
)

@Composable
internal fun UsageTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, content = content)
}

internal val Platform.icon: Int
    get() = if (this == Platform.CHATGPT) R.drawable.ic_chatgpt else R.drawable.ic_antigravity

@Composable
internal fun Platform.accent(): Color = when (this) {
    Platform.CHATGPT -> MaterialTheme.colorScheme.primary
    Platform.ANTIGRAVITY -> if (isSystemInDarkTheme()) Color(0xFF94B6FF) else Color(0xFF315FCC)
}
