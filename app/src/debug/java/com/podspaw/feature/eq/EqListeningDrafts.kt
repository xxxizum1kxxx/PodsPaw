package com.podspaw.feature.eq

import com.podspaw.audio.engine.TemporaryEq
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.TargetCurve

/** Sighted product checks only. The blind player uses separate level-controlled clips. */
internal data class ListeningDraft(
    override val profile: AutoEqProfile,
    override val preampOnly: Boolean = false,
) : TemporaryEq

/** Only the two reviewed identities in the debug build have listening hypotheses. */
internal fun listeningDrafts(key: String?, ancOn: Boolean): List<ListeningDraft> {
    val (first, second) = when (key) {
        "airpods_pro_3" -> PeqBand(freqHz = 7500.0, gainDb = -2.0) to
            PeqBand(freqHz = 650.0, gainDb = 0.8, q = 0.8)
        "airpods_4_anc" -> if (ancOn) {
            PeqBand(freqHz = 600.0, gainDb = 0.6, q = 0.85) to PeqBand(freqHz = 7500.0, gainDb = -1.0)
        } else return emptyList()
        else -> return emptyList()
    }
    val model = BuiltInEqCatalog.defaultForModel(key)
    fun draft(id: String, vararg filters: PeqBand) = ListeningDraft(
        AutoEqProfile(
            id = "debug_listening_${key}_$id",
            name = id,
            modelKey = model.modelKey,
            modelDisplayName = model.modelDisplayName,
            targetCurve = TargetCurve.CUSTOM,
            preampDb = 0.0, // The live backend computes the strict preamp on its own grid.
            bands = filters.toList(),
            sourceNote = "Unvalidated listening hypothesis",
            isBuiltIn = false,
        ),
    )
    return listOf(draft("A"), draft("B", first), draft("C", first, second), draft("D", second))
}
