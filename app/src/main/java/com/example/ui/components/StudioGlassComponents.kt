package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Ambient soft-light studio backdrop with dual radial blooms synced to the user's accent palette.
 */
@Composable
fun StudioAmbientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bgColor = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val isDark = bgColor.luminance() < 0.5f

    Box(
        modifier = modifier.drawBehind {
            drawRect(color = bgColor)
            val topAlpha = if (isDark) 0.16f else 0.12f
            val bottomAlpha = if (isDark) 0.13f else 0.09f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primary.copy(alpha = topAlpha), Color.Transparent),
                    center = Offset(size.width * 0.18f, size.height * 0.10f),
                    radius = size.maxDimension * 0.58f
                ),
                center = Offset(size.width * 0.18f, size.height * 0.10f),
                radius = size.maxDimension * 0.58f
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondary.copy(alpha = bottomAlpha), Color.Transparent),
                    center = Offset(size.width * 0.86f, size.height * 0.78f),
                    radius = size.maxDimension * 0.62f
                ),
                center = Offset(size.width * 0.86f, size.height * 0.78f),
                radius = size.maxDimension * 0.62f
            )
        },
        content = content
    )
}

/**
 * Translucent Studio Glass card with a subtle specular top-edge hairline gradient border.
 */
@Composable
fun StudioGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    highlightAccent: Boolean = false,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val borderBrush = if (highlightAccent) {
        Brush.verticalGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                MaterialTheme.colorScheme.outlineVariant
            )
        )
    } else if (isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.16f),
                Color.White.copy(alpha = 0.04f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.90f),
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            )
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(cornerRadius),
        border = BorderStroke(1.dp, borderBrush),
        tonalElevation = if (isDark) 2.dp else 1.dp,
        shadowElevation = if (isDark) 0.dp else 4.dp,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}
