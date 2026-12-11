package app.vezuna.ui.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vezuna.domain.ChatMessage
import app.vezuna.domain.ConfirmationStatus
import app.vezuna.domain.LabObservation
import app.vezuna.llm.AiBackendMode
import app.vezuna.llm.AiScreenContext
import app.vezuna.llm.AiTaskType
import app.vezuna.llm.CloudAiConfig
import app.vezuna.localization.L10nKey
import app.vezuna.localization.formatUiDate
import app.vezuna.localization.message
import app.vezuna.localization.resolve
import app.vezuna.localization.toUserText
import app.vezuna.localization.vitaText
import app.vezuna.platform.currentInstant
import app.vezuna.ui.AppScreen
import app.vezuna.ui.Category
import app.vezuna.ui.VezunaTokens
import app.vezuna.ui.components.ConfirmDialog
import app.vezuna.ui.components.EmptyState
import app.vezuna.ui.components.GroupedRows
import app.vezuna.ui.components.ListRow
import app.vezuna.ui.components.PulsingDots
import app.vezuna.ui.components.SecondaryButton
import app.vezuna.ui.components.SectionHeading
import app.vezuna.ui.components.TertiaryButton
import app.vezuna.ui.components.VezunaSheet
import app.vezuna.ui.components.contentBottomInset
import app.vezuna.ui.components.returnFocusAfter
import app.vezuna.ui.components.routeFocus
import app.vezuna.ui.nav.RouteContext
import app.vezuna.ui.vezuna
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ic_calendar
import vezuna.shared.generated.resources.ic_capsule
import vezuna.shared.generated.resources.ic_chip
import vezuna.shared.generated.resources.ic_close
import vezuna.shared.generated.resources.ic_plus
import vezuna.shared.generated.resources.ic_records
import vezuna.shared.generated.resources.ic_send
import vezuna.shared.generated.resources.ic_sparkles
import vezuna.shared.generated.resources.ic_trash
import vezuna.shared.generated.resources.ic_trends
import vezuna.shared.generated.resources.ill_assistant
import vezuna.shared.generated.resources.ill_model_download
import kotlin.time.Instant

/**
 * Dedicated AI Health Assistant tab: full-screen chat-app layout with a slim Pine header,
 * automatic full-profile health context, pre-made health assistant prompts, formatted chat
 * bubbles, a sleek pill composer above the dock/keyboard, and a context sheet for inspecting
 * shared records.
 */
@Composable
internal fun AssistantChat(ctx: RouteContext) {
    val state = ctx.state
    val controller = ctx.controller
    val catalogState by controller.modelManager.state.collectAsState()
    val ownerStatus = controller.modelManager.ownerStatus?.collectAsState()?.value
    val readyModelId = controller.modelManager.readyModelId(ownerStatus)
    val data = state.data
    val cloudConfig = controller.cloudAi?.state?.collectAsState()?.value
    val cloudActive = cloudConfig?.mode == AiBackendMode.CLOUD
    val cloudReady = cloudConfig?.isReadyForCloud == true
    val unavailable = catalogState.catalog.packs.isEmpty() && controller.cloudAi == null
    val modelReady = (cloudActive && cloudReady) || (!cloudActive && readyModelId != null)

    val draft = remember { AssistantDraft() }
    val explicitContext = ctx.activeAiContext
    LaunchedEffect(explicitContext) {
        val prefill = explicitContext?.prefillQuestion?.takeIf { it.isNotBlank() }
        if (prefill != null && draft.text.isBlank()) draft.edit(prefill)
    }

    var askJob by remember { mutableStateOf<Job?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var contextSheetOpen by remember { mutableStateOf(false) }
    var chatGptSigningIn by remember { mutableStateOf(false) }
    var quickConnectError by remember { mutableStateOf<String?>(null) }

    val confirmed = remember(data) {
        data?.observations?.filter { it.confirmation == ConfirmationStatus.CONFIRMED }.orEmpty()
    }
    val healthAssistantContext = remember(data, state.dashboard) {
        data?.let { ScreenContextResolver.forHealthAssistant(it, state.dashboard) }
    }
    val effectiveContext = explicitContext ?: healthAssistantContext
    val effectiveObservationIds = remember(state.selectedObservationIds, effectiveContext) {
        if (state.selectedObservationIds.isNotEmpty()) {
            state.selectedObservationIds
        } else {
            effectiveContext?.observationIds.orEmpty()
        }
    }
    val activeMedCount = remember(data) {
        data?.medications?.count { it.profileId == data.profile.profileId && it.active } ?: 0
    }
    val vitalsCount = remember(effectiveContext) {
        effectiveContext?.items?.count { it.category == "vital" } ?: 0
    }
    val contextBadgeCount = effectiveObservationIds.size + (effectiveContext?.items?.size ?: 0)

    val canAsk = draft.text.isNotBlank() && modelReady && !state.loading

    fun submit(promptText: String, clearDraftVersion: Long? = null) {
        if (promptText.isBlank() || !modelReady || state.loading) return
        askJob = ctx.scope.launch {
            val ok = controller.ask(
                question = promptText,
                screenContext = effectiveContext,
                observationIdsOverride = effectiveObservationIds,
            )
            if (ok && clearDraftVersion != null) draft.clearSubmitted(clearDraftVersion)
        }
    }

    val ask = {
        submit(draft.text, clearDraftVersion = draft.version)
    }

    val listState = rememberLazyListState()
    LaunchedEffect(data?.chat?.size, state.streamingAnswer) {
        val total = listState.layoutInfo.totalItemsCount
        if (total > 0 && (data?.chat?.isNotEmpty() == true || state.streamingAnswer != null)) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        ChatTopBar(
            cloudConfig = cloudConfig,
            cloudActive = cloudActive,
            cloudReady = cloudReady,
            readyModelId = readyModelId,
            contextCount = contextBadgeCount,
            hasMessages = data?.chat?.isNotEmpty() == true,
            clearEnabled = state.streamingAnswer == null && !state.loading,
            confirmClear = confirmClear,
            onOpenModels = { ctx.navigate(AppScreen.Models) },
            onOpenContext = { contextSheetOpen = true },
            onClearChat = { confirmClear = true },
        )

        val bgStatus = ctx.modelDownloadStatus
        val bgDownloading = ctx.downloadingModelId != null || bgStatus !is app.vezuna.llm.ModelDownloadStatus.Idle
        if (bgDownloading) {
            val pct = (bgStatus as? app.vezuna.llm.ModelDownloadStatus.Downloading)?.progressPercent
            val label = when (bgStatus) {
                is app.vezuna.llm.ModelDownloadStatus.Downloading -> vitaText(L10nKey.MODEL_DOWNLOADING_PERCENT, bgStatus.progressPercent)
                is app.vezuna.llm.ModelDownloadStatus.WaitingForWifi -> vitaText(L10nKey.MODEL_WAITING_WIFI)
                is app.vezuna.llm.ModelDownloadStatus.Checking -> vitaText(L10nKey.MODEL_INSTALLING)
                app.vezuna.llm.ModelDownloadStatus.Idle -> vitaText(L10nKey.MODEL_VERIFYING)
            }
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = VezunaTokens.Gutter, vertical = VezunaTokens.SpaceXs),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        ctx.cancelModelDownload?.let { cancel ->
                            TertiaryButton(vitaText(L10nKey.CANCEL), cancel)
                        }
                    }
                    if (pct != null) {
                        LinearProgressIndicator(
                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)))
                    }
                }
            }
        }

        if (data == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(
                    Res.drawable.ill_assistant,
                    vitaText(L10nKey.NO_CHAT),
                    vitaText(L10nKey.SELECT_PROFILE_FIRST),
                    Modifier.padding(VezunaTokens.Gutter),
                )
            }
            return@Column
        }

        if (unavailable) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = contentBottomInset()), contentAlignment = Alignment.Center) {
                val catalogError = catalogState.catalogError
                if (catalogError != null) {
                    ListRow(catalogError.resolve(), leadingIcon = Res.drawable.ic_chip, modifier = Modifier.padding(VezunaTokens.Gutter))
                } else {
                    EmptyState(
                        Res.drawable.ill_model_download,
                        vitaText(L10nKey.NO_STORE_MODEL_PACKS),
                        vitaText(L10nKey.NO_STORE_MODEL_PACKS_EXPLANATION),
                        Modifier.padding(VezunaTokens.Gutter),
                    )
                }
            }
            return@Column
        }

        val starterCards = listOf(
            StarterPrompt(
                title = vitaText(L10nKey.AI_PROMPT_LABS_TITLE),
                query = vitaText(L10nKey.AI_PROMPT_LABS_QUERY),
                icon = Res.drawable.ic_records,
                category = Category.RECORDS,
            ),
            StarterPrompt(
                title = vitaText(L10nKey.AI_PROMPT_MEDS_TITLE),
                query = vitaText(L10nKey.AI_PROMPT_MEDS_QUERY),
                icon = Res.drawable.ic_capsule,
                category = Category.CARE,
            ),
            StarterPrompt(
                title = vitaText(L10nKey.AI_PROMPT_VITALS_TITLE),
                query = vitaText(L10nKey.AI_PROMPT_VITALS_QUERY),
                icon = Res.drawable.ic_trends,
                category = Category.TRENDS,
            ),
            StarterPrompt(
                title = vitaText(L10nKey.AI_PROMPT_DOCTOR_TITLE),
                query = vitaText(L10nKey.AI_PROMPT_DOCTOR_QUERY),
                icon = Res.drawable.ic_calendar,
                category = Category.ACTIVITY,
            ),
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (catalogState.selection == app.vezuna.llm.SavedModelSelection.Unknown) {
                item(key = "selection-warning") {
                    Text(
                        vitaText(L10nKey.MODEL_SELECTION_UNCONFIRMED),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (ownerStatus == app.vezuna.llm.EngineOwnerStatus.Superseded) {
                item(key = "owner-warning") {
                    Text(
                        vitaText(L10nKey.MODEL_SESSION_SUPERSEDED),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (data.chat.isEmpty() && state.streamingAnswer == null) {
                item(key = "welcome-header") {
                    ChatWelcomeHeader()
                }
                if (!modelReady) {
                    item(key = "quick-connect") {
                        QuickConnectCard(
                            onChatGptSignIn = ctx.onChatGptSignIn,
                            chatGptSigningIn = chatGptSigningIn,
                            errorText = quickConnectError,
                            onTriggerChatGpt = {
                                val signIn = ctx.onChatGptSignIn ?: return@QuickConnectCard
                                val cloudStore = controller.cloudAi ?: return@QuickConnectCard
                                quickConnectError = null
                                chatGptSigningIn = true
                                ctx.scope.launch {
                                    try {
                                        val updated = signIn()
                                        cloudStore.save(updated)
                                        controller.announce(message(L10nKey.CLOUD_AI_CHATGPT_SIGNED_IN_NOTICE))
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Throwable) {
                                        quickConnectError = error.toUserText(L10nKey.CLOUD_AI_CHATGPT_SIGN_IN_FAILED).let { null }
                                        controller.announce(error.toUserText(L10nKey.CLOUD_AI_CHATGPT_SIGN_IN_FAILED))
                                    } finally {
                                        chatGptSigningIn = false
                                    }
                                }
                            },
                            onOpenModels = { ctx.navigate(AppScreen.Models) },
                        )
                    }
                }
                if (explicitContext != null && explicitContext.suggestedPrompts.isNotEmpty()) {
                    item(key = "explicit-context-heading") {
                        Text(
                            vitaText(L10nKey.AI_CONTEXT_VIEWING, explicitContext.screenName),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                    }
                    items(explicitContext.suggestedPrompts, key = { "ctx-$it" }) { prompt ->
                        ContextPromptCard(
                            prompt = prompt,
                            onClick = {
                                if (modelReady && !state.loading) submit(prompt) else draft.edit(prompt)
                            },
                        )
                    }
                }
                items(starterCards, key = { it.title }) { card ->
                    StarterPromptCard(
                        prompt = card,
                        onClick = {
                            if (modelReady && !state.loading) submit(card.query) else draft.edit(card.query)
                        },
                    )
                }
            } else {
                itemsIndexed(data.chat, key = { _, msg -> msg.messageId }) { index, message ->
                    ChatBubble(
                        message = message,
                        live = index == data.chat.lastIndex && message.role == ChatMessage.Role.ASSISTANT,
                    )
                }
                state.streamingAnswer?.let { partial ->
                    item(key = "streaming-answer") {
                        StreamingBubble(partial = partial)
                    }
                }
            }
        }

        val followUps = effectiveContext?.suggestedPrompts.orEmpty()
        if (data.chat.isNotEmpty() && state.streamingAnswer == null && followUps.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(followUps, key = { "follow-$it" }) { prompt ->
                    Surface(
                        onClick = {
                            if (modelReady && !state.loading) submit(prompt) else draft.edit(prompt)
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 260.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }

        ChatComposerBar(
            text = draft.text,
            onTextChange = draft::edit,
            canAsk = canAsk,
            streaming = state.streamingAnswer != null,
            explicitContext = explicitContext,
            onClearExplicitContext = ctx.onClearAiContext,
            onOpenContext = { contextSheetOpen = true },
            onSend = ask,
            onStop = { askJob?.cancel() },
        )
    }

    if (contextSheetOpen) {
        HealthContextSheet(
            confirmed = confirmed,
            selectedIds = effectiveObservationIds,
            activeMedCount = activeMedCount,
            vitalsCount = vitalsCount,
            cloudConfig = cloudConfig,
            cloudActive = cloudActive,
            cloudReady = cloudReady,
            onSelectTask = { task ->
                val store = controller.cloudAi ?: return@HealthContextSheet
                val cfg = cloudConfig ?: return@HealthContextSheet
                ctx.scope.launch { store.save(cfg.copy(activeTask = task)) }
            },
            onToggleObservation = { observationId ->
                if (state.selectedObservationIds.isEmpty() && effectiveObservationIds.isNotEmpty()) {
                    val next = effectiveObservationIds.toMutableSet().apply {
                        if (!remove(observationId)) add(observationId)
                    }
                    controller.setSelectedObservations(next)
                } else {
                    controller.toggleObservation(observationId)
                }
            },
            onDismiss = { contextSheetOpen = false },
        )
    }

    if (confirmClear) {
        ConfirmDialog(
            title = vitaText(L10nKey.CLEAR_CHAT_CONFIRM_TITLE),
            body = vitaText(L10nKey.CLEAR_CHAT_CONFIRM_BODY),
            confirmLabel = vitaText(L10nKey.CLEAR_CHAT_HISTORY),
            onConfirm = {
                confirmClear = false
                ctx.scope.launch { controller.clearChatHistory() }
            },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
private fun ChatTopBar(
    cloudConfig: CloudAiConfig?,
    cloudActive: Boolean,
    cloudReady: Boolean,
    readyModelId: String?,
    contextCount: Int,
    hasMessages: Boolean,
    clearEnabled: Boolean,
    confirmClear: Boolean,
    onOpenModels: () -> Unit,
    onOpenContext: () -> Unit,
    onClearChat: () -> Unit,
) {
    val roles = MaterialTheme.vezuna
    val providerIcon = if (cloudActive && cloudReady && cloudConfig != null) {
        providerBrandIcon(cloudConfig.provider)
    } else {
        Res.drawable.ic_chip
    }
    val statusLabel = when {
        cloudActive && cloudReady && cloudConfig != null -> {
            val providerName = if (cloudConfig.isUsingChatGptOAuth) "ChatGPT" else cloudConfig.provider.displayName
            "$providerName · ${cloudConfig.modelForTask(cloudConfig.activeTask)}"
        }
        !cloudActive && readyModelId != null -> readyModelId
        else -> vitaText(L10nKey.AI_SETUP_PILL)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = roles.header,
        contentColor = roles.onHeader,
        shape = RoundedCornerShape(bottomStart = VezunaTokens.CardRadius, bottomEnd = VezunaTokens.CardRadius),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(VezunaTokens.Mint.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(Res.drawable.ic_sparkles),
                    contentDescription = null,
                    tint = VezunaTokens.Mint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = vitaText(L10nKey.AI_ASSISTANT_TITLE),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = roles.onHeader,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.routeFocus().semantics { heading() },
                )
                Surface(
                    onClick = onOpenModels,
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White.copy(alpha = 0.14f),
                    contentColor = roles.onHeader,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            painterResource(providerIcon),
                            contentDescription = null,
                            tint = VezunaTokens.Mint,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = roles.onHeader,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Surface(
                onClick = onOpenContext,
                shape = RoundedCornerShape(999.dp),
                color = Color.White.copy(alpha = 0.14f),
                contentColor = roles.onHeader,
                modifier = Modifier.heightIn(min = 36.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_records),
                        contentDescription = vitaText(L10nKey.AI_CONTEXT_SHEET_TITLE),
                        tint = VezunaTokens.Mint,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = contextCount.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = roles.onHeader,
                    )
                }
            }
            if (hasMessages) {
                IconButton(
                    onClick = onClearChat,
                    enabled = clearEnabled,
                    modifier = Modifier.size(40.dp).returnFocusAfter(confirmClear),
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_trash),
                        contentDescription = vitaText(L10nKey.CLEAR_CHAT_HISTORY),
                        tint = roles.onHeader.copy(alpha = if (clearEnabled) 0.9f else 0.4f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatWelcomeHeader() {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 6.dp, start = 12.dp, end = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(if (isDark) VezunaTokens.Mint.copy(alpha = 0.18f) else VezunaTokens.Pine.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(Res.drawable.ic_sparkles),
                contentDescription = null,
                tint = if (isDark) VezunaTokens.Mint else VezunaTokens.Pine,
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            text = vitaText(L10nKey.AI_CHAT_WELCOME_TITLE),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = vitaText(L10nKey.AI_CHAT_WELCOME_BODY),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QuickConnectCard(
    onChatGptSignIn: (suspend () -> CloudAiConfig)?,
    chatGptSigningIn: Boolean,
    errorText: String?,
    onTriggerChatGpt: () -> Unit,
    onOpenModels: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(VezunaTokens.CardRadius),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onChatGptSignIn != null) {
                ChatGptSignInButton(
                    onClick = onTriggerChatGpt,
                    loading = chatGptSigningIn,
                    enabled = !chatGptSigningIn,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SecondaryButton(
                text = vitaText(L10nKey.AI_OPEN_MODELS_ACTION),
                onClick = onOpenModels,
                icon = Res.drawable.ic_chip,
                modifier = Modifier.fillMaxWidth(),
            )
            errorText?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private data class StarterPrompt(
    val title: String,
    val query: String,
    val icon: DrawableResource,
    val category: Category,
)

@Composable
private fun StarterPromptCard(
    prompt: StarterPrompt,
    onClick: () -> Unit,
) {
    val tileFill = prompt.category.fill
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tileFill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(prompt.icon),
                    contentDescription = null,
                    tint = VezunaTokens.OnCategory,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = prompt.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = prompt.query,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ContextPromptCard(
    prompt: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                painterResource(Res.drawable.ic_sparkles),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = prompt,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChatBubble(message: ChatMessage, live: Boolean = false) {
    val isUser = message.role == ChatMessage.Role.USER
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val timestamp = remember(message.createdAt) { formatMessageTime(message.createdAt) }

    if (isUser) {
        val bubbleBg = if (isDark) VezunaTokens.Mint else VezunaTokens.Pine
        val bubbleFg = if (isDark) VezunaTokens.Deep else Color.White
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 310.dp),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 4.dp),
                color = bubbleBg,
                contentColor = bubbleFg,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = bubbleFg,
                    )
                    Text(
                        text = timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = bubbleFg.copy(alpha = 0.72f),
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }
        }
    } else {
        val formatted = remember(message.content) { formatChatMarkdown(message.content) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AssistantAvatar(isDark = isDark)
            Surface(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = 320.dp)
                    .then(if (live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
                shape = RoundedCornerShape(topStart = 4.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = vitaText(L10nKey.GENERATED_TEXT_DISCLAIMER),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = timestamp,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingBubble(partial: String) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AssistantAvatar(isDark = isDark)
        Surface(
            modifier = Modifier
                .weight(1f, fill = false)
                .widthIn(max = 320.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        ) {
            if (partial.isEmpty()) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PulsingDots()
                    Text(
                        text = vitaText(L10nKey.AI_THINKING),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = formatChatMarkdown(partial),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                )
            }
        }
    }
}

@Composable
private fun AssistantAvatar(isDark: Boolean) {
    Box(
        modifier = Modifier
            .padding(top = 2.dp)
            .size(28.dp)
            .clip(CircleShape)
            .background(if (isDark) VezunaTokens.Mint.copy(alpha = 0.22f) else VezunaTokens.Pine.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(Res.drawable.ic_sparkles),
            contentDescription = null,
            tint = if (isDark) VezunaTokens.Mint else VezunaTokens.Pine,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun ChatComposerBar(
    text: String,
    onTextChange: (String) -> Unit,
    canAsk: Boolean,
    streaming: Boolean,
    explicitContext: AiScreenContext?,
    onClearExplicitContext: () -> Unit,
    onOpenContext: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val sendActiveBg = if (isDark) VezunaTokens.Mint else VezunaTokens.Pine
    val sendActiveFg = if (isDark) VezunaTokens.Deep else Color.White
    val bottomInset = contentBottomInset()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = bottomInset + 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (explicitContext != null) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_sparkles),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = vitaText(L10nKey.AI_CONTEXT_VIEWING, explicitContext.screenName),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    IconButton(
                        onClick = onClearExplicitContext,
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            painterResource(Res.drawable.ic_close),
                            contentDescription = vitaText(L10nKey.CLEAR_FIELD),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onOpenContext,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_plus),
                        contentDescription = vitaText(L10nKey.AI_CONTEXT_SHEET_TITLE),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .padding(vertical = 9.dp, horizontal = 2.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = vitaText(L10nKey.AI_COMPOSER_PLACEHOLDER),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { if (canAsk) onSend() }),
                    )
                }
                val actionBg = when {
                    streaming -> MaterialTheme.colorScheme.errorContainer
                    canAsk -> sendActiveBg
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                val actionFg = when {
                    streaming -> MaterialTheme.colorScheme.onErrorContainer
                    canAsk -> sendActiveFg
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                }
                val actionLabel = vitaText(if (streaming) L10nKey.STOP_GENERATING else L10nKey.ASK_ON_DEVICE_MODEL)
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(actionBg)
                        .clickable(
                            enabled = streaming || canAsk,
                            role = Role.Button,
                            onClick = { if (streaming) onStop() else onSend() },
                        )
                        .semantics { contentDescription = actionLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(if (streaming) Res.drawable.ic_close else Res.drawable.ic_send),
                        contentDescription = null,
                        tint = actionFg,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HealthContextSheet(
    confirmed: List<LabObservation>,
    selectedIds: Set<String>,
    activeMedCount: Int,
    vitalsCount: Int,
    cloudConfig: CloudAiConfig?,
    cloudActive: Boolean,
    cloudReady: Boolean,
    onSelectTask: (AiTaskType) -> Unit,
    onToggleObservation: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    VezunaSheet(title = vitaText(L10nKey.AI_CONTEXT_SHEET_TITLE), onDismiss = onDismiss) {
        Text(
            text = vitaText(L10nKey.AI_CONTEXT_AUTO_SUMMARY, selectedIds.size, activeMedCount, vitalsCount),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (cloudActive && cloudReady && cloudConfig != null) {
            SectionHeading(vitaText(L10nKey.CLOUD_AI_TASK_MODELS_TITLE))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
            ) {
                AiTaskType.entries.forEach { task ->
                    FilterChip(
                        selected = cloudConfig.activeTask == task,
                        onClick = { onSelectTask(task) },
                        label = { Text(vitaText(taskTitleKey(task))) },
                    )
                }
            }
        }
        SectionHeading(vitaText(L10nKey.RECORDS_IN_CONTEXT))
        if (confirmed.isEmpty()) {
            Text(
                vitaText(L10nKey.NO_CONFIRMED_RECORDS_CONTEXT),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            GroupedRows {
                confirmed.forEach { observation ->
                    val selected = observation.observationId in selectedIds
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .toggleable(selected, role = Role.Checkbox, onValueChange = { onToggleObservation(observation.observationId) })
                            .heightIn(min = VezunaTokens.RowHeight)
                            .padding(horizontal = VezunaTokens.SpaceMd, vertical = VezunaTokens.SpaceSm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSmd),
                    ) {
                        Checkbox(selected, onCheckedChange = null)
                        Column(Modifier.weight(1f)) {
                            Text(observation.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                formatUiDate(observation.collectedAt),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.size(8.dp))
    }
}

private fun formatMessageTime(instant: Instant): String {
    val dt = instant.toLocalDateTime(TimeZone.currentSystemDefault())
    val h = dt.hour.toString().padStart(2, '0')
    val m = dt.minute.toString().padStart(2, '0')
    return "$h:$m"
}

/**
 * Lightweight, safe markdown formatter for chat bubbles: renders `**bold**` spans, strips
 * `###`/`##`/`#` heading markers into bold lines, and converts `- ` / `* ` list items into `• `.
 * Unmatched markers are left untouched and never throw.
 */
internal fun formatChatMarkdown(raw: String): AnnotatedString = buildAnnotatedString {
    val lines = raw.split('\n')
    lines.forEachIndexed { lineIndex, rawLine ->
        val trimmed = rawLine.trimStart()
        val headingPrefix = when {
            trimmed.startsWith("### ") -> "### "
            trimmed.startsWith("## ") -> "## "
            trimmed.startsWith("# ") -> "# "
            else -> null
        }
        if (headingPrefix != null) {
            val content = trimmed.removePrefix(headingPrefix).replace("**", "")
            val start = length
            append(content)
            addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
        } else {
            val lineText = when {
                trimmed.startsWith("- ") -> "• " + trimmed.removePrefix("- ")
                trimmed.startsWith("* ") -> "• " + trimmed.removePrefix("* ")
                else -> rawLine
            }
            var i = 0
            while (i < lineText.length) {
                val open = lineText.indexOf("**", i)
                if (open == -1) {
                    append(lineText.substring(i))
                    break
                }
                val close = lineText.indexOf("**", open + 2)
                if (close == -1) {
                    append(lineText.substring(i))
                    break
                }
                if (open > i) append(lineText.substring(i, open))
                val spanStart = length
                append(lineText.substring(open + 2, close))
                addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), spanStart, length)
                i = close + 2
            }
        }
        if (lineIndex < lines.lastIndex) append('\n')
    }
}

/** A revision distinguishes edits even when the user returns to the submitted text. */
internal class AssistantDraft {
    var text by mutableStateOf("")
        private set
    var version: Long = 0
        private set

    fun edit(value: String) {
        text = value
        version++
    }

    fun clearSubmitted(submittedVersion: Long) {
        if (version == submittedVersion) edit("")
    }
}
