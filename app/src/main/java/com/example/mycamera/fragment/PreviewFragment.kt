package com.example.mycamera.fragment

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.bumptech.glide.Glide
import com.example.mycamera.R
import com.example.mycamera.data.PhotoStorage
import com.example.mycamera.databinding.FragmentPreviewBinding
import com.example.mycamera.presentation.PreviewFragmentArgs

class PreviewFragment : Fragment() {

    private var _binding: FragmentPreviewBinding? = null
    private val binding get() = _binding!!

    // content:// URI 或文件绝对路径
    private lateinit var photoReference: String

    private val args: PreviewFragmentArgs by navArgs()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPreviewBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        photoReference = args.photoUri
        if (photoReference.isEmpty()) {
            Toast.makeText(requireContext(), R.string.invalid_photo, Toast.LENGTH_SHORT).show()
            findNavController().popBackStack()
            return
        }

        if (!PhotoStorage.exists(requireContext(), photoReference)) {
            Toast.makeText(requireContext(), R.string.photo_not_found, Toast.LENGTH_SHORT).show()
            findNavController().popBackStack()
            return
        }

        applyTopBarInsets()
        setupToolbar()
        loadImage()
        setupButtons()
    }

    /**
     * 预览页顶部工具栏避开状态栏/刘海。
     *
     * Android 15+ 强制沉浸式布局时，CoordinatorLayout 内容会绘制到状态栏下方；
     * 这里把系统栏顶部 inset 叠加为 AppBarLayout 的 paddingTop，避免返回按钮和标题被状态栏压住。
     */
    private fun applyTopBarInsets() {
        val appBar = binding.appBarLayout
        val basePaddingTop = appBar.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(appBar) { view, insets ->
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
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            findNavController().popBackStack()
        }
    }

    // Glide 加载：自动处理 EXIF 方向、采样与 content:// URI
    private fun loadImage() {
        Glide.with(this)
            .load(photoReference)
            .into(binding.ivPreview)

        binding.ivPreview.setOnClickListener {
            toggleFullscreen()
        }
    }

    private fun setupButtons() {
        binding.btnShare.setOnClickListener { sharePhoto() }
        binding.btnDelete.setOnClickListener { deletePhoto() }
        binding.btnClose.setOnClickListener { findNavController().popBackStack() }
    }

    private fun sharePhoto() {
        val uri = try {
            PhotoStorage.shareUri(requireContext(), photoReference)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), R.string.share_failed, Toast.LENGTH_SHORT).show()
            return
        }

        val shareIntent = Intent().apply {
            action = Intent.ACTION_SEND
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(
                Intent.createChooser(shareIntent, getString(R.string.share))
            )
        } catch (e: Exception) {
            Toast.makeText(requireContext(), R.string.share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun deletePhoto() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.delete_photo_title)
            .setMessage(R.string.delete_photo_message)
            .setPositiveButton(R.string.confirm_delete) { _, _ ->
                if (PhotoStorage.delete(requireContext(), photoReference)) {
                    Toast.makeText(
                        requireContext(),
                        R.string.photo_deleted,
                        Toast.LENGTH_SHORT
                    ).show()
                    findNavController().popBackStack()
                } else {
                    Toast.makeText(
                        requireContext(),
                        R.string.delete_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toggleFullscreen() {
        val enteringFullscreen = binding.appBarLayout.visibility == View.VISIBLE

        binding.appBarLayout.visibility = if (enteringFullscreen) View.GONE else View.VISIBLE
        binding.controlsLayout.visibility = if (enteringFullscreen) View.GONE else View.VISIBLE

        val window = requireActivity().window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enteringFullscreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // 离开预览页时恢复系统栏，避免影响相机页
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
        _binding = null
    }
}
