package app.vezuna.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Platform-reported device health permission state so the onboarding wizard can skip or
 * auto-advance once the user grants Health Connect / HealthKit access without requiring a
 * redundant Continue tap.
 */
class HealthPlatformState {
    private val mutablePermissionsGranted = MutableStateFlow(false)
    val permissionsGranted: StateFlow<Boolean> = mutablePermissionsGranted.asStateFlow()

    private val mutableOnboardingCompleted = MutableStateFlow(0)
    val onboardingCompleted: StateFlow<Int> = mutableOnboardingCompleted.asStateFlow()

    fun setPermissionsGranted(granted: Boolean) {
        mutablePermissionsGranted.value = granted
    }

    fun markOnboardingCompleted() {
        mutableOnboardingCompleted.value += 1
    }
}
