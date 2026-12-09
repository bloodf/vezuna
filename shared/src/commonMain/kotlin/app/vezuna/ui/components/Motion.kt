package app.vezuna.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import app.vezuna.ui.LocalVitaAnimationsEnabled
import app.vezuna.ui.VezunaTokens
import kotlin.math.PI
import kotlin.math.sin

private data class BotanicalLeaf(
    val tx: Float,
    val ty: Float,
    val baseRotation: Float,
    val scaleX: Float,
    val scaleY: Float,
    val fill: Color,
    val swayAmplitude: Float,
    val phaseRadians: Float,
    val speedMultiplier: Float,
)

private val DeepTealLeaf = Color(0xFF249C92)
private val MintLeaf = Color(0xFF71E2CC)
private val LeafVein = Color(0x4D123B46)

private val HeaderLeaves = listOf(
    BotanicalLeaf(tx = 0f, ty = 0f, baseRotation = -36f, scaleX = 0.75f, scaleY = 0.9f, fill = DeepTealLeaf, swayAmplitude = 4.2f, phaseRadians = 0.0f, speedMultiplier = 1.0f),
    BotanicalLeaf(tx = 8f, ty = -6f, baseRotation = -8f, scaleX = 0.70f, scaleY = 1.3f, fill = MintLeaf, swayAmplitude = 3.4f, phaseRadians = 1.1f, speedMultiplier = 1.0f),
    BotanicalLeaf(tx = 10f, ty = 0f, baseRotation = 28f, scaleX = 0.95f, scaleY = 1.1f, fill = MintLeaf, swayAmplitude = 4.6f, phaseRadians = 2.3f, speedMultiplier = 1.0f),
    BotanicalLeaf(tx = 14f, ty = 8f, baseRotation = 58f, scaleX = 0.62f, scaleY = 0.9f, fill = DeepTealLeaf, swayAmplitude = 5.2f, phaseRadians = 3.4f, speedMultiplier = 1.0f),
    BotanicalLeaf(tx = -9f, ty = 7f, baseRotation = -62f, scaleX = 0.75f, scaleY = 0.75f, fill = MintLeaf, swayAmplitude = 4.8f, phaseRadians = 4.7f, speedMultiplier = 1.0f),
)

/**
 * Living botanical foliage matching `ill_foliage.xml` geometry, where each leaf sways gently
 * from its stem pivot in a staggered breeze while the sparkle twinkles and the accent dot drifts.
 * Respects [LocalVitaAnimationsEnabled] so reduced-motion mode remains completely static.
 */
@Composable
fun AnimatedFoliage(modifier: Modifier = Modifier) {
    val motionEnabled = LocalVitaAnimationsEnabled.current && LocalWindowInfo.current.isWindowFocused
    val phase = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "foliage-breeze")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "breeze-phase",
        )
        value
    } else {
        0f
    }

    val leafPath = remember {
        Path().apply {
            moveTo(0f, 0f)
            cubicTo(-31f, -23f, -42f, -71f, -15f, -104f)
            cubicTo(11f, -93f, 26f, -37f, 0f, 0f)
            close()
        }
    }
    val veinPath = remember {
        Path().apply {
            moveTo(0f, 0f)
            cubicTo(-3f, -29f, -10f, -56f, -15f, -85f)
        }
    }
    val starPath = remember {
        Path().apply {
            moveTo(0f, -14f)
            cubicTo(2f, -4f, 4f, -2f, 14f, 0f)
            cubicTo(4f, 2f, 2f, 4f, 0f, 14f)
            cubicTo(-2f, 4f, -4f, 2f, -14f, 0f)
            cubicTo(-4f, -2f, -2f, -4f, 0f, -14f)
            close()
        }
    }
    val veinStroke = remember { Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round) }

    Canvas(modifier = modifier) {
        val sx = size.width / 320f
        val sy = size.height / 240f
        val uniformScale = minOf(sx, sy)
        val offsetX = (size.width - 320f * uniformScale) / 2f
        val offsetY = (size.height - 240f * uniformScale) / 2f

        withTransform({
            translate(left = offsetX, top = offsetY)
            scale(scaleX = uniformScale, scaleY = uniformScale, pivot = Offset.Zero)
        }) {
            // Five botanical leaves anchored at the shared stem cluster (162, 232).
            withTransform({
                translate(left = 162f, top = 232f)
                scale(scaleX = 1.56f, scaleY = 1.56f, pivot = Offset.Zero)
            }) {
                HeaderLeaves.forEach { leaf ->
                    val primaryWave = sin((phase * leaf.speedMultiplier + leaf.phaseRadians).toDouble()).toFloat()
                    val gustWave = sin((phase * 2.0 + leaf.phaseRadians * 1.4)).toFloat() * 0.25f
                    val sway = if (motionEnabled) (primaryWave + gustWave) * leaf.swayAmplitude else 0f
                    withTransform({
                        translate(left = leaf.tx, top = leaf.ty)
                        rotate(degrees = leaf.baseRotation + sway, pivot = Offset.Zero)
                        scale(scaleX = leaf.scaleX, scaleY = leaf.scaleY, pivot = Offset.Zero)
                    }) {
                        drawPath(leafPath, color = leaf.fill)
                        drawPath(veinPath, color = LeafVein, style = veinStroke)
                    }
                }
            }

            // 4-point botanical sparkle with gentle twinkle.
            val twinkle = if (motionEnabled) 0.85f + 0.18f * sin((phase * 2.0 + 0.7)).toFloat() else 1f
            val starAlpha = if (motionEnabled) (0.72f + 0.28f * sin((phase * 2.0 + 0.7)).toFloat()).coerceIn(0.45f, 1f) else 1f
            withTransform({
                translate(left = 64f, top = 69f)
                scale(scaleX = 0.7143f * twinkle, scaleY = 0.7143f * twinkle, pivot = Offset.Zero)
            }) {
                drawPath(starPath, color = MintLeaf.copy(alpha = starAlpha))
            }

            // Accent floating dot.
            val dotDriftY = if (motionEnabled) sin(phase + 1.9).toFloat() * 4.5f else 0f
            drawCircle(color = MintLeaf, radius = 6f, center = Offset(273f, 69f + dotDriftY))
        }
    }
}

/** Tactile spring press scale for interactive buttons, rows, and chips; no-op when reduced motion is active. */
fun Modifier.pressScale(interactionSource: InteractionSource, pressedScale: Float = 0.97f): Modifier = composed {
    if (!LocalVitaAnimationsEnabled.current) return@composed this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press-scale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Gentle vertical breathing float for decorative empty-state artwork; static under reduced motion. */
fun Modifier.gentleFloat(amplitudePx: Float = 8f): Modifier = composed {
    if (!LocalVitaAnimationsEnabled.current || !LocalWindowInfo.current.isWindowFocused) return@composed this
    val transition = rememberInfiniteTransition(label = "gentle-float")
    val offsetY by transition.animateFloat(
        initialValue = -amplitudePx / 2f,
        targetValue = amplitudePx / 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "float-y",
    )
    graphicsLayer { translationY = offsetY }
}

/** Subtle three-dot botanical typing indicator while the assistant is preparing or streaming an answer. */
@Composable
fun PulsingDots(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val motionEnabled = LocalVitaAnimationsEnabled.current
    val phase = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "typing-dots")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "dots-phase",
        )
        value
    } else {
        0f
    }
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { index ->
            val wave = if (motionEnabled) (0.5f + 0.5f * sin(phase - index * 1.1).toFloat()) else 0.7f
            val dotScale = 0.75f + 0.35f * wave
            Box(
                Modifier
                    .size(8.dp)
                    .graphicsLayer {
                        scaleX = dotScale
                        scaleY = dotScale
                        alpha = 0.4f + 0.6f * wave
                    }
                    .clip(CircleShape),
            ) {
                Canvas(Modifier.size(8.dp)) { drawCircle(color = color) }
            }
        }
    }
}
