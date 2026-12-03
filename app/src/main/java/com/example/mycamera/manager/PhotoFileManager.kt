package com.example.mycamera.manager

import android.content.Context
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 图片适配的存储位置管理
 */
object PhotoFileManager {
    private const val TAG = "PhotoFileManager"

    // 存储图片的文件夹
    const val PICTURES_DIR_PATH = "Pictures"

    // 存储视频的文件夹
    const val VIDEOS_DIR_PATH = "Videos"

    // 图片的存储路径
    var PICTURES_PATH: String? = null
    //视频的存储路径
    var VIDEOS_PATH: String? = null

    private val _storagePaths = MutableStateFlow<StoragePaths?>(null)
    val storagePaths: MutableStateFlow<StoragePaths?> = _storagePaths

    fun init(context: Context){
        _storagePaths.value = getAllStoragePaths(context)
        // 直接使用 getExternalFilesDir(type) 获取准确路径，避免手动拼接出错
        // 路径示例: /storage/emulated/0/Android/data/com.example.mycamera/files/Pictures
        PICTURES_PATH = context.getExternalFilesDir(PICTURES_DIR_PATH)?.absolutePath
        VIDEOS_PATH = context.getExternalFilesDir(VIDEOS_DIR_PATH)?.absolutePath
    }

    /**
     * 获取外部存储的各种路径
     */
    data class StoragePaths(
        val externalPrivateRoot: String?,      // 外部私有根目录
        val externalPrivateFiles: String?,     // 外部私有文件目录
        val externalPublicRoot: String?,       // 外部公共根目录
        val externalPublicPictures: String?,   // 外部公共图片目录
        val externalPublicDCIM: String?,       // 外部公共DCIM目录
        val externalPublicDownloads: String?,  // 外部公共下载目录
        val externalPublicDocuments: String?,  // 外部公共文档目录
        val internalStorageRoot: String,       // 内部存储根目录
        val externalCacheDir: String?,         // 外部缓存目录
        val internalCacheDir: String           // 内部缓存目录
    )

    /**
     * 获取所有存储路径
     */
    fun getAllStoragePaths(context: Context): StoragePaths {
        return StoragePaths(
            externalPrivateRoot = getExternalPrivateRootPath(context),
            externalPrivateFiles = getExternalPrivateFilesPath(context),
            externalPublicRoot = getExternalPublicRootPath(),
            externalPublicPictures = getExternalPublicPicturesPath(),
            externalPublicDCIM = getExternalPublicDCIMPath(),
            externalPublicDownloads = getExternalPublicDownloadsPath(),
            externalPublicDocuments = getExternalPublicDocumentsPath(),
            internalStorageRoot = getInternalStorageRootPath(context),
            externalCacheDir = getExternalCachePath(context),
            internalCacheDir = getInternalCachePath(context)
        )
    }

    /**
     * 获取应用私有外部存储根路径
     * 路径示例: /storage/emulated/0/Android/data/com.example.mycamera/
     */
    fun getExternalPrivateRootPath(context: Context): String? {
        return context.getExternalFilesDir(null)?.parent
    }

    /**
     * 获取应用私有外部存储files路径
     * 路径示例: /storage/emulated/0/Android/data/com.example.mycamera/files/
     */
    fun getExternalPrivateFilesPath(context: Context): String? {
        return context.getExternalFilesDir(null)?.absolutePath
    }

    /**
     * 获取外部公共存储根路径
     * 路径示例: /storage/emulated/0/
     * 注意: Android 10+ 需要特殊权限
     */
    fun getExternalPublicRootPath(): String? {
        return if (isExternalStorageAvailable()) {
            Environment.getExternalStorageDirectory().absolutePath
        } else {
            null
        }
    }

    /**
     * 获取外部公共图片路径
     * 路径示例: /storage/emulated/0/Pictures/
     */
    fun getExternalPublicPicturesPath(): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)?.absolutePath
        } else {
            val root = getExternalPublicRootPath()
            if (root != null) "$root/Pictures" else null
        }
    }

    /**
     * 获取外部公共DCIM路径
     * 路径示例: /storage/emulated/0/DCIM/
     */
    fun getExternalPublicDCIMPath(): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)?.absolutePath
        } else {
            val root = getExternalPublicRootPath()
            if (root != null) "$root/DCIM" else null
        }
    }

    /**
     * 获取外部公共下载路径
     */
    fun getExternalPublicDownloadsPath(): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.absolutePath
        } else {
            val root = getExternalPublicRootPath()
            if (root != null) "$root/Download" else null
        }
    }

    /**
     * 获取外部公共文档路径
     */
    fun getExternalPublicDocumentsPath(): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)?.absolutePath
        } else {
            val root = getExternalPublicRootPath()
            if (root != null) "$root/Documents" else null
        }
    }

    /**
     * 获取内部存储根路径
     */
    fun getInternalStorageRootPath(context: Context): String {
        return context.filesDir.parent ?: "/data/data/${context.packageName}"
    }

    /**
     * 获取外部缓存路径
     */
    fun getExternalCachePath(context: Context): String? {
        return context.externalCacheDir?.absolutePath
    }

    /**
     * 获取内部缓存路径
     */
    fun getInternalCachePath(context: Context): String {
        return context.cacheDir.absolutePath
    }

    /**
     * 检查外部存储是否可用
     */
    fun isExternalStorageAvailable(): Boolean {
        val state = Environment.getExternalStorageState()
        return Environment.MEDIA_MOUNTED == state
    }

    /**
     * 检查外部存储是否可写
     */
    fun isExternalStorageWritable(): Boolean {
        val state = Environment.getExternalStorageState()
        return Environment.MEDIA_MOUNTED == state
    }

    /**
     * 检查外部存储是否可读
     */
    fun isExternalStorageReadable(): Boolean {
        val state = Environment.getExternalStorageState()
        return Environment.MEDIA_MOUNTED == state ||
                Environment.MEDIA_MOUNTED_READ_ONLY == state
    }

}