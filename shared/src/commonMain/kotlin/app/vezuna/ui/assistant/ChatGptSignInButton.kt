package app.vezuna.ui.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vezuna.llm.CloudProvider
import app.vezuna.localization.L10nKey
import app.vezuna.localization.vitaText
import app.vezuna.ui.VezunaTokens
import app.vezuna.ui.components.pressScale
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ic_chatgpt_mark
import vezuna.shared.generated.resources.ic_chip
import vezuna.shared.generated.resources.ic_claude_mark
import vezuna.shared.generated.resources.ic_gemini_mark

internal fun providerBrandIcon(provider: CloudProvider): DrawableResource = when (provider) {
    CloudProvider.OPENAI -> Res.drawable.ic_chatgpt_mark
    CloudProvider.GEMINI -> Res.drawable.ic_gemini_mark
    CloudProvider.ANTHROPIC -> Res.drawable.ic_claude_mark
    CloudProvider.CUSTOM -> Res.drawable.ic_chip
}

internal fun providerBrandColors(provider: CloudProvider, isDark: Boolean): Pair<Color, Color> = when (provider) {
    CloudProvider.OPENAI -> if (isDark) Color.White to Color.Black else Color.Black to Color.White
    CloudProvider.GEMINI -> if (isDark) Color(0xFF8AB4F8) to Color(0xFF0B1E3D) else Color(0xFF1A73E8) to Color.White
    CloudProvider.ANTHROPIC -> if (isDark) Color(0xFFE89275) to Color(0xFF2A1208) else Color(0xFFD97757) to Color.White
    CloudProvider.CUSTOM -> if (isDark) VezunaTokens.Mint to VezunaTokens.Deep else VezunaTokens.Pine to Color.White
}

/**
 * Official OpenAI "Continue with ChatGPT" monochrome pill button:
 * pure black with white ChatGPT blossom mark in light mode, pure white with black mark in dark mode.
 */
@Composable
internal fun ChatGptSignInButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    BrandedProviderButton(
        provider = CloudProvider.OPENAI,
        label = vitaText(if (loading) L10nKey.CLOUD_AI_CHATGPT_SIGNING_IN else L10nKey.CLOUD_AI_CHATGPT_CONTINUE),
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        loading = loading,
        pill = true,
    )
}

/**
 * Company-branded themed button with the provider's official mark and high-contrast brand colors
 * (OpenAI monochrome, Google Gemini Blue, Anthropic Terracotta, or Vezuna Pine for Custom API).
 */
@Composable
internal fun BrandedProviderButton(
    provider: CloudProvider,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    pill: Boolean = false,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (container, content) = providerBrandColors(provider, isDark)
    val border = if (isDark && provider == CloudProvider.OPENAI) BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)) else null
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = { if (!loading) onClick() },
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(if (pill) 999.dp else VezunaTokens.ControlRadius),
        border = border,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container.copy(alpha = 0.42f),
            disabledContentColor = content.copy(alpha = 0.65f),
        ),
        modifier = modifier
            .heightIn(min = 52.dp)
            .pressScale(interactionSource, pressedScale = 0.96f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = content,
                )
            } else {
                Icon(
                    painterResource(providerBrandIcon(provider)),
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
                color = content,
            )
        }
    }
}
