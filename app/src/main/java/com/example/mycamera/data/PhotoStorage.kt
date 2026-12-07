package com.example.mycamera.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.mycamera.utils.PhotoNaming
import java.io.File
import java.io.IOException

/**
 * 照片落盘与访问的统一入口。
 *
 * 存储策略：
 * - API 29+：写入 MediaStore，落到公共相册 DCIM/MyCamera，系统相册可见；
 * - API 24~28 且有 WRITE_EXTERNAL_STORAGE：写入公共 DCIM/MyCamera，并通知媒体扫描；
 * - API 24~28 无写权限：降级到应用私有 Pictures 目录（分享时走 FileProvider）。
 */
object PhotoStorage {

    private const val ALBUM_NAME = "MyCamera"
    private const val MIME_JPEG = "image/jpeg"

    data class Target(
        val file: File?,
        val useMediaStore: Boolean,
        val publicFile: Boolean,
        val contentValues: ContentValues?,
        val displayName: String
    ) {
        /** 仅用于日志/文件模式；MediaStore 的真正 URI 在拍照成功后由 CameraX 返回 */
        val description: String
            get() = file?.absolutePath ?: "MediaStore DCIM/$ALBUM_NAME/$displayName"
    }

    /** 最近一张照片：引用 + 时间戳（毫秒） */
    data class LatestPhoto(val reference: String, val timestamp: Long)

    fun createTarget(context: Context): Target {
        val fileName = PhotoNaming.photoFileName()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, MIME_JPEG)
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DCIM}/$ALBUM_NAME"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            // 注意：这里只准备集合 URI + 元数据，由 CameraX 负责 insert 新行。
            // 不能先 insert 出单张图片 URI 再传给 CameraX，否则会被当成集合 URI 使用。
            return Target(
                file = null,
                useMediaStore = true,
                publicFile = false,
                contentValues = values,
                displayName = fileName
            )
        }

        val publicWritable = canWritePublicStorage(context)
        val dir = if (publicWritable) publicAlbumDir() else privateAlbumDir(context)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("无法创建照片目录: ${dir.absolutePath}")
        }
        val file = File(dir, fileName)
        return Target(
            file = file,
            useMediaStore = false,
            publicFile = publicWritable,
            contentValues = null,
            displayName = fileName
        )
    }

    fun markSaved(context: Context, target: Target, savedUri: Uri?) {
        if (target.useMediaStore) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && savedUri != null) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                runCatching { context.contentResolver.update(savedUri, values, null, null) }
            }
        } else if (target.publicFile) {
            target.file?.let { file ->
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf(MIME_JPEG),
                    null
                )
            }
        }
    }

    fun discard(context: Context, target: Target) {
        if (target.useMediaStore) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // 失败时按文件名清理 CameraX 可能已插入的 pending 行
                val selection =
                    "${MediaStore.Images.Media.DISPLAY_NAME} = ? AND " +
                        "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
                val args = arrayOf(
                    target.displayName,
                    "${Environment.DIRECTORY_DCIM}/$ALBUM_NAME%"
                )
                runCatching {
                    context.contentResolver.delete(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        selection,
                        args
                    )
                }
            }
        } else {
            target.file?.delete()
        }
    }

    /**
     * 返回最近一张照片的引用（content:// 或绝对路径）；没有则返回 null。
     */
    fun latest(context: Context): String? = latestItem(context)?.reference

    /**
     * 返回最近一张照片及时间戳，供相机页在照片/视频之间比较新旧。
     */
    fun latestItem(context: Context): LatestPhoto? {
        var best: LatestPhoto? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            best = runCatching { queryLatestFromMediaStore(context) }.getOrNull() ?: best
        } else {
            best = runCatching { latestInDir(publicAlbumDir()) }.getOrNull() ?: best
        }

        val privateLatest = runCatching { latestInDir(privateAlbumDir(context)) }.getOrNull()
        if (privateLatest != null && (best == null || privateLatest.timestamp > best.timestamp)) {
            best = privateLatest
        }
        return best
    }

    fun exists(context: Context, reference: String): Boolean = runCatching {
        if (reference.startsWith("content://")) {
            context.contentResolver
                .openAssetFileDescriptor(Uri.parse(reference), "r")
                ?.use { true } ?: false
        } else {
            File(reference).isFile
        }
    }.getOrDefault(false)

    fun delete(context: Context, reference: String): Boolean = runCatching {
        if (reference.startsWith("content://")) {
            context.contentResolver.delete(Uri.parse(reference), null, null) > 0
        } else {
            File(reference).delete()
        }
    }.getOrDefault(false)

    /**
     * 分享用 URI：content:// 直接使用；文件路径转为 FileProvider URI。
     */
    fun shareUri(context: Context, reference: String): Uri {
        return if (reference.startsWith("content://")) {
            Uri.parse(reference)
        } else {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                File(reference)
            )
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun queryLatestFromMediaStore(context: Context): LatestPhoto? {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_ADDED
        )
        val selection =
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND " +
                "${MediaStore.Images.Media.IS_PENDING} = 0"
        val selectionArgs = arrayOf("${Environment.DIRECTORY_DCIM}/$ALBUM_NAME%")

        return context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
            val dateAdded = cursor.getLong(
                cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            ) * 1000L
            LatestPhoto(
                reference = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id
                ).toString(),
                timestamp = dateAdded
            )
        }
    }

    private fun latestInDir(dir: File): LatestPhoto? {
        if (!dir.isDirectory) return null
        return dir.listFiles { file ->
            file.isFile && file.extension.lowercase() in setOf("jpg", "jpeg", "png")
        }?.maxByOrNull { it.lastModified() }?.let {
            LatestPhoto(reference = it.absolutePath, timestamp = it.lastModified())
        }
    }

    private fun canWritePublicStorage(context: Context): Boolean {
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
    }

    @Suppress("DEPRECATION")
    private fun publicAlbumDir(): File {
        return File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            ALBUM_NAME
        )
    }

    private fun privateAlbumDir(context: Context): File {
        return context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: File(context.filesDir, Environment.DIRECTORY_PICTURES)
    }
}
