package app.reseam.manager.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TurnstileWidget(val siteKey: String, val action: String, val cData: String)

@Serializable
data class HoldSpec(val requiredMs: Long, val releaseMs: Long)

/** A person shows they are there: holds a button for [HoldSpec.requiredMs], lets go within [HoldSpec.releaseMs], and passes the source's Turnstile widget on a page at [origin]. */
@Serializable
data class HoldCheck(val origin: String, val turnstile: TurnstileWidget, val hold: HoldSpec)

@Serializable
enum class PointerKind {
    @SerialName("touch")
    Touch,

    @SerialName("mouse")
    Mouse,

    @SerialName("pen")
    Pen,
}

/** How the person held the button. [x] and [y] are where the press landed from the button's center, and [approach] the pointer's moves over it before. */
@Serializable
data class Gesture(val heldMs: Long, val waitedMs: Long, val moves: Int, val pointer: PointerKind, val x: Float, val y: Float, val approach: Int)

@Serializable
data class PassedCheck(val token: String, val gesture: Gesture)

class PendingHoldCheck(val check: HoldCheck, private val answer: CompletableDeferred<PassedCheck?>) {
    fun pass(passed: PassedCheck) {
        answer.complete(passed)
    }

    fun dismiss() {
        answer.complete(null)
    }
}

/** Checks a download source asks of the person using Manager, one at a time like the questions that bring them. */
class HoldChecks {
    private val asking = MutableStateFlow<PendingHoldCheck?>(null)
    val pending: StateFlow<PendingHoldCheck?> = asking.asStateFlow()

    /** Nobody looking, as during a background update, means nobody to pass it. */
    suspend fun pass(check: HoldCheck): PassedCheck {
        if (asking.subscriptionCount.value == 0) throw Failure.CheckNotPassed()
        val answer = CompletableDeferred<PassedCheck?>()
        asking.value = PendingHoldCheck(check, answer)
        try {
            return answer.await() ?: throw Failure.CheckNotPassed()
        } finally {
            asking.value = null
        }
    }
}
