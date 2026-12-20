package com.vpegs.ms.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalView
import com.vpegs.ms.core.Haptics

@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    haptic: Haptics.Kind = Haptics.Kind.LIGHT,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "press"
    )
    Box(
        modifier
            .scale(scale)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null
            ) {
                Haptics.perform(view, haptic)
                onClick()
            }
    ) { content() }
}
