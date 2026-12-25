package com.podspaw

import com.podspaw.data.PodsRepository
import com.podspaw.data.StemPressAction
import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AttHandle
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.TransparencyConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Guarantees NO UI control silently mutates only in-memory state without emitting
 * its real AACP or ATT wire packet.
 */
class PodsRepositoryWiringTest {
    private val sentAacp = mutableListOf<ByteArray>()
    private val sentAtt = mutableListOf<Pair<AttHandle, ByteArray>>()

    @Before
    fun setUp() {
        sentAacp.clear()
        sentAtt.clear()
        PodsRepository.onSendAacpPacket = { sentAacp += it }
        PodsRepository.onSendAttWrite = { h, d -> sentAtt += h to d }
    }

    @After
    fun tearDown() {
        PodsRepository.onSendAacpPacket = null
        PodsRepository.onSendAttWrite = null
    }

    @Test
    fun everySmartAudioAndControlToggleEmitsWirePackets() {
        PodsRepository.setListeningMode(ListeningMode.TRANSPARENCY)
        PodsRepository.setPersonalizedVolume(true)
        PodsRepository.setConversationalAwareness(true)
        PodsRepository.setLoudSoundReduction(true)
        PodsRepository.updateControls {
            it.copy(
                leftPressAndHold = StemPressAction.DIGITAL_ASSISTANT,
                listeningCycleMask = 0b1101,
                ancWithOneBud = true,
                pauseOnSleep = true,
                headTrackingEnabled = true,
            )
        }

        val controlIds = sentAacp
            .filter { it.size > 6 && it[4] == AacpOpcodes.CONTROL_COMMAND }
            .mapNotNull { ControlCommandId.fromCode(it[6]) }
            .toSet()

        assertTrue(ControlCommandId.LISTENING_MODE in controlIds)
        assertTrue(ControlCommandId.ADAPTIVE_VOLUME_CONFIG in controlIds)
        assertTrue(ControlCommandId.CONVERSATION_DETECT_CONFIG in controlIds)
        assertTrue(ControlCommandId.PPE_TOGGLE_CONFIG in controlIds)
        assertTrue(ControlCommandId.CLICK_HOLD_MODE in controlIds)
        assertTrue(ControlCommandId.LISTENING_MODE_CONFIGS in controlIds)
        assertTrue(ControlCommandId.ONE_BUD_ANC_MODE in controlIds)
        assertTrue(ControlCommandId.SLEEP_DETECTION_CONFIG in controlIds)
        assertTrue(sentAacp.any { it[4] == AacpOpcodes.HEAD_TRACKING })
        assertTrue(sentAtt.any { it.first == AttHandle.LOUD_SOUND_REDUCTION })
    }

    @Test
    fun transparencyAndHearingAidEmitExact104ByteAttStructs() {
        PodsRepository.updateTransparency(TransparencyConfig(enabled = true, amplification = 0.8f))
        PodsRepository.updateHearingAid(HearingAidConfig(enabled = true, ownVoiceAmplification = 0.6f))

        val transp = sentAtt.firstOrNull { it.first == AttHandle.TRANSPARENCY }
        val ha = sentAtt.firstOrNull { it.first == AttHandle.HEARING_AID }
        assertEquals(104, transp?.second?.size)
        assertEquals(104, ha?.second?.size)
        assertTrue(sentAacp.any { it[4] == AacpOpcodes.HEADPHONE_ACCOMMODATION })
    }
}
