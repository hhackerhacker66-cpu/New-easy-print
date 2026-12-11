package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalEasyPrintStyle

@Composable
fun EasyPrintScreenSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val style = LocalEasyPrintStyle.current
    val cs = MaterialTheme.colorScheme
    val bgModifier = if (style.hasTopGradientGlow) {
        Modifier.background(
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to style.topGradientColor,
                    0.28f to cs.background,
                    1.0f to cs.background
                )
            )
        )
    } else {
        Modifier.background(cs.background)
    }

    Box(modifier = modifier.fillMaxSize().then(bgModifier)) {
        content()
    }
}

@Composable
fun EasyPrintCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit
) {
    val style = LocalEasyPrintStyle.current
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(style.cardCorner)

    val border = if (style.cardBorderWidth > 0.dp) {
        BorderStroke(style.cardBorderWidth, cs.outlineVariant)
    } else null

    Card(
        modifier = modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clip(shape).clickable(onClick = onClick) else it },
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = cs.surface,
            contentColor = cs.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = style.cardElevation),
        border = border
    ) {
        Box(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}

@Composable
fun EasyPrintIconBadge(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer
) {
    val style = LocalEasyPrintStyle.current
    val corner = (style.cardCorner.value * 0.7f).coerceIn(10f, 16f).dp
    val shape = RoundedCornerShape(corner)

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

/**
 * Clean high-craft dashboard feature card fully driven by MaterialTheme.colorScheme.
 */
@Composable
fun FeatureActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    badgeColor: Color = MaterialTheme.colorScheme.primaryContainer,
    badgeTextColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconContainer: Color = MaterialTheme.colorScheme.primaryContainer,
    testTagName: String = ""
) {
    EasyPrintCard(
        modifier = modifier.let { if (testTagName.isNotEmpty()) it.testTag(testTagName) else it },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 15.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EasyPrintIconBadge(
                icon = icon,
                contentDescription = title,
                size = 54.dp,
                tint = iconTint,
                containerColor = iconContainer
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!badgeText.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeColor
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeTextColor,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
fun EasyPrintPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val style = LocalEasyPrintStyle.current
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(style.buttonCorner),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        ),
        modifier = modifier
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun StatusPillBadge(
    text: String,
    dotColor: Color,
    containerColor: Color = dotColor.copy(alpha = 0.14f),
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(99.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = dotColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Custom geometric EASY PRINT animated-ready vector printer emblem driven by the active theme colors.
 */
@Composable
fun EasyPrintBrandLogo(
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    paperProgress: Float = 0.5f,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    accentColor: Color = MaterialTheme.colorScheme.secondary
) {
    val sheetColor = MaterialTheme.colorScheme.onPrimary
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, primaryColor.copy(alpha = 0.85f))
            ),
            cornerRadius = CornerRadius(w * 0.26f, h * 0.26f),
            size = this.size
        )

        val paperWidth = w * 0.44f
        val paperHeight = h * (0.20f + 0.10f * paperProgress)
        val paperLeft = (w - paperWidth) / 2f
        val paperTop = h * 0.16f + (1f - paperProgress) * h * 0.06f
        drawRoundRect(
            color = accentColor,
            topLeft = Offset(paperLeft, paperTop),
            size = Size(paperWidth, paperHeight),
            cornerRadius = CornerRadius(w * 0.06f, h * 0.06f)
        )

        val bodyLeft = w * 0.18f
        val bodyTop = h * 0.38f
        val bodyWidth = w * 0.64f
        val bodyHeight = h * 0.30f
        drawRoundRect(
            color = sheetColor,
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyWidth, bodyHeight),
            cornerRadius = CornerRadius(w * 0.08f, h * 0.08f)
        )

        drawCircle(
            color = accentColor,
            radius = w * 0.032f,
            center = Offset(w * 0.72f, h * 0.48f)
        )

        val outWidth = w * 0.42f
        val outHeight = h * 0.24f
        val outLeft = (w - outWidth) / 2f
        val outTop = h * 0.58f
        drawRoundRect(
            color = sheetColor,
            topLeft = Offset(outLeft, outTop),
            size = Size(outWidth, outHeight),
            cornerRadius = CornerRadius(w * 0.04f, h * 0.04f)
        )
        drawRoundRect(
            color = primaryColor,
            topLeft = Offset(outLeft, outTop),
            size = Size(outWidth, outHeight),
            cornerRadius = CornerRadius(w * 0.04f, h * 0.04f),
            style = Stroke(width = w * 0.028f)
        )

        val lineStart = outLeft + outWidth * 0.18f
        val lineEnd1 = outLeft + outWidth * 0.82f
        val lineEnd2 = outLeft + outWidth * 0.62f
        drawLine(
            color = primaryColor,
            start = Offset(lineStart, outTop + outHeight * 0.38f),
            end = Offset(lineEnd1, outTop + outHeight * 0.38f),
            strokeWidth = w * 0.03f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = primaryColor,
            start = Offset(lineStart, outTop + outHeight * 0.66f),
            end = Offset(lineEnd2, outTop + outHeight * 0.66f),
            strokeWidth = w * 0.03f,
            cap = StrokeCap.Round
        )
    }
}
