package app.vezuna.ui.today

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.vezuna.llm.AiBackendMode
import app.vezuna.llm.ChatGptOAuth
import app.vezuna.llm.CloudModelCatalogFetcher
import app.vezuna.llm.CloudProvider
import app.vezuna.llm.ModelDownloadStatus
import app.vezuna.llm.OpenAiAuthMethod
import app.vezuna.localization.L10nKey
import app.vezuna.localization.VitaMessageException
import app.vezuna.localization.vitaText
import app.vezuna.ui.VezunaTokens
import app.vezuna.ui.assistant.BrandedProviderButton
import app.vezuna.ui.assistant.ChatGptSignInButton
import app.vezuna.ui.assistant.providerBrandIcon
import app.vezuna.ui.components.PrimaryButton
import app.vezuna.ui.components.SecondaryButton
import app.vezuna.ui.components.StatusKind
import app.vezuna.ui.components.StatusTag
import app.vezuna.ui.components.TertiaryButton
import app.vezuna.ui.components.cappedScale
import app.vezuna.ui.components.clearOfNavigationBar
import app.vezuna.ui.components.routeFocus
import app.vezuna.ui.nav.RouteContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ic_chevron_down
import vezuna.shared.generated.resources.ic_chevron_right
import vezuna.shared.generated.resources.ic_chip
import vezuna.shared.generated.resources.ic_close
import vezuna.shared.generated.resources.ic_download
import vezuna.shared.generated.resources.ic_key
import vezuna.shared.generated.resources.ic_logout

/**
 * Optional onboarding wizard step for AI setup:
 * 1) Download the recommended on-device offline model,
 * 2) Continue with ChatGPT (OpenAI OAuth, no API key needed), or
 * 3) Bring your own API key (Google Gemini, Anthropic, OpenAI, or Custom).
 * Always skippable in one tap; records, reminders, and exports never depend on AI.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnboardingAiSetupScreen(ctx: RouteContext, onBack: () -> Unit = {}, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val modelState by ctx.controller.modelManager.state.collectAsState()
    val ownerStatus = ctx.controller.modelManager.ownerStatus?.collectAsState()?.value
    val readyModelId = ctx.controller.modelManager.readyModelId(ownerStatus)
    val cloudStore = ctx.controller.cloudAi
    val savedCloud = cloudStore?.state?.collectAsState()?.value

    val recommendedPack = remember(modelState.catalog.packs, modelState.recommendedModelId) {
        modelState.catalog.packs.firstOrNull { it.modelId == modelState.recommendedModelId }
            ?: modelState.catalog.packs.firstOrNull()
    }
    var signingInChatGpt by remember { mutableStateOf(false) }
    var signInJob by remember { mutableStateOf<Job?>(null) }
    var oauthErrorKey by remember { mutableStateOf<L10nKey?>(null) }

    var byokExpanded by remember { mutableStateOf(false) }
    var byokProvider by remember { mutableStateOf(CloudProvider.GEMINI) }
    var byokKey by remember { mutableStateOf("") }
    var byokCustomUrl by remember { mutableStateOf("") }
    var byokConsent by remember { mutableStateOf(savedCloud?.consentAccepted == true) }
    var byokShowKey by remember { mutableStateOf(false) }
    var byokSaved by remember { mutableStateOf(false) }

    val aiConfigured = readyModelId != null || savedCloud?.isReadyForCloud == true || savedCloud?.isChatGptSignedIn == true || byokSaved
    val downloadStatus = ctx.modelDownloadStatus
    val anyLocalDownloading = ctx.downloadingModelId != null || downloadStatus !is ModelDownloadStatus.Idle

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState())
            .statusBarsPadding().clearOfNavigationBar().padding(VezunaTokens.Gutter),
        verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceMd),
    ) {
        OnboardingStepHeader(stepIndex = 4, onBack = onBack)
        Text(
            vitaText(L10nKey.ONBOARDING_AI_TITLE),
            style = MaterialTheme.typography.displaySmall.cappedScale(),
            modifier = Modifier.routeFocus().semantics { heading() },
        )
        Text(
            vitaText(L10nKey.ONBOARDING_AI_SUBTITLE),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // 1. Recommended on-device offline model
        if (recommendedPack != null && (ctx.startModelDownload != null || ctx.modelPackLoader != null)) {
            val installed = modelState.installed.any { it.pack.modelId == recommendedPack.modelId }
            val loaded = readyModelId == recommendedPack.modelId
            val activeDownload = when (downloadStatus) {
                is ModelDownloadStatus.Checking -> downloadStatus.modelId == null || downloadStatus.modelId == recommendedPack.modelId
                is ModelDownloadStatus.Downloading -> downloadStatus.modelId == null || downloadStatus.modelId == recommendedPack.modelId
                is ModelDownloadStatus.WaitingForWifi -> downloadStatus.modelId == null || downloadStatus.modelId == recommendedPack.modelId
                ModelDownloadStatus.Idle -> false
            }
            val downloading = ctx.downloadingModelId == recommendedPack.modelId || activeDownload
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(VezunaTokens.CardRadius),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
            ) {
                Column(Modifier.padding(VezunaTokens.SpaceMd), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                        Icon(painterResource(Res.drawable.ic_chip), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                        Text(vitaText(L10nKey.ONBOARDING_AI_LOCAL_TITLE), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    }
                    Text(vitaText(L10nKey.ONBOARDING_AI_LOCAL_BODY), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs)) {
                        StatusTag(vitaText(L10nKey.MODEL_RECOMMENDED_BADGE), StatusKind.CONFIRMED)
                        if (loaded) StatusTag(vitaText(L10nKey.LOADED), StatusKind.CONFIRMED)
                        else if (installed) StatusTag(vitaText(L10nKey.MODEL_INSTALLED), StatusKind.INFO)
                    }
                    Text(recommendedPack.displayName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        vitaText(L10nKey.MODEL_SIZE_SPEC, recommendedPack.sizeBytes / 1_000_000, recommendedPack.minimumRamBytes / 1_000_000, recommendedPack.maximumContextLength),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    when {
                        downloading -> {
                            val pct = (downloadStatus as? ModelDownloadStatus.Downloading)?.progressPercent
                            val label = when (downloadStatus) {
                                is ModelDownloadStatus.Downloading -> vitaText(L10nKey.MODEL_DOWNLOADING_PERCENT, downloadStatus.progressPercent)
                                is ModelDownloadStatus.WaitingForWifi -> vitaText(L10nKey.MODEL_WAITING_WIFI)
                                is ModelDownloadStatus.Checking -> vitaText(L10nKey.MODEL_INSTALLING)
                                ModelDownloadStatus.Idle -> vitaText(L10nKey.MODEL_VERIFYING)
                            }
                            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            if (pct != null) {
                                LinearProgressIndicator(progress = { (pct / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Text(
                                vitaText(L10nKey.ONBOARDING_AI_BACKGROUND_NOTE),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SecondaryButton(
                                vitaText(L10nKey.CANCEL_MODEL_INSTALL),
                                { ctx.cancelModelDownload?.invoke() },
                                Modifier.fillMaxWidth(),
                                icon = Res.drawable.ic_close,
                            )
                        }
                        !installed -> PrimaryButton(
                            vitaText(L10nKey.MODEL_DOWNLOAD_VERIFIED),
                            {
                                val bgStart = ctx.startModelDownload
                                if (bgStart != null) {
                                    bgStart(recommendedPack)
                                } else {
                                    val loader = ctx.modelPackLoader
                                    if (loader != null) {
                                        ctx.scope.launch {
                                            runCatching {
                                                if (!ctx.controller.modelManager.checkFit(recommendedPack)) return@launch
                                                val source = loader.invoke(recommendedPack)
                                                if (source != null) {
                                                    try {
                                                        ctx.controller.installModel(recommendedPack, source.path)
                                                    } finally {
                                                        source.release()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            Modifier.fillMaxWidth(),
                            icon = Res.drawable.ic_download,
                        )
                        !loaded -> SecondaryButton(
                            vitaText(L10nKey.LOAD_SELECTED_MODEL),
                            {
                                scope.launch {
                                    runCatching {
                                        ctx.controller.modelManager.select(recommendedPack.modelId)
                                    }
                                }
                            },
                            Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // 2. Continue with ChatGPT (official monochrome pill button)
        if (cloudStore != null) {
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(VezunaTokens.CardRadius),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.padding(VezunaTokens.SpaceMd), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                    Text(vitaText(L10nKey.ONBOARDING_AI_CHATGPT_TITLE), style = MaterialTheme.typography.titleMedium)
                    Text(vitaText(L10nKey.CLOUD_AI_CHATGPT_DESCRIPTION), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (savedCloud?.isChatGptSignedIn == true) {
                        val account = savedCloud.chatGptAccountEmail.ifBlank { savedCloud.chatGptAccountName }
                        StatusTag(
                            if (account.isNotBlank()) vitaText(L10nKey.CLOUD_AI_CHATGPT_CONNECTED_AS, account) else vitaText(L10nKey.CLOUD_AI_CHATGPT_CONNECTED),
                            StatusKind.CONFIRMED,
                        )
                        SecondaryButton(
                            vitaText(L10nKey.CLOUD_AI_CHATGPT_SIGN_OUT),
                            {
                                scope.launch {
                                    ChatGptOAuth.revokeToken(savedCloud)
                                    cloudStore.save(savedCloud.signedOutChatGpt())
                                }
                            },
                            Modifier.fillMaxWidth(),
                            icon = Res.drawable.ic_logout,
                        )
                    } else if (ctx.onChatGptSignIn != null) {
                        ChatGptSignInButton(
                            onClick = {
                                oauthErrorKey = null
                                signingInChatGpt = true
                                signInJob = scope.launch {
                                    try {
                                        val updated = ctx.onChatGptSignIn.invoke()
                                        if (updated.chatGptAccessToken.isNotBlank()) {
                                            runCatching {
                                                val models = CloudModelCatalogFetcher.fetchModels(
                                                    provider = CloudProvider.OPENAI,
                                                    apiKey = updated.chatGptAccessToken,
                                                )
                                                if (models.isNotEmpty()) {
                                                    cloudStore.save(updated.withAutoAssignedTasks(models))
                                                }
                                            }
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (err: VitaMessageException) {
                                        oauthErrorKey = err.userText.key
                                    } catch (_: Throwable) {
                                        oauthErrorKey = L10nKey.CLOUD_AI_CHATGPT_SIGN_IN_FAILED
                                    } finally {
                                        signingInChatGpt = false
                                    }
                                }
                            },
                            loading = signingInChatGpt,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (signingInChatGpt) {
                            SecondaryButton(
                                vitaText(L10nKey.CANCEL),
                                {
                                    signInJob?.cancel()
                                    signingInChatGpt = false
                                },
                                Modifier.fillMaxWidth(),
                                icon = Res.drawable.ic_close,
                            )
                        }
                    } else {
                        Text(vitaText(L10nKey.CLOUD_AI_CHATGPT_UNAVAILABLE), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    oauthErrorKey?.let { errKey ->
                        Text(vitaText(errKey), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            // 3. Bring Your Own API Key (Google Gemini, Anthropic, OpenAI, Custom)
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(VezunaTokens.CardRadius),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.padding(VezunaTokens.SpaceMd), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { byokExpanded = !byokExpanded }.heightIn(min = VezunaTokens.TouchTarget),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                    ) {
                        Icon(painterResource(Res.drawable.ic_key), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(vitaText(L10nKey.ONBOARDING_AI_BYOK_TITLE), style = MaterialTheme.typography.titleMedium)
                            Text(vitaText(L10nKey.ONBOARDING_AI_BYOK_BODY), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(
                            painterResource(if (byokExpanded) Res.drawable.ic_chevron_down else Res.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    AnimatedVisibility(visible = byokExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs)) {
                                CloudProvider.entries.forEach { candidate ->
                                    FilterChip(
                                        selected = byokProvider == candidate,
                                        onClick = { byokProvider = candidate; byokSaved = false },
                                        leadingIcon = {
                                            Icon(
                                                painterResource(providerBrandIcon(candidate)),
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        label = { Text(candidate.displayName) },
                                    )
                                }
                            }
                            if (byokProvider == CloudProvider.CUSTOM) {
                                OutlinedTextField(
                                    value = byokCustomUrl,
                                    onValueChange = { byokCustomUrl = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(vitaText(L10nKey.CLOUD_AI_ENDPOINT_LABEL)) },
                                    placeholder = { Text(vitaText(L10nKey.CLOUD_AI_ENDPOINT_HINT)) },
                                    singleLine = true,
                                )
                            }
                            OutlinedTextField(
                                value = byokKey,
                                onValueChange = { byokKey = it; byokSaved = false },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_LABEL)) },
                                placeholder = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_HINT)) },
                                visualTransformation = if (byokShowKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    TertiaryButton(vitaText(if (byokShowKey) L10nKey.ACTION_HIDE else L10nKey.ACTION_SHOW), { byokShowKey = !byokShowKey })
                                },
                                singleLine = true,
                            )
                            Text(
                                vitaText(L10nKey.CLOUD_AI_CONSENT_INLINE, byokProvider.displayName),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val canSaveByok = byokKey.trim().isNotEmpty() || (byokProvider == CloudProvider.CUSTOM && byokCustomUrl.trim().isNotEmpty())
                            BrandedProviderButton(
                                provider = byokProvider,
                                label = vitaText(L10nKey.CLOUD_AI_CONNECT_PROVIDER, byokProvider.displayName),
                                onClick = {
                                    scope.launch {
                                        val base = cloudStore.state.value
                                        val updated = when (byokProvider) {
                                            CloudProvider.ANTHROPIC -> base.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.ANTHROPIC, anthropicApiKey = byokKey.trim(), consentAccepted = true)
                                            CloudProvider.OPENAI -> base.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.OPENAI, openAiAuthMethod = OpenAiAuthMethod.API_KEY, openaiApiKey = byokKey.trim(), consentAccepted = true)
                                            CloudProvider.GEMINI -> base.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.GEMINI, geminiApiKey = byokKey.trim(), consentAccepted = true)
                                            CloudProvider.CUSTOM -> base.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.CUSTOM, customEndpointUrl = byokCustomUrl.trim(), customApiKey = byokKey.trim(), consentAccepted = true)
                                        }
                                        val withModels = runCatching {
                                            val models = CloudModelCatalogFetcher.fetchModels(updated.provider, updated.activeApiKey, updated.customEndpointUrl)
                                            if (models.isNotEmpty()) updated.withAutoAssignedTasks(models) else updated
                                        }.getOrDefault(updated)
                                        cloudStore.save(withModels)
                                        byokConsent = true
                                        byokSaved = true
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = canSaveByok,
                            )
                            if (byokSaved) {
                                StatusTag(vitaText(L10nKey.CLOUD_AI_SAVED), StatusKind.CONFIRMED)
                            }
                        }
                    }
                }
            }
        }

        when {
            aiConfigured -> PrimaryButton(vitaText(L10nKey.DONE_ACTION), onDone, Modifier.fillMaxWidth(), enabled = !signingInChatGpt)
            anyLocalDownloading -> PrimaryButton(vitaText(L10nKey.ONBOARDING_AI_CONTINUE_BACKGROUND), onDone, Modifier.fillMaxWidth(), enabled = !signingInChatGpt)
            else -> TertiaryButton(vitaText(L10nKey.ONBOARDING_AI_SKIP), onDone, Modifier.fillMaxWidth(), enabled = !signingInChatGpt)
        }
    }
}
