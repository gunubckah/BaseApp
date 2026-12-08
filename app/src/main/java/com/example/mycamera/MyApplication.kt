package com.example.mycamera

import android.app.Application
import com.example.mycamera.manager.PhotoFileManager

class MyApplication: Application() {
    override fun onCreate() {
        super.onCreate()
        // 初始化文件的访问位置：存储路径的文件夹
        PhotoFileManager.init(this)
    }
}