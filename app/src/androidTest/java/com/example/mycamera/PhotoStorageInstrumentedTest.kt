package com.example.mycamera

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
 * 在设备上验证照片落盘链路：MediaStore 创建 -> 写入 -> 发布 -> 查询 -> 分享 URI -> 删除。
 * 不依赖相机硬件，可在无摄像头/黑帧设备上运行。
 */
@RunWith(AndroidJUnit4::class)
class PhotoStorageInstrumentedTest {

    @Test
    fun photoLifecycle_createMarkReadShareDelete() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val target = PhotoStorage.createTarget(context)

        try {
            val output = context.contentResolver.openOutputStream(target.uri)
                ?: throw AssertionError("无法打开照片输出流")
            output.use { it.write(TINY_JPEG) }
            PhotoStorage.markSaved(context, target)

            assertTrue("保存后照片应存在", PhotoStorage.exists(context, target.reference))
            assertEquals(
                "最近照片应为刚写入的这一张",
                target.reference,
                PhotoStorage.latest(context)
            )
            assertNotNull(
                "应能生成分享 URI",
                PhotoStorage.shareUri(context, target.reference)
            )

            assertTrue("应能删除照片", PhotoStorage.delete(context, target.reference))
            assertFalse(
                "删除后照片不应存在",
                PhotoStorage.exists(context, target.reference)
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
