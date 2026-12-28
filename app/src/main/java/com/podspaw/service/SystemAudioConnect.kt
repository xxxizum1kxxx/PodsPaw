package com.podspaw.service

import com.podspaw.protocol.BluetoothSession
import java.lang.reflect.InvocationTargetException

/** A late profile callback is not a new opportunity to take audio. */
internal class AudioAttempt(session: BluetoothSession, val address: String, private val started: Long) {
    private val ticket = session.generation
    private val audio = session.audioGeneration
    private val manual = session.manual

    fun current(session: BluetoothSession, now: Long): Boolean =
        session.current(address, ticket) && session.audioGeneration == audio && (!manual || session.manualActive(now)) &&
            now - started in 0 until BluetoothSession.QUERY_TIMEOUT_MS

    fun canSuggestSettings(session: BluetoothSession, now: Long, visible: Boolean): Boolean =
        visible && manual && current(session, now)
}

/**
 * BluetoothDevice.connect() is public from API 37 (compile SDK 36 still needs a reflective call).
 * Earlier systems vary. Only try the old music method if the companion method is absent there,
 * or no association was made. A denial or a possibly delivered request never falls through.
 */
internal object SystemAudioConnect {
    enum class Result { REQUESTED, BLOCKED, UNAVAILABLE, DECLINED, UNCERTAIN, CANCELED }

    fun submit(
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
            if (sdk >= 37 || result != Result.UNAVAILABLE) return result
        } else if (sdk >= 37) {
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
