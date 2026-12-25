package com.podspaw.protocol

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.ParcelUuid
import com.podspaw.data.DiagnosticsLog

/**
 * Creates Classic BR/EDR L2CAP [BluetoothSocket] instances (type = 3) for Apple AirPods:
 * - PSM `0x1001` for AACP control/telemetry
 * - PSM `0x001F` for ATT characteristics (Custom Transparency, Hearing Aid, Loud Sound Reduction)
 *
 * Loads `libbluetooth_socket.so` so its `JNI_OnLoad` exempts `BluetoothSocket` and
 * `BluetoothDevice` from Android hidden-API restrictions.
 *
 * Note: Android's public `device.createInsecureL2capChannel(psm)` is **BLE CoC only** and
 * cannot connect to AirPods' Classic BR/EDR channels.
 */
object ClassicL2capSocketFactory {
    const val TYPE_L2CAP = 3
    const val PSM_AACP = 0x1001
    const val PSM_ATT = 0x001F

    val libraryLoaded: Boolean = runCatching {
        System.loadLibrary("bluetooth_socket")
        true
    }.onFailure { t ->
        DiagnosticsLog.log("L2CAP", "libbluetooth_socket.so load failed: ${t.message}")
    }.getOrDefault(false)

    val hiddenApiExempted: Boolean
        get() = runCatching {
            val ctors = BluetoothSocket::class.java.declaredConstructors
            ctors.any { ctor ->
                val params = ctor.parameterTypes
                params.size >= 6 &&
                    params.any { it == ParcelUuid::class.java } &&
                    params.any { it == BluetoothDevice::class.java }
            }
        }.getOrDefault(false)

    fun createBrEdrL2capSocket(
        adapter: BluetoothAdapter,
        device: BluetoothDevice,
        psm: Int,
        uuid: ParcelUuid,
    ): BluetoothSocket {
        // Ensure hidden API exemption library is initialized before reflection
        if (!libraryLoaded) {
            DiagnosticsLog.log("L2CAP", "Attempting socket creation without libbluetooth_socket.so")
        }

        val constructorSpecs = listOf(
            arrayOf<Any>(adapter, device, TYPE_L2CAP, true, true, psm, uuid), // Android 16 QPR3+
            arrayOf<Any>(device, TYPE_L2CAP, true, true, psm, uuid),          // Android 12–16
            arrayOf<Any>(device, TYPE_L2CAP, 1, true, true, psm, uuid),       // OEM variant A
            arrayOf<Any>(TYPE_L2CAP, 1, true, true, device, psm, uuid),       // OEM variant B
            arrayOf<Any>(TYPE_L2CAP, true, true, device, psm, uuid),          // Legacy AOSP
        )

        var lastError: Throwable? = null
        for ((index, args) in constructorSpecs.withIndex()) {
            try {
                val paramTypes = args.map { it::class.javaPrimitiveType ?: it::class.java }.toTypedArray()
                val ctor = BluetoothSocket::class.java.getDeclaredConstructor(*paramTypes)
                ctor.isAccessible = true
                val socket = ctor.newInstance(*args) as BluetoothSocket
                DiagnosticsLog.log("L2CAP", "Created BR/EDR L2CAP socket (psm=0x${psm.toString(16)}) via signature #${index + 1}")
                return socket
            } catch (t: Throwable) {
                lastError = t
            }
        }

        val msg = "Failed to create BR/EDR L2CAP socket for psm=0x${psm.toString(16)} after ${constructorSpecs.size} signatures"
        DiagnosticsLog.log("L2CAP", "$msg: ${lastError?.message}")
        throw lastError ?: IllegalStateException(msg)
    }
}
