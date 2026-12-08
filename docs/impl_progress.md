# MyCamera 功能实现进度文档

> 版本：v1.0  
> 最后更新：2026-05-30  
> 状态说明：✅ 已完成  🔄 实现中  ❌ 待实现  🐛 有Bug待修

> **2026-12-07 修订说明**：修复“点击拍照后提示保存失败”。根因是把 MediaStore 单张图片 URI 误传给 CameraX `OutputFileOptions.Builder` 的集合 URI 参数，CameraX 内部 `insert` 失败；已改为传 `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` + `ContentValues`，并从 `outputFileResults.savedUri` 读取真实 URI。已在 Pixel_4 AVD / Android 16 完成拍照 → `DCIM/MyCamera` → 缩略图 → 预览页端到端验证，详见 `docs/fix_report.md` 第九节。同日修复相机顶部闪光灯/切换摄像头图标与状态栏重叠，改为 8dp 基础间距 + WindowInsets 动态避让，详见第十节；并增加进入相机自动读取最新照片/视频缩略图，重装后通过媒体读取权限从 MediaStore 恢复旧照片，详见第十一节。车机因离线且摄像头黑帧，尚未复测。

> **2026-12-03 修订说明**：本轮完成相机稳定性、权限、系统相册落盘、预览页、录像守卫等修复，详见 `docs/fix_report.md`。以下历史条目中与现状冲突的部分，以 `CLAUDE.md` 和 `fix_report.md` 为准，重点包括：
> - F-01：`READ_MEDIA_IMAGES` 不再作为相机启动条件，仅在 Manifest 声明；
> - F-03：照片改为 API 29+ 写 MediaStore `DCIM/MyCamera`，API 24–28 写公共 DCIM 或降级私有目录；
> - F-08/F-09/F-10：预览、分享、删除统一走 `PhotoStorage`，预览用 Glide 处理 EXIF；
> - F-12：缩略图点击已恢复，照片可进入预览页；
> - F-15：视频目录统一为 `Videos`，录制中禁止切摄像头/切模式。


---

## 当前总进度：16 / 16 个功能完成 ✅（含 4 个 Bug 修复）

---

## 一、功能实现清单

### F-01 应用启动与权限申请
**状态：✅ 已完成（已修复 Bug B-11）**  
- [x] 相机权限申请（ActivityResultContracts）  
- [x] 权限拒绝后 Toast 提示  
- [x] 权限永久拒绝后跳转系统设置（showPermissionSettingsDialog）  
- [x] Android 13+ READ_MEDIA_IMAGES 权限声明与申请（Build.VERSION_CODES.TIRAMISU 分支）  
- [x] RECORD_AUDIO 权限加入启动时申请列表（修复 B-11：录音权限从未申请导致无法在系统设置中开启）  
- [x] 权限回调仅以 CAMERA 权限作为相机启动条件，RECORD_AUDIO 拒绝时仍启动相机（录制无声音视频）  
**完成时间：** 2026-05-30

---

### F-02 相机实时预览
**状态：✅ 已完成**  
- [x] CameraX PreviewView 接入  
- [x] 绑定生命周期  
- [x] 前置摄像头镜像处理（CameraX 自动）  
- [x] 相机启动失败 Toast 提示  
**完成时间：** 初始版本

---

### F-03 拍照功能
**状态：✅ 已完成**  
- [x] 快门按钮点击拍照  
- [x] 拍照外圈脉冲动画（300ms）  
- [x] 拍照成功 Toast 提示  
- [x] 照片保存至外部存储  
- [x] 底部缩略图拍照后更新（带淡入动画）  
**完成时间：** 初始版本

---

### F-04 前后摄像头切换
**状态：✅ 已完成**  
- [x] CameraSelector 切换逻辑  
- [x] 切换后重新绑定相机（switchCamera 为 suspend 函数，内部调用 startCamera 重新绑定）  
- [x] storedPreviewView / storedLifecycleOwner 保存引用用于重启  
**完成时间：** 2026-05-30

---

### F-05 闪光灯模式切换
**状态：✅ 已完成**  
- [x] OFF → ON → AUTO 三模式循环  
- [x] 图标实时更新  
- [x] ImageCapture flashMode 同步更新  
**完成时间：** 初始版本

---

### F-06 点击对焦
**状态：✅ 已完成（已修复 Bug B-08）**  
- [x] PreviewView 触摸监听（setupTouchListener）  
- [x] FocusMeteringAction 构建与触发（CameraRepository.setFocus）  
- [x] 对焦框显示与位置定位（focusIndicator 在 FrameLayout previewContainer 内，用 setX/setY 绝对定位）  
- [x] 对焦框缩小 + 延迟淡出动画（showFocusIndicator）  
- [x] 自动取消对焦（3秒 autoCancelDuration）  
- [x] 触摸监听移至 previewContainer，同时转发给 scaleGestureDetector 和 tapGestureDetector（修复两个手势互斥问题）  
**完成时间：** 2026-05-30

---

### F-07 双指缩放
**状态：✅ 已完成**  
- [x] ScaleGestureDetector 接入（setupGestureDetectors）  
- [x] ZoomState 获取与 zoomRatio 计算（CameraRepository.scaleZoom）  
- [x] camera.cameraControl.setZoomRatio() 调用  
- [x] 缩放范围边界限制（coerceIn minZoomRatio..maxZoomRatio）  
**完成时间：** 2026-05-30

---

### F-08 照片预览页面
**状态：✅ 已完成**  
- [x] Navigation 跳转与参数传递  
- [x] inSampleSize 防 OOM 图片加载  
- [x] 全屏切换（点击图片隐藏/显示工具栏）  
- [x] 工具栏返回按钮  
**完成时间：** 初始版本

---

### F-09 照片分享
**状态：✅ 已完成**  
- [x] Intent.ACTION_SEND 分享逻辑  
- [x] FileProvider 配置（AndroidManifest.xml + res/xml/file_paths.xml）  
- [x] 使用 FileProvider.getUriForFile() 替代 Uri.fromFile()，修复 Android 7+ 崩溃  
**完成时间：** 2026-05-30

---

### F-10 照片删除
**状态：✅ 已完成**  
- [x] 文件删除逻辑  
- [x] 删除后返回相机界面  
- [x] 删除确认对话框（AlertDialog，含取消/确认删除两个选项）  
**完成时间：** 2026-05-30

---

### F-11 网格线显示
**状态：✅ 已完成**  
- [x] 网格线覆盖 View（GridOverlayView，叠加在 PreviewView 上）  
- [x] 九宫格绘制逻辑（canvas 绘制两横两竖线，半透明白色）  
- [x] 按钮切换显示/隐藏（btnMode → toggleGrid()）  
- [ ] 状态持久化（SettingsRepository 未实现，重启后恢复默认关闭）  
**完成时间：** 2026-05-30

---

### F-12 底部缩略图加载
**状态：✅ 已完成（已修复 Bug B-09、B-10）**  
- [x] 应用启动时加载最近照片（getLastPhoto）  
- [x] 拍照后自动更新缩略图  
- [x] 缩略图裁剪为正方形  
- [x] EXIF 旋转方向修正  
- [x] 缩略图改用 ShapeableImageView，圆角 8dp（修复 B-09：原正方形缩略图改为圆角）  
- [x] 点击缩略图暂时禁用（isClickable=false），待相册页面实现后恢复（修复 B-10：暂移除导航逻辑）  
**完成时间：** 同步后版本 → Bug 修复 2026-05-30

---

### F-13 返回键与导航
**状态：✅ 已完成**  
- [x] 相机界面返回键退出应用  
- [x] 预览界面返回键/工具栏按钮返回相机  
- [x] NavController 管理返回栈  
**完成时间：** 初始版本

---

### F-14 应用生命周期管理
**状态：✅ 已完成（基础）**  
- [x] CameraX 绑定 LifecycleOwner 自动管理  
- [x] onDestroyView 释放 cameraExecutor  
- [x] onDestroyView 停止录制计时器和点闪烁动画  
- [ ] 相机被抢占后的错误提示  
**说明：** CameraX 绑定生命周期自动处理大部分场景。

---

### F-15 视频录制
**状态：✅ 已完成**  
- [x] 拍照/视频模式切换 UI（底部模式选择器 tvModePhoto / tvModeVideo）  
- [x] VideoCapture<Recorder> 绑定到 CameraX 用例  
- [x] 开始/停止录制（CameraRepository.startVideoRecording / stopVideoRecording）  
- [x] 录制计时显示（tvRecordTimer，HH:MM 格式，Handler 每秒更新）  
- [x] 录制指示器（recordingIndicator：红点 recordingDot + 计时文本，点闪烁 ObjectAnimator）  
- [x] 视频保存到外部存储（getExternalFilesDir("Videos")）  
- [x] 录音权限检查（RECORD_AUDIO，缺少时提示并继续录制静音视频）  
- [x] 录制中快门按钮变为停止图标（ic_stop_record），再次点击停止录制  
- [x] 切换到视频模式时快门图标更新（ic_video_camera）  
- [x] onDestroyView 中安全停止录制和资源释放  
**完成时间：** 2026-05-30

---

### F-16 视频录制完成后缩略图更新
**状态：✅ 已完成**  
- [x] 录制完成（success=true）后使用 MediaMetadataRetriever 提取视频第一帧  
- [x] 帧裁剪为正方形（取 min(width,height) 居中裁剪）并缩放到 200×200  
- [x] 通过 updateLastVideoPreview() 在主线程更新底部 ivLastPhoto（带淡入动画）  
**完成时间：** 2026-05-30

---

## 二、Bug 修复清单

| # | 描述 | 优先级 | 状态 |
|---|------|--------|------|
| B-01 | 摄像头切换后预览黑屏（switchCamera 未重启相机） | 高 | ✅ 已修复 |
| B-02 | 照片分享 FileUriExposedException（Android 7+） | 高 | ✅ 已修复 |
| B-03 | 删除无确认对话框 | 中 | ✅ 已修复 |
| B-04 | 权限拒绝后无引导至设置 | 中 | ✅ 已修复 |
| B-05 | Android 13+ 媒体权限未处理 | 中 | ✅ 已修复 |
| B-06 | MainActivity 存在未使用的死代码 | 低 | ✅ 已清理 |
| B-07 | PhotoFileManager.PICTURES_PATH 路径拼接错误（缺少 / 且基路径错误） | 高 | ✅ 已修复 |
| B-08 | 点击实时预览无对焦框显示（触摸监听对象错误 + focusIndicator 定位方式错误） | 高 | ✅ 已修复 |
| B-09 | 底部缩略图为正方形，外观较差 | 低 | ✅ 已修复（ShapeableImageView + 8dp 圆角） |
| B-10 | 点击缩略图会退出相机界面（导航逻辑超前于相册实现） | 中 | ✅ 已修复（暂禁用点击，待 BL-01 完成后恢复） |
| B-11 | RECORD_AUDIO 权限只检查未申请，导致无法在系统设置中手动开启 | 高 | ✅ 已修复（加入启动时权限请求列表，回调独立判断 CAMERA 启动条件） |

---

## 三、实现进度时间线

| 日期 | 完成事项 |
|------|----------|
| 2026-05-30 | 创建进度文档；确认已完成：F-02/F-03/F-05/F-08/F-12/F-13/F-14基础 |
| 2026-05-30 | 修复 B-01：摄像头切换后预览恢复（F-04 完成）✅ |
| 2026-05-30 | 修复 B-02：FileProvider 分享修复（F-09 完成）✅ |
| 2026-05-30 | 修复 B-03：删除确认对话框（F-10 完成）✅ |
| 2026-05-30 | 实现 F-06：点击对焦功能 ✅ |
| 2026-05-30 | 实现 F-07：双指缩放功能 ✅ |
| 2026-05-30 | 实现 F-11：网格线显示功能 ✅ |
| 2026-05-30 | 修复 B-04/B-05：权限完善（F-01 完成）✅ |
| 2026-05-30 | 修复 B-07：PhotoFileManager.PICTURES_PATH 路径拼接错误（改用 getExternalFilesDir 直接获取）✅ |
| 2026-05-30 | 修复 B-08：对焦框不显示（触摸监听改为 previewContainer，focusIndicator 改为 FrameLayout 内 setX/setY 定位）✅ |
| 2026-05-30 | 修复 B-09：缩略图圆角（ImageView 改为 ShapeableImageView + ThumbnailShapeAppearance 8dp 圆角）✅ |
| 2026-05-30 | 修复 B-10：缩略图点击禁用（暂时设置 isClickable=false，待 BL-01 相册完成后恢复）✅ |
| 2026-05-30 | 修复 B-11：RECORD_AUDIO 权限只检查未申请（加入 requiredPermissions，权限回调只以 CAMERA 作为启动条件）✅ |
| 2026-05-30 | 实现 F-16：视频录制完成后底部缩略图显示视频第一帧（MediaMetadataRetriever + updateLastVideoPreview）✅ |
| 2026-12-03 | 修复 P0-1：主题改为 `Theme.MaterialComponents.DayNight.NoActionBar`，补齐 Material 颜色 ✅ |
| 2026-12-03 | 修复 P0-2：相机启动只以 CAMERA 为门槛，READ_MEDIA_IMAGES 不再阻塞 ✅ |
| 2026-12-03 | 修复 P0-3：新增 `PhotoStorage` / `PhotoNaming`，照片写入 `DCIM/MyCamera`，统一命名 ✅ |
| 2026-12-03 | 修复 P0-4：协程改 `viewLifecycleOwner.lifecycleScope`，移除裸 CoroutineScope，回调判空 ✅ |
| 2026-12-03 | 修复 P0-5：拍照成功/失败只在真实回调后提示，增加 8 秒超时保护 ✅ |
| 2026-12-03 | 修复 P0-6：视频目录统一 `Videos`，录制中禁止切摄像头/切模式 ✅ |
| 2026-12-03 | 修复 P1：预览页 Glide + EXIF、缩略图点击、WindowInsets、OnBackPressedDispatcher、nav_graph tools:layout ✅ |
| 2026-12-03 | 修复首次启动 `PreviewView.display == null` 导致的相机绑定 NPE；绑定异常改为抛出并提示 ✅ |
| 2026-12-03 | 新增 `PhotoNamingTest`、`PhotoStorageInstrumentedTest`；删除无效 `navigation-safe-args-generator` 运行时依赖 ✅ |
| 2026-12-03 | 修复对焦框 `<circle>` 不生效、主题 API 27 lint 错误、录像计时 Locale 警告，`lintDebug` 通过 ✅ |
| 2026-12-03 | 真机验证：首页/权限/九宫格/CameraX 绑定/拍照超时提示通过；拍照端到端受车机黑帧限制未完成 ⚠️ |
