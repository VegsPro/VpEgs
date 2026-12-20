package com.vpegs.ms.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

object Motion {
    val springSmooth = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    val springSnappy = spring<Float>(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium)
    val springBouncy = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)

    fun tabEnter(left: Boolean) =
        (if (left) slideInHorizontally { it / 5 } else slideInHorizontally { -it / 5 }) + fadeIn(tween(220))

    fun tabExit(left: Boolean) =
        (if (left) slideOutHorizontally { -it / 6 } else slideOutHorizontally { it / 6 }) + fadeOut(tween(180))

    val dialogIn = scaleIn(initialScale = 0.92f, animationSpec = tween(220)) + fadeIn(tween(200))
    val dialogOut = scaleOut(targetScale = 0.94f, animationSpec = tween(160)) + fadeOut(tween(140))

    val fade = fadeIn(tween(200)) togetherWith fadeOut(tween(150))
}
