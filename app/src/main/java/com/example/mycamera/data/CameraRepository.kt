package com.example.mycamera.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.mycamera.callback.TackPhotoCallback
import com.example.mycamera.manager.PhotoFileManager
import com.example.mycamera.utils.LogUtil
import com.example.mycamera.utils.PhotoNaming
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

class CameraRepository(private val context: Context) {

    private val TAG = "CameraRepository"

    enum class FlashMode { OFF, ON, AUTO }

    private var camera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var currentFlashMode = FlashMode.OFF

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

        // 首次进入时 PreviewView 可能尚未 attach，display 为 null；做兜底避免启动失败
        val targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
        imageCapture = ImageCapture.Builder()
            .setTargetRotation(targetRotation)
            .setFlashMode(getCameraXFlashMode())
            .build()

        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.HIGHEST))
            .build()
        videoCapture = VideoCapture.withOutput(recorder)

        try {
            cameraProvider?.unbindAll()
            camera = cameraProvider?.bindToLifecycle(
                lifecycleOwner,
                cameraSelector,
                preview,
                imageCapture,
                videoCapture
            )
        } catch (e: Exception) {
            Log.e(TAG, "相机绑定失败", e)
            // 交给 Fragment 统一提示，避免只写日志、界面无反馈
            throw e
        }
    }

    /**
     * 拍照。保存结果通过回调返回，只有真正落盘成功才回调 onSuccess。
     */
    fun takePhoto(callback: TackPhotoCallback) {
        val capture = imageCapture ?: run {
            Log.e(TAG, "ImageCapture 未初始化")
            callback.onFailed()
            return
        }

        val target = try {
            PhotoStorage.createTarget(context)
        } catch (e: Exception) {
            Log.e(TAG, "创建照片输出失败", e)
            callback.onFailed()
            return
        }

        val outputOptions = if (target.useMediaStore) {
            ImageCapture.OutputFileOptions.Builder(
                context.contentResolver,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                requireNotNull(target.contentValues)
            ).build()
        } else {
            ImageCapture.OutputFileOptions.Builder(requireNotNull(target.file)).build()
        }

        LogUtil.d(TAG, "开始拍照: ${target.description}")
        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val savedUri = outputFileResults.savedUri
                    if (target.useMediaStore && savedUri == null) {
                        Log.e(TAG, "拍照成功但 CameraX 未返回 MediaStore URI")
                        PhotoStorage.discard(context, target)
                        callback.onFailed()
                        return
                    }
                    PhotoStorage.markSaved(context, target, savedUri)
                    val reference = if (target.useMediaStore) {
                        requireNotNull(savedUri).toString()
                    } else {
                        requireNotNull(target.file).absolutePath
                    }
                    Log.d(TAG, "照片保存成功: $reference")
                    callback.onSuccess(reference)
                }

                override fun onError(exception: ImageCaptureException) {
                    PhotoStorage.discard(context, target)
                    Log.e(TAG, "拍照失败: ${exception.message}", exception)
                    callback.onFailed()
                }
            }
        )
    }

    // 开始视频录制
    // onStart：录制开始回调；onFinalize(success, filePath)：录制结束回调
    fun startVideoRecording(
        onStart: () -> Unit,
        onFinalize: (success: Boolean, filePath: String) -> Unit
    ) {
        val videoCapture = videoCapture ?: run {
            Log.e(TAG, "videoCapture 未初始化")
            return
        }
        val videoFile = try {
            createVideoFile()
        } catch (e: Exception) {
            Log.e(TAG, "创建视频文件失败", e)
            onFinalize(false, "")
            return
        }
        val outputOptions = FileOutputOptions.Builder(videoFile).build()

        val recordingBuilder = videoCapture.output
            .prepareRecording(context, outputOptions)

        // 若已授予录音权限，则录制带音频的视频
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED) {
            recordingBuilder.withAudioEnabled()
        }

        activeRecording = recordingBuilder.start(
            ContextCompat.getMainExecutor(context)
        ) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    LogUtil.d(TAG, "视频录制开始: ${videoFile.absolutePath}")
                    onStart()
                }
                is VideoRecordEvent.Finalize -> {
                    val success = !event.hasError()
                    if (!success) Log.e(TAG, "视频录制结束，错误码: ${event.error}")
                    else LogUtil.d(TAG, "视频保存成功: ${videoFile.absolutePath}")
                    activeRecording = null
                    onFinalize(success, videoFile.absolutePath)
                }
            }
        }
    }

    // 停止视频录制
    fun stopVideoRecording() {
        activeRecording?.stop()
    }

    // 是否正在录制
    fun isRecording(): Boolean = activeRecording != null

    // 切换后重新绑定相机，而非仅 unbindAll
    suspend fun switchCamera() = withContext(Dispatchers.Main) {
        if (isRecording()) return@withContext

        val previewView = storedPreviewView ?: return@withContext
        val lifecycleOwner = storedLifecycleOwner ?: return@withContext

        val previousSelector = cameraSelector
        cameraSelector = if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        try {
            startCamera(previewView, lifecycleOwner)
        } catch (e: Exception) {
            // 目标摄像头不可用时回滚，避免后续一直绑定失败
            cameraSelector = previousSelector
            throw e
        }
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

    private fun createVideoFile(): File {
        var videosDir = context.getExternalFilesDir(PhotoFileManager.VIDEOS_DIR_PATH)
        if (videosDir == null) {
            videosDir = File(PhotoFileManager.VIDEOS_PATH ?: context.filesDir.absolutePath)
        }
        if (!videosDir.exists() && !videosDir.mkdirs()) {
            throw IllegalStateException("无法创建视频目录: ${videosDir.absolutePath}")
        }
        return File(videosDir, PhotoNaming.videoFileName())
    }

    fun cleanup() {
        activeRecording?.stop()
        activeRecording = null
    }
}
