package app.vezuna.ui

import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.consumeWindowInsets
import app.vezuna.ui.components.singleWordAutoSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vezuna.platform.supportsBackdropBlur
import app.vezuna.ui.components.LocalFoliageGustTrigger
import app.vezuna.ui.components.pressScale
import app.vezuna.data.VezunaRepository
import app.vezuna.llm.AiScreenContext
import app.vezuna.llm.CloudAiConfig
import app.vezuna.llm.InstalledModelManager
import app.vezuna.llm.LocalHealthChat
import app.vezuna.llm.ModelCatalog
import app.vezuna.llm.ModelDownloadStatus
import app.vezuna.llm.ModelFileStore
import app.vezuna.llm.ModelPack
import app.vezuna.llm.ModelPackSource
import app.vezuna.llm.llamatikLocalLlm
import app.vezuna.localization.L10nKey
import app.vezuna.localization.resolve
import app.vezuna.localization.vitaText
import app.vezuna.platform.currentInstant
import app.vezuna.ui.components.FeedbackHost
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import app.vezuna.ui.components.LocalContentBottomInset
import app.vezuna.ui.components.clearOfNavigationBar
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import app.vezuna.ui.assistant.ScreenContextResolver
import app.vezuna.ui.nav.LocalRouteFocus
import app.vezuna.ui.nav.Destination
import app.vezuna.ui.nav.NativeActions
import app.vezuna.ui.nav.Route
import app.vezuna.ui.nav.RouteContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ic_heart
import vezuna.shared.generated.resources.ic_home
import vezuna.shared.generated.resources.ic_more
import vezuna.shared.generated.resources.ic_records
import vezuna.shared.generated.resources.ic_sparkles
import vezuna.shared.generated.resources.vezuna_mark_dark

enum class ExtractedValueKind { NUMERIC, QUALITATIVE }

data class ExtractedCandidate(
    val testCode: String,
    val displayName: String,
    val rawValue: String,
    val rawUnit: String = "",
    val referenceRange: app.vezuna.domain.ReferenceRange = app.vezuna.domain.ReferenceRange(),
    val collectedAt: kotlin.time.Instant? = null,
    val confidence: Float? = null,
    val valueKind: ExtractedValueKind = ExtractedValueKind.NUMERIC,
    val rawToken: String? = null,
)

data class PickedSource(
    val fileName: String,
    val mediaType: String,
    val bytes: ByteArray,
    val candidates: List<ExtractedCandidate> = emptyList(),
    /** Read from the page text; drafts for the reviewer, never confirmed facts. */
    val laboratoryName: String? = null,
    val orderedAt: kotlin.time.Instant? = null,
    /** Further photos of the same report. [bytes] is the first page; the hash covers every page so a re-import dedupes. */
    val additionalPages: List<ByteArray> = emptyList(),
    /** Raw OCR/PDF text extracted on-device, used by prescription scanning; never persisted as clinical data. */
    val extractedText: String = "",
)

private fun Destination.label(): L10nKey = when (this) {
    Destination.TODAY -> L10nKey.NAV_TODAY
    Destination.RECORDS -> L10nKey.NAV_RECORDS
    Destination.AI -> L10nKey.NAV_AI
    Destination.CARE -> L10nKey.NAV_CARE
    Destination.MORE -> L10nKey.NAV_MORE
}

private fun Destination.icon(): DrawableResource = when (this) {
    Destination.TODAY -> Res.drawable.ic_home
    Destination.RECORDS -> Res.drawable.ic_records
    Destination.AI -> Res.drawable.ic_sparkles
    Destination.CARE -> Res.drawable.ic_heart
    Destination.MORE -> Res.drawable.ic_more
}

@Composable
fun VezunaApp(
    repository: VezunaRepository,
    modelFiles: ModelFileStore,
    catalog: ModelCatalog,
    sourcePicker: (suspend () -> PickedSource?)? = null,
    modelPackLoader: (suspend (ModelPack) -> ModelPackSource?)? = null,
) {
    val llm = remember { llamatikLocalLlm() }
    val controller = remember(repository, modelFiles, catalog) {
        AppController(repository, InstalledModelManager(catalog, modelFiles, llm), LocalHealthChat(repository, llm))
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(controller) { controller.initialize() }
    VezunaApp(controller, scope, sourcePicker, modelPackLoader)
}

/**
 * The app shell: five labeled destinations (bottom bar, or a rail at 600dp and wider), one back stack per
 * destination, and the single global feedback host. App lock and vault recovery wrap this from outside, so
 * nothing here is composed while locked. [startRoute] is a debug deep link for the screenshot harness.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VezunaApp(
    controller: AppController,
    scope: CoroutineScope,
    sourcePicker: (suspend () -> PickedSource?)? = null,
    modelPackLoader: (suspend (ModelPack) -> ModelPackSource?)? = null,
    animationsEnabled: Boolean = true,
    backupFiles: BackupFileAccess? = null,
    reminders: ReminderPlatformState? = null,
    healthPlatform: HealthPlatformState? = null,
    nativeActions: NativeActions = NativeActions(),
    startRoute: AppScreen? = null,
    nativeNotice: String? = null,
    nativeError: String? = null,
    onDismissNativeNotice: () -> Unit = {},
    nativeBusy: Boolean = false,
    modelDownloadStatus: ModelDownloadStatus = ModelDownloadStatus.Idle,
    downloadingModelId: String? = null,
    startModelDownload: ((ModelPack) -> Unit)? = null,
    cancelModelDownload: (() -> Unit)? = null,
    onChatGptSignIn: (suspend () -> CloudAiConfig)? = null,
) {
    val state by controller.state.collectAsState()
    val nav by controller.navigator.state.collectAsState()
    val modelState by controller.modelManager.state.collectAsState()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val nextDoseAt = state.dashboard?.nextDose?.scheduledFor
    LaunchedEffect(controller, startRoute) { startRoute?.let(controller::navigate) }
    LaunchedEffect(controller, windowFocused) {
        if (windowFocused) controller.refreshDashboard()
    }
    LaunchedEffect(controller) {
        DashboardRefreshSignal.changes.collect { controller.refreshDashboard() }
    }
    LaunchedEffect(controller, windowFocused, nextDoseAt) {
        if (!windowFocused || nextDoseAt == null) return@LaunchedEffect
        val refreshIn = nextDoseAt.toEpochMilliseconds() - currentInstant().toEpochMilliseconds() + 1_000
        if (refreshIn > 0) delay(refreshIn)
        controller.refreshDashboard()
    }
    var activeAiContext by remember { mutableStateOf<AiScreenContext?>(null) }
    BackHandler(enabled = nav.canGoBack) { controller.back() }
    VezunaTheme(animationsEnabled = animationsEnabled) {
        val motionEnabled = LocalVitaAnimationsEnabled.current
        val loadingDescription = vitaText(L10nKey.LOADING_DATA)
        val savedState = rememberSaveableStateHolder()
        val profileId = state.data?.profile?.profileId
        LaunchedEffect(profileId) {
            activeAiContext = null
        }
        val openAiChat: (AiScreenContext?) -> Unit = { explicitContext ->
            val resolved = explicitContext ?: ScreenContextResolver.resolve(nav.current, state.data, state.dashboard)
            if (resolved.observationIds.isNotEmpty()) {
                controller.setSelectedObservations(resolved.observationIds)
            }
            activeAiContext = resolved
            controller.selectRoot(Destination.AI)
        }
        // Drop saved UI state (drafts, scroll) of every entry that left the back stacks, so re-pushing a screen
        // never brings back an old draft. Keys are per profile, root, depth and screen.
        var liveKeys by remember { mutableStateOf(emptySet<String>()) }
        LaunchedEffect(nav, profileId) {
            val now = nav.stacks.flatMap { (root, stack) -> stack.mapIndexed { index, screen -> entryKey(profileId, root, index + 1, screen) } }.toSet()
            (liveKeys - now).forEach(savedState::removeState)
            liveKeys = now
        }
        val context = RouteContext(
            state = state,
            controller = controller,
            scope = scope,
            loadedModelId = modelState.loadedModelId,
            selectedModelId = modelState.selectedModelId,
            sourcePicker = sourcePicker,
            modelPackLoader = modelPackLoader,
            backupFiles = backupFiles,
            reminders = reminders,
            healthPlatform = healthPlatform,
            nativeActions = nativeActions,
            modelDownloadStatus = modelDownloadStatus,
            downloadingModelId = downloadingModelId,
            startModelDownload = startModelDownload,
            cancelModelDownload = cancelModelDownload,
            openAiChat = openAiChat,
            activeAiContext = activeAiContext,
            onClearAiContext = { activeAiContext = null },
            onChatGptSignIn = onChatGptSignIn,
        )
        var foliageGustTrigger by remember { mutableIntStateOf(0) }
        var lastRoot by remember { mutableStateOf(nav.root) }
        LaunchedEffect(nav.root) {
            if (nav.root != lastRoot) {
                lastRoot = nav.root
                foliageGustTrigger++
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= VezunaTokens.RailBreakpoint
            Row(Modifier.fillMaxSize()) {
                if (wide && !state.onboarding) VezunaRail(nav.root, controller::selectRoot)
                Scaffold(
                    // The rail already clears the start cutout; the pages and their pine bands take the sides themselves.
                    modifier = Modifier.weight(1f).then(if (wide && !state.onboarding) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)) else Modifier),
                    containerColor = MaterialTheme.colorScheme.background,
                    // The top inset is consumed by RootHeader and FocusedTaskScaffold, whose pine band reaches
                    // under the status bar. The bottom dock floats over edge-to-edge scrolling pages, which clear
                    // both the dock and home indicator via clearOfNavigationBar().
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                ) { padding ->
                    val density = LocalDensity.current
                    val imeVisible = WindowInsets.ime.getBottom(density) > 0
                    val tabBarShown = !wide && nav.isRoot && !state.onboarding && !imeVisible
                    val navigationBarHeight = WindowInsets.navigationBars.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
                    var dockHeightPx by remember { mutableIntStateOf(0) }
                    val bottomInset = if (tabBarShown) {
                        if (dockHeightPx > 0) with(density) { dockHeightPx.toDp() } else 88.dp + navigationBarHeight
                    } else {
                        navigationBarHeight
                    }
                    val backdropLayer = rememberGraphicsLayer()
                    var containerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    val blurSupported = remember { supportsBackdropBlur() }
                    CompositionLocalProvider(
                        LocalContentBottomInset provides bottomInset,
                        LocalFoliageGustTrigger provides foliageGustTrigger,
                    ) {
                        Box(Modifier.fillMaxSize().padding(padding).imePadding().then(if (state.onboarding) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)) else Modifier)) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .onGloballyPositioned { containerCoords = it }
                                    .then(
                                        if (tabBarShown && blurSupported) {
                                            Modifier.drawWithContent {
                                                backdropLayer.record {
                                                    this@drawWithContent.drawContent()
                                                }
                                                drawLayer(backdropLayer)
                                            }
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                AnimatedContent(
                                    targetState = Triple(nav.root, nav.stack.size, nav.current),
                                    transitionSpec = {
                                        if (!motionEnabled) {
                                            androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                                        } else if (targetState.first == initialState.first && targetState.second > initialState.second) {
                                            (slideInHorizontally(tween(220, easing = EaseOutExpo)) { it / 5 } + fadeIn(tween(220, easing = EaseOutExpo))) togetherWith
                                                (slideOutHorizontally(tween(110)) { -it / 8 } + fadeOut(tween(110)))
                                        } else if (targetState.first == initialState.first && targetState.second < initialState.second) {
                                            (slideInHorizontally(tween(220, easing = EaseOutExpo)) { -it / 8 } + fadeIn(tween(220, easing = EaseOutExpo))) togetherWith
                                                (slideOutHorizontally(tween(110)) { it / 5 } + fadeOut(tween(110)))
                                        } else {
                                            (fadeIn(tween(220, easing = EaseOutExpo)) + slideInVertically(tween(220, easing = EaseOutExpo)) { 14 }) togetherWith
                                                fadeOut(tween(110))
                                        }
                                    },
                                    label = "screen-navigation",
                                ) { (root, depth, screen) ->
                                    // Saved UI state (scroll, filters, drafts) is per profile and per stack entry, so a
                                    // profile switch drops it and returning to a tab restores it.
                                    savedState.SaveableStateProvider(entryKey(profileId, root, depth, screen)) {
                                        // Each route change moves screen-reader focus to the new title (or back button).
                                        val titleFocus = remember { FocusRequester() }
                                        CompositionLocalProvider(LocalRouteFocus provides titleFocus) { Route(screen, context) }
                                        LaunchedEffect(Unit) {
                                            withFrameNanos { }
                                            runCatching { titleFocus.requestFocus() }
                                        }
                                    }
                                }
                            }
                            val showGlobalLoading = !state.onboarding && nav.current !is AppScreen.AiChat && nav.current !is AppScreen.Models && (state.loading || nativeBusy)
                            LoadingIndicator(showGlobalLoading, motionEnabled, loadingDescription, Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth())
                            if (tabBarShown) {
                                VezunaNavigationBar(
                                    current = nav.root,
                                    onSelect = controller::selectRoot,
                                    backdropLayer = if (blurSupported) backdropLayer else null,
                                    containerCoords = containerCoords,
                                    blurSupported = blurSupported,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .onSizeChanged { dockHeightPx = it.height },
                                )
                            }
                            FeedbackHost(
                                notice = state.notice?.resolve() ?: nativeNotice,
                                error = state.error?.resolve() ?: nativeError,
                                onDismiss = {
                                    controller.clearMessages()
                                    onDismissNativeNotice()
                                },
                                modifier = Modifier.align(Alignment.BottomCenter).clearOfNavigationBar(),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun entryKey(profileId: String?, root: Destination, depth: Int, screen: AppScreen) = "$profileId/$root/$depth/$screen"

@Composable
private fun LoadingIndicator(visible: Boolean, motionEnabled: Boolean, description: String, modifier: Modifier) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            kotlinx.coroutines.delay(200L)
            shown = true
        } else {
            shown = false
        }
    }
    AnimatedVisibility(
        visible = shown,
        modifier = modifier,
        enter = if (motionEnabled) fadeIn() else androidx.compose.animation.EnterTransition.None,
        exit = if (motionEnabled) fadeOut() else androidx.compose.animation.ExitTransition.None,
    ) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(3.dp).semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
            color = VezunaTokens.Mint,
            trackColor = Color.Transparent,
        )
    }
}

private val EaseOutExpo = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * Custom Floating Frosted Botanical Dock: real live-blurred translucent glass capsule floating over
 * edge-to-edge scrolling content, with a fluid spring-driven active indicator, tactile press scale,
 * and 56dp accessible tab targets.
 */
@Composable
private fun VezunaNavigationBar(
    current: Destination,
    onSelect: (Destination) -> Unit,
    backdropLayer: GraphicsLayer?,
    containerCoords: LayoutCoordinates?,
    blurSupported: Boolean,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = LocalVitaAnimationsEnabled.current
    val roles = MaterialTheme.vezuna
    val bg = MaterialTheme.colorScheme.background
    val isDark = bg.luminance() < 0.5f
    val destinations = Destination.entries
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)
    val capsuleShape = RoundedCornerShape(28.dp)
    var pillOffset by remember { mutableStateOf(Offset.Zero) }

    val glassFill = when {
        !isDark && blurSupported -> MaterialTheme.colorScheme.surface.copy(alpha = 0.54f)
        !isDark -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        blurSupported -> roles.header.copy(alpha = 0.56f)
        else -> roles.header.copy(alpha = 0.92f)
    }
    val glassSheen = if (isDark) {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.16f),
            0.5f to Color.White.copy(alpha = 0.04f),
            1f to Color.Black.copy(alpha = 0.08f),
        )
    } else {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.52f),
            0.45f to Color.White.copy(alpha = 0.16f),
            1f to VezunaTokens.Pine.copy(alpha = 0.06f),
        )
    }
    val glassBorder = if (isDark) {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.28f),
            1f to Color.White.copy(alpha = 0.08f),
        )
    } else {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.85f),
            1f to VezunaTokens.Pine.copy(alpha = 0.16f),
        )
    }
    val inactiveColor = if (isDark) roles.onHeaderMuted else VezunaTokens.Ink.copy(alpha = 0.78f)

    val aiSelected = current == Destination.AI
    val aiInteraction = remember { MutableInteractionSource() }
    val aiScale by animateFloatAsState(
        targetValue = if (aiSelected && motionEnabled) 1.07f else 1f,
        animationSpec = if (motionEnabled) spring(dampingRatio = 0.70f, stiffness = 420f) else snap(),
        label = "dock-ai-scale",
    )
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (aiSelected) 0f else 1f,
        animationSpec = if (motionEnabled) tween(160) else snap(),
        label = "dock-indicator-alpha",
    )
    val aiGradient = when {
        !isDark && !aiSelected -> Brush.verticalGradient(listOf(VezunaTokens.Pine, Color(0xFF165250)))
        !isDark && aiSelected -> Brush.verticalGradient(listOf(VezunaTokens.Mint, Color(0xFF5EE7B7)))
        isDark && !aiSelected -> Brush.verticalGradient(listOf(VezunaTokens.Mint, Color(0xFF5EE7B7)))
        else -> Brush.verticalGradient(listOf(Color(0xFF98F5D4), VezunaTokens.Mint))
    }
    val aiRingColor = when {
        !isDark && aiSelected -> VezunaTokens.Pine
        isDark && aiSelected -> Color.White
        else -> bg
    }
    val aiIconTint = when {
        !isDark && !aiSelected -> VezunaTokens.Mint
        else -> VezunaTokens.Deep
    }
    val aiDescription = vitaText(L10nKey.AI_ASSISTANT_TITLE)

    Box(
        modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.5f to bg.copy(alpha = 0.20f),
                    1f to bg.copy(alpha = 0.58f),
                ),
            )
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .align(Alignment.BottomCenter)
                .onGloballyPositioned { coords ->
                    val root = containerCoords
                    if (root != null && root.isAttached && coords.isAttached) {
                        pillOffset = root.localPositionOf(coords, Offset.Zero)
                    }
                }
                .clip(capsuleShape)
                .border(1.dp, glassBorder, capsuleShape),
        ) {
            if (blurSupported && backdropLayer != null) {
                Box(
                    Modifier
                        .matchParentSize()
                        .blur(22.dp, BlurredEdgeTreatment.Unbounded)
                        .drawBehind {
                            if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                val bleed = 28.dp.toPx()
                                clipRect(
                                    left = -bleed,
                                    top = -bleed,
                                    right = size.width + bleed,
                                    bottom = size.height + bleed,
                                ) {
                                    // Opaque canvas backing occludes sharp content behind the dock so only the blurred layer shows.
                                    drawRect(
                                        color = bg,
                                        topLeft = Offset(-bleed, -bleed),
                                        size = androidx.compose.ui.geometry.Size(
                                            size.width + bleed * 2f,
                                            size.height + bleed * 2f,
                                        ),
                                    )
                                    translate(left = -pillOffset.x, top = -pillOffset.y) {
                                        drawLayer(backdropLayer)
                                    }
                                }
                            }
                        },
                )
            }
            Box(
                Modifier
                    .matchParentSize()
                    .background(glassFill)
                    .background(glassSheen),
            )
            BoxWithConstraints(Modifier.fillMaxWidth().padding(6.dp)) {
                val slotWidth = maxWidth / destinations.size
                val indicatorOffset by animateDpAsState(
                    targetValue = slotWidth * selectedIndex,
                    animationSpec = if (motionEnabled) spring(dampingRatio = 0.82f, stiffness = 460f) else snap(),
                    label = "dock-indicator",
                )
                Box(
                    Modifier
                        .offset(x = indicatorOffset)
                        .width(slotWidth)
                        .height(56.dp)
                        .graphicsLayer { alpha = indicatorAlpha }
                        .clip(RoundedCornerShape(22.dp))
                        .background(roles.navIndicator),
                )
                Row(Modifier.fillMaxWidth().selectableGroup()) {
                    destinations.forEach { destination ->
                        if (destination == Destination.AI) {
                            Spacer(Modifier.weight(1f).height(56.dp))
                        } else {
                            val selected = destination == current
                            val interactionSource = remember { MutableInteractionSource() }
                            val iconScale by animateFloatAsState(
                                targetValue = if (selected && motionEnabled) 1.07f else 1f,
                                animationSpec = if (motionEnabled) spring(dampingRatio = 0.72f, stiffness = 460f) else snap(),
                                label = "dock-icon-scale",
                            )
                            val iconLift by animateDpAsState(
                                targetValue = if (selected && motionEnabled) (-1).dp else 0.dp,
                                animationSpec = if (motionEnabled) spring(dampingRatio = 0.78f, stiffness = 460f) else snap(),
                                label = "dock-icon-lift",
                            )
                            val contentColor by animateColorAsState(
                                targetValue = if (selected) roles.onNavIndicator else inactiveColor,
                                animationSpec = if (motionEnabled) tween(160) else snap(),
                                label = "dock-content-color",
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .pressScale(interactionSource, pressedScale = 0.94f)
                                    .selectable(
                                        selected = selected,
                                        interactionSource = interactionSource,
                                        indication = null,
                                        role = Role.Tab,
                                        onClick = { onSelect(destination) },
                                    )
                                    .padding(horizontal = 2.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    painterResource(destination.icon()),
                                    contentDescription = null,
                                    tint = contentColor,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .offset(y = iconLift)
                                        .graphicsLayer { scaleX = iconScale; scaleY = iconScale },
                                )
                                Text(
                                    vitaText(destination.label()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = contentColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    autoSize = TextAutoSize.StepBased(
                                        minFontSize = 8.sp,
                                        maxFontSize = MaterialTheme.typography.labelSmall.fontSize,
                                    ),
                                    textAlign = TextAlign.Center,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(2.5.dp, aiRingColor),
            shadowElevation = if (aiSelected) 10.dp else 7.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(58.dp)
                .graphicsLayer { scaleX = aiScale; scaleY = aiScale }
                .pressScale(aiInteraction, pressedScale = 0.91f)
                .selectable(
                    selected = aiSelected,
                    interactionSource = aiInteraction,
                    indication = null,
                    role = Role.Tab,
                    onClick = { onSelect(Destination.AI) },
                )
                .semantics { contentDescription = aiDescription },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(aiGradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(Res.drawable.ic_sparkles),
                    contentDescription = null,
                    tint = aiIconTint,
                    modifier = Modifier.size(if (aiSelected) 27.dp else 26.dp),
                )
            }
        }
    }
}

@Composable
private fun VezunaRail(current: Destination, onSelect: (Destination) -> Unit) {
    NavigationRail(
        containerColor = MaterialTheme.vezuna.header,
        header = {
            Image(
                painterResource(Res.drawable.vezuna_mark_dark),
                contentDescription = vitaText(L10nKey.VEZUNA),
                modifier = Modifier.padding(vertical = 12.dp).size(44.dp),
            )
        },
    ) {
        // Scrolls so a short (landscape) window never stacks the items on top of each other.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
            Destination.entries.forEach { destination ->
                NavigationRailItem(
                    selected = destination == current,
                    onClick = { onSelect(destination) },
                    icon = { Icon(painterResource(destination.icon()), contentDescription = null, modifier = Modifier.size(24.dp)) },
                    label = { Text(vitaText(destination.label()), maxLines = 1, autoSize = singleWordAutoSize(MaterialTheme.typography.labelMedium.fontSize), textAlign = TextAlign.Center) },
                    alwaysShowLabel = true,
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = VezunaTokens.OnCategory,
                        selectedTextColor = MaterialTheme.vezuna.onHeader,
                        indicatorColor = VezunaTokens.Mint,
                        unselectedIconColor = MaterialTheme.vezuna.onHeader,
                        unselectedTextColor = MaterialTheme.vezuna.onHeader,
                    ),
                )
            }
        }
    }
}
