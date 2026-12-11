package app.vezuna.llm

import app.vezuna.data.VezunaRepository
import app.vezuna.domain.ChatMessage
import app.vezuna.domain.ProfileData
import app.vezuna.importer.AiPrescriptionExtractor
import app.vezuna.importer.ExtractedPrescription
import app.vezuna.importer.MedicationPrescriptionParser
import app.vezuna.localization.ContentLanguage
import app.vezuna.localization.L10nKey
import app.vezuna.localization.failMessage
import app.vezuna.platform.currentInstant
import app.vezuna.platform.randomId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class LocalHealthChat(
    private val repository: VezunaRepository,
    private val llm: LocalLlm,
    private val cloudConfig: CloudAiConfigStore? = null,
    private val cloudLlm: LocalLlm? = null,
    private val language: () -> ContentLanguage = ContentLanguage::device,
) {
    /**
     * Streams the answer through [onPartial]. The question and answer are stored together only when generation
     * completes, so a failed or cancelled request leaves no half exchange behind and the caller can retry.
     */
    suspend fun ask(
        data: ProfileData,
        selectedObservationIds: Set<String>,
        question: String,
        screenContext: AiScreenContext? = null,
        onPartial: (String) -> Unit = {},
    ): ChatMessage {
        if (question.isBlank()) failMessage(L10nKey.ENTER_QUESTION)
        val profileId = data.profile.profileId
        val prompt = HealthPromptBuilder.build(data, selectedObservationIds, question, language(), screenContext)
        val activeEngine = if (cloudConfig?.state?.value?.mode == AiBackendMode.CLOUD && cloudLlm != null) cloudLlm else llm
        val text = StringBuilder()
        activeEngine.generateStream(prompt).collect { chunk ->
            text.append(chunk)
            onPartial(text.toString())
        }
        if (text.isBlank()) failMessage(L10nKey.EMPTY_MODEL_ANSWER)
        val user = ChatMessage(profileId, randomId(), ChatMessage.Role.USER, question.trim(), currentInstant())
        val answer = ChatMessage(profileId, randomId(), ChatMessage.Role.ASSISTANT, text.toString(), currentInstant())
        // A cancel arriving now must not leave a question without its answer.
        withContext(NonCancellable) {
            repository.addChatMessage(user)
            repository.addChatMessage(answer)
        }
        return answer
    }

    /**
     * Extracts prescriber info, date, notes and medications from OCR/PDF text. Uses the active
     * Cloud AI or loaded local LLM when available, falling back seamlessly to the offline parser.
     */
    suspend fun extractPrescription(rawText: String, localModelReady: Boolean): ExtractedPrescription {
        val deterministic = MedicationPrescriptionParser.parsePrescription(rawText)
        val activeCloud = if (cloudConfig?.state?.value?.let { it.mode == AiBackendMode.CLOUD && it.isReadyForCloud } == true) cloudLlm else null
        val engine = activeCloud ?: if (localModelReady) llm else return deterministic
        return AiPrescriptionExtractor.extract(rawText, engine, deterministic, isLocalLlm = activeCloud == null)
    }
}
