package com.example.mycamera

import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mycamera.data.PhotoStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 在设备上验证照片落盘链路：MediaStore 插入 -> 写入 -> 发布 -> 查询 -> 分享 URI -> 删除。
 * 模拟 CameraX 的 MediaStore 写入方式（向集合 URI insert），不依赖相机硬件。
 */
@RunWith(AndroidJUnit4::class)
class PhotoStorageInstrumentedTest {

    @Test
    fun photoLifecycle_createMarkReadShareDelete() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val target = PhotoStorage.createTarget(context)
        var reference: String? = null

        try {
            reference = if (target.useMediaStore) {
                val values = requireNotNull(target.contentValues)
                val uri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values
                ) ?: throw AssertionError("无法创建 MediaStore 照片行")
                val output = context.contentResolver.openOutputStream(uri)
                    ?: throw AssertionError("无法打开照片输出流")
                output.use { it.write(TINY_JPEG) }
                PhotoStorage.markSaved(context, target, uri)
                uri.toString()
            } else {
                val file = requireNotNull(target.file)
                file.writeBytes(TINY_JPEG)
                PhotoStorage.markSaved(context, target, Uri.fromFile(file))
                file.absolutePath
            }

            assertTrue("保存后照片应存在", PhotoStorage.exists(context, reference))
            assertEquals(
                "最近照片应为刚写入的这一张",
                reference,
                PhotoStorage.latest(context)
            )
            assertNotNull(
                "应能生成分享 URI",
                PhotoStorage.shareUri(context, reference)
            )

            assertTrue("应能删除照片", PhotoStorage.delete(context, reference))
            assertFalse(
                "删除后照片不应存在",
                PhotoStorage.exists(context, reference)
            )
        } finally {
            PhotoStorage.discard(context, target)
        }
    }

    companion object {
        // 仅用于文件链路验证，不需要是可解码图片
        private val TINY_JPEG = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()
        )
    }
}
