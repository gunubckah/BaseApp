package com.example.mycamera.callback

interface TackPhotoCallback {
    /**
     * 拍照并保存成功
     * @param reference MediaStore 的 content:// URI 或文件绝对路径
     */
    fun onSuccess(reference: String)

    /**
     * 拍照或保存失败
     */
    fun onFailed()
}
