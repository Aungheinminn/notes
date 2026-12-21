package com.aungheinmin.notes.data

import java.io.Serializable

enum class PinMode {
    /** Opens the Locked notes list. */
    UNLOCK,
    CREATE,
    CHANGE,
    /** After Forgot PIN, once the phone's own lock has been passed. */
    RESET,
    REMOVE,
}

enum class PinStep { CURRENT, NEW, CONFIRM }

sealed interface PinResult {
    data object Next : PinResult
    data class Wrong(val triesLeft: Int) : PinResult
    data object OutOfTries : PinResult
    data object Mismatch : PinResult
    /** [newPin] is the PIN to save, or null when the flow only checked the current one. */
    data class Done(val newPin: String?) : PinResult
}

/** Where a PIN screen is in its steps. Immutable and serializable so it survives rotation. */
data class PinFlow(val mode: PinMode, val step: Int = 0, val first: String = "") : Serializable {
    val steps: List<PinStep>
        get() = when (mode) {
            PinMode.UNLOCK, PinMode.REMOVE -> listOf(PinStep.CURRENT)
            PinMode.CREATE, PinMode.RESET -> listOf(PinStep.NEW, PinStep.CONFIRM)
            PinMode.CHANGE -> listOf(PinStep.CURRENT, PinStep.NEW, PinStep.CONFIRM)
        }

    val current: PinStep get() = steps[step]

    fun submit(pin: String, check: (String) -> PinCheck): Pair<PinFlow, PinResult> = when (current) {
        PinStep.CURRENT -> when (val result = check(pin)) {
            PinCheck.Right -> if (step == steps.lastIndex) this to PinResult.Done(null) else copy(step = step + 1) to PinResult.Next
            is PinCheck.Wrong -> this to PinResult.Wrong(result.triesLeft)
            PinCheck.OutOfTries -> this to PinResult.OutOfTries
        }
        PinStep.NEW -> copy(step = step + 1, first = pin) to PinResult.Next
        PinStep.CONFIRM ->
            if (pin == first) copy(first = "") to PinResult.Done(pin)
            else copy(step = steps.indexOf(PinStep.NEW), first = "") to PinResult.Mismatch
    }
}
