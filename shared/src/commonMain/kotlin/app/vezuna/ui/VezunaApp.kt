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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.vezuna.ui.components.LocalFoliageGustTrigger
import app.vezuna.ui.components.pressScale
import app.vezuna.data.VezunaRepository
import app.vezuna.llm.InstalledModelManager
import app.vezuna.llm.LocalHealthChat
import app.vezuna.llm.ModelCatalog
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
import vezuna.shared.generated.resources.ic_trends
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
)

private fun Destination.label(): L10nKey = when (this) {
    Destination.TODAY -> L10nKey.NAV_TODAY
    Destination.RECORDS -> L10nKey.NAV_RECORDS
    Destination.CARE -> L10nKey.NAV_CARE
    Destination.TRENDS -> L10nKey.NAV_TRENDS
    Destination.MORE -> L10nKey.NAV_MORE
}

private fun Destination.icon(): DrawableResource = when (this) {
    Destination.TODAY -> Res.drawable.ic_home
    Destination.RECORDS -> Res.drawable.ic_records
    Destination.CARE -> Res.drawable.ic_heart
    Destination.TRENDS -> Res.drawable.ic_trends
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
    nativeActions: NativeActions = NativeActions(),
    startRoute: AppScreen? = null,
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
    BackHandler(enabled = nav.canGoBack) { controller.back() }
    VezunaTheme(animationsEnabled = animationsEnabled) {
        val motionEnabled = LocalVitaAnimationsEnabled.current
        val loadingDescription = vitaText(L10nKey.LOADING_DATA)
        val savedState = rememberSaveableStateHolder()
        val profileId = state.data?.profile?.profileId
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
            nativeActions = nativeActions,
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
                    // under the status bar. The bottom edge is left to the pages: they draw under the home
                    // indicator and end their scroll with clearOfNavigationBar().
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = { if (!wide && nav.isRoot && !state.onboarding) VezunaNavigationBar(nav.root, controller::selectRoot) },
                ) { padding ->
                    // The tab bar clears the bottom edge itself; without it, pages keep clear of the navigation bar.
                    val tabBarShown = !wide && nav.isRoot && !state.onboarding
                    val navigationBarHeight = WindowInsets.navigationBars.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
                    CompositionLocalProvider(
                        LocalContentBottomInset provides if (tabBarShown) 0.dp else navigationBarHeight,
                        LocalFoliageGustTrigger provides foliageGustTrigger,
                    ) {
                    Box(Modifier.fillMaxSize().padding(padding).imePadding().then(if (state.onboarding) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)) else Modifier)) {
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
                        LoadingIndicator(state.loading, motionEnabled, loadingDescription, Modifier.align(Alignment.TopCenter).statusBarsPadding())
                        FeedbackHost(
                            notice = state.notice?.resolve(),
                            error = state.error?.resolve(),
                            onDismiss = controller::clearMessages,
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
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (motionEnabled) fadeIn() else androidx.compose.animation.EnterTransition.None,
        exit = if (motionEnabled) fadeOut() else androidx.compose.animation.ExitTransition.None,
    ) {
        CircularProgressIndicator(
            Modifier.padding(8.dp).semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
            strokeWidth = 3.dp,
        )
    }
}

private val EaseOutExpo = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * Custom Floating Botanical Dock: deep pine sculpted capsule with a fluid, interruptible spring-driven
 * Mint active indicator (7.73:1+ AAA contrast), tactile press scale, and 56dp accessible tab targets.
 */
@Composable
private fun VezunaNavigationBar(current: Destination, onSelect: (Destination) -> Unit) {
    val motionEnabled = LocalVitaAnimationsEnabled.current
    val roles = MaterialTheme.vezuna
    val destinations = Destination.entries
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)

    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = roles.header,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        ) {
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
                        .clip(RoundedCornerShape(22.dp))
                        .background(roles.headerAction),
                )
                Row(Modifier.fillMaxWidth().selectableGroup()) {
                    destinations.forEach { destination ->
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
                            targetValue = if (selected) roles.onHeaderAction else roles.onHeaderMuted,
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
                                .padding(horizontal = 4.dp, vertical = 6.dp),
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
                                autoSize = singleWordAutoSize(MaterialTheme.typography.labelSmall.fontSize),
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
