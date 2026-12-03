package com.example.mycamera

import com.example.mycamera.utils.PhotoNaming
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class PhotoNamingTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    @Test
    fun photoFileName_formatsTimestampAsRequired() {
        assertEquals(
            "1970-01-01_00-00-00.jpg",
            PhotoNaming.photoFileName(0L, utc, Locale.US)
        )
    }

    @Test
    fun videoFileName_keepsPrefixAndMp4Extension() {
        assertEquals(
            "VID_1970-01-01_00-00-00.mp4",
            PhotoNaming.videoFileName(0L, utc, Locale.US)
        )
    }
}
