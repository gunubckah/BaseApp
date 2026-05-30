package com.example.mycamera.fragment

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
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
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.example.mycamera.R
import com.example.mycamera.callback.TackPhotoCallback
import com.example.mycamera.data.CameraRepository
import com.example.mycamera.databinding.FragmentCameraBinding
import com.example.mycamera.manager.PhotoFileManager.PICTURES_PATH
import com.example.mycamera.presentation.CameraFragmentDirections
import com.example.mycamera.utils.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class CameraFragment : Fragment() {

    private val TAG = "CameraFragment"
    private var _binding: FragmentCameraBinding? = null
    private val binding get() = _binding!!

    private lateinit var cameraRepository: CameraRepository

    // 网格线开关状态
    private var isGridVisible = false

    private val mHandle = Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            UPDATE_PREVIEW_PHOTO -> {
                updateLastPhotoPreview(msg.obj as File)
                true
            }
            else -> false
        }
    }

    // 需要申请的权限列表（Android 13+ 额外需要媒体读取权限）
    private val requiredPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                android.Manifest.permission.CAMERA,
                android.Manifest.permission.READ_MEDIA_IMAGES
            )
        } else {
            arrayOf(android.Manifest.permission.CAMERA)
        }

    // 权限请求启动器
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            startCamera()
        } else {
            // 检查是否有权限被永久拒绝
            val permanentlyDenied = permissions.entries.any { (permission, granted) ->
                !granted && !shouldShowRequestPermissionRationale(permission)
            }
            if (permanentlyDenied) {
                showPermissionSettingsDialog()
            } else {
                Toast.makeText(requireContext(), "需要相机权限才能使用应用", Toast.LENGTH_SHORT).show()
            }
        }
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

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            requestPermissions()
        }

        setupGestureDetectors()
        setupClickListeners()
        setupTouchListener()
        loadLastImage()
        addObservers()
        initViews()
    }

    private fun initViews() {
        binding.ivLastPhoto.isClickable = false
    }

    private fun allPermissionsGranted(): Boolean {
        return requiredPermissions.all {
            ContextCompat.checkSelfPermission(requireContext(), it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestPermissions() {
        requestPermissionLauncher.launch(requiredPermissions)
    }

    // 引导用户前往系统设置手动开启权限
    private fun showPermissionSettingsDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle("权限被拒绝")
            .setMessage("相机权限已被永久拒绝，请前往设置手动开启相机权限。")
            .setPositiveButton("前往设置") { _, _ ->
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", requireContext().packageName, null)
                }
                startActivity(intent)
            }
            .setNegativeButton("取消", null)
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
                    cameraRepository.setFocus(e.x, e.y)
                    showFocusIndicator(e.x, e.y)
                    return true
                }
            }
        )
    }

    // 给预览区域设置触摸监听，同时处理缩放和对焦
    private fun setupTouchListener() {
        binding.previewView.setOnTouchListener { _, event ->
            scaleGestureDetector.onTouchEvent(event)
            if (!scaleGestureDetector.isInProgress) {
                tapGestureDetector.onTouchEvent(event)
            }
            true
        }
    }

    // 对焦指示框动画：出现 → 缩小到位 → 延迟后淡出
    private fun showFocusIndicator(x: Float, y: Float) {
        val indicator = binding.focusIndicator
        // 将对焦框移动到触摸位置（从视图中心偏移）
        indicator.translationX = x - binding.previewView.width / 2f
        indicator.translationY = y - binding.previewView.height / 2f

        // 取消之前的动画
        indicator.animate().cancel()
        indicator.visibility = View.VISIBLE
        indicator.alpha = 1f
        indicator.scaleX = 1.5f
        indicator.scaleY = 1.5f

        // 缩小到正常大小，然后延迟淡出消失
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
        binding.btnCapture.setOnClickListener { capturePhoto() }
        binding.btnSwitchCamera.setOnClickListener { switchCamera() }
        binding.btnFlash.setOnClickListener { toggleFlash() }
        binding.btnMode.setOnClickListener { toggleGrid() }
    }

    private fun startCamera() {
        CoroutineScope(Dispatchers.Main).launch {
            try {
                cameraRepository.startCamera(
                    previewView = binding.previewView,
                    lifecycleOwner = viewLifecycleOwner
                )
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "相机启动失败: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun addObservers() {
        binding.ivLastPhoto.setOnClickListener {
            LogUtil.d(TAG, "ivLastPhoto has clicked")
            getLastPhoto()?.let { photoFile ->
                val action = CameraFragmentDirections
                    .actionCameraFragmentToPreviewFragment(photoPath = photoFile.absolutePath)
                findNavController().navigate(action)
            }
        }
    }

    private fun getLastPhoto(): File? {
        val lastFileDir = File(PICTURES_PATH ?: return null)
        if (!lastFileDir.exists() || !lastFileDir.isDirectory) return null
        return lastFileDir.listFiles { file ->
            file.isFile && file.extension.lowercase() in listOf("jpg", "jpeg", "png", "gif", "webp")
        }?.maxByOrNull { it.lastModified() }
    }

    private fun loadLastImage() {
        getLastPhoto()?.let { photoFile ->
            updateLastPhotoPreview(photoFile)
            LogUtil.d(TAG, "最新图片路径: ${photoFile.absolutePath}")
        } ?: LogUtil.d(TAG, "未找到图片文件")
    }

    private fun capturePhoto() {
        CoroutineScope(Dispatchers.IO).launch {
            val photoFile = cameraRepository.takePhoto(object : TackPhotoCallback {
                override fun onSuccess(path: String) {
                    val updateMsg = Message.obtain(mHandle, UPDATE_PREVIEW_PHOTO)
                    updateMsg.obj = File(path)
                    mHandle.sendMessage(updateMsg)
                }

                override fun onFailed() {
                    LogUtil.e(TAG, "takePhoto save photo failed")
                }
            })
            if (photoFile != null) {
                withContext(Dispatchers.Main) {
                    showCaptureAnimation()
                    Toast.makeText(requireContext(), "照片已保存", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // 修复：切换摄像头后重新启动相机（挂起函数，在协程内调用）
    private fun switchCamera() {
        CoroutineScope(Dispatchers.Main).launch {
            try {
                cameraRepository.switchCamera()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "摄像头切换失败: ${e.message}", Toast.LENGTH_SHORT).show()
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
        binding.btnFlash.setImageResource(iconRes)
    }

    // 网格线切换
    private fun toggleGrid() {
        isGridVisible = !isGridVisible
        binding.gridOverlay.visibility = if (isGridVisible) View.VISIBLE else View.GONE
    }

    private fun showCaptureAnimation() {
        val captureRing = binding.captureRing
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
                    captureRing.visibility = View.INVISIBLE
                }
            })
            start()
        }
    }

    private fun updateLastPhotoPreview(photoFile: File) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val thumbnail = createThumbnail(photoFile, 200, 200)
                withContext(Dispatchers.Main) {
                    thumbnail?.let {
                        val fadeIn = ObjectAnimator.ofFloat(binding.ivLastPhoto, View.ALPHA, 0f, 1f)
                        fadeIn.duration = 300
                        fadeIn.start()
                        binding.ivLastPhoto.setImageBitmap(it)
                        binding.ivLastPhoto.isClickable = true
                    }
                }
            } catch (e: Exception) {
                Log.e("CameraFragment", "更新预览图失败", e)
            }
        }
    }

    private fun createThumbnail(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)

            val (width, height) = options.outWidth to options.outHeight
            var inSampleSize = 1
            if (height > reqHeight || width > reqWidth) {
                val halfHeight = height / 2
                val halfWidth = width / 2
                while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                    inSampleSize *= 2
                }
            }

            val decodeOptions = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inJustDecodeBounds = false
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            var bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
            val rotation = getImageRotation(file.absolutePath)
            if (rotation != 0 && bitmap != null) bitmap = rotateBitmap(bitmap, rotation)

            bitmap?.let {
                val size = minOf(it.width, it.height)
                val x = (it.width - size) / 2
                val y = (it.height - size) / 2
                Bitmap.createBitmap(it, x, y, size, size)?.let { cropped ->
                    Bitmap.createScaledBitmap(cropped, reqWidth, reqHeight, true)
                }
            }
        } catch (e: Exception) {
            Log.e("Thumbnail", "创建缩略图失败", e)
            null
        }
    }

    private fun getImageRotation(filePath: String): Int {
        return try {
            val exif = ExifInterface(filePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: IOException) {
            0
        }
    }

    private fun rotateBitmap(source: Bitmap, angle: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(angle.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cameraRepository.cleanup()
        _binding = null
    }

    companion object {
        private const val UPDATE_PREVIEW_PHOTO = 1001
    }
}

