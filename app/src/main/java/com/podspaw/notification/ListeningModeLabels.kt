package com.podspaw.notification

import android.content.Context
import androidx.annotation.StringRes
import com.podspaw.R
import com.podspaw.protocol.ListeningMode

@StringRes
fun ListeningMode.labelResId(): Int = when (this) {
    ListeningMode.OFF -> R.string.mode_off
    ListeningMode.TRANSPARENCY -> R.string.mode_transparency
    ListeningMode.ADAPTIVE -> R.string.mode_adaptive
    ListeningMode.ANC -> R.string.mode_anc
}

fun ListeningMode.localizedLabel(context: Context): String = context.getString(labelResId())
