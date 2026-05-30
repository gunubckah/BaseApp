# MyCamera 实现进度文档

> 版本：v1.0  
> 最后更新：2026-05-30  
> 状态说明：✅ 已完成  🔄 部分实现  ❌ 未实现  🚫 暂不实现（扩展规划）

---

## 一、总体进度概览

| 模块 | 状态 | 完成度 |
|------|------|--------|
| 相机预览 | 🔄 部分实现 | 40% |
| 拍照功能 | 🔄 部分实现 | 60% |
| 相机控制 | 🔄 部分实现 | 50% |
| 照片预览 | 🔄 部分实现 | 70% |
| 权限管理 | 🔄 部分实现 | 60% |
| 设置模块 | ❌ 未实现 | 0% |
| 文件管理 | 🔄 部分实现 | 30% |
| 错误处理 | 🔄 部分实现 | 30% |
| 扩展功能 | 🚫 暂不实现 | 0% |

---

## 二、各模块详细进度

### 2.1 相机预览

| 需求点 | 状态 | 备注 |
|--------|------|------|
| 实时预览（CameraX PreviewView） | ✅ 已完成 | `CameraRepository.startCamera()` |
| 方向适配 | 🔄 部分实现 | 仅设置了 `targetRotation`，未全面适配横屏 |
| 16:9 预览比例（默认） | ❌ 未实现 | 未配置 `setTargetAspectRatio` |
| 4:3、1:1 比例切换 | ❌ 未实现 | — |
| 前置摄像头画面镜像 | ✅ 已完成 | CameraX 自动处理 |
| 全屏预览（隐藏系统栏） | ❌ 未实现 | 当前未设置全屏沉浸模式 |

---

### 2.2 拍照功能

| 需求点 | 状态 | 备注 |
|--------|------|------|
| 基础拍照（快门按钮） | ✅ 已完成 | `CameraFragment.capturePhoto()` |
| 拍照动画（外圈脉冲） | ✅ 已完成 | `showCaptureAnimation()` |
| 照片保存到外部存储 | 🔄 部分实现 | 当前保存至 `getExternalFilesDir("Pictures")`，非 DCIM/MyCamera |
| 文件命名规则（时间戳） | 🔄 部分实现 | 使用 `JPEG_yyyyMMdd_HHmmss_xxx.jpg` 临时文件，非规范命名 |
| EXIF 信息写入 | ❌ 未实现 | 未写入拍摄时间、位置信息 |
| 照片质量配置 | ❌ 未实现 | 未实现质量档位选择 |
| 保存格式（JPEG/PNG） | ❌ 未实现 | 固定 JPEG |
| 拍照成功 Toast 提示 | ✅ 已完成 | — |
| 底部缩略图更新 | ✅ 已完成 | `updateLastPhotoPreview()` + 淡入动画 |

---

### 2.3 相机控制

| 需求点 | 状态 | 备注 |
|--------|------|------|
| 前/后摄像头切换 | 🔄 部分实现 | `switchCamera()` 仅切换 selector 并 unbindAll，未重新 startCamera |
| 闪光灯三模式切换（OFF/ON/AUTO） | ✅ 已完成 | `toggleFlashMode()` + 图标更新 |
| 点击对焦 | ❌ 未实现 | — |
| 对焦框动画 | ❌ 未实现 | — |
| 长按锁定对焦（AF/AE Lock） | ❌ 未实现 | — |
| 双指捏合缩放 | ❌ 未实现 | — |
| 曝光补偿滑动调节 | ❌ 未实现 | — |
| 网格线显示/隐藏 | ❌ 未实现 | btn_mode 已存在但功能为 TODO |
| 切换过渡动画 | ❌ 未实现 | — |

---

### 2.4 照片预览

| 需求点 | 状态 | 备注 |
|--------|------|------|
| 独立预览页面（PreviewFragment） | ✅ 已完成 | 通过导航参数传递路径 |
| 图片加载（inSampleSize 防 OOM） | ✅ 已完成 | `loadImage()` 采用两次解码 |
| 分享功能 | 🔄 部分实现 | 使用 `Uri.fromFile()`，在 Android 7+ 会崩溃，需改为 `FileProvider` |
| 删除功能 | ✅ 已完成 | `deletePhoto()` |
| 全屏切换 | 🔄 部分实现 | 切换工具栏/底部布局可见性，未处理系统 UI flag 新 API |
| 返回操作 | ✅ 已完成 | 工具栏返回按钮 + NavController |
| 删除确认对话框 | ❌ 未实现 | 当前直接删除无确认 |
| PreviewDialogFragment（弹窗预览） | ✅ 已完成（未接入） | 代码存在但未在导航流程中使用 |

---

### 2.5 权限管理

| 需求点 | 状态 | 备注 |
|--------|------|------|
| 相机权限申请 | ✅ 已完成 | `ActivityResultContracts.RequestMultiplePermissions` |
| 存储权限（API ≤28） | ✅ 已声明 | AndroidManifest 已声明，未在运行时动态申请 |
| Android 13+ READ_MEDIA_IMAGES | ❌ 未实现 | AndroidManifest 未声明，运行时未申请 |
| 权限拒绝引导至设置 | ❌ 未实现 | 仅 Toast 提示 |
| 位置权限（EXIF GPS） | ❌ 未实现 | — |
| PermissionsUtil 工具类 | 🔄 部分实现 | 已实现基础方法，但使用旧式 API，部分方法未被调用 |

---

### 2.6 设置模块

| 需求点 | 状态 | 备注 |
|--------|------|------|
| 设置页面 UI | ❌ 未实现 | — |
| 照片质量设置 | ❌ 未实现 | — |
| 保存格式设置（JPEG/PNG） | ❌ 未实现 | — |
| 保存位置设置 | ❌ 未实现 | — |
| 网格线设置 | ❌ 未实现 | — |
| 预览比例设置 | ❌ 未实现 | — |
| 水平仪设置 | ❌ 未实现 | — |
| 设置持久化（SharedPreferences） | ❌ 未实现 | — |

---

### 2.7 文件管理

| 需求点 | 状态 | 备注 |
|--------|------|------|
| 保存至 DCIM/MyCamera/ | ❌ 未实现 | 当前保存至应用私有外部目录 |
| 规范时间戳命名 | ❌ 未实现 | 当前使用临时文件命名 |
| 缩略图缓存目录 | ❌ 未实现 | 当前在内存中即时生成缩略图 |
| FileUtil 工具类 | ❌ 未实现 | 需求文档中规划但未创建 |
| PhotoInfo 数据模型 | ❌ 未实现 | 需求文档中规划但未创建 |

---

### 2.8 架构与工程

| 需求点 | 状态 | 备注 |
|--------|------|------|
| Navigation 导航组件 | ✅ 已完成 | NavGraph + Safe Args（手动实现） |
| ViewBinding | ✅ 已完成 | — |
| CameraX 集成 | ✅ 已完成 | camera-core / camera-camera2 / camera-lifecycle / camera-view |
| Glide 图片加载 | ✅ 已完成（部分使用） | PreviewDialogFragment 使用，PreviewFragment 未使用 |
| MVVM 架构（ViewModel） | ❌ 未实现 | 无 ViewModel，业务逻辑在 Fragment 中 |
| Repository 层 | ✅ 已完成 | CameraRepository 已建立 |
| 日志工具（LogUtil） | ✅ 已完成 | Debug/Release 分级日志 |
| MainActivity 死代码清理 | ❌ 需处理 | 存在未使用的 previewView、setupClickListeners 等方法 |
| 相机切换后重启逻辑 | ❌ 有 Bug | switchCamera() 仅 unbindAll，未调用 startCamera 重新绑定 |
| FileProvider 配置 | ❌ 未实现 | 分享功能使用不安全的 file:// URI |

---

## 三、已知问题

1. **相机切换 Bug**：`switchCamera()` 调用 `cameraProvider.unbindAll()` 后未重新调用 `startCamera()`，切换后相机预览停止。
2. **分享功能 Android 7+ 崩溃**：`PreviewFragment.sharePhoto()` 使用 `Uri.fromFile()` 在 Android 7.0（API 24）以上会抛出 `FileUriExposedException`。
3. **MainActivity 残留代码**：存在未使用的变量和方法（`previewView`、`cameraRepository`、`setupClickListeners`、`capturePhoto`、`switchCamera`、`toggleFlash`），与 Fragment 逻辑重复。
4. **权限申请不完整**：Android 13+ 缺少 `READ_MEDIA_IMAGES` 权限声明与运行时申请逻辑。
5. **系统 UI Flag 废弃**：`PreviewFragment` 全屏切换使用已废弃的 `systemUiVisibility` API。

---

## 四、更新记录

| 日期 | 版本 | 更新内容 |
|------|------|----------|
| 2026-05-30 | v1.0 | 初始进度文档创建，记录当前实现状态 |
