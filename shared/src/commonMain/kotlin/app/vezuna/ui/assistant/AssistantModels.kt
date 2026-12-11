package app.vezuna.ui.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vezuna.llm.AiBackendMode
import app.vezuna.llm.AiTaskType
import app.vezuna.llm.ChatGptOAuth
import app.vezuna.llm.CloudAiConfig
import app.vezuna.llm.CloudAiConfigStore
import app.vezuna.llm.CloudModelCatalogFetcher
import app.vezuna.llm.CloudModelInfo
import app.vezuna.llm.CloudModelTier
import app.vezuna.llm.CloudProvider
import app.vezuna.llm.EngineOwnerStatus
import app.vezuna.llm.ModelDownloadStatus
import app.vezuna.llm.ModelPack
import app.vezuna.llm.OpenAiAuthMethod
import app.vezuna.llm.SavedModelSelection
import app.vezuna.localization.L10nKey
import app.vezuna.localization.VitaMessageException
import app.vezuna.localization.message
import app.vezuna.localization.resolve
import app.vezuna.localization.vitaText
import app.vezuna.ui.VezunaTokens
import app.vezuna.ui.components.ConfirmDialog
import app.vezuna.ui.components.EmptyState
import app.vezuna.ui.components.FocusedTaskScaffold
import app.vezuna.ui.components.ListRow
import app.vezuna.ui.components.PrimaryButton
import app.vezuna.ui.components.ProgressState
import app.vezuna.ui.components.SecondaryButton
import app.vezuna.ui.components.SectionHeading
import app.vezuna.ui.components.SegmentedControl
import app.vezuna.ui.components.StatusKind
import app.vezuna.ui.components.StatusTag
import app.vezuna.ui.components.TertiaryButton
import app.vezuna.ui.components.clearOfNavigationBar
import app.vezuna.ui.nav.RouteContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ic_check
import vezuna.shared.generated.resources.ic_chevron_down
import vezuna.shared.generated.resources.ic_chevron_right
import vezuna.shared.generated.resources.ic_chip
import vezuna.shared.generated.resources.ic_close
import vezuna.shared.generated.resources.ic_download
import vezuna.shared.generated.resources.ic_info
import vezuna.shared.generated.resources.ic_lock
import vezuna.shared.generated.resources.ic_logout
import vezuna.shared.generated.resources.ic_refresh
import vezuna.shared.generated.resources.ic_trash
import vezuna.shared.generated.resources.ill_model_download

private enum class CloudCardId { CHATGPT, GEMINI, ANTHROPIC, OPENAI_API, CUSTOM }

/**
 * AI Settings control center: cleanly separates Cloud AI (branded provider cards + live model
 * fetching including Sign in with ChatGPT) from Local Offline AI (device capability banner +
 * verified GGUF packs).
 */
@Composable
internal fun AssistantModels(ctx: RouteContext) {
    val cloudStore = ctx.controller.cloudAi
    val cloudConfig = cloudStore?.state?.collectAsState()?.value
    var showLocalTab by rememberSaveable {
        mutableStateOf(cloudStore == null || cloudConfig?.mode != AiBackendMode.CLOUD)
    }

    FocusedTaskScaffold(title = vitaText(L10nKey.AI_CONTROL_TITLE), onBack = ctx::back) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .clearOfNavigationBar()
                .padding(horizontal = VezunaTokens.Gutter, vertical = VezunaTokens.SpaceMd),
            verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceMd),
        ) {
            if (cloudStore != null) {
                SegmentedControl(
                    options = listOf(vitaText(L10nKey.AI_TAB_CLOUD), vitaText(L10nKey.AI_TAB_LOCAL)),
                    selectedIndex = if (showLocalTab) 1 else 0,
                    onSelect = { showLocalTab = it == 1 },
                )
            }

            if (cloudStore != null && !showLocalTab) {
                CloudAiMenu(
                    store = cloudStore,
                    onChatGptSignIn = ctx.onChatGptSignIn,
                    onSwitchToLocal = { showLocalTab = true },
                    onAnnounce = { ctx.controller.announce(it) },
                )
            } else {
                LocalAiMenu(
                    ctx = ctx,
                    cloudStore = cloudStore,
                    cloudConfig = cloudConfig,
                )
            }
            Spacer(Modifier.height(VezunaTokens.SpaceSm))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudAiMenu(
    store: CloudAiConfigStore,
    onChatGptSignIn: (suspend () -> CloudAiConfig)?,
    onSwitchToLocal: () -> Unit,
    onAnnounce: (app.vezuna.localization.UserText) -> Unit,
) {
    val saved by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var expandedCard by remember {
        mutableStateOf<CloudCardId?>(if (saved.isReadyForCloud) null else if (onChatGptSignIn != null) CloudCardId.CHATGPT else CloudCardId.GEMINI)
    }
    var anthropicKey by remember { mutableStateOf(saved.anthropicApiKey) }
    var openaiKey by remember { mutableStateOf(saved.openaiApiKey) }
    var geminiKey by remember { mutableStateOf(saved.geminiApiKey) }
    var customUrl by remember { mutableStateOf(saved.customEndpointUrl) }
    var customKey by remember { mutableStateOf(saved.customApiKey) }
    var customModel by remember { mutableStateOf(saved.customModel) }
    var showKey by remember { mutableStateOf(false) }

    var fetchedModels by remember { mutableStateOf<Map<String, List<CloudModelInfo>>>(emptyMap()) }
    var fetchingModels by remember { mutableStateOf(false) }
    var fetchErrorKey by remember { mutableStateOf<L10nKey?>(null) }
    var tasksExpanded by remember { mutableStateOf(false) }
    var pickerTask by remember { mutableStateOf<AiTaskType?>(null) }
    var signingInChatGpt by remember { mutableStateOf(false) }
    var signInJob by remember { mutableStateOf<Job?>(null) }
    var oauthErrorKey by remember { mutableStateOf<L10nKey?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    LaunchedEffect(saved) {
        anthropicKey = saved.anthropicApiKey
        openaiKey = saved.openaiApiKey
        geminiKey = saved.geminiApiKey
        customUrl = saved.customEndpointUrl
        customKey = saved.customApiKey
        customModel = saved.customModel
    }

    fun cacheKey(cfg: CloudAiConfig): String = "${cfg.provider.name}:${cfg.openAiAuthMethod.name}"

    suspend fun refreshLiveModels(targetConfig: CloudAiConfig, autoAssignIfNeeded: Boolean = false) {
        if (!targetConfig.hasRequiredCredentials) return
        fetchingModels = true
        fetchErrorKey = null
        try {
            val (refreshedConfig, models) = CloudModelCatalogFetcher.fetchModelsForConfig(
                config = targetConfig,
                configStore = store,
            )
            if (models.isNotEmpty()) {
                fetchedModels = fetchedModels + (cacheKey(refreshedConfig) to models)
                if (autoAssignIfNeeded) {
                    val preferred = if (refreshedConfig.isUsingChatGptOAuth) {
                        CloudModelCatalogFetcher.pickPreferredChatGptModel(models)
                    } else {
                        null
                    }
                    val updated = (if (preferred != null) refreshedConfig.copy(openaiModel = preferred.id) else refreshedConfig)
                        .withAutoAssignedTasks(models)
                    store.save(updated)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: VitaMessageException) {
            fetchErrorKey = err.userText.key
        } catch (_: Throwable) {
            fetchErrorKey = L10nKey.CLOUD_AI_FETCH_MODELS_FAILED
        } finally {
            fetchingModels = false
        }
    }

    // Automatically fetch live models when opening Cloud settings with an active provider (including ChatGPT OAuth).
    LaunchedEffect(saved.provider, saved.openAiAuthMethod, saved.isReadyForCloud) {
        if (saved.isReadyForCloud && fetchedModels[cacheKey(saved)].isNullOrEmpty()) {
            refreshLiveModels(saved, autoAssignIfNeeded = false)
        }
    }

    suspend fun connectProvider(baseConfig: CloudAiConfig, noticeKey: L10nKey) {
        fetchingModels = true
        fetchErrorKey = null
        try {
            var toSave = baseConfig
            runCatching {
                val (refreshed, models) = CloudModelCatalogFetcher.fetchModelsForConfig(
                    config = baseConfig,
                    configStore = store,
                )
                toSave = refreshed
                if (models.isNotEmpty()) {
                    fetchedModels = fetchedModels + (cacheKey(refreshed) to models)
                    val preferred = if (refreshed.isUsingChatGptOAuth) {
                        CloudModelCatalogFetcher.pickPreferredChatGptModel(models)
                    } else {
                        null
                    }
                    toSave = (if (preferred != null) refreshed.copy(openaiModel = preferred.id) else refreshed)
                        .withAutoAssignedTasks(models)
                }
            }
            store.save(toSave)
            expandedCard = null
            onAnnounce(message(noticeKey))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: VitaMessageException) {
            fetchErrorKey = err.userText.key
        } catch (_: Throwable) {
            fetchErrorKey = L10nKey.CLOUD_AI_FETCH_MODELS_FAILED
        } finally {
            fetchingModels = false
        }
    }

    val activeLiveModels = fetchedModels[cacheKey(saved)].orEmpty()
    val pickerModels = if (activeLiveModels.isNotEmpty()) activeLiveModels else CloudModelCatalogFetcher.presetModelsFor(saved.provider)

    if (saved.isReadyForCloud) {
        val (brandBg, brandFg) = providerBrandColors(saved.provider, isDark)
        val activeBrandTitle = if (saved.isUsingChatGptOAuth) "ChatGPT" else saved.provider.displayName
        val currentModel = saved.modelForTask(saved.activeTask).ifBlank { vitaText(L10nKey.CLOUD_AI_PICKER_TITLE) }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(VezunaTokens.CardRadius),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            shadowElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(VezunaTokens.SpaceMd),
                verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSmd),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(brandBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(providerBrandIcon(saved.provider)),
                            contentDescription = null,
                            tint = brandFg,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(activeBrandTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        val subtitle = if (saved.isUsingChatGptOAuth) {
                            val account = saved.chatGptAccountEmail.ifBlank { saved.chatGptAccountName }
                            if (account.isNotBlank()) vitaText(L10nKey.CLOUD_AI_CHATGPT_CONNECTED_AS, account) else vitaText(L10nKey.CLOUD_AI_CHATGPT_CONNECTED)
                        } else {
                            vitaText(L10nKey.CLOUD_AI_PRIVACY_NOTE, saved.provider.displayName)
                        }
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StatusTag(vitaText(L10nKey.LOADED), StatusKind.CONFIRMED)
                }

                // Tappable Active Model selector row
                Surface(
                    onClick = { pickerTask = saved.activeTask },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = VezunaTokens.RowHeight)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                vitaText(L10nKey.AI_ACTIVE_MODEL_LABEL),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                currentModel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (activeLiveModels.isNotEmpty()) {
                                Text(
                                    vitaText(L10nKey.AI_LIVE_MODELS_COUNT, activeLiveModels.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(
                            painterResource(Res.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // Live model fetch & quick actions
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                    verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                ) {
                    SecondaryButton(
                        text = vitaText(if (fetchingModels) L10nKey.CLOUD_AI_FETCHING_MODELS else L10nKey.CLOUD_AI_FETCH_MODELS),
                        onClick = {
                            scope.launch {
                                refreshLiveModels(saved, autoAssignIfNeeded = false)
                                val count = fetchedModels[cacheKey(saved)].orEmpty().size
                                if (count > 0) onAnnounce(message(L10nKey.CLOUD_AI_MODELS_LOADED, count))
                            }
                        },
                        enabled = !fetchingModels,
                        icon = Res.drawable.ic_refresh,
                    )
                    if (activeLiveModels.isNotEmpty()) {
                        SecondaryButton(
                            text = vitaText(L10nKey.CLOUD_AI_AUTO_ASSIGN),
                            onClick = {
                                scope.launch {
                                    val preferred = if (saved.isUsingChatGptOAuth) {
                                        CloudModelCatalogFetcher.pickPreferredChatGptModel(activeLiveModels)
                                    } else {
                                        null
                                    }
                                    val updated = (if (preferred != null) saved.copy(openaiModel = preferred.id) else saved)
                                        .withAutoAssignedTasks(activeLiveModels)
                                    store.save(updated)
                                    onAnnounce(message(L10nKey.CLOUD_AI_SAVED))
                                }
                            },
                        )
                    }
                }

                fetchErrorKey?.let { errKey ->
                    Text(vitaText(errKey), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                // Expandable per-task model picker
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { tasksExpanded = !tasksExpanded }
                        .heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(vitaText(L10nKey.CLOUD_AI_ADVANCED_TASKS), style = MaterialTheme.typography.titleSmall)
                    Icon(
                        painterResource(if (tasksExpanded) Res.drawable.ic_chevron_down else Res.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                AnimatedVisibility(visible = tasksExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs)) {
                        AiTaskType.entries.forEach { task ->
                            val assigned = saved.modelForTask(task).ifBlank { vitaText(L10nKey.CLOUD_AI_PICKER_TITLE) }
                            Surface(
                                onClick = { pickerTask = task },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = VezunaTokens.RowHeight)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(vitaText(taskTitleKey(task)), style = MaterialTheme.typography.titleSmall)
                                        Text(vitaText(taskSubtitleKey(task)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(assigned, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Icon(painterResource(Res.drawable.ic_chevron_right), contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                    verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                ) {
                    SecondaryButton(
                        text = vitaText(L10nKey.AI_LOCAL_ACTIVATE),
                        onClick = {
                            scope.launch {
                                store.save(saved.copy(mode = AiBackendMode.LOCAL))
                                onAnnounce(message(L10nKey.CLOUD_AI_SAVED))
                                onSwitchToLocal()
                            }
                        },
                    )
                    if (saved.isChatGptSignedIn) {
                        SecondaryButton(
                            text = vitaText(L10nKey.CLOUD_AI_CHATGPT_SIGN_OUT),
                            onClick = {
                                scope.launch {
                                    ChatGptOAuth.revokeToken(saved)
                                    store.save(saved.signedOutChatGpt())
                                    fetchedModels = fetchedModels - "${CloudProvider.OPENAI.name}:${OpenAiAuthMethod.CHATGPT_OAUTH.name}"
                                    onAnnounce(message(L10nKey.CLOUD_AI_CHATGPT_SIGNED_OUT_NOTICE))
                                }
                            },
                            icon = Res.drawable.ic_logout,
                        )
                    }
                }
            }
        }
    }

    SectionHeading(vitaText(L10nKey.AI_CLOUD_PROVIDERS_HEADING))

    // Card 1: ChatGPT Account (Sign in with ChatGPT)
    if (onChatGptSignIn != null) {
        val isActiveChatGpt = saved.isReadyForCloud && saved.isUsingChatGptOAuth
        ProviderCard(
            provider = CloudProvider.OPENAI,
            title = vitaText(L10nKey.AI_PROVIDER_CHATGPT_TITLE),
            subtitle = vitaText(L10nKey.AI_PROVIDER_CHATGPT_SUB),
            isActive = isActiveChatGpt,
            isConnected = saved.isChatGptSignedIn,
            expanded = expandedCard == CloudCardId.CHATGPT,
            onToggle = { expandedCard = if (expandedCard == CloudCardId.CHATGPT) null else CloudCardId.CHATGPT },
        ) {
            if (saved.isChatGptSignedIn) {
                val account = saved.chatGptAccountEmail.ifBlank { saved.chatGptAccountName }
                if (account.isNotBlank()) {
                    Text(
                        vitaText(L10nKey.CLOUD_AI_CHATGPT_CONNECTED_AS, account),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!isActiveChatGpt) {
                    PrimaryButton(
                        text = vitaText(L10nKey.AI_PROVIDER_USE_ACCOUNT),
                        onClick = {
                            scope.launch {
                                connectProvider(
                                    saved.copy(
                                        mode = AiBackendMode.CLOUD,
                                        provider = CloudProvider.OPENAI,
                                        openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
                                        consentAccepted = true,
                                    ),
                                    L10nKey.CLOUD_AI_CHATGPT_SIGNED_IN_NOTICE,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !fetchingModels,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                    SecondaryButton(
                        text = vitaText(if (fetchingModels) L10nKey.CLOUD_AI_FETCHING_MODELS else L10nKey.CLOUD_AI_FETCH_MODELS),
                        onClick = {
                            scope.launch {
                                val target = saved.copy(
                                    provider = CloudProvider.OPENAI,
                                    openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
                                )
                                refreshLiveModels(target, autoAssignIfNeeded = false)
                                val count = fetchedModels[cacheKey(target)].orEmpty().size
                                if (count > 0) {
                                    onAnnounce(message(L10nKey.CLOUD_AI_MODELS_LOADED, count))
                                    if (isActiveChatGpt) pickerTask = saved.activeTask
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !fetchingModels,
                        icon = Res.drawable.ic_refresh,
                    )
                    SecondaryButton(
                        text = vitaText(L10nKey.CLOUD_AI_CHATGPT_SIGN_OUT),
                        onClick = {
                            scope.launch {
                                ChatGptOAuth.revokeToken(saved)
                                store.save(saved.signedOutChatGpt())
                                fetchedModels = fetchedModels - "${CloudProvider.OPENAI.name}:${OpenAiAuthMethod.CHATGPT_OAUTH.name}"
                                onAnnounce(message(L10nKey.CLOUD_AI_CHATGPT_SIGNED_OUT_NOTICE))
                            }
                        },
                        icon = Res.drawable.ic_logout,
                    )
                }
            } else {
                ChatGptSignInButton(
                    onClick = {
                        oauthErrorKey = null
                        signingInChatGpt = true
                        signInJob = scope.launch {
                            try {
                                val updated = onChatGptSignIn()
                                connectProvider(updated, L10nKey.CLOUD_AI_CHATGPT_SIGNED_IN_NOTICE)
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
                        text = vitaText(L10nKey.CANCEL),
                        onClick = {
                            signInJob?.cancel()
                            signingInChatGpt = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        icon = Res.drawable.ic_close,
                    )
                }
                Text(
                    vitaText(L10nKey.CLOUD_AI_CHATGPT_DESCRIPTION),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            oauthErrorKey?.let { errKey ->
                Text(vitaText(errKey), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    // Card 2: Google Gemini
    ProviderCard(
        provider = CloudProvider.GEMINI,
        title = CloudProvider.GEMINI.displayName,
        subtitle = vitaText(L10nKey.AI_PROVIDER_GEMINI_SUB),
        isActive = saved.isReadyForCloud && saved.provider == CloudProvider.GEMINI,
        isConnected = saved.geminiApiKey.isNotBlank(),
        expanded = expandedCard == CloudCardId.GEMINI,
        onToggle = { expandedCard = if (expandedCard == CloudCardId.GEMINI) null else CloudCardId.GEMINI },
    ) {
        ApiKeyProviderForm(
            provider = CloudProvider.GEMINI,
            apiKey = geminiKey,
            onApiKeyChange = { geminiKey = it },
            showKey = showKey,
            onToggleShow = { showKey = !showKey },
            connecting = fetchingModels,
            onConnect = {
                scope.launch {
                    connectProvider(
                        saved.copy(
                            mode = AiBackendMode.CLOUD,
                            provider = CloudProvider.GEMINI,
                            geminiApiKey = geminiKey.trim(),
                            consentAccepted = true,
                        ),
                        L10nKey.CLOUD_AI_SAVED,
                    )
                }
            },
        )
    }

    // Card 3: Anthropic Claude
    ProviderCard(
        provider = CloudProvider.ANTHROPIC,
        title = CloudProvider.ANTHROPIC.displayName,
        subtitle = vitaText(L10nKey.AI_PROVIDER_ANTHROPIC_SUB),
        isActive = saved.isReadyForCloud && saved.provider == CloudProvider.ANTHROPIC,
        isConnected = saved.anthropicApiKey.isNotBlank(),
        expanded = expandedCard == CloudCardId.ANTHROPIC,
        onToggle = { expandedCard = if (expandedCard == CloudCardId.ANTHROPIC) null else CloudCardId.ANTHROPIC },
    ) {
        ApiKeyProviderForm(
            provider = CloudProvider.ANTHROPIC,
            apiKey = anthropicKey,
            onApiKeyChange = { anthropicKey = it },
            showKey = showKey,
            onToggleShow = { showKey = !showKey },
            connecting = fetchingModels,
            onConnect = {
                scope.launch {
                    connectProvider(
                        saved.copy(
                            mode = AiBackendMode.CLOUD,
                            provider = CloudProvider.ANTHROPIC,
                            anthropicApiKey = anthropicKey.trim(),
                            consentAccepted = true,
                        ),
                        L10nKey.CLOUD_AI_SAVED,
                    )
                }
            },
        )
    }

    // Card 4: OpenAI Platform API Key
    ProviderCard(
        provider = CloudProvider.OPENAI,
        title = "${CloudProvider.OPENAI.displayName} API",
        subtitle = vitaText(L10nKey.AI_PROVIDER_OPENAI_API_SUB),
        isActive = saved.isReadyForCloud && saved.provider == CloudProvider.OPENAI && !saved.isUsingChatGptOAuth,
        isConnected = saved.openaiApiKey.isNotBlank(),
        expanded = expandedCard == CloudCardId.OPENAI_API,
        onToggle = { expandedCard = if (expandedCard == CloudCardId.OPENAI_API) null else CloudCardId.OPENAI_API },
    ) {
        ApiKeyProviderForm(
            provider = CloudProvider.OPENAI,
            apiKey = openaiKey,
            onApiKeyChange = { openaiKey = it },
            showKey = showKey,
            onToggleShow = { showKey = !showKey },
            connecting = fetchingModels,
            onConnect = {
                scope.launch {
                    connectProvider(
                        saved.copy(
                            mode = AiBackendMode.CLOUD,
                            provider = CloudProvider.OPENAI,
                            openAiAuthMethod = OpenAiAuthMethod.API_KEY,
                            openaiApiKey = openaiKey.trim(),
                            consentAccepted = true,
                        ),
                        L10nKey.CLOUD_AI_SAVED,
                    )
                }
            },
        )
    }

    // Card 5: Custom / Self-Hosted API
    ProviderCard(
        provider = CloudProvider.CUSTOM,
        title = CloudProvider.CUSTOM.displayName,
        subtitle = vitaText(L10nKey.AI_PROVIDER_CUSTOM_SUB),
        isActive = saved.isReadyForCloud && saved.provider == CloudProvider.CUSTOM,
        isConnected = saved.customEndpointUrl.isNotBlank(),
        expanded = expandedCard == CloudCardId.CUSTOM,
        onToggle = { expandedCard = if (expandedCard == CloudCardId.CUSTOM) null else CloudCardId.CUSTOM },
    ) {
        OutlinedTextField(
            value = customUrl,
            onValueChange = { customUrl = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(vitaText(L10nKey.CLOUD_AI_ENDPOINT_LABEL)) },
            placeholder = { Text(vitaText(L10nKey.CLOUD_AI_ENDPOINT_HINT)) },
            singleLine = true,
        )
        OutlinedTextField(
            value = customKey,
            onValueChange = { customKey = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_LABEL)) },
            placeholder = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_HINT)) },
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TertiaryButton(vitaText(if (showKey) L10nKey.ACTION_HIDE else L10nKey.ACTION_SHOW), { showKey = !showKey })
            },
            singleLine = true,
        )
        OutlinedTextField(
            value = customModel,
            onValueChange = { customModel = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(vitaText(L10nKey.CLOUD_AI_MODEL_LABEL)) },
            singleLine = true,
        )
        Text(
            vitaText(L10nKey.CLOUD_AI_CONSENT_INLINE, CloudProvider.CUSTOM.displayName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BrandedProviderButton(
            provider = CloudProvider.CUSTOM,
            label = vitaText(L10nKey.CLOUD_AI_CONNECT_PROVIDER, CloudProvider.CUSTOM.displayName),
            onClick = {
                scope.launch {
                    connectProvider(
                        saved.copy(
                            mode = AiBackendMode.CLOUD,
                            provider = CloudProvider.CUSTOM,
                            customEndpointUrl = customUrl.trim(),
                            customApiKey = customKey.trim(),
                            customModel = customModel.trim(),
                            consentAccepted = true,
                        ),
                        L10nKey.CLOUD_AI_SAVED,
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = customUrl.trim().isNotEmpty() && !fetchingModels,
            loading = fetchingModels,
        )
    }

    val hasAnySavedCredential = saved.anthropicApiKey.isNotBlank() ||
        saved.openaiApiKey.isNotBlank() ||
        saved.geminiApiKey.isNotBlank() ||
        saved.customApiKey.isNotBlank() ||
        saved.isChatGptSignedIn
    if (hasAnySavedCredential) {
        SecondaryButton(
            text = vitaText(L10nKey.CLOUD_AI_CLEAR_KEYS),
            onClick = { confirmClearAll = true },
            modifier = Modifier.fillMaxWidth(),
            icon = Res.drawable.ic_trash,
        )
    }

    if (confirmClearAll) {
        ConfirmDialog(
            title = vitaText(L10nKey.CLOUD_AI_CLEAR_KEYS),
            body = vitaText(L10nKey.CLOUD_AI_SECTION_SUBTITLE),
            confirmLabel = vitaText(L10nKey.CLOUD_AI_CLEAR_KEYS),
            onConfirm = {
                confirmClearAll = false
                scope.launch {
                    if (saved.isChatGptSignedIn) ChatGptOAuth.revokeToken(saved)
                    store.clearKeys()
                    fetchedModels = emptyMap()
                    onAnnounce(message(L10nKey.CLOUD_AI_SAVED))
                }
            },
            onDismiss = { confirmClearAll = false },
        )
    }

    pickerTask?.let { task ->
        CloudModelPickerSheet(
            task = task,
            models = pickerModels,
            liveLoaded = activeLiveModels.isNotEmpty(),
            refreshing = fetchingModels,
            currentModelId = saved.modelForTask(task),
            onRefreshModels = {
                scope.launch {
                    refreshLiveModels(saved, autoAssignIfNeeded = false)
                }
            },
            onSelect = { chosen ->
                val updated = if (task == saved.activeTask) {
                    saved.withPrimaryModel(chosen)
                } else {
                    saved.withTaskModel(task, chosen).let { cfg ->
                        if (saved.provider == CloudProvider.CUSTOM && cfg.customModel.isBlank()) cfg.copy(customModel = chosen) else cfg
                    }
                }
                scope.launch {
                    store.save(updated)
                    onAnnounce(message(L10nKey.CLOUD_AI_SAVED))
                }
                pickerTask = null
            },
            onDismiss = { pickerTask = null },
        )
    }
}

@Composable
private fun ProviderCard(
    provider: CloudProvider,
    title: String,
    subtitle: String,
    isActive: Boolean,
    isConnected: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (brandBg, brandFg) = providerBrandColors(provider, isDark)
    val border = when {
        isActive -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        expanded -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(brandBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(providerBrandIcon(provider)),
                        contentDescription = null,
                        tint = brandFg,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isActive) {
                    StatusTag(vitaText(L10nKey.LOADED), StatusKind.CONFIRMED)
                } else if (isConnected) {
                    Icon(
                        painterResource(Res.drawable.ic_check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Icon(
                    painterResource(if (expanded) Res.drawable.ic_chevron_down else Res.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    content()
                }
            }
        }
    }
}

@Composable
private fun ApiKeyProviderForm(
    provider: CloudProvider,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    showKey: Boolean,
    onToggleShow: () -> Unit,
    connecting: Boolean,
    onConnect: () -> Unit,
) {
    OutlinedTextField(
        value = apiKey,
        onValueChange = onApiKeyChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_LABEL)) },
        placeholder = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_HINT)) },
        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TertiaryButton(vitaText(if (showKey) L10nKey.ACTION_HIDE else L10nKey.ACTION_SHOW), onToggleShow)
        },
        singleLine = true,
    )
    Text(
        vitaText(L10nKey.CLOUD_AI_CONSENT_INLINE, provider.displayName),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    BrandedProviderButton(
        provider = provider,
        label = vitaText(L10nKey.CLOUD_AI_CONNECT_PROVIDER, provider.displayName),
        onClick = onConnect,
        modifier = Modifier.fillMaxWidth(),
        enabled = apiKey.trim().isNotEmpty() && !connecting,
        loading = connecting,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalAiMenu(
    ctx: RouteContext,
    cloudStore: CloudAiConfigStore?,
    cloudConfig: CloudAiConfig?,
) {
    val modelState by ctx.controller.modelManager.state.collectAsState()
    val ownerStatus = ctx.controller.modelManager.ownerStatus?.collectAsState()?.value
    val readyModelId = ctx.controller.modelManager.readyModelId(ownerStatus)
    val superseded = ownerStatus == EngineOwnerStatus.Superseded
    var localInstallingId by remember { mutableStateOf<String?>(null) }
    var localInstallJob by remember { mutableStateOf<Job?>(null) }
    val installingId = ctx.downloadingModelId ?: localInstallingId
    var deleting by remember { mutableStateOf<ModelPack?>(null) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    // Clean offline privacy & device hardware hero card
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(VezunaTokens.CardRadius),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(VezunaTokens.SpaceMd),
            verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDark) VezunaTokens.Mint.copy(alpha = 0.2f) else VezunaTokens.Pine.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_lock),
                        contentDescription = null,
                        tint = if (isDark) VezunaTokens.Mint else VezunaTokens.Pine,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        vitaText(L10nKey.AI_LOCAL_BANNER_TITLE),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        vitaText(L10nKey.AI_LOCAL_BANNER_BODY),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { ctx.scope.launch { consumeModelFailure { ctx.controller.modelManager.refresh() } } },
                    enabled = !superseded && !modelState.busy && installingId == null,
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_refresh),
                        contentDescription = vitaText(L10nKey.REFRESH_MODELS),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
            ) {
                modelState.deviceRamGb?.let { ram ->
                    StatusTag(vitaText(L10nKey.AI_LOCAL_DEVICE_RAM, ram), StatusKind.INFO)
                }
                if (readyModelId != null && cloudConfig?.mode != AiBackendMode.CLOUD) {
                    StatusTag(vitaText(L10nKey.MODEL_READY), StatusKind.CONFIRMED)
                }
            }
            if (cloudStore != null && cloudConfig?.mode == AiBackendMode.CLOUD && (readyModelId != null || modelState.installed.isNotEmpty())) {
                PrimaryButton(
                    text = vitaText(L10nKey.AI_LOCAL_ACTIVATE),
                    onClick = {
                        ctx.scope.launch {
                            cloudStore.save(cloudConfig.copy(mode = AiBackendMode.LOCAL))
                            ctx.controller.announce(message(L10nKey.CLOUD_AI_SAVED))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Res.drawable.ic_chip,
                )
            }
        }
    }

    modelState.error?.let {
        ListRow(vitaText(L10nKey.MODEL_ACTION_FAILED), supporting = it.resolve(), leadingIcon = Res.drawable.ic_info)
    }
    if (modelState.selection == SavedModelSelection.Unknown) {
        Text(vitaText(L10nKey.MODEL_SELECTION_UNCONFIRMED), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (superseded) {
        Text(vitaText(L10nKey.MODEL_SESSION_SUPERSEDED), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    modelState.catalogError?.let {
        ListRow(it.resolve(), leadingIcon = Res.drawable.ic_info)
    }
    if (modelState.busy && installingId == null) {
        ProgressState(vitaText(L10nKey.VERIFYING_OR_LOADING_MODEL))
    }
    if (modelState.catalog.packs.isEmpty() && modelState.catalogError == null) {
        EmptyState(Res.drawable.ill_model_download, vitaText(L10nKey.NO_STORE_MODEL_PACKS), vitaText(L10nKey.NO_STORE_MODEL_PACKS_EXPLANATION))
    }

    val orderedPacks = remember(modelState.catalog.packs, modelState.recommendedModelId, readyModelId) {
        modelState.catalog.packs.sortedWith(
            compareByDescending<ModelPack> { it.modelId == readyModelId }
                .thenByDescending { it.modelId == modelState.recommendedModelId },
        )
    }
    val downloadStatus = ctx.modelDownloadStatus
    orderedPacks.forEach { pack ->
        val installed = modelState.installed.any { it.pack.modelId == pack.modelId }
        val loaded = readyModelId == pack.modelId
        val recommended = modelState.recommendedModelId == pack.modelId
        val activeDownload = when (downloadStatus) {
            is ModelDownloadStatus.Checking -> downloadStatus.modelId == null || downloadStatus.modelId == pack.modelId
            is ModelDownloadStatus.Downloading -> downloadStatus.modelId == null || downloadStatus.modelId == pack.modelId
            is ModelDownloadStatus.WaitingForWifi -> downloadStatus.modelId == null || downloadStatus.modelId == pack.modelId
            ModelDownloadStatus.Idle -> false
        }
        val installing = installingId == pack.modelId || (installingId == null && activeDownload)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = when {
                loaded -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                recommended -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(VezunaTokens.SpaceMd),
                verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        pack.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    StatusTag(
                        vitaText(if (loaded) L10nKey.LOADED else if (installed) L10nKey.MODEL_INSTALLED else L10nKey.MODEL_AVAILABLE),
                        if (loaded || installed) StatusKind.CONFIRMED else StatusKind.INFO,
                    )
                }

                if (recommended) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusTag(vitaText(L10nKey.MODEL_RECOMMENDED_BADGE), StatusKind.CONFIRMED)
                        modelState.deviceRamGb?.let { ram ->
                            Text(
                                vitaText(L10nKey.MODEL_RECOMMENDED_REASON, ram),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SpecPill(vitaText(L10nKey.AI_LOCAL_SPEC_SIZE, pack.sizeBytes / 1_000_000))
                    SpecPill(vitaText(L10nKey.AI_LOCAL_SPEC_RAM, pack.minimumRamBytes / 1_000_000))
                    SpecPill(vitaText(L10nKey.AI_LOCAL_SPEC_CTX, pack.maximumContextLength))
                    pack.licenseLabel?.let { SpecPill(it) }
                }

                when {
                    installing -> {
                        val pct = (downloadStatus as? ModelDownloadStatus.Downloading)?.progressPercent
                        val progressLabel = when (downloadStatus) {
                            is ModelDownloadStatus.Downloading -> vitaText(L10nKey.MODEL_DOWNLOADING_PERCENT, downloadStatus.progressPercent)
                            is ModelDownloadStatus.WaitingForWifi -> vitaText(L10nKey.MODEL_WAITING_WIFI)
                            is ModelDownloadStatus.Checking -> vitaText(L10nKey.MODEL_INSTALLING)
                            ModelDownloadStatus.Idle -> vitaText(L10nKey.MODEL_VERIFYING)
                        }
                        Text(progressLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        if (pct != null) {
                            LinearProgressIndicator(
                                progress = { (pct / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)))
                        }
                        SecondaryButton(
                            vitaText(L10nKey.CANCEL_MODEL_INSTALL),
                            {
                                ctx.cancelModelDownload?.invoke()
                                localInstallJob?.cancel()
                                localInstallingId = null
                            },
                            Modifier.fillMaxWidth(),
                            icon = Res.drawable.ic_close,
                        )
                    }
                    !installed && (ctx.startModelDownload != null || ctx.modelPackLoader != null) -> PrimaryButton(
                        text = vitaText(if (pack.androidAssetPackId != null) L10nKey.INSTALL_VERIFIED_STORE_PACK else L10nKey.MODEL_DOWNLOAD_VERIFIED),
                        onClick = {
                            val bgStart = ctx.startModelDownload
                            if (bgStart != null) {
                                bgStart(pack)
                            } else {
                                val loader = ctx.modelPackLoader ?: return@PrimaryButton
                                localInstallingId = pack.modelId
                                localInstallJob = ctx.scope.launch {
                                    try {
                                        if (!ctx.controller.modelManager.checkFit(pack)) return@launch
                                        val source = loader.invoke(pack) ?: return@launch
                                        try {
                                            ctx.controller.installModel(pack, source.path)
                                        } finally {
                                            source.release()
                                        }
                                    } catch (_: app.vezuna.llm.ModelOperationFailure) {
                                        // Already published inline by InstalledModelManager.
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } finally {
                                        localInstallingId = null
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !superseded && !modelState.busy && installingId == null,
                        icon = Res.drawable.ic_download,
                    )
                    !installed -> Text(vitaText(L10nKey.AWAITING_NATIVE_STORE_LOADER), style = MaterialTheme.typography.bodyMedium)
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                        if (!loaded || modelState.selection == SavedModelSelection.Unknown) {
                            PrimaryButton(
                                text = vitaText(if (modelState.selectedModelId == pack.modelId) L10nKey.LOAD_SELECTED_MODEL else L10nKey.SWITCH_MODEL),
                                onClick = {
                                    ctx.scope.launch {
                                        consumeModelFailure { ctx.controller.modelManager.select(pack.modelId) }
                                        if (cloudStore != null && cloudConfig?.mode == AiBackendMode.CLOUD) {
                                            cloudStore.save(cloudConfig.copy(mode = AiBackendMode.LOCAL))
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !superseded && !modelState.busy,
                            )
                        }
                        SecondaryButton(
                            text = vitaText(L10nKey.DELETE),
                            onClick = { deleting = pack },
                            modifier = Modifier.weight(1f),
                            enabled = !superseded && !modelState.busy,
                            icon = Res.drawable.ic_trash,
                        )
                    }
                }
            }
        }
    }

    Text(
        vitaText(L10nKey.MODEL_SECURITY_NOTICE),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )

    deleting?.let { pack ->
        ConfirmDialog(
            title = vitaText(L10nKey.DELETE_MODEL_TITLE, pack.displayName),
            body = vitaText(L10nKey.DELETE_MODEL_BODY),
            confirmLabel = vitaText(L10nKey.DELETE),
            onConfirm = {
                deleting = null
                ctx.scope.launch { consumeModelFailure { ctx.controller.modelManager.delete(pack.modelId) } }
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun SpecPill(text: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

private suspend fun consumeModelFailure(action: suspend () -> Unit) {
    try {
        action()
    } catch (canceled: CancellationException) {
        throw canceled
    } catch (_: app.vezuna.llm.ModelOperationFailure) {
        // Already published by the manager.
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CloudModelPickerSheet(
    task: AiTaskType,
    models: List<CloudModelInfo>,
    liveLoaded: Boolean,
    refreshing: Boolean,
    currentModelId: String,
    onRefreshModels: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var selectedTier by remember { mutableStateOf<CloudModelTier?>(null) }
    var manualId by remember { mutableStateOf(currentModelId) }

    val filtered = remember(models, query, selectedTier) {
        val q = query.trim().lowercase()
        models.filter { item ->
            (selectedTier == null || item.tier == selectedTier) &&
                (q.isEmpty() || item.id.lowercase().contains(q) || item.displayName.lowercase().contains(q))
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = VezunaTokens.Gutter, vertical = VezunaTokens.SpaceSm),
            verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(vitaText(L10nKey.CLOUD_AI_PICKER_TITLE), style = MaterialTheme.typography.titleLarge)
                    Text(
                        vitaText(taskTitleKey(task)) + " · " + vitaText(taskSubtitleKey(task)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRefreshModels, enabled = !refreshing) {
                    if (refreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            painterResource(Res.drawable.ic_refresh),
                            contentDescription = vitaText(L10nKey.CLOUD_AI_FETCH_MODELS),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            if (liveLoaded) {
                Text(
                    vitaText(L10nKey.AI_LIVE_MODELS_COUNT, models.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(vitaText(L10nKey.CLOUD_AI_PICKER_SEARCH)) },
                singleLine = true,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
            ) {
                FilterChip(selected = selectedTier == null, onClick = { selectedTier = null }, label = { Text(vitaText(L10nKey.CLOUD_AI_TIER_ALL)) })
                FilterChip(selected = selectedTier == CloudModelTier.FAST, onClick = { selectedTier = CloudModelTier.FAST }, label = { Text(vitaText(L10nKey.CLOUD_AI_TIER_FAST)) })
                FilterChip(selected = selectedTier == CloudModelTier.BALANCED, onClick = { selectedTier = CloudModelTier.BALANCED }, label = { Text(vitaText(L10nKey.CLOUD_AI_TIER_BALANCED)) })
                FilterChip(selected = selectedTier == CloudModelTier.REASONING, onClick = { selectedTier = CloudModelTier.REASONING }, label = { Text(vitaText(L10nKey.CLOUD_AI_TIER_REASONING)) })
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
            ) {
                items(filtered, key = { it.id }) { item ->
                    val isSelected = item.id == currentModelId
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onSelect(item.id) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = VezunaTokens.RowHeight).padding(horizontal = VezunaTokens.SpaceMd, vertical = VezunaTokens.SpaceSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.displayName, style = MaterialTheme.typography.titleSmall)
                                if (item.displayName != item.id) {
                                    Text(item.id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            StatusTag(vitaText(tierLabelKey(item.tier)), StatusKind.INFO)
                            if (isSelected) {
                                Icon(painterResource(Res.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(bottom = VezunaTokens.SpaceMd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
            ) {
                OutlinedTextField(
                    value = manualId,
                    onValueChange = { manualId = it },
                    modifier = Modifier.weight(1f),
                    label = { Text(vitaText(L10nKey.CLOUD_AI_MODEL_LABEL)) },
                    singleLine = true,
                )
                PrimaryButton(
                    text = vitaText(L10nKey.DONE_ACTION),
                    onClick = { if (manualId.isNotBlank()) onSelect(manualId.trim()) },
                    enabled = manualId.isNotBlank(),
                )
            }
        }
    }
}

internal fun taskTitleKey(task: AiTaskType): L10nKey = when (task) {
    AiTaskType.QUICK_CHAT -> L10nKey.CLOUD_AI_TASK_QUICK
    AiTaskType.LAB_ANALYSIS -> L10nKey.CLOUD_AI_TASK_ANALYSIS
    AiTaskType.DOCUMENT_SUMMARY -> L10nKey.CLOUD_AI_TASK_SUMMARY
}

internal fun taskSubtitleKey(task: AiTaskType): L10nKey = when (task) {
    AiTaskType.QUICK_CHAT -> L10nKey.CLOUD_AI_TASK_QUICK_SUB
    AiTaskType.LAB_ANALYSIS -> L10nKey.CLOUD_AI_TASK_ANALYSIS_SUB
    AiTaskType.DOCUMENT_SUMMARY -> L10nKey.CLOUD_AI_TASK_SUMMARY_SUB
}

private fun tierLabelKey(tier: CloudModelTier): L10nKey = when (tier) {
    CloudModelTier.FAST -> L10nKey.CLOUD_AI_TIER_FAST
    CloudModelTier.BALANCED -> L10nKey.CLOUD_AI_TIER_BALANCED
    CloudModelTier.REASONING -> L10nKey.CLOUD_AI_TIER_REASONING
}
