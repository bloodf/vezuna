package app.vezuna.ui.nav

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import app.vezuna.llm.AiScreenContext
import app.vezuna.llm.CloudAiConfig
import app.vezuna.llm.ModelDownloadStatus
import app.vezuna.llm.ModelPack
import app.vezuna.llm.ModelPackSource
import app.vezuna.ui.AppController
import app.vezuna.ui.AppScreen
import app.vezuna.ui.AppUiState
import app.vezuna.ui.BackupFileAccess
import app.vezuna.ui.HealthPlatformState
import app.vezuna.ui.PickedSource
import app.vezuna.ui.ReminderPlatformState
import app.vezuna.ui.components.FocusedTaskScaffold
import app.vezuna.ui.components.LocalContentTopInset
import app.vezuna.ui.components.RootHeader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** OS-owned or platform-native screens the shared UI can open. Each platform reports what it supports. */
enum class NativeAction {
    /** iOS native picker and extractor (Android imports through the shared source picker). */
    IMPORT_SOURCE,

    /** Health Connect (Android) or HealthKit (iOS) import. */
    HEALTH,

    /** Android notification permission and exact-alarm settings for reminders. */
    REMINDERS,

    /** iOS store activation for the optional AI capability. */
    LICENSE,
    PRIVACY,
    NOTICES,
}

/** [enabled] is the subset usable right now (for example Health while an import runs is listed but disabled). */
class NativeActions(
    val available: Set<NativeAction> = emptySet(),
    val enabled: Set<NativeAction> = available,
    /** Onboarding health requests must retain this exact target through the system permission handoff. */
    val performHealth: ((app.vezuna.data.VitalsSyncContext) -> Unit)? = null,
    val perform: (NativeAction) -> Unit = {},
) {
    fun supportsOnboarding(action: NativeAction) = action in available && (action != NativeAction.HEALTH || performHealth != null)
    operator fun contains(action: NativeAction) = action in available
}

/**
 * Focus target the shell requests on every route change, so screen readers start at the new screen. Root and
 * focused-task scaffolds attach it to their title (or the back button when there is no title).
 */
val LocalRouteFocus = staticCompositionLocalOf<FocusRequester?> { null }

/**
 * Everything a route needs.
 * Saved UI state (rememberSaveable) is kept per stack entry and dropped when the entry leaves the stack; on
 * Android it can also land in the saved-instance Bundle, so never put health data or secrets (passphrases)
 * in rememberSaveable: keep them in plain remember or the controller.
 * Built by the shell for each composition; lanes read from it, never from globals.
 */
class RouteContext(
    val state: AppUiState,
    val controller: AppController,
    val scope: CoroutineScope,
    val loadedModelId: String?,
    val selectedModelId: String?,
    val sourcePicker: (suspend () -> PickedSource?)?,
    val modelPackLoader: (suspend (ModelPack) -> ModelPackSource?)?,
    val backupFiles: BackupFileAccess?,
    val reminders: ReminderPlatformState?,
    val healthPlatform: HealthPlatformState? = null,
    val nativeActions: NativeActions,
    val modelDownloadStatus: ModelDownloadStatus = ModelDownloadStatus.Idle,
    val downloadingModelId: String? = null,
    val startModelDownload: ((ModelPack) -> Unit)? = null,
    val cancelModelDownload: (() -> Unit)? = null,
    val openAiChat: (AiScreenContext?) -> Unit = {},
    val activeAiContext: AiScreenContext? = null,
    val onClearAiContext: () -> Unit = {},
    val onChatGptSignIn: (suspend () -> CloudAiConfig)? = null,
) {
    fun navigate(screen: AppScreen) = controller.navigate(screen)

    fun back() {
        controller.back()
    }

    fun switchProfile(profileId: String) {
        scope.launch { controller.switchProfile(profileId) }
    }
}

/** Root screen layout: the pine [RootHeader] overlaid above the scrolling screen body. */
@Composable
fun RootScaffold(ctx: RouteContext, title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val headerPlaceables = subcompose("header") {
            RootHeader(
                title = title,
                subtitle = subtitle,
                profiles = ctx.state.profiles,
                currentProfileId = ctx.state.data?.profile?.profileId,
                onSwitchProfile = ctx::switchProfile,
                onManageProfiles = { ctx.navigate(AppScreen.Profiles) },
                onAddProfile = { ctx.navigate(AppScreen.AddProfile) },
            )
        }.map { it.measure(constraints.copy(minHeight = 0)) }
        val headerHeightDp = (headerPlaceables.maxOfOrNull { it.height } ?: 0).toDp()
        val bodyPlaceables = subcompose("body") {
            CompositionLocalProvider(LocalContentTopInset provides headerHeightDp) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                ) {
                    content()
                }
            }
        }.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            bodyPlaceables.forEach { it.placeRelative(0, 0, zIndex = 0f) }
            headerPlaceables.forEach { it.placeRelative(0, 0, zIndex = 1f) }
        }
    }
}

/** A pushed route that still renders a pre-redesign screen: back button, the old screen keeps its own title. */
@Composable
fun LegacyPushed(ctx: RouteContext, content: @Composable () -> Unit) {
    FocusedTaskScaffold(title = null, onBack = ctx::back, content = content)
}
