package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.GameEntity
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    game: GameEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.945f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "poster_press_scale"
    )

    val shape = RoundedCornerShape(20.dp)
    val localFile = remember(game.posterLocalPath) {
        game.posterLocalPath?.let { File(it) }?.takeIf { it.exists() }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(2f / 3f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (isPressed) 4.dp else 14.dp,
                shape = shape,
                ambientColor = Color.Black,
                spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            )
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        Color.White.copy(alpha = 0.04f)
                    )
                ),
                shape = shape
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                ),
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
            .testTag("poster_card_${game.id}")
    ) {
        if (localFile != null) {
            AsyncImage(
                model = localFile,
                contentDescription = stringResource(R.string.cd_game_poster, game.title),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Subtle bottom vignette for gentle depth without cluttering poster art
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.35f)
                            )
                        )
                    )
            )
        } else {
            EditorialFallbackPoster(game = game)
        }
    }
}

@Composable
fun EditorialFallbackPoster(
    game: GameEntity,
    modifier: Modifier = Modifier
) {
    val palettes = remember {
        listOf(
            Triple(Color(0xFF5D132B), Color(0xFF1F0A11), Color(0xFFE8B094)),
            Triple(Color(0xFF3E1938), Color(0xFF140914), Color(0xFFD9B878)),
            Triple(Color(0xFF5C241E), Color(0xFF1B0B0A), Color(0xFFF1C0A2)),
            Triple(Color(0xFF2E1E38), Color(0xFF100A14), Color(0xFFE06C88)),
            Triple(Color(0xFF4A1822), Color(0xFF16080B), Color(0xFFE4B596))
        )
    }
    val (topColor, bottomColor, accentColor) = palettes[game.accentSeed.mod(palettes.size)]

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(topColor, bottomColor, Color(0xFF0E0609)),
                    start = Offset(0f, 0f),
                    end = Offset(600f, 1000f)
                )
            )
    ) {
        // Subtle architectural diagonal etching + soft corner halo
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accentColor.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.14f),
                    radius = size.width * 0.9f
                ),
                radius = size.width * 0.9f,
                center = Offset(size.width * 0.85f, size.height * 0.14f)
            )

            val step = size.width / 8f
            var x = -size.height
            while (x < size.width + size.height) {
                drawLine(
                    color = Color.White.copy(alpha = 0.035f),
                    start = Offset(x, 0f),
                    end = Offset(x + size.height * 0.65f, size.height),
                    strokeWidth = 1.2f
                )
                x += step
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${game.installerType} · ${game.displayWidth}×${game.displayHeight}",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Column {
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(accentColor.copy(alpha = 0.85f))
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
