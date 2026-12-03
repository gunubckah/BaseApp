# MyCamera 滞留需求文档（Backlog）

> 版本：v1.0  
> 创建日期：2026-05-30  
> 说明：以下功能因需要较大架构改动或依赖尚未实现的基础设施，暂时无法完成，记录在此文档供后续迭代参考。

---

## BL-01 相册/图库入口

**优先级：高**  
**依赖：** 相册 Fragment 或页面，MediaStore 查询

### 需求描述
- 底部缩略图点击后进入应用内置相册，展示所有已拍摄的照片和视频。
- 相册按时间倒序排列，支持网格视图展示。
- 点击相册中某张照片进入 `PreviewFragment` 预览。

### 未实现原因
- 需要新建 `GalleryFragment` 及对应布局、`RecyclerView` + 适配器。
- 需要 MediaStore API 或直接扫描应用私有目录。
- 需要在导航图中新增 Gallery 目的地并配置返回栈。

### 实现方案（预研）
1. 新建 `GalleryFragment`，使用 `RecyclerView` + `GridLayoutManager` 展示缩略图。
2. 数据源：扫描 `PhotoFileManager.PICTURES_PATH` 和 `VIDEOS_PATH` 目录，加载文件列表。
3. 使用 Glide 异步加载缩略图。
4. 点击条目导航至 `PreviewFragment`（照片）或视频播放页（视频）。
5. 恢复缩略图点击跳转：`CameraFragment.addObservers()` 中将导航目的地改为 GalleryFragment。

---

## BL-02 人像模式

**优先级：中**  
**依赖：** Camera2 Extensions API，设备硬件支持

### 需求描述
- 在视频/拍照界面提供人像模式选项。
- 开启后对人物主体进行背景虚化（Bokeh）处理。

### 未实现原因
- 需要 `androidx.camera:camera-extensions` 依赖。
- `ExtensionsManager.getEstimatedCaptureLatencyRange()` 需要设备支持 `BOKEH` 扩展，覆盖率低。
- 不支持的设备需要优雅降级提示。

### 实现方案（预研）
```
依赖：implementation("androidx.camera:camera-extensions:1.4.0-alpha04")

val extensionsManager = ExtensionsManager.getInstanceAsync(context, cameraProvider).get()
if (extensionsManager.isExtensionAvailable(cameraSelector, ExtensionMode.BOKEH)) {
    val extendedSelector = extensionsManager.getExtensionEnabledCameraSelector(
        cameraSelector, ExtensionMode.BOKEH
    )
    cameraProvider.bindToLifecycle(lifecycleOwner, extendedSelector, preview, imageCapture)
} else {
    // 降级：使用普通模式，提示设备不支持人像模式
}
```

---

## BL-03 夜景模式

**优先级：中**  
**依赖：** Camera2 Extensions API，设备硬件支持

### 需求描述
- 提供夜景模式专项拍照，多帧合成降噪，提升弱光照片质量。

### 未实现原因
- 同 BL-02，依赖 `ExtensionMode.NIGHT`，设备覆盖率有限。
- 夜景模式拍照耗时较长（多帧合成），需要特殊 UI 处理（进度提示/禁用快门）。

### 实现方案（预研）
```
// 同 BL-02，替换 ExtensionMode.BOKEH 为 ExtensionMode.NIGHT
// 额外：设置拍照超时提示，拍照过程中显示进度 ProgressBar
```

---

## BL-04 专业模式（Pro Mode）

**优先级：低**  
**依赖：** Camera2Interop，需要设备支持手动控制

### 需求描述
- 手动调节 ISO（感光度）、快门速度、白平衡（色温）、曝光补偿。
- 提供参数滑块 UI，实时预览效果。

### 未实现原因
- 需要 `Camera2Interop` 扩展包，直接操作 `CaptureRequest` 参数。
- UI 改动较大，需要新增参数面板。
- 参数范围因设备而异，需要先查询 `CameraCharacteristics`。

### 实现方案（预研）
```kotlin
// build.gradle 添加
implementation("androidx.camera:camera-camera2:1.4.0-alpha04") // 已有

// 使用 Camera2CameraControl 扩展
val camera2CameraControl = Camera2CameraControl.from(camera.cameraControl)
val captureRequestOptions = CaptureRequestOptions.Builder()
    .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
    .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, shutterNs)
    .setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_GAINS, wbGains)
    .build()
camera2CameraControl.captureRequestOptions = captureRequestOptions
```

---

## BL-05 应用设置页面

**优先级：中**  
**依赖：** SharedPreferences/DataStore，新建 SettingsFragment

### 需求描述
- 照片质量：高/中/低三档
- 保存格式：JPEG/PNG
- 保存位置：默认路径/自定义路径
- 网格线：无/3×3/黄金分割
- 预览比例：16:9/4:3/1:1
- 水平仪开关

### 未实现原因
- 需要新建 `SettingsFragment`（PreferenceFragmentCompat 或自定义列表）。
- 需要 `SettingsRepository`（SharedPreferences 封装）。
- 需要将设置值传递/同步到 `CameraRepository`（比例、质量等影响相机参数）。
- 导航图需要新增 Settings 目的地。

### 实现方案（预研）
1. 新建 `SettingsRepository` 封装 `SharedPreferences`，暴露 `StateFlow` 供观察。
2. 新建 `SettingsFragment`（用 `RecyclerView` 或 XML `PreferenceScreen`）。
3. `CameraFragment` 通过 `ViewModel`（待引入）监听设置变化并重新配置相机。
4. 在顶部控制栏添加设置入口按钮。

---

## BL-06 视频预览/播放页面

**优先级：中**  
**依赖：** ExoPlayer 或 MediaPlayer，新建 VideoPreviewFragment

### 需求描述
- 录制完成后可预览/播放视频。
- 相册中视频条目点击后进入播放页面。
- 支持播放/暂停、进度条控制、全屏切换。

### 未实现原因
- 需要新建 `VideoPreviewFragment`，引入 `ExoPlayer` 或使用 `VideoView`。
- 当前录制结束只有 Toast 提示，未提供预览入口。

### 实现方案（预研）
```
依赖：implementation("androidx.media3:media3-exoplayer:1.3.1")
     implementation("androidx.media3:media3-ui:1.3.1")

// VideoPreviewFragment 中使用 PlayerView + ExoPlayer
val player = ExoPlayer.Builder(context).build()
playerView.player = player
val mediaItem = MediaItem.fromUri(Uri.fromFile(videoFile))
player.setMediaItem(mediaItem)
player.prepare()
player.play()
```

---

## BL-07 水平仪（电子水平仪）

**优先级：低**  
**依赖：** SensorManager（加速度计/陀螺仪）

### 需求描述
- 在预览区域叠加显示水平仪，辅助用户保持相机水平。
- 倾斜时显示角度偏差，水平时变为绿色。

### 未实现原因
- 需要注册传感器监听，持续读取设备姿态。
- 需要自定义绘制水平仪 View。
- 需要生命周期管理（暂停/恢复时取消/恢复监听）。

---

## BL-08 黄金分割网格线

**优先级：低**  
**依赖：** GridOverlayView 扩展

### 需求描述
- 在现有 3×3 九宫格基础上，支持黄金分割线模式。
- 在设置中选择网格类型（无/3×3/黄金分割）。

### 未实现原因
- 依赖 BL-05 设置页面完成后方可接入。
- `GridOverlayView` 需要新增绘制模式枚举（NONE/GRID_3X3/GOLDEN_RATIO）。

---

## 版本计划参考

| 版本 | 计划功能 |
|------|---------|
| v1.1 | BL-01（相册）+ BL-06（视频播放）+ BL-05（设置页面基础） |
| v1.2 | BL-02（人像）+ BL-03（夜景）+ BL-08（黄金分割） |
| v2.0 | BL-04（专业模式）+ BL-07（水平仪） |
