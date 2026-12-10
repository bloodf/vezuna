package app.vezuna.ui.assistant

import app.vezuna.ui.components.clearOfNavigationBar
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import app.vezuna.llm.OpenAiAuthMethod
import app.vezuna.localization.VitaMessageException
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import vezuna.shared.generated.resources.ic_check
import vezuna.shared.generated.resources.ic_chevron_down
import vezuna.shared.generated.resources.ic_chevron_right
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import app.vezuna.llm.ModelDownloadStatus
import app.vezuna.llm.ModelPack
import app.vezuna.ui.components.SectionHeading
import app.vezuna.ui.components.TertiaryButton
import app.vezuna.localization.L10nKey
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
import app.vezuna.ui.components.StatusKind
import app.vezuna.ui.components.StatusTag
import app.vezuna.ui.nav.RouteContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ic_close
import vezuna.shared.generated.resources.ic_download
import vezuna.shared.generated.resources.ic_external_link
import vezuna.shared.generated.resources.ic_info
import vezuna.shared.generated.resources.ic_logout
import vezuna.shared.generated.resources.ic_trash
import vezuna.shared.generated.resources.ill_model_download

/**
 * Local model management over the real [app.vezuna.llm.InstalledModelManager] state. The catalog is empty by
 * default, which is a truthful "not available yet" state. Store delivery (and its confirmation dialog) is system UI.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistantModels(ctx: RouteContext) {
    val modelState by ctx.controller.modelManager.state.collectAsState()
    val ownerStatus = ctx.controller.modelManager.ownerStatus?.collectAsState()?.value
    val readyModelId = ctx.controller.modelManager.readyModelId(ownerStatus)
    val superseded = ownerStatus == app.vezuna.llm.EngineOwnerStatus.Superseded
    var installingId by remember { mutableStateOf<String?>(null) }
    var installJob by remember { mutableStateOf<Job?>(null) }
    var deleting by remember { mutableStateOf<ModelPack?>(null) }
    FocusedTaskScaffold(title = vitaText(L10nKey.LOCAL_GGUF_MODELS), onBack = ctx::back) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).clearOfNavigationBar().padding(horizontal = VezunaTokens.Gutter, vertical = VezunaTokens.SpaceMd),
            verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceMd),
        ) {
            Text(vitaText(L10nKey.MODELS_SUBTITLE), style = MaterialTheme.typography.bodyLarge)
            Text(
                vitaText(L10nKey.MODEL_SECURITY_NOTICE),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            modelState.error?.let { ListRow(vitaText(L10nKey.MODEL_ACTION_FAILED), supporting = it.resolve(), leadingIcon = Res.drawable.ic_info) }
            if (modelState.selection == app.vezuna.llm.SavedModelSelection.Unknown) Text(vitaText(L10nKey.MODEL_SELECTION_UNCONFIRMED))
            if (superseded) Text(vitaText(L10nKey.MODEL_SESSION_SUPERSEDED))
            SecondaryButton(vitaText(L10nKey.REFRESH_MODELS), {
                ctx.scope.launch { consumeModelFailure { ctx.controller.modelManager.refresh() } }
            }, enabled = !superseded && !modelState.busy && installingId == null)
            modelState.catalogError?.let { ListRow(it.resolve(), leadingIcon = Res.drawable.ic_info) }
            if (modelState.busy && installingId == null) ProgressState(vitaText(L10nKey.VERIFYING_OR_LOADING_MODEL))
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
                    Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = if (recommended) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                ) {
                    Column(Modifier.padding(VezunaTokens.SpaceMd), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                        Text(pack.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                            verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                        ) {
                            if (recommended) {
                                StatusTag(vitaText(L10nKey.MODEL_RECOMMENDED_BADGE), StatusKind.CONFIRMED)
                            }
                            StatusTag(
                                vitaText(if (loaded) L10nKey.LOADED else if (installed) L10nKey.MODEL_INSTALLED else L10nKey.MODEL_AVAILABLE),
                                if (installed) StatusKind.CONFIRMED else StatusKind.INFO,
                            )
                            pack.licenseLabel?.let { StatusTag(it, StatusKind.INFO) }
                        }
                        if (recommended && modelState.deviceRamGb != null) {
                            Text(
                                vitaText(L10nKey.MODEL_RECOMMENDED_REASON, modelState.deviceRamGb!!),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            vitaText(L10nKey.MODEL_SIZE_SPEC, pack.sizeBytes / 1_000_000, pack.minimumRamBytes / 1_000_000, pack.maximumContextLength),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                SecondaryButton(vitaText(L10nKey.CANCEL_MODEL_INSTALL), { installJob?.cancel() }, Modifier.fillMaxWidth(), icon = Res.drawable.ic_close)
                            }
                            !installed && ctx.modelPackLoader != null -> PrimaryButton(
                                vitaText(if (pack.androidAssetPackId != null) L10nKey.INSTALL_VERIFIED_STORE_PACK else L10nKey.MODEL_DOWNLOAD_VERIFIED),
                                {
                                installingId = pack.modelId
                                installJob = ctx.scope.launch {
                                    try {
                                        if (!ctx.controller.modelManager.checkFit(pack)) return@launch
                                        // Store dialog dismissed or pack unavailable: nothing was installed, the button simply returns.
                                        val source = ctx.modelPackLoader.invoke(pack) ?: return@launch
                                        try {
                                            ctx.controller.installModel(pack, source.path)
                                        } finally {
                                            source.release()
                                        }
                                    } catch (_: app.vezuna.llm.ModelOperationFailure) {
                                        // The manager already published the expected failure inline.
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } finally {
                                        installingId = null
                                    }
                                }
                            }, Modifier.fillMaxWidth(), enabled = !superseded && !modelState.busy && installingId == null, icon = Res.drawable.ic_download)
                            !installed -> Text(vitaText(L10nKey.AWAITING_NATIVE_STORE_LOADER), style = MaterialTheme.typography.bodyMedium)
                            else -> Row(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                                if (!loaded || modelState.selection == app.vezuna.llm.SavedModelSelection.Unknown) {
                                    PrimaryButton(
                                        vitaText(if (modelState.selectedModelId == pack.modelId) L10nKey.LOAD_SELECTED_MODEL else L10nKey.SWITCH_MODEL),
                                        { ctx.scope.launch { consumeModelFailure { ctx.controller.modelManager.select(pack.modelId) } } },
                                        Modifier.weight(1f),
                                        enabled = !superseded && !modelState.busy,
                                    )
                                }
                                SecondaryButton(vitaText(L10nKey.DELETE), { deleting = pack }, Modifier.weight(1f), enabled = !superseded && !modelState.busy, icon = Res.drawable.ic_trash)
                            }
                        }
                    }
                }
            }
            ctx.controller.cloudAi?.let { store ->
                CloudAiSection(
                    store = store,
                    onChatGptSignIn = ctx.onChatGptSignIn,
                    onSaved = { },
                )
            }
        }
        deleting?.let { pack ->
            ConfirmDialog(
                title = vitaText(L10nKey.DELETE_MODEL_TITLE, pack.displayName),
                body = vitaText(L10nKey.DELETE_MODEL_BODY),
                confirmLabel = vitaText(L10nKey.DELETE),
                onConfirm = { deleting = null; ctx.scope.launch { consumeModelFailure { ctx.controller.modelManager.delete(pack.modelId) } } },
                onDismiss = { deleting = null },
            )
        }
    }
}

private suspend fun consumeModelFailure(action: suspend () -> Unit) {
    try { action() }
    catch (canceled: CancellationException) { throw canceled }
    catch (_: app.vezuna.llm.ModelOperationFailure) { /* Already published by the manager. */ }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun CloudAiSection(
    store: CloudAiConfigStore,
    onChatGptSignIn: (suspend () -> CloudAiConfig)?,
    onSaved: () -> Unit,
) {
    val saved by store.state.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var selectedApiProvider by remember { mutableStateOf(if (saved.isUsingChatGptOAuth) CloudProvider.GEMINI else saved.provider) }
    var anthropicKey by remember { mutableStateOf(saved.anthropicApiKey) }
    var openaiKey by remember { mutableStateOf(saved.openaiApiKey) }
    var geminiKey by remember { mutableStateOf(saved.geminiApiKey) }
    var customUrl by remember { mutableStateOf(saved.customEndpointUrl) }
    var customKey by remember { mutableStateOf(saved.customApiKey) }
    var customModel by remember { mutableStateOf(saved.customModel) }
    var showKey by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var tasksExpanded by remember { mutableStateOf(false) }

    var fetchedByProvider by remember { mutableStateOf<Map<CloudProvider, List<CloudModelInfo>>>(emptyMap()) }
    var connecting by remember { mutableStateOf(false) }
    var fetchErrorKey by remember { mutableStateOf<L10nKey?>(null) }
    var pickerTask by remember { mutableStateOf<AiTaskType?>(null) }
    var signingInChatGpt by remember { mutableStateOf(false) }
    var signInJob by remember { mutableStateOf<Job?>(null) }
    var oauthErrorKey by remember { mutableStateOf<L10nKey?>(null) }

    LaunchedEffect(saved) {
        anthropicKey = saved.anthropicApiKey
        openaiKey = saved.openaiApiKey
        geminiKey = saved.geminiApiKey
        customUrl = saved.customEndpointUrl
        customKey = saved.customApiKey
        customModel = saved.customModel
    }

    val currentApiKey = when (selectedApiProvider) {
        CloudProvider.ANTHROPIC -> anthropicKey
        CloudProvider.OPENAI -> openaiKey
        CloudProvider.GEMINI -> geminiKey
        CloudProvider.CUSTOM -> customKey
    }

    suspend fun connectAndFetch(baseConfig: CloudAiConfig, noticeText: String) {
        connecting = true
        fetchErrorKey = null
        try {
            var toSave = baseConfig
            runCatching {
                val models = CloudModelCatalogFetcher.fetchModels(
                    provider = baseConfig.provider,
                    apiKey = baseConfig.activeApiKey,
                    customEndpointUrl = baseConfig.customEndpointUrl,
                )
                if (models.isNotEmpty()) {
                    fetchedByProvider = fetchedByProvider + (baseConfig.provider to models)
                    toSave = baseConfig.withAutoAssignedTasks(models)
                }
            }
            store.save(toSave)
            statusNotice = noticeText
            onSaved()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: VitaMessageException) {
            fetchErrorKey = err.userText.key
        } catch (_: Throwable) {
            fetchErrorKey = L10nKey.CLOUD_AI_FETCH_MODELS_FAILED
        } finally {
            connecting = false
        }
    }

    val liveModels = fetchedByProvider[saved.provider].orEmpty()
    val pickerModels = if (liveModels.isNotEmpty()) liveModels else CloudModelCatalogFetcher.presetModelsFor(saved.provider)
    val signedInMsg = vitaText(L10nKey.CLOUD_AI_CHATGPT_SIGNED_IN_NOTICE)
    val signedOutMsg = vitaText(L10nKey.CLOUD_AI_CHATGPT_SIGNED_OUT_NOTICE)
    val savedMsg = vitaText(L10nKey.CLOUD_AI_SAVED)

    SectionHeading(vitaText(L10nKey.CLOUD_AI_SECTION_TITLE))
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(VezunaTokens.SpaceMd), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSmd)) {
            Text(vitaText(L10nKey.CLOUD_AI_SECTION_SUBTITLE), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // Active Cloud AI status card (when connected via ChatGPT or API key)
            if (saved.isReadyForCloud) {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Column(Modifier.padding(VezunaTokens.SpaceMd), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                            Icon(
                                painterResource(providerBrandIcon(saved.provider)),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                val brandTitle = if (saved.isUsingChatGptOAuth) "ChatGPT" else saved.provider.displayName
                                Text("$brandTitle · ${saved.modelForTask(saved.activeTask)}", style = MaterialTheme.typography.titleSmall)
                                if (saved.isUsingChatGptOAuth) {
                                    val account = saved.chatGptAccountEmail.ifBlank { saved.chatGptAccountName }
                                    Text(
                                        if (account.isNotBlank()) vitaText(L10nKey.CLOUD_AI_CHATGPT_CONNECTED_AS, account) else vitaText(L10nKey.CLOUD_AI_CHATGPT_CONNECTED),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            StatusTag(vitaText(L10nKey.LOADED), StatusKind.CONFIRMED)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs)) {
                            SecondaryButton(
                                text = vitaText(L10nKey.CLOUD_AI_USE_OFFLINE),
                                onClick = {
                                    scope.launch {
                                        store.save(saved.copy(mode = AiBackendMode.LOCAL))
                                        statusNotice = savedMsg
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
                                            fetchedByProvider = fetchedByProvider - CloudProvider.OPENAI
                                            statusNotice = signedOutMsg
                                        }
                                    },
                                    icon = Res.drawable.ic_logout,
                                )
                            }
                        }
                    }
                }
            }

            // Option 1: Instant 1-tap Continue with ChatGPT (official monochrome brand button)
            if (!saved.isChatGptSignedIn || !saved.isUsingChatGptOAuth) {
                if (onChatGptSignIn != null) {
                    ChatGptSignInButton(
                        onClick = {
                            if (saved.isChatGptSignedIn) {
                                scope.launch {
                                    connectAndFetch(
                                        saved.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.OPENAI, openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH, consentAccepted = true),
                                        signedInMsg,
                                    )
                                }
                            } else {
                                oauthErrorKey = null
                                signingInChatGpt = true
                                signInJob = scope.launch {
                                    try {
                                        val updated = onChatGptSignIn()
                                        connectAndFetch(updated, signedInMsg)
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
                    Text(vitaText(L10nKey.CLOUD_AI_CHATGPT_DESCRIPTION), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                oauthErrorKey?.let { errKey ->
                    Text(vitaText(errKey), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }

            // Option 2: Branded API Key quick-connect (Google Gemini, Anthropic Claude, OpenAI API, Custom)
            HorizontalDivider()
            Text(vitaText(L10nKey.CLOUD_AI_OR_API_KEY), style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
            ) {
                CloudProvider.entries.forEach { candidate ->
                    FilterChip(
                        selected = selectedApiProvider == candidate,
                        onClick = {
                            selectedApiProvider = candidate
                            fetchErrorKey = null
                        },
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
            if (selectedApiProvider == CloudProvider.CUSTOM) {
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(vitaText(L10nKey.CLOUD_AI_ENDPOINT_LABEL)) },
                    placeholder = { Text(vitaText(L10nKey.CLOUD_AI_ENDPOINT_HINT)) },
                    singleLine = true,
                )
            }
            OutlinedTextField(
                value = currentApiKey,
                onValueChange = { value ->
                    when (selectedApiProvider) {
                        CloudProvider.ANTHROPIC -> anthropicKey = value
                        CloudProvider.OPENAI -> openaiKey = value
                        CloudProvider.GEMINI -> geminiKey = value
                        CloudProvider.CUSTOM -> customKey = value
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_LABEL)) },
                placeholder = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_HINT)) },
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TertiaryButton(vitaText(if (showKey) L10nKey.ACTION_HIDE else L10nKey.ACTION_SHOW), { showKey = !showKey })
                },
                singleLine = true,
            )
            Text(
                vitaText(L10nKey.CLOUD_AI_CONSENT_INLINE, selectedApiProvider.displayName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val canConnectApi = when (selectedApiProvider) {
                CloudProvider.CUSTOM -> customUrl.trim().isNotEmpty()
                else -> currentApiKey.trim().isNotEmpty()
            }
            BrandedProviderButton(
                provider = selectedApiProvider,
                label = vitaText(L10nKey.CLOUD_AI_CONNECT_PROVIDER, selectedApiProvider.displayName),
                onClick = {
                    val base = when (selectedApiProvider) {
                        CloudProvider.ANTHROPIC -> saved.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.ANTHROPIC, anthropicApiKey = anthropicKey.trim(), consentAccepted = true)
                        CloudProvider.OPENAI -> saved.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.OPENAI, openAiAuthMethod = OpenAiAuthMethod.API_KEY, openaiApiKey = openaiKey.trim(), consentAccepted = true)
                        CloudProvider.GEMINI -> saved.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.GEMINI, geminiApiKey = geminiKey.trim(), consentAccepted = true)
                        CloudProvider.CUSTOM -> saved.copy(mode = AiBackendMode.CLOUD, provider = CloudProvider.CUSTOM, customEndpointUrl = customUrl.trim(), customApiKey = customKey.trim(), customModel = customModel.trim(), consentAccepted = true)
                    }
                    scope.launch { connectAndFetch(base, savedMsg) }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = canConnectApi && !connecting,
                loading = connecting,
            )
            fetchErrorKey?.let { errKey ->
                Text(vitaText(errKey), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            // Collapsible Models-per-task picker when Cloud AI is active
            if (saved.isReadyForCloud) {
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { tasksExpanded = !tasksExpanded }.heightIn(min = VezunaTokens.TouchTarget),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(vitaText(L10nKey.CLOUD_AI_ADVANCED_TASKS), style = MaterialTheme.typography.titleSmall)
                    Icon(
                        painterResource(if (tasksExpanded) Res.drawable.ic_chevron_down else Res.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
                AnimatedVisibility(visible = tasksExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs)) {
                        AiTaskType.entries.forEach { task ->
                            val assignedModel = saved.modelForTask(task).ifBlank { vitaText(L10nKey.CLOUD_AI_PICKER_TITLE) }
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { pickerTask = task },
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = VezunaTokens.RowHeight).padding(horizontal = VezunaTokens.SpaceMd, vertical = VezunaTokens.SpaceSm),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(vitaText(taskTitleKey(task)), style = MaterialTheme.typography.titleSmall)
                                        Text(vitaText(taskSubtitleKey(task)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(assignedModel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Icon(painterResource(Res.drawable.ic_chevron_right), contentDescription = null)
                                }
                            }
                        }
                    }
                }
            }

            if (saved.anthropicApiKey.isNotBlank() || saved.openaiApiKey.isNotBlank() || saved.geminiApiKey.isNotBlank() || saved.customApiKey.isNotBlank() || saved.isChatGptSignedIn) {
                SecondaryButton(
                    vitaText(L10nKey.CLOUD_AI_CLEAR_KEYS),
                    {
                        scope.launch {
                            if (saved.isChatGptSignedIn) ChatGptOAuth.revokeToken(saved)
                            store.clearKeys()
                            fetchedByProvider = emptyMap()
                            statusNotice = savedMsg
                        }
                    },
                    Modifier.fillMaxWidth(),
                )
            }
            statusNotice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        }
    }

    pickerTask?.let { task ->
        CloudModelPickerSheet(
            task = task,
            models = pickerModels,
            currentModelId = saved.modelForTask(task),
            onSelect = { chosen ->
                val updated = saved.withTaskModel(task, chosen).let { cfg ->
                    if (saved.provider == CloudProvider.CUSTOM && cfg.customModel.isBlank()) cfg.copy(customModel = chosen) else cfg
                }
                scope.launch { store.save(updated) }
                pickerTask = null
            },
            onDismiss = { pickerTask = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CloudModelPickerSheet(
    task: AiTaskType,
    models: List<CloudModelInfo>,
    currentModelId: String,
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
            Text(vitaText(L10nKey.CLOUD_AI_PICKER_TITLE), style = MaterialTheme.typography.titleLarge)
            Text(vitaText(taskTitleKey(task)) + " · " + vitaText(taskSubtitleKey(task)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        shape = MaterialTheme.shapes.medium,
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
