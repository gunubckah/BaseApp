package com.example.mycamera.fragment

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.example.mycamera.R
import com.example.mycamera.callback.TackPhotoCallback
import com.example.mycamera.data.CameraRepository
import com.example.mycamera.data.PhotoStorage
import com.example.mycamera.databinding.FragmentCameraBinding
import com.example.mycamera.manager.PhotoFileManager
import com.example.mycamera.presentation.CameraFragmentDirections
import com.example.mycamera.utils.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class CameraFragment : Fragment() {

    private val TAG = "CameraFragment"
    private var _binding: FragmentCameraBinding? = null
    private val binding get() = _binding!!

    private lateinit var cameraRepository: CameraRepository

    // 网格线开关状态
    private var isGridVisible = false

    // 拍照/视频 模式
    private enum class CaptureMode { PHOTO, VIDEO }
    private var captureMode = CaptureMode.PHOTO

    // 拍照中标记，避免重复点击
    private var isCapturing = false

    // 拍照超时保护，避免回调丢失后按钮一直不可用
    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureTimeout: Runnable? = null

    // 最近一张照片引用（content:// 或文件路径）；视频缩略图时为 null
    private var lastPhotoReference: String? = null

    // 录制计时
    private var recordingSeconds = 0
    private var timerHandler: Handler? = null
    private var timerRunnable: Runnable? = null

    // 录制动画（红点闪烁）
    private var dotBlinkAnimator: ObjectAnimator? = null

    // 媒体读取权限：用于进入相机时恢复旧照片；拒绝不影响拍照
    private val mediaReadPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    // 需要申请的权限：CAMERA 必需；录音/媒体读取可选；API 28 及以下写公共相册需要存储权限
    private val requiredPermissions: Array<String>
        get() = buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            add(mediaReadPermission)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }.toTypedArray()

    // 权限请求启动器
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        // 相机权限是必须的；录音/媒体读取拒绝不影响相机启动
        val cameraGranted = permissions[Manifest.permission.CAMERA] == true
        if (cameraGranted) {
            if (_binding != null) {
                startCamera()
                // 用户可能刚授予媒体读取权限，重新加载一次最近照片/视频缩略图
                loadLatestMediaPreview()
            }
        } else {
            val permanentlyDenied =
                !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
            if (permanentlyDenied) {
                showPermissionSettingsDialog()
            } else {
                Toast.makeText(
                    requireContext(),
                    R.string.camera_permission_required,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // 相机权限已授予、但媒体读取权限缺失时单独补申请（常见于覆盖安装/升级）
    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // 无论完整授权还是 Android 14 的“选择部分照片”，都重新查询一次
        loadLatestMediaPreview()
    }

    // 手势识别器：双指缩放
    private lateinit var scaleGestureDetector: ScaleGestureDetector

    // 手势识别器：单击对焦
    private lateinit var tapGestureDetector: GestureDetector

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCameraBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        cameraRepository = CameraRepository(requireContext())
        applyTopControlsInsets()

        if (hasCameraPermission()) {
            // 等 PreviewView attach 后再启动，确保能拿到正确的 display 旋转信息
            binding.previewView.post {
                if (_binding != null) startCamera()
            }
            // 覆盖安装/升级时相机权限可能已存在，但媒体读取权限是新增的
            if (!hasMediaReadPermission()) {
                mediaPermissionLauncher.launch(mediaReadPermission)
            }
        } else {
            requestPermissions()
        }

        setupGestureDetectors()
        setupClickListeners()
        setupTouchListener()
        loadLatestMediaPreview()
    }

    /**
     * 顶部控制栏避开状态栏/刘海。
     *
     * 布局里只保留 8dp 的视觉间距，状态栏高度通过 WindowInsets 动态叠加，
     * 避免固定 margin 在状态栏更高的机型上继续重合。
     */
    private fun applyTopControlsInsets() {
        val topControls = binding.topControls
        val basePaddingTop = topControls.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(topControls) { view, insets ->
            val safeTop = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            ).top
            view.setPadding(
                view.paddingLeft,
                basePaddingTop + safeTop,
                view.paddingRight,
                view.paddingBottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(topControls)
    }

    // 只以相机权限作为启动门槛；媒体/存储权限不应阻塞相机
    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasMediaReadPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            requireContext(),
            mediaReadPermission
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissions() {
        requestPermissionLauncher.launch(requiredPermissions)
    }

    // 引导用户前往系统设置手动开启权限
    private fun showPermissionSettingsDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.permission_denied_title)
            .setMessage(R.string.permission_denied_message)
            .setPositiveButton(R.string.go_to_settings) { _, _ ->
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", requireContext().packageName, null)
                }
                startActivity(intent)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // 初始化双指缩放 & 单击对焦手势
    private fun setupGestureDetectors() {
        scaleGestureDetector = ScaleGestureDetector(
            requireContext(),
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    cameraRepository.scaleZoom(detector.scaleFactor)
                    return true
                }
            }
        )

        tapGestureDetector = GestureDetector(
            requireContext(),
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    // 对焦坐标传给 CameraX（相对于 previewView）
                    cameraRepository.setFocus(e.x, e.y)
                    // 在 previewContainer FrameLayout 内绝对定位显示对焦框
                    showFocusIndicator(e.x, e.y)
                    return true
                }
            }
        )
    }

    // 触摸监听设置在 previewContainer（FrameLayout），同时转发给两个手势识别器
    private fun setupTouchListener() {
        binding.previewContainer.setOnTouchListener { _, event ->
            scaleGestureDetector.onTouchEvent(event)
            tapGestureDetector.onTouchEvent(event)
            true
        }
    }

    // 对焦指示框：在 FrameLayout(previewContainer) 内使用 setX/setY 绝对定位
    private fun showFocusIndicator(x: Float, y: Float) {
        val indicator = binding.focusIndicator
        val halfSize = resources.getDimension(R.dimen.focus_indicator_size) / 2f

        indicator.x = x - halfSize
        indicator.y = y - halfSize

        indicator.animate().cancel()
        indicator.alpha = 1f
        indicator.scaleX = 1.5f
        indicator.scaleY = 1.5f
        indicator.visibility = View.VISIBLE

        indicator.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(200)
            .withEndAction {
                indicator.animate()
                    .alpha(0f)
                    .setStartDelay(1500)
                    .setDuration(300)
                    .withEndAction { indicator.visibility = View.GONE }
                    .start()
            }
            .start()
    }

    private fun setupClickListeners() {
        binding.btnCapture.setOnClickListener { handleCaptureButton() }
        binding.btnSwitchCamera.setOnClickListener { switchCamera() }
        binding.btnFlash.setOnClickListener { toggleFlash() }
        binding.btnMode.setOnClickListener { toggleGrid() }
        binding.ivLastPhoto.setOnClickListener { openLastPhoto() }
        binding.tvModePhoto.setOnClickListener { switchCaptureMode(CaptureMode.PHOTO) }
        binding.tvModeVideo.setOnClickListener { switchCaptureMode(CaptureMode.VIDEO) }
    }

    // 快门/录制按钮：根据当前模式分发逻辑
    private fun handleCaptureButton() {
        when (captureMode) {
            CaptureMode.PHOTO -> capturePhoto()
            CaptureMode.VIDEO -> {
                if (cameraRepository.isRecording()) stopVideoRecording()
                else startVideoRecording()
            }
        }
    }

    // 切换拍照/视频模式
    private fun switchCaptureMode(mode: CaptureMode) {
        if (captureMode == mode) return
        if (cameraRepository.isRecording()) {
            Toast.makeText(requireContext(), R.string.recording_busy, Toast.LENGTH_SHORT).show()
            return
        }
        captureMode = mode
        when (mode) {
            CaptureMode.PHOTO -> {
                binding.tvModePhoto.apply {
                    setTextColor(Color.WHITE)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                binding.tvModeVideo.apply {
                    setTextColor(Color.parseColor("#80FFFFFF"))
                    setTypeface(null, android.graphics.Typeface.NORMAL)
                }
                binding.btnCapture.setImageResource(R.drawable.ic_camera)
            }
            CaptureMode.VIDEO -> {
                binding.tvModeVideo.apply {
                    setTextColor(Color.WHITE)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                binding.tvModePhoto.apply {
                    setTextColor(Color.parseColor("#80FFFFFF"))
                    setTypeface(null, android.graphics.Typeface.NORMAL)
                }
                binding.btnCapture.setImageResource(R.drawable.ic_video_camera)
            }
        }
    }

    // 开始视频录制
    private fun startVideoRecording() {
        if (cameraRepository.isRecording()) return

        // 检查并提示录音权限状态
        val hasAudio = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudio) {
            Toast.makeText(
                requireContext(),
                R.string.no_audio_permission,
                Toast.LENGTH_SHORT
            ).show()
        }

        cameraRepository.startVideoRecording(
            onStart = {
                val b = _binding ?: return@startVideoRecording
                b.btnCapture.setImageResource(R.drawable.ic_stop_record)
                b.recordingIndicator.visibility = View.VISIBLE
                startRecordingTimer()
                startDotBlink()
            },
            onFinalize = { success, filePath ->
                val b = _binding ?: return@startVideoRecording
                b.btnCapture.setImageResource(R.drawable.ic_video_camera)
                b.recordingIndicator.visibility = View.GONE
                stopRecordingTimer()
                stopDotBlink()
                val msg = if (success) R.string.video_saved else R.string.video_save_failed
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                if (success && filePath.isNotEmpty()) updateLastVideoPreview(filePath)
            }
        )
    }

    // 停止视频录制（UI 在 onFinalize 回调中统一处理）
    private fun stopVideoRecording() {
        cameraRepository.stopVideoRecording()
    }

    // 录制计时器
    private fun startRecordingTimer() {
        recordingSeconds = 0
        updateTimerDisplay()
        val runnable = object : Runnable {
            override fun run() {
                recordingSeconds++
                updateTimerDisplay()
                timerHandler?.postDelayed(this, 1000)
            }
        }
        timerRunnable = runnable
        timerHandler = Handler(Looper.getMainLooper()).also {
            it.postDelayed(runnable, 1000)
        }
    }

    private fun stopRecordingTimer() {
        timerRunnable?.let { timerHandler?.removeCallbacks(it) }
        timerHandler = null
        timerRunnable = null
        recordingSeconds = 0
    }

    private fun updateTimerDisplay() {
        val m = recordingSeconds / 60
        val s = recordingSeconds % 60
        _binding?.tvRecordTimer?.text = String.format(Locale.US, "%02d:%02d", m, s)
    }

    // 录制红点闪烁动画
    private fun startDotBlink() {
        dotBlinkAnimator = ObjectAnimator.ofFloat(binding.recordingDot, View.ALPHA, 1f, 0f).apply {
            duration = 600
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            start()
        }
    }

    private fun stopDotBlink() {
        dotBlinkAnimator?.cancel()
        dotBlinkAnimator = null
        _binding?.recordingDot?.alpha = 1f
    }

    private fun startCamera() {
        val currentBinding = _binding ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            if (view == null) return@launch
            try {
                cameraRepository.startCamera(
                    previewView = currentBinding.previewView,
                    lifecycleOwner = viewLifecycleOwner
                )
            } catch (e: Exception) {
                Toast.makeText(
                    requireContext(),
                    getString(R.string.camera_start_failed, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private data class LatestMedia(
        val reference: String,
        val timestamp: Long,
        val isVideo: Boolean
    )

    // 进入相机页时自动读取最近一张照片/视频；重装后也能从 MediaStore 找回旧照片
    private fun loadLatestMediaPreview() {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val latest = withContext(Dispatchers.IO) {
                val photo = PhotoStorage.latestItem(appContext)
                val video = latestVideo(appContext)
                when {
                    photo == null -> video
                    video == null -> LatestMedia(photo.reference, photo.timestamp, false)
                    video.timestamp > photo.timestamp -> video
                    else -> LatestMedia(photo.reference, photo.timestamp, false)
                }
            }

            if (_binding == null) return@launch
            if (latest == null) {
                _binding?.ivLastPhoto?.setImageDrawable(null)
                LogUtil.d(TAG, "未找到照片或视频")
                return@launch
            }

            if (latest.isVideo) {
                updateLastVideoPreview(latest.reference)
            } else {
                updateLastPhotoPreview(latest.reference)
            }
            LogUtil.d(TAG, "最近媒体: ${latest.reference}")
        }
    }

    private fun latestVideo(context: android.content.Context): LatestMedia? {
        val dir = PhotoFileManager.VIDEOS_PATH?.let(::File)
            ?: context.getExternalFilesDir(PhotoFileManager.VIDEOS_DIR_PATH)
        if (dir?.isDirectory != true) return null

        return dir.listFiles { file ->
            file.isFile && file.length() > 0 &&
                file.extension.lowercase() in setOf("mp4", "3gp", "mkv")
        }?.maxByOrNull { it.lastModified() }?.let {
            LatestMedia(it.absolutePath, it.lastModified(), true)
        }
    }

    private fun capturePhoto() {
        if (isCapturing) return
        LogUtil.d(TAG, "开始拍照流程")
        isCapturing = true
        _binding?.btnCapture?.isEnabled = false
        startCaptureTimeout()

        cameraRepository.takePhoto(object : TackPhotoCallback {
            override fun onSuccess(reference: String) {
                cancelCaptureTimeout()
                isCapturing = false
                val b = _binding ?: return
                b.btnCapture.isEnabled = true
                showCaptureAnimation()
                Toast.makeText(requireContext(), R.string.photo_saved, Toast.LENGTH_SHORT).show()
                updateLastPhotoPreview(reference)
                LogUtil.d(TAG, "拍照成功: $reference")
            }

            override fun onFailed() {
                cancelCaptureTimeout()
                isCapturing = false
                _binding?.btnCapture?.isEnabled = true
                Toast.makeText(
                    requireContext(),
                    R.string.photo_save_failed,
                    Toast.LENGTH_SHORT
                ).show()
                LogUtil.e(TAG, "拍照失败")
            }
        })
    }

    private fun startCaptureTimeout() {
        cancelCaptureTimeout()
        val timeout = Runnable {
            if (isCapturing) {
                isCapturing = false
                _binding?.btnCapture?.isEnabled = true
                Toast.makeText(
                    requireContext(),
                    R.string.photo_capture_timeout,
                    Toast.LENGTH_SHORT
                ).show()
                LogUtil.e(TAG, "拍照超时")
            }
        }
        captureTimeout = timeout
        mainHandler.postDelayed(timeout, CAPTURE_TIMEOUT_MS)
    }

    private fun cancelCaptureTimeout() {
        captureTimeout?.let { mainHandler.removeCallbacks(it) }
        captureTimeout = null
    }

    // 切换摄像头后重新启动相机
    private fun switchCamera() {
        if (cameraRepository.isRecording()) {
            Toast.makeText(requireContext(), R.string.recording_busy, Toast.LENGTH_SHORT).show()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                cameraRepository.switchCamera()
            } catch (e: Exception) {
                Toast.makeText(
                    requireContext(),
                    getString(R.string.camera_switch_failed, e.message ?: ""),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun toggleFlash() {
        cameraRepository.toggleFlashMode()
        updateFlashButtonIcon()
    }

    private fun updateFlashButtonIcon() {
        val iconRes = when (cameraRepository.getFlashMode()) {
            CameraRepository.FlashMode.OFF -> R.drawable.ic_flash_off
            CameraRepository.FlashMode.ON -> R.drawable.ic_flash_on
            CameraRepository.FlashMode.AUTO -> R.drawable.ic_flash_auto
        }
        _binding?.btnFlash?.setImageResource(iconRes)
    }

    // 网格线切换
    private fun toggleGrid() {
        isGridVisible = !isGridVisible
        _binding?.gridOverlay?.visibility = if (isGridVisible) View.VISIBLE else View.GONE
    }

    private fun showCaptureAnimation() {
        val b = _binding ?: return
        val captureRing = b.captureRing
        captureRing.visibility = View.VISIBLE

        val scaleAnim = ObjectAnimator.ofPropertyValuesHolder(
            captureRing,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.2f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.2f, 1f)
        ).apply { duration = 300 }

        val alphaAnim = ObjectAnimator.ofPropertyValuesHolder(
            captureRing,
            PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f)
        ).apply { duration = 300 }

        AnimatorSet().apply {
            playTogether(scaleAnim, alphaAnim)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    _binding?.captureRing?.visibility = View.INVISIBLE
                }
            })
            start()
        }
    }

    // 使用 Glide 加载缩略图：自动处理 content://、EXIF 方向与采样
    private fun updateLastPhotoPreview(reference: String) {
        lastPhotoReference = reference
        val b = _binding ?: return
        b.ivLastPhoto.isClickable = true
        Glide.with(this)
            .load(reference)
            .override(200, 200)
            .centerCrop()
            .transition(DrawableTransitionOptions.withCrossFade(300))
            .into(b.ivLastPhoto)
    }

    private fun updateLastVideoPreview(filePath: String) {
        lastPhotoReference = null
        val b = _binding ?: return
        b.ivLastPhoto.isClickable = true
        Glide.with(this).clear(b.ivLastPhoto)

        viewLifecycleOwner.lifecycleScope.launch {
            val thumbnail = withContext(Dispatchers.IO) {
                createVideoThumbnail(filePath, 200, 200)
            }
            _binding?.let { current ->
                if (thumbnail != null) {
                    current.ivLastPhoto.setImageBitmap(thumbnail)
                    current.ivLastPhoto.alpha = 0f
                    current.ivLastPhoto.animate().alpha(1f).setDuration(300).start()
                } else {
                    current.ivLastPhoto.setImageDrawable(null)
                }
            }
        }
    }

    private fun createVideoThumbnail(filePath: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        return try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(filePath)
            val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            retriever.release()
            frame?.let {
                val size = minOf(it.width, it.height)
                val x = (it.width - size) / 2
                val y = (it.height - size) / 2
                Bitmap.createBitmap(it, x, y, size, size)?.let { cropped ->
                    Bitmap.createScaledBitmap(cropped, reqWidth, reqHeight, true)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "创建视频缩略图失败", e)
            null
        }
    }

    // 点击缩略图：照片进入预览页；视频暂提示
    private fun openLastPhoto() {
        val reference = lastPhotoReference
        if (reference.isNullOrEmpty()) {
            Toast.makeText(
                requireContext(),
                R.string.video_preview_unavailable,
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        findNavController().navigate(
            CameraFragmentDirections.actionCameraFragmentToPreviewFragment(reference)
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cancelCaptureTimeout()
        stopRecordingTimer()
        stopDotBlink()
        cameraRepository.cleanup()
        isCapturing = false
        lastPhotoReference = null
        _binding = null
    }

    companion object {
        private const val CAPTURE_TIMEOUT_MS = 8000L
    }
}
