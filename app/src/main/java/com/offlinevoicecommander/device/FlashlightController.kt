package com.offlinevoicecommander.device

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FlashlightController(context: Context) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val _isTorchOn = MutableStateFlow(false)
    val isTorchOn: StateFlow<Boolean> = _isTorchOn.asStateFlow()

    private var callbackRegistered = false

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            _isTorchOn.value = enabled
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            _isTorchOn.value = false
        }
    }

    init {
        registerCallbackIfNeeded()
    }

    private fun registerCallbackIfNeeded() {
        if (callbackRegistered) return
        try {
            cameraManager?.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
            callbackRegistered = true
        } catch (_: Exception) {
            callbackRegistered = false
        }
    }

    fun isFlashAvailable(): Boolean {
        return findFlashCameraId() != null
    }

    fun setFlashlight(enabled: Boolean): Result<Boolean> {
        val manager = cameraManager
            ?: return Result.failure(IllegalStateException("Camera service unavailable on this device."))
        val cameraId = findFlashCameraId()
            ?: return Result.failure(IllegalStateException("No hardware flashlight found on this device."))

        return try {
            manager.setTorchMode(cameraId, enabled)
            _isTorchOn.value = enabled
            Result.success(enabled)
        } catch (e: CameraAccessException) {
            Result.failure(IllegalStateException("Camera flash is currently in use or unavailable: ${e.message}"))
        } catch (e: SecurityException) {
            Result.failure(IllegalStateException("Permission denied while accessing flashlight."))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Failed to change flashlight state: ${e.message}"))
        }
    }

    fun toggleFlashlight(): Result<Boolean> {
        return setFlashlight(!_isTorchOn.value)
    }

    private fun findFlashCameraId(): String? {
        val manager = cameraManager ?: return null
        return try {
            var fallbackId: String? = null
            for (id in manager.cameraIdList) {
                val characteristics = manager.getCameraCharacteristics(id)
                val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                if (!hasFlash) continue
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    return id
                }
                if (fallbackId == null) {
                    fallbackId = id
                }
            }
            fallbackId
        } catch (_: Exception) {
            null
        }
    }

    fun release() {
        if (callbackRegistered) {
            runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
            callbackRegistered = false
        }
    }
}
