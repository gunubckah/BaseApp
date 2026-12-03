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
        val uri: Uri,
        val file: File?,
        val useMediaStore: Boolean,
        val publicFile: Boolean
    ) {
        /** 对上层暴露的引用：MediaStore 为 content://，文件为绝对路径 */
        val reference: String
            get() = if (useMediaStore) uri.toString() else requireNotNull(file).absolutePath
    }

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
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: throw IOException("无法在系统相册中创建照片")
            return Target(uri = uri, file = null, useMediaStore = true, publicFile = false)
        }

        val publicWritable = canWritePublicStorage(context)
        val dir = if (publicWritable) publicAlbumDir() else privateAlbumDir(context)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("无法创建照片目录: ${dir.absolutePath}")
        }
        val file = File(dir, fileName)
        return Target(
            uri = Uri.fromFile(file),
            file = file,
            useMediaStore = false,
            publicFile = publicWritable
        )
    }

    fun markSaved(context: Context, target: Target) {
        if (target.useMediaStore) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            context.contentResolver.update(target.uri, values, null, null)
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
            runCatching { context.contentResolver.delete(target.uri, null, null) }
        } else {
            target.file?.delete()
        }
    }

    /**
     * 返回最近一张照片的引用（content:// 或绝对路径）；没有则返回 null。
     */
    fun latest(context: Context): String? {
        var best: Pair<String, Long>? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            best = runCatching { queryLatestFromMediaStore(context) }.getOrNull() ?: best
        } else {
            best = runCatching { latestInDir(publicAlbumDir()) }.getOrNull() ?: best
        }

        val privateLatest = runCatching { latestInDir(privateAlbumDir(context)) }.getOrNull()
        if (privateLatest != null && (best == null || privateLatest.second > best.second)) {
            best = privateLatest
        }
        return best?.first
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
    private fun queryLatestFromMediaStore(context: Context): Pair<String, Long>? {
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
            ContentUris.withAppendedId(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                id
            ).toString() to dateAdded
        }
    }

    private fun latestInDir(dir: File): Pair<String, Long>? {
        if (!dir.isDirectory) return null
        return dir.listFiles { file ->
            file.isFile && file.extension.lowercase() in setOf("jpg", "jpeg", "png")
        }?.maxByOrNull { it.lastModified() }?.let { it.absolutePath to it.lastModified() }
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
