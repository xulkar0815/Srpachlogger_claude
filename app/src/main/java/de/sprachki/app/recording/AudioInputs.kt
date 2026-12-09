package de.sprachki.app.recording

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** Ein wählbares Mikrofon. [deviceId] = null bedeutet: Standard-Mikrofon des Handys. */
data class AudioInput(
    val deviceId: Int?,
    val label: String,
    val isBluetooth: Boolean,
)

object AudioInputs {

    val PHONE = AudioInput(deviceId = null, label = "Handy-Mikrofon", isBluetooth = false)

    private val bluetoothTypes: Set<Int> = buildSet {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    /** Alle verfügbaren Eingänge: Handy-Mikrofon, kabelgebundene Headsets und Bluetooth-Mikrofone. */
    fun list(context: Context): List<AudioInput> {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val extra = devices.mapNotNull { device ->
            when {
                device.type in bluetoothTypes ->
                    AudioInput(device.id, "Bluetooth: ${device.productName}", isBluetooth = true)
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET ->
                    AudioInput(device.id, "Kabel/USB: ${device.productName}", isBluetooth = false)
                else -> null
            }
        }.distinctBy { it.label }
        return listOf(PHONE) + extra
    }

    fun find(context: Context, deviceId: Int?): AudioDeviceInfo? {
        if (deviceId == null) return null
        val audioManager = context.getSystemService(AudioManager::class.java)
        return audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == deviceId }
    }
}
