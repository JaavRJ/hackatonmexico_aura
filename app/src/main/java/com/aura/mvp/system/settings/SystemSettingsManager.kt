package com.aura.mvp.system.settings

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.provider.Settings
import com.aura.mvp.orchestration.agent.SystemSetting
import timber.log.Timber

/**
 * Manages toggling of native device system settings (Flashlight, Wi-Fi, Bluetooth).
 * Part of AURA's fast-path system execution.
 */
class SystemSettingsManager(private val context: Context) {

    /**
     * Executes the toggle action for the specified [SystemSetting].
     */
    fun toggleSetting(setting: SystemSetting, state: Boolean): Boolean {
        Timber.i("SystemSettingsManager: toggling $setting to state=$state")
        return when (setting) {
            SystemSetting.FLASHLIGHT -> toggleFlashlight(state)
            SystemSetting.WIFI -> toggleWifi(state)
            SystemSetting.BLUETOOTH -> toggleBluetooth(state)
        }
    }

    /**
     * Toggles the device flashlight on or off using CameraManager without requiring runtime camera permissions.
     */
    fun toggleFlashlight(enable: Boolean): Boolean {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            if (cameraManager == null) {
                Timber.e("SystemSettingsManager: CameraManager is null")
                return false
            }

            var flashCameraId: String? = null
            for (id in cameraManager.cameraIdList) {
                try {
                    val characteristics = cameraManager.getCameraCharacteristics(id)
                    val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    if (hasFlash) {
                        flashCameraId = id
                        break
                    }
                } catch (e: Exception) {
                    Timber.w(e, "SystemSettingsManager: error checking camera $id characteristics")
                }
            }

            val targetId = flashCameraId ?: cameraManager.cameraIdList.firstOrNull() ?: "0"
            cameraManager.setTorchMode(targetId, enable)
            Timber.i("SystemSettingsManager: flashlight set to $enable (camera $targetId)")
            true
        } catch (e: Exception) {
            Timber.e(e, "SystemSettingsManager: failed to toggle flashlight to $enable")
            false
        }
    }

    /**
     * Launches the Wi-Fi panel (Android 10+) or Wi-Fi settings activity.
     */
    fun toggleWifi(enable: Boolean): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val intent = Intent(Settings.Panel.ACTION_WIFI).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } else {
                val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
            Timber.i("SystemSettingsManager: opened Wi-Fi settings/panel")
            true
        } catch (e: Exception) {
            Timber.e(e, "SystemSettingsManager: error opening Wi-Fi panel")
            false
        }
    }

    /**
     * Launches the Bluetooth settings activity.
     */
    fun toggleBluetooth(enable: Boolean): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Timber.i("SystemSettingsManager: opened Bluetooth settings")
            true
        } catch (e: Exception) {
            Timber.e(e, "SystemSettingsManager: error opening Bluetooth settings")
            false
        }
    }
}
