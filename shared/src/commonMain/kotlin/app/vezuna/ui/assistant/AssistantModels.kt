package app.vezuna.ui.assistant

import app.vezuna.ui.components.clearOfNavigationBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import app.vezuna.llm.AiBackendMode
import app.vezuna.llm.CloudAiConfig
import app.vezuna.llm.CloudAiConfigStore
import app.vezuna.llm.CloudProvider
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
import vezuna.shared.generated.resources.ic_info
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
            if (modelState.busy || installingId != null) ProgressState(vitaText(if (installingId != null) L10nKey.MODEL_INSTALLING else L10nKey.VERIFYING_OR_LOADING_MODEL))
            if (modelState.catalog.packs.isEmpty() && modelState.catalogError == null) {
                EmptyState(Res.drawable.ill_model_download, vitaText(L10nKey.NO_STORE_MODEL_PACKS), vitaText(L10nKey.NO_STORE_MODEL_PACKS_EXPLANATION))
            }
            modelState.catalog.packs.forEach { pack ->
                val installed = modelState.installed.any { it.pack.modelId == pack.modelId }
                val loaded = readyModelId == pack.modelId
                val installing = installingId == pack.modelId
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(VezunaTokens.SpaceMd), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                        Text(pack.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                            verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                        ) {
                            StatusTag(
                                vitaText(if (loaded) L10nKey.LOADED else if (installed) L10nKey.MODEL_INSTALLED else L10nKey.MODEL_AVAILABLE),
                                if (installed) StatusKind.CONFIRMED else StatusKind.INFO,
                            )
                            pack.licenseLabel?.let { StatusTag(it, StatusKind.INFO) }
                        }
                        Text(
                            vitaText(L10nKey.MODEL_SIZE_SPEC, pack.sizeBytes / 1_000_000, pack.minimumRamBytes / 1_000_000, pack.maximumContextLength),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        when {
                            installing -> SecondaryButton(vitaText(L10nKey.CANCEL_MODEL_INSTALL), { installJob?.cancel() }, Modifier.fillMaxWidth(), icon = Res.drawable.ic_close)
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
                CloudAiSection(store = store, onSaved = { })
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudAiSection(store: CloudAiConfigStore, onSaved: () -> Unit) {
    val saved by store.state.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var mode by remember { mutableStateOf(saved.mode) }
    var provider by remember { mutableStateOf(saved.provider) }
    var anthropicKey by remember { mutableStateOf(saved.anthropicApiKey) }
    var anthropicModel by remember { mutableStateOf(saved.anthropicModel) }
    var openaiKey by remember { mutableStateOf(saved.openaiApiKey) }
    var openaiModel by remember { mutableStateOf(saved.openaiModel) }
    var customUrl by remember { mutableStateOf(saved.customEndpointUrl) }
    var customKey by remember { mutableStateOf(saved.customApiKey) }
    var customModel by remember { mutableStateOf(saved.customModel) }
    var consent by remember { mutableStateOf(saved.consentAccepted) }
    var showKey by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(saved) {
        mode = saved.mode
        provider = saved.provider
        anthropicKey = saved.anthropicApiKey
        anthropicModel = saved.anthropicModel
        openaiKey = saved.openaiApiKey
        openaiModel = saved.openaiModel
        customUrl = saved.customEndpointUrl
        customKey = saved.customApiKey
        customModel = saved.customModel
        consent = saved.consentAccepted
    }

    SectionHeading(vitaText(L10nKey.CLOUD_AI_SECTION_TITLE))
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(VezunaTokens.SpaceMd), verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSmd)) {
            Text(vitaText(L10nKey.CLOUD_AI_SECTION_SUBTITLE), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                FilterChip(selected = mode == AiBackendMode.LOCAL, onClick = { mode = AiBackendMode.LOCAL }, label = { Text(vitaText(L10nKey.CLOUD_AI_MODE_LOCAL)) })
                FilterChip(selected = mode == AiBackendMode.CLOUD, onClick = { mode = AiBackendMode.CLOUD }, label = { Text(vitaText(L10nKey.CLOUD_AI_MODE_CLOUD)) })
            }
            if (mode == AiBackendMode.CLOUD) {
                Text(vitaText(L10nKey.CLOUD_AI_PROVIDER_LABEL), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                    CloudProvider.entries.forEach { candidate ->
                        FilterChip(
                            selected = provider == candidate,
                            onClick = { provider = candidate },
                            label = { Text(candidate.displayName) },
                        )
                    }
                }
                if (provider.presetModels.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs)) {
                        provider.presetModels.forEach { preset ->
                            val currentModel = if (provider == CloudProvider.ANTHROPIC) anthropicModel else openaiModel
                            FilterChip(
                                selected = currentModel == preset,
                                onClick = {
                                    if (provider == CloudProvider.ANTHROPIC) anthropicModel = preset else openaiModel = preset
                                },
                                label = { Text(preset) },
                            )
                        }
                    }
                }
                if (provider == CloudProvider.CUSTOM) {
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
                    value = when (provider) {
                        CloudProvider.ANTHROPIC -> anthropicModel
                        CloudProvider.OPENAI -> openaiModel
                        CloudProvider.CUSTOM -> customModel
                    },
                    onValueChange = { value ->
                        when (provider) {
                            CloudProvider.ANTHROPIC -> anthropicModel = value
                            CloudProvider.OPENAI -> openaiModel = value
                            CloudProvider.CUSTOM -> customModel = value
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(vitaText(L10nKey.CLOUD_AI_MODEL_LABEL)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = when (provider) {
                        CloudProvider.ANTHROPIC -> anthropicKey
                        CloudProvider.OPENAI -> openaiKey
                        CloudProvider.CUSTOM -> customKey
                    },
                    onValueChange = { value ->
                        when (provider) {
                            CloudProvider.ANTHROPIC -> anthropicKey = value
                            CloudProvider.OPENAI -> openaiKey = value
                            CloudProvider.CUSTOM -> customKey = value
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_LABEL)) },
                    placeholder = { Text(vitaText(L10nKey.CLOUD_AI_API_KEY_HINT)) },
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TertiaryButton(vitaText(if (showKey) L10nKey.PASSPHRASE_HIDE else L10nKey.PASSPHRASE_SHOW), { showKey = !showKey })
                    },
                    singleLine = true,
                )
                Row(
                    Modifier.fillMaxWidth().toggleable(consent, role = Role.Checkbox, onValueChange = { consent = it }).heightIn(min = VezunaTokens.TouchTarget),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                ) {
                    Checkbox(consent, onCheckedChange = null)
                    Text(vitaText(L10nKey.CLOUD_AI_CONSENT_LABEL), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
            val savedMsg = vitaText(L10nKey.CLOUD_AI_SAVED)
            Row(horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm)) {
                PrimaryButton(
                    vitaText(L10nKey.CLOUD_AI_SAVE),
                    {
                        val updated = CloudAiConfig(
                            mode = mode,
                            provider = provider,
                            anthropicApiKey = anthropicKey.trim(),
                            anthropicModel = anthropicModel.trim().ifEmpty { CloudProvider.ANTHROPIC.defaultModel },
                            openaiApiKey = openaiKey.trim(),
                            openaiModel = openaiModel.trim().ifEmpty { CloudProvider.OPENAI.defaultModel },
                            customEndpointUrl = customUrl.trim(),
                            customApiKey = customKey.trim(),
                            customModel = customModel.trim(),
                            consentAccepted = consent,
                        )
                        scope.launch {
                            store.save(updated)
                            statusNotice = savedMsg
                            onSaved()
                        }
                    },
                    Modifier.weight(1f),
                )
                if (saved.anthropicApiKey.isNotBlank() || saved.openaiApiKey.isNotBlank() || saved.customApiKey.isNotBlank()) {
                    SecondaryButton(
                        vitaText(L10nKey.CLOUD_AI_CLEAR_KEYS),
                        {
                            scope.launch {
                                store.clearKeys()
                                statusNotice = savedMsg
                            }
                        },
                    )
                }
            }
            statusNotice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        }
    }
}
