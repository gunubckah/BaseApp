package com.example.mycamera.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 媒体文件命名规则：YYYY-MM-DD_HH-mm-ss
 */
object PhotoNaming {

    private const val TIMESTAMP_PATTERN = "yyyy-MM-dd_HH-mm-ss"

    fun photoFileName(
        timestamp: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.US
    ): String = "${format(timestamp, timeZone, locale)}.jpg"

    fun videoFileName(
        timestamp: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.US
    ): String = "VID_${format(timestamp, timeZone, locale)}.mp4"

    private fun format(timestamp: Long, timeZone: TimeZone, locale: Locale): String {
        return SimpleDateFormat(TIMESTAMP_PATTERN, locale).apply {
            this.timeZone = timeZone
        }.format(Date(timestamp))
    }
}
