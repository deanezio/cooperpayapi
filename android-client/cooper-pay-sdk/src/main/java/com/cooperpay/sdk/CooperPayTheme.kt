package com.cooperpay.sdk

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CooperOrange = Color(0xFFF26522)
val CooperOrangeDeep = Color(0xFFC4440A)
val CooperOrangeSoft = Color(0xFFFFF2EA)
val CooperWarmBg = Color(0xFFFFFBF8)
val CooperInk = Color(0xFF1F1A17)
val CooperMuted = Color(0xFF6E625A)
val CooperBorder = Color(0xFFF0DFD4)
val CooperGreen = Color(0xFF166534)
val CooperGreenSoft = Color(0xFFE8F7ED)
val CooperError = Color(0xFFA92813)
val CooperErrorSoft = Color(0xFFFDECEA)

private val CooperLightScheme = lightColorScheme(
    primary = CooperOrange,
    onPrimary = Color.White,
    primaryContainer = CooperOrangeSoft,
    onPrimaryContainer = CooperOrangeDeep,
    secondary = CooperOrangeDeep,
    onSecondary = Color.White,
    background = CooperWarmBg,
    onBackground = CooperInk,
    surface = Color.White,
    onSurface = CooperInk,
    surfaceVariant = CooperOrangeSoft,
    onSurfaceVariant = CooperMuted,
    outline = CooperBorder,
    error = CooperError,
    errorContainer = CooperErrorSoft,
)

@Composable
fun CooperPayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CooperLightScheme,
        content = content,
    )
}
