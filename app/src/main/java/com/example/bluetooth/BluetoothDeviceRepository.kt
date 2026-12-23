package com.example.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.model.PairedBluetoothDevice

class BluetoothDeviceRepository(private val context: Context) {

    fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun getPairedDevices(
        selectedAddresses: Set<String>,
        aliases: Map<String, String> = emptyMap()
    ): List<PairedBluetoothDevice> {
        if (!hasBluetoothPermission()) return emptyList()
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = manager?.adapter ?: return emptyList()
        val bonded = runCatching { adapter.bondedDevices }.getOrNull() ?: return emptyList()

        return bonded.map { device ->
            val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Bluetooth Device"
            val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
            val deviceClass = runCatching { device.bluetoothClass?.deviceClass }.getOrNull()
            val isCar = isLikelyCarAudio(name, majorClass, deviceClass)
            PairedBluetoothDevice(
                name = name,
                address = device.address,
                isLikelyCarAudio = isCar,
                isSelectedTrigger = selectedAddresses.contains(device.address),
                alias = aliases[device.address]
            )
        }.sortedWith(
            compareByDescending<PairedBluetoothDevice> { it.isSelectedTrigger }
                .thenByDescending { it.isLikelyCarAudio }
                .thenBy { it.effectiveName.lowercase() }
        )
    }

    private fun isLikelyCarAudio(name: String, majorClass: Int?, deviceClass: Int?): Boolean {
        if (deviceClass == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO) return true
        val lower = name.lowercase()
        val hints = listOf(
            "car", "sync", "uconnect", "mylink", "entune", "honda", "toyota", "mazda",
            "ford", "subaru", "hyundai", "kia", "bmw", "audi", "volvo", "vw", "volkswagen",
            "tesla", "rivian", "lexus", "acura", "nissan", "chevy", "jeep", "multimedia",
            "handsfree", "hands-free", "stereo", "alpine", "pioneer", "kenwood", "android auto"
        )
        if (hints.any { lower.contains(it) }) return true
        return majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO
    }
}
