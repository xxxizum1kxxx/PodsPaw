package com.podspaw.protocol

import android.annotation.SuppressLint
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Bluetooth Core Spec AES-128 cryptographic helpers for Apple AirPods BLE Proximity Pairing:
 * - Resolvable Private Address (RPA) verification via IRK
 * - AES-ECB decryption of the trailing 16-byte encrypted battery payload via ENC_KEY
 */
object BluetoothCryptography {
    fun verifyRpa(address: String, irk: ByteArray): Boolean {
        if (irk.size != 16) return false
        val parts = address.split(":")
        if (parts.size != 6) return false
        val rpa = parts.map { it.toIntOrNull(16)?.toByte() ?: return false }.reversed().toByteArray()
        val prand = rpa.copyOfRange(3, 6)
        val hash = rpa.copyOfRange(0, 3)
        return hash.contentEquals(ah(irk, prand))
    }

    @SuppressLint("GetInstance")
    fun e(key: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.reversedArray(), "AES"))
        return cipher.doFinal(data.reversedArray()).reversedArray()
    }

    fun ah(k: ByteArray, r: ByteArray): ByteArray {
        val rPadded = ByteArray(16)
        r.copyInto(rPadded, 0, 0, minOf(3, r.size))
        return e(k, rPadded).copyOfRange(0, 3)
    }

    @SuppressLint("GetInstance")
    fun decryptProximityTail(manufacturerData: ByteArray, encKey: ByteArray): ByteArray? {
        if (manufacturerData.size < 16 || encKey.size != 16) return null
        return runCatching {
            val block = manufacturerData.copyOfRange(manufacturerData.size - 16, manufacturerData.size)
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey, "AES"))
            cipher.doFinal(block)
        }.getOrNull()
    }
}
