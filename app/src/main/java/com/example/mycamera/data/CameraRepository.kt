package com.example.mycamera.data

import android.content.Context
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.mycamera.callback.TackPhotoCallback
import com.example.mycamera.manager.PhotoFileManager.PICTURES_DIR_PATH
import com.example.mycamera.manager.PhotoFileManager.PICTURES_PATH
import com.example.mycamera.utils.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CameraRepository(private val context: Context) {

    private val TAG = "CameraRepository"

    enum class FlashMode { OFF, ON, AUTO }

    private var camera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var currentFlashMode = FlashMode.OFF
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    // 保存 previewView 和 lifecycleOwner，用于摄像头切换后重新绑定
    private var storedPreviewView: PreviewView? = null
    private var storedLifecycleOwner: LifecycleOwner? = null

    suspend fun startCamera(
        previewView: PreviewView,
        lifecycleOwner: LifecycleOwner
    ) = withContext(Dispatchers.Main) {
        storedPreviewView = previewView
        storedLifecycleOwner = lifecycleOwner

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProvider = cameraProviderFuture.get()

        val preview = Preview.Builder().build().apply {
            setSurfaceProvider(previewView.surfaceProvider)
        }

        imageCapture = ImageCapture.Builder()
            .setTargetRotation(previewView.display.rotation)
            .setFlashMode(getCameraXFlashMode())
            .build()

        try {
            cameraProvider?.unbindAll()
            camera = cameraProvider?.bindToLifecycle(
                lifecycleOwner,
                cameraSelector,
                preview,
                imageCapture
            )
        } catch (e: Exception) {
            Log.e(TAG, "相机绑定失败", e)
        }
    }

    suspend fun takePhoto(callback: TackPhotoCallback?): File? = withContext(Dispatchers.IO) {
        val imageCapture = imageCapture ?: return@withContext null

        val photoFile = createPhotoFile()
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    Log.d(TAG, "照片保存成功: ${photoFile.absolutePath}")
                    callback?.onSuccess(photoFile.absolutePath)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "拍照失败", exception)
                    callback?.onFailed()
                }
            }
        )
        photoFile
    }

    // 修复：切换后重新绑定相机，而非仅 unbindAll
    suspend fun switchCamera() = withContext(Dispatchers.Main) {
        cameraSelector = if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        val previewView = storedPreviewView ?: return@withContext
        val lifecycleOwner = storedLifecycleOwner ?: return@withContext
        startCamera(previewView, lifecycleOwner)
    }

    // 点击对焦：在指定坐标触发 AF/AE 测光
    fun setFocus(x: Float, y: Float) {
        val previewView = storedPreviewView ?: return
        val factory = previewView.meteringPointFactory
        val point = factory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        camera?.cameraControl?.startFocusAndMetering(action)
    }

    // 双指缩放：根据缩放因子调整 zoomRatio
    fun scaleZoom(scaleFactor: Float) {
        val zoomState = camera?.cameraInfo?.zoomState?.value ?: return
        val newZoom = (zoomState.zoomRatio * scaleFactor).coerceIn(
            zoomState.minZoomRatio,
            zoomState.maxZoomRatio
        )
        camera?.cameraControl?.setZoomRatio(newZoom)
    }

    fun toggleFlashMode() {
        currentFlashMode = when (currentFlashMode) {
            FlashMode.OFF -> FlashMode.ON
            FlashMode.ON -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.OFF
        }
        updateFlashMode()
    }

    fun getFlashMode(): FlashMode = currentFlashMode

    private fun updateFlashMode() {
        imageCapture?.flashMode = getCameraXFlashMode()
    }

    private fun getCameraXFlashMode(): Int = when (currentFlashMode) {
        FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
        FlashMode.ON -> ImageCapture.FLASH_MODE_ON
        FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
    }

    private fun createPhotoFile(): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        var storageDir = context.getExternalFilesDir(PICTURES_DIR_PATH)
        if (storageDir == null) {
            storageDir = File(PICTURES_PATH)
            if (!storageDir.exists()) storageDir.mkdirs()
        }
        LogUtil.d(TAG, "createPhotoFile storageDir = $storageDir")
        return File.createTempFile("JPEG_${timeStamp}_", ".jpg", storageDir)
    }

    fun cleanup() {
        cameraExecutor.shutdown()
    }
}