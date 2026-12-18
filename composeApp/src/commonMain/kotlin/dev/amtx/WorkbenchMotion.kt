package dev.amtx

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Animate the existing content tree without keeping a second USB owner composed. */
@Composable
internal fun Modifier.workbenchEntrance(key: Any): Modifier {
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(key) {
        entrance.snapTo(0f)
        entrance.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
    }
    return graphicsLayer {
        alpha = entrance.value
        translationY = (1f - entrance.value) * 6.dp.toPx()
    }
}
