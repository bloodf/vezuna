package app.vezuna.llm

/** One confirmed, read-only fact visible on the user's current screen. */
data class AiContextItem(
    val category: String,
    val label: String,
    val detail: String,
)

/**
 * Snapshot of what the user is currently viewing so the AI assistant can answer questions about
 * the active screen, report, lab result, medication, or trend without leaving the screen.
 * Only confirmed records from the active profile belong here.
 */
data class AiScreenContext(
    val screenName: String,
    val observationIds: Set<String> = emptySet(),
    val items: List<AiContextItem> = emptyList(),
    val suggestedPrompts: List<String> = emptyList(),
    val prefillQuestion: String? = null,
) {
    val hasContext: Boolean get() = observationIds.isNotEmpty() || items.isNotEmpty()
}
