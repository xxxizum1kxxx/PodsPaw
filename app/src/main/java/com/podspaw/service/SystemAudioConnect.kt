package com.podspaw.service

import com.podspaw.protocol.BluetoothSession
import java.lang.reflect.InvocationTargetException

/** A late profile callback is not a new opportunity to take audio. */
internal class AudioAttempt(session: BluetoothSession, val address: String, private val started: Long) {
    private val ticket = session.generation
    private val audio = session.audioGeneration
    private val pressedAt = session.manualStartedAt

    // The worker may resume after a suspension. Read only the two published generations
    // and captured timestamps here. All decisions about current intent stay on main.
    fun fresh(session: BluetoothSession, now: Long): Boolean =
        session.generation == ticket && session.audioGeneration == audio &&
            now - started in 0 until BluetoothSession.QUERY_TIMEOUT_MS &&
            (pressedAt == null || BluetoothSession.freshButton(pressedAt, now))

    fun current(session: BluetoothSession, now: Long): Boolean =
        session.current(address, ticket) && (pressedAt == null || session.manualActive(now)) && fresh(session, now)

    fun canSuggestSettings(session: BluetoothSession, now: Long, visible: Boolean): Boolean =
        visible && pressedAt != null && current(session, now)
}

/**
 * BluetoothDevice.connect() is public from API 37 (compile SDK 36 still needs a reflective call).
 * Earlier systems vary. Only try the old music method if the companion method is absent there,
 * or no association was made. A denial or a possibly delivered request never falls through.
 */
internal object SystemAudioConnect {
    enum class Result { REQUESTED, BLOCKED, UNAVAILABLE, DECLINED, UNCERTAIN, CANCELED }

    fun requiresAssociation(sdk: Int): Boolean = sdk >= 37

    inline fun submit(
        sdk: Int,
        associated: Boolean,
        eligible: () -> Boolean,
        companionConnect: () -> Int?,
        legacyMusic: () -> Boolean?,
    ): Result {
        if (!eligible()) return Result.CANCELED
        if (associated) {
            val result = invoke {
                when (companionConnect()) {
                    0 -> Result.REQUESTED // BluetoothStatusCodes.SUCCESS
                    null -> Result.UNCERTAIN
                    else -> Result.BLOCKED
                }
            }
            if (requiresAssociation(sdk) || result != Result.UNAVAILABLE) return result
        } else if (requiresAssociation(sdk)) {
            return Result.BLOCKED
        }
        if (!eligible()) return Result.CANCELED
        return invoke {
            when (legacyMusic()) {
                true -> Result.REQUESTED
                false -> Result.DECLINED
                null -> Result.UNCERTAIN
            }
        }
    }

    private inline fun invoke(action: () -> Result): Result = try {
        action()
    } catch (e: InvocationTargetException) {
        if (e.cause is SecurityException) Result.BLOCKED else Result.UNCERTAIN
    } catch (_: SecurityException) {
        Result.BLOCKED
    } catch (_: ReflectiveOperationException) {
        Result.UNAVAILABLE
    } catch (_: RuntimeException) {
        Result.UNCERTAIN
    }
}
