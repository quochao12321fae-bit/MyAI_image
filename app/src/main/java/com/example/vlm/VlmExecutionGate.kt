package com.example.vlm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Explicit Single-Slot Hardware Execution State Machine (Checkpoint P1 / M07-M12, V01).
 *
 * Ensures that at most ONE heavy model (either an Image Generator or Qwen3-VL-4B-Instruct)
 * occupies NPU/RAM at any time, and transitions through verified release stages:
 * IDLE -> STOPPING -> VERIFY_RELEASE -> (VLM_LOADING -> VLM_ANALYZING -> VLM_UNLOADING | IMAGE_LOADING -> IMAGE_GENERATING) -> IDLE.
 * If any release/unload fails, transitions to FAILED (fail-closed) until explicit recovery.
 */
enum class ModelSlotState {
    IDLE,
    STOPPING,
    VERIFY_RELEASE,
    VLM_LOADING,
    VLM_ANALYZING,
    VLM_UNLOADING,
    IMAGE_LOADING,
    IMAGE_GENERATING,
    FAILED
}

data class ModelSlotStatus(
    val state: ModelSlotState = ModelSlotState.IDLE,
    val activeOwnerId: String? = null,
    val activeBackend: String? = null,
    val activeRequestToken: String? = null,
    val detailMessage: String? = null,
    val errorMessage: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class RequestExecutionSnapshot(
    val requestToken: String = UUID.randomUUID().toString(),
    val selectedModelId: String,
    val prompt: String = "",
    val referenceCount: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val requestId: String
        get() = requestToken
}

object VlmExecutionGate {
    private val vlmBusy = AtomicBoolean(false)
    @Volatile private var unsafeReleaseReason: String? = null

    private val _slotStatus = MutableStateFlow(ModelSlotStatus())
    val slotStatus: StateFlow<ModelSlotStatus> = _slotStatus.asStateFlow()

    private val _transitionHistory = ArrayDeque<ModelSlotState>(32)

    fun createRequestSnapshot(
        modelId: String,
        prompt: String = "",
        referenceCount: Int = 0
    ): RequestExecutionSnapshot = RequestExecutionSnapshot(
        selectedModelId = modelId,
        prompt = prompt,
        referenceCount = referenceCount
    )

    @Synchronized
    fun transitionTo(
        newState: ModelSlotState,
        ownerId: String? = _slotStatus.value.activeOwnerId,
        requestToken: String? = _slotStatus.value.activeRequestToken,
        errorMessage: String? = null,
        activeBackend: String? = _slotStatus.value.activeBackend,
        detailMessage: String? = null
    ) {
        _transitionHistory.addLast(newState)
        while (_transitionHistory.size > 32) {
            _transitionHistory.removeFirst()
        }
        _slotStatus.value = ModelSlotStatus(
            state = newState,
            activeOwnerId = ownerId,
            activeBackend = activeBackend,
            activeRequestToken = requestToken,
            detailMessage = detailMessage,
            errorMessage = errorMessage,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun transitionSlot(
        newState: ModelSlotState,
        activeOwnerId: String? = _slotStatus.value.activeOwnerId,
        activeBackend: String? = _slotStatus.value.activeBackend,
        detailMessage: String? = null,
        requestId: String? = _slotStatus.value.activeRequestToken
    ) {
        transitionTo(
            newState = newState,
            ownerId = activeOwnerId,
            requestToken = requestId,
            errorMessage = if (newState == ModelSlotState.FAILED) detailMessage else null,
            activeBackend = activeBackend,
            detailMessage = detailMessage
        )
    }

    @Synchronized
    fun getRecentTransitions(): List<ModelSlotState> = _transitionHistory.toList()

    @Synchronized
    fun clearTransitionHistoryForTest() {
        _transitionHistory.clear()
    }

    fun enterVlm(requestToken: String? = null): Boolean {
        if (unsafeReleaseReason != null) return false
        val currentState = _slotStatus.value.state
        if (currentState == ModelSlotState.IMAGE_LOADING || currentState == ModelSlotState.IMAGE_GENERATING || currentState == ModelSlotState.FAILED) {
            return false
        }
        val acquired = vlmBusy.compareAndSet(false, true)
        if (acquired) {
            transitionTo(ModelSlotState.VLM_LOADING, ownerId = "analysis-disabled", requestToken = requestToken)
        }
        return acquired
    }

    fun markVlmAnalyzing(requestToken: String? = null) {
        if (vlmBusy.get()) {
            transitionTo(ModelSlotState.VLM_ANALYZING, ownerId = "analysis-disabled", requestToken = requestToken)
        }
    }

    fun markVlmUnloading(requestToken: String? = null) {
        if (vlmBusy.get()) {
            transitionTo(ModelSlotState.VLM_UNLOADING, ownerId = "analysis-disabled", requestToken = requestToken)
        }
    }

    fun leaveVlm() {
        vlmBusy.set(false)
        if (unsafeReleaseReason == null && _slotStatus.value.state != ModelSlotState.FAILED) {
            transitionTo(ModelSlotState.IDLE, ownerId = null, requestToken = null)
        }
    }

    fun blockImages(reason: String) {
        val cleanReason = reason.take(240)
        unsafeReleaseReason = cleanReason
        transitionTo(ModelSlotState.FAILED, ownerId = _slotStatus.value.activeOwnerId, errorMessage = cleanReason)
    }

    fun isVlmBusy(): Boolean = vlmBusy.get()

    fun imageLoadBlockReason(): String? = unsafeReleaseReason ?: if (vlmBusy.get())
        "VLM đang phân tích hoặc giải phóng bộ nhớ; không thể nạp model ảnh đồng thời." else null

    /**
     * Resets the fail-closed lock ONLY after caller has verified all native processes and ports are released.
     */
    @Synchronized
    fun clearFailedStateAfterVerifiedCleanup() {
        unsafeReleaseReason = null
        vlmBusy.set(false)
        transitionTo(ModelSlotState.IDLE, ownerId = null, requestToken = null, errorMessage = null)
    }

    @Synchronized
    fun resetFailedSlotToIdle(reason: String = "") {
        clearFailedStateAfterVerifiedCleanup()
    }
}
