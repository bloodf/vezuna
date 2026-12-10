package app.vezuna.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import app.vezuna.ui.LocalVitaAnimationsEnabled
import app.vezuna.ui.VezunaTokens
import kotlin.math.PI
import kotlin.math.sin
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ill_capsule
import vezuna.shared.generated.resources.ill_foliage
import vezuna.shared.generated.resources.ill_heart_rate
import vezuna.shared.generated.resources.ill_notification_bell
import vezuna.shared.generated.resources.ill_notification_off
import vezuna.shared.generated.resources.ill_processing
import vezuna.shared.generated.resources.ill_success

/** Incremented on root tab changes to send a natural wind gust through header foliage leaves. */
val LocalFoliageGustTrigger = staticCompositionLocalOf { 0 }

private val DeepTealLeaf = Color(0xFF0A6670)
private val MintLeaf = Color(0xFF71E2CC)
private val LeafVein = Color(0xFF123B46).copy(alpha = 0.24f)
private val BellPaper = Color(0xFFF6F7F2)
private val BellPine = Color(0xFF123B46)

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

// Exact geometry from ill_foliage.xml (320x240 viewport) with per-leaf wind phase offsets.
private val HeaderLeaves = listOf(
    BotanicalLeaf(tx = 0f, ty = 0f, baseRotation = -36f, scaleX = 0.75f, scaleY = 0.9f, fill = DeepTealLeaf, swayAmplitude = 4.2f, phaseRadians = 0.0f, speedMultiplier = 1.0f),
    BotanicalLeaf(tx = 8f, ty = -6f, baseRotation = -8f, scaleX = 0.70f, scaleY = 1.3f, fill = MintLeaf, swayAmplitude = 3.4f, phaseRadians = 1.1f, speedMultiplier = 1.0f),
    BotanicalLeaf(tx = 10f, ty = 0f, baseRotation = 28f, scaleX = 0.95f, scaleY = 1.1f, fill = MintLeaf, swayAmplitude = 4.6f, phaseRadians = 2.3f, speedMultiplier = 1.0f),
    BotanicalLeaf(tx = 14f, ty = 8f, baseRotation = 58f, scaleX = 0.62f, scaleY = 0.9f, fill = DeepTealLeaf, swayAmplitude = 5.2f, phaseRadians = 3.4f, speedMultiplier = 1.0f),
    BotanicalLeaf(tx = -9f, ty = 7f, baseRotation = -62f, scaleX = 0.75f, scaleY = 0.75f, fill = MintLeaf, swayAmplitude = 4.8f, phaseRadians = 4.7f, speedMultiplier = 1.0f),
)

/**
 * Living botanical foliage matching `ill_foliage.xml` geometry, where each leaf sways gently
 * from its stem pivot in a staggered breeze and catches a reactive wind gust on tab changes.
 * Respects [LocalVitaAnimationsEnabled] and window focus so reduced-motion mode stays static.
 */
@Composable
fun AnimatedFoliage(modifier: Modifier = Modifier) {
    val motionEnabled = LocalVitaAnimationsEnabled.current && LocalWindowInfo.current.isWindowFocused
    val gustTrigger = LocalFoliageGustTrigger.current
    val gustAnim = remember { Animatable(0f) }

    LaunchedEffect(gustTrigger, motionEnabled) {
        if (!motionEnabled || gustTrigger == 0) {
            gustAnim.snapTo(0f)
            return@LaunchedEffect
        }
        gustAnim.snapTo(0.35f)
        gustAnim.animateTo(1f, animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing))
        gustAnim.animateTo(
            targetValue = 0f,
            animationSpec = spring(dampingRatio = 0.42f, stiffness = 95f),
        )
    }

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
        val gust = if (motionEnabled) gustAnim.value else 0f

        withTransform({
            translate(left = offsetX, top = offsetY)
            scale(scaleX = uniformScale, scaleY = uniformScale, pivot = Offset.Zero)
        }) {
            // Five botanical leaves anchored at the shared stem cluster (162, 232).
            withTransform({
                translate(left = 162f, top = 232f)
                scale(scaleX = 1.56f, scaleY = 1.56f, pivot = Offset.Zero)
            }) {
                HeaderLeaves.forEachIndexed { index, leaf ->
                    val primaryWave = sin((phase * leaf.speedMultiplier + leaf.phaseRadians).toDouble()).toFloat()
                    val gustWave = sin(phase * 2.0 + leaf.phaseRadians * 1.4).toFloat() * 0.25f
                    val ambientSway = if (motionEnabled) (primaryWave + gustWave) * leaf.swayAmplitude else 0f
                    val windBend = gust * (12f + index * 2.5f)
                    val windPushX = gust * (3f + index * 1.1f)
                    withTransform({
                        translate(left = leaf.tx + windPushX, top = leaf.ty)
                        rotate(degrees = leaf.baseRotation + ambientSway + windBend, pivot = Offset.Zero)
                        scale(scaleX = leaf.scaleX, scaleY = leaf.scaleY, pivot = Offset.Zero)
                    }) {
                        drawPath(leafPath, color = leaf.fill)
                        drawPath(veinPath, color = LeafVein, style = veinStroke)
                    }
                }
            }

            // 4-point botanical sparkle with gentle twinkle and wind-gust flare.
            val twinkle = if (motionEnabled) (0.85f + 0.18f * sin(phase * 2.0 + 0.7).toFloat() + gust * 0.25f) else 1f
            val starAlpha = if (motionEnabled) (0.72f + 0.28f * sin(phase * 2.0 + 0.7).toFloat()).coerceIn(0.45f, 1f) else 1f
            withTransform({
                translate(left = 64f + gust * 6f, top = 69f - gust * 3f)
                scale(scaleX = 0.7143f * twinkle, scaleY = 0.7143f * twinkle, pivot = Offset.Zero)
            }) {
                drawPath(starPath, color = MintLeaf.copy(alpha = starAlpha))
            }

            // Accent floating dot drifting with the breeze.
            val dotDriftY = if (motionEnabled) sin(phase + 1.9).toFloat() * 4.5f - gust * 5f else 0f
            drawCircle(color = MintLeaf, radius = 6f, center = Offset(273f + gust * 10f, 69f + dotDriftY))
        }
    }
}

/**
 * Crisp animated notification bell drawn in warm off-white + deep pine so it stays clearly visible
 * on coral Care panels as well as light/dark surfaces. Gently swings and pulses sound waves when active.
 */
@Composable
fun AnimatedNotificationBell(muted: Boolean, modifier: Modifier = Modifier) {
    val motionEnabled = LocalVitaAnimationsEnabled.current && LocalWindowInfo.current.isWindowFocused
    val swingAngle = if (motionEnabled && !muted) {
        val transition = rememberInfiniteTransition(label = "bell-ring")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = 3600
                    0f at 0
                    7.5f at 220
                    -6.5f at 460
                    5.0f at 680
                    -3.0f at 880
                    1.5f at 1050
                    0f at 1250
                    0f at 3600
                },
                repeatMode = RepeatMode.Restart,
            ),
            label = "bell-swing",
        )
        value
    } else {
        0f
    }
    val waveAlpha = if (motionEnabled && !muted) {
        val transition = rememberInfiniteTransition(label = "bell-waves")
        val value by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bell-wave-alpha",
        )
        value
    } else {
        0.85f
    }
    val mutedFloatY = if (motionEnabled && muted) {
        val transition = rememberInfiniteTransition(label = "bell-muted-float")
        val value by transition.animateFloat(
            initialValue = -3f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bell-muted-y",
        )
        value
    } else {
        0f
    }

    val bellBody = remember {
        Path().apply {
            moveTo(103f, 152f)
            lineTo(114f, 134f)
            lineTo(114f, 97f)
            cubicTo(114f, 70f, 134f, 54f, 160f, 54f)
            cubicTo(186f, 54f, 206f, 70f, 206f, 97f)
            lineTo(206f, 134f)
            lineTo(217f, 152f)
            quadraticTo(222f, 162f, 210f, 162f)
            lineTo(110f, 162f)
            quadraticTo(98f, 162f, 103f, 152f)
            close()
        }
    }
    val bellHighlight = remember {
        Path().apply {
            moveTo(132f, 88f)
            cubicTo(136f, 74f, 146f, 67f, 158f, 66f)
        }
    }
    val clapperPath = remember {
        Path().apply {
            moveTo(145f, 174f)
            cubicTo(149f, 190f, 171f, 190f, 175f, 174f)
        }
    }
    val leftWave = remember {
        Path().apply {
            moveTo(91f, 84f)
            cubicTo(77f, 96f, 75f, 111f, 79f, 126f)
        }
    }
    val rightWave = remember {
        Path().apply {
            moveTo(229f, 84f)
            cubicTo(243f, 96f, 245f, 111f, 241f, 126f)
        }
    }
    val outlineStroke = remember { Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val highlightStroke = remember { Stroke(width = 6f, cap = StrokeCap.Round) }
    val clapperStroke = remember { Stroke(width = 9f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val waveStroke = remember { Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round) }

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
            // Subtle grounding shadow.
            drawOval(
                color = BellPine.copy(alpha = 0.14f),
                topLeft = Offset(94f, 198f),
                size = Size(132f, 16f),
            )
            withTransform({
                translate(left = 0f, top = mutedFloatY)
                rotate(degrees = swingAngle, pivot = Offset(160f, 44f))
            }) {
                // Top knob.
                drawLine(
                    color = BellPine,
                    start = Offset(160f, 36f),
                    end = Offset(160f, 52f),
                    strokeWidth = 9f,
                    cap = StrokeCap.Round,
                )
                // Clapper.
                drawPath(clapperPath, color = BellPine, style = clapperStroke)
                // Crisp warm-white bell body with mint specular arc and deep pine rim.
                drawPath(bellBody, color = BellPaper)
                drawPath(bellHighlight, color = MintLeaf.copy(alpha = 0.55f), style = highlightStroke)
                drawPath(bellBody, color = BellPine, style = outlineStroke)
            }
            if (!muted) {
                val waveColor = BellPine.copy(alpha = waveAlpha)
                drawPath(leftWave, color = waveColor, style = waveStroke)
                drawPath(rightWave, color = waveColor, style = waveStroke)
            } else {
                // Crisp diagonal mute slash.
                drawLine(
                    color = BellPaper,
                    start = Offset(98f, 52f),
                    end = Offset(228f, 186f),
                    strokeWidth = 18f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = BellPine,
                    start = Offset(98f, 52f),
                    end = Offset(228f, 186f),
                    strokeWidth = 8f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

/**
 * Unified living illustration renderer for all `ill_*` resources across Vezuna.
 * Applies purposeful, calm motion tailored to each artwork and pauses automatically under
 * reduced motion or when the window loses focus.
 */
@Composable
fun AnimatedIllustration(
    resource: DrawableResource,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    when (resource) {
        Res.drawable.ill_foliage -> AnimatedFoliage(modifier = modifier)
        Res.drawable.ill_notification_bell -> AnimatedNotificationBell(muted = false, modifier = modifier)
        Res.drawable.ill_notification_off -> AnimatedNotificationBell(muted = true, modifier = modifier)
        else -> {
            val motionModifier = when (resource) {
                Res.drawable.ill_capsule -> Modifier.capsuleFloat()
                Res.drawable.ill_heart_rate -> Modifier.heartbeatPulse()
                Res.drawable.ill_processing -> Modifier.processingPulse()
                Res.drawable.ill_success -> Modifier.successPopAndFloat()
                else -> Modifier.livingIllustrationFloat()
            }
            Image(
                painter = painterResource(resource),
                contentDescription = contentDescription,
                modifier = modifier.then(motionModifier),
            )
        }
    }
}

private fun Modifier.capsuleFloat(): Modifier = composed {
    if (!LocalVitaAnimationsEnabled.current || !LocalWindowInfo.current.isWindowFocused) return@composed this
    val transition = rememberInfiniteTransition(label = "capsule-motion")
    val offsetY by transition.animateFloat(
        initialValue = -4.5f,
        targetValue = 4.5f,
        animationSpec = infiniteRepeatable(tween(2900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "capsule-y",
    )
    val tilt by transition.animateFloat(
        initialValue = -4.5f,
        targetValue = 4.5f,
        animationSpec = infiniteRepeatable(tween(3400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "capsule-tilt",
    )
    graphicsLayer {
        translationY = offsetY
        rotationZ = tilt
    }
}

private fun Modifier.heartbeatPulse(): Modifier = composed {
    if (!LocalVitaAnimationsEnabled.current || !LocalWindowInfo.current.isWindowFocused) return@composed this
    val transition = rememberInfiniteTransition(label = "heart-pulse")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 1600
                1.00f at 0
                1.06f at 180
                1.00f at 360
                1.035f at 500
                1.00f at 700
                1.00f at 1600
            },
            repeatMode = RepeatMode.Restart,
        ),
        label = "heart-scale",
    )
    graphicsLayer {
        scaleX = pulse
        scaleY = pulse
    }
}

private fun Modifier.processingPulse(): Modifier = composed {
    if (!LocalVitaAnimationsEnabled.current || !LocalWindowInfo.current.isWindowFocused) return@composed this
    val transition = rememberInfiniteTransition(label = "processing-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "proc-scale",
    )
    val offsetY by transition.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(tween(2100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "proc-y",
    )
    graphicsLayer {
        scaleX = pulse
        scaleY = pulse
        translationY = offsetY
    }
}

private fun Modifier.successPopAndFloat(): Modifier = composed {
    if (!LocalVitaAnimationsEnabled.current || !LocalWindowInfo.current.isWindowFocused) return@composed this
    val entryScale = remember { Animatable(0.84f) }
    LaunchedEffect(Unit) {
        entryScale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    }
    val transition = rememberInfiniteTransition(label = "success-float")
    val offsetY by transition.animateFloat(
        initialValue = -3.5f,
        targetValue = 3.5f,
        animationSpec = infiniteRepeatable(tween(3000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "success-y",
    )
    graphicsLayer {
        scaleX = entryScale.value
        scaleY = entryScale.value
        translationY = offsetY
    }
}

private fun Modifier.livingIllustrationFloat(): Modifier = composed {
    if (!LocalVitaAnimationsEnabled.current || !LocalWindowInfo.current.isWindowFocused) return@composed this
    val transition = rememberInfiniteTransition(label = "illustration-float")
    val offsetY by transition.animateFloat(
        initialValue = -4.5f,
        targetValue = 4.5f,
        animationSpec = infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ill-y",
    )
    val tilt by transition.animateFloat(
        initialValue = -1.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(4200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ill-tilt",
    )
    val breath by transition.animateFloat(
        initialValue = 0.988f,
        targetValue = 1.012f,
        animationSpec = infiniteRepeatable(tween(3600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ill-scale",
    )
    graphicsLayer {
        translationY = offsetY
        rotationZ = tilt
        scaleX = breath
        scaleY = breath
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
