package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.EasyPrintBrandLogo
import com.example.ui.theme.LocalEasyPrintStyle
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    onFinished: () -> Unit
) {
    val style = LocalEasyPrintStyle.current
    val cs = MaterialTheme.colorScheme

    val logoScale = remember { Animatable(0.75f) }
    val contentAlpha = remember { Animatable(0f) }
    val loadingProgress = remember { Animatable(0f) }

    val infinite = rememberInfiniteTransition(label = "splash_printer")
    val paperBounce by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "paper_motion"
    )

    LaunchedEffect(Unit) {
        logoScale.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(Unit) {
        contentAlpha.animateTo(1f, animationSpec = tween(600))
    }
    LaunchedEffect(Unit) {
        loadingProgress.animateTo(1f, animationSpec = tween(1750, easing = FastOutSlowInEasing))
        delay(200)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("splash_screen")
            .background(Brush.verticalGradient(colors = style.splashGradient))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp, vertical = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .alpha(contentAlpha.value),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.scale(logoScale.value),
                shape = RoundedCornerShape(30.dp),
                color = cs.surface,
                border = BorderStroke(1.dp, cs.outlineVariant),
                shadowElevation = if (style.isDark) 2.dp else 4.dp
            ) {
                Box(modifier = Modifier.padding(14.dp)) {
                    EasyPrintBrandLogo(
                        size = 96.dp,
                        paperProgress = paperBounce,
                        primaryColor = cs.primary,
                        accentColor = cs.secondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "EASY PRINT",
                style = MaterialTheme.typography.displayLarge.copy(
                    letterSpacing = 3.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = style.splashTitleColor
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Direct Wi-Fi IPP • USB OTG • PDF & Scanner Studio",
                style = MaterialTheme.typography.bodyMedium,
                color = style.splashSubtitleColor
            )

            Spacer(modifier = Modifier.height(34.dp))

            LinearProgressIndicator(
                progress = { loadingProgress.value },
                modifier = Modifier
                    .width(200.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = cs.primary,
                trackColor = cs.primaryContainer
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Initializing Native Printing Engine...",
                style = MaterialTheme.typography.labelSmall,
                color = style.splashSubtitleColor
            )
        }

        // Signature footer credit: Made By Mandeep
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .alpha(contentAlpha.value),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = style.splashPillContainer,
                border = BorderStroke(1.dp, cs.outlineVariant)
            ) {
                Text(
                    text = "Made By Mandeep",
                    style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.8.sp),
                    color = style.splashPillText,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "100% Offline • No Login • No External Print App",
                style = MaterialTheme.typography.bodySmall,
                color = style.splashSubtitleColor
            )
        }
    }
}
