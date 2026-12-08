# MyCamera 架构设计文档

> 版本：v1.0  
> 最后更新：2026-05-30

---

## 一、技术栈

### 1.1 核心技术

| 技术 / 库 | 版本 | 用途 |
|-----------|------|------|
| **Kotlin** | 2.0.21 | 主开发语言 |
| **Android SDK** | minSdk 24 / targetSdk 36 | 系统平台 |
| **CameraX** | 1.4.0 | 相机核心能力（预览、拍照、视频） |
| **Jetpack Navigation** | 2.7.7 | 页面导航与返回栈管理 |
| **Jetpack ViewModel** | 2.7.0 | UI 状态管理（MVVM 层） |
| **Jetpack Lifecycle** | 2.7.0 | 生命周期感知组件 |
| **ViewBinding** | — | 类型安全的视图绑定 |
| **Kotlin Coroutines** | 随 lifecycle-ktx | 异步任务（IO、Main 调度） |
| **Glide** | 4.16.0 | 图片加载与缓存 |
| **Material Components** | 1.11.0 | UI 控件（按钮、工具栏等） |
| **ConstraintLayout** | 2.1.4 | 复杂布局约束 |
| **AppCompat** | 1.6.1 | 向下兼容支持 |

### 1.2 工程构建

| 工具 | 版本 | 用途 |
|------|------|------|
| **AGP（Android Gradle Plugin）** | 9.0.0 | Android 构建系统 |
| **Gradle** | — | 构建脚本 |
| **Version Catalog（libs.versions.toml）** | — | 依赖版本统一管理 |
| **ProGuard** | — | Release 包代码混淆 |

### 1.3 安全与兼容

| 技术 | 用途 |
|------|------|
| **FileProvider** | 安全文件 URI 共享（Android 7+） |
| **ActivityResultContracts** | 现代权限申请 API |
| **WindowInsetsController** | 全屏沉浸模式（Android 11+）兼容旧 API |

---

## 二、整体架构

### 2.1 架构模式

采用 **MVVM（Model-View-ViewModel）** 架构，配合 **Repository 模式** 进行数据访问解耦。

```
┌──────────────────────────────────────────────────────┐
│                    View 层（UI）                      │
│  MainActivity / CameraFragment / PreviewFragment      │
│  PreviewDialogFragment / SettingsFragment             │
│              XML Layouts + ViewBinding                │
└──────────────────┬───────────────────────────────────┘
                   │ 观察 LiveData / StateFlow
                   ▼
┌──────────────────────────────────────────────────────┐
│                 ViewModel 层                          │
│         CameraViewModel / PreviewViewModel            │
│    持有 UI 状态，处理用户操作，调用 Repository       │
└──────────────────┬───────────────────────────────────┘
                   │ 调用
                   ▼
┌──────────────────────────────────────────────────────┐
│                Repository 层（数据层）                │
│                  CameraRepository                     │
│   封装 CameraX API，处理拍照、文件保存、闪光灯等      │
└──────────────────┬───────────────────────────────────┘
                   │ 使用
                   ▼
┌──────────────────────────────────────────────────────┐
│                  数据模型 / 工具层                    │
│   PhotoInfo（数据模型）/ FileUtil / PermissionsUtil   │
│   LogUtil / SettingsManager / TackPhotoCallback       │
└──────────────────────────────────────────────────────┘
```

---

## 三、目录结构设计

```
app/src/main/java/com/example/mycamera/
├── MainActivity.kt                    # 宿主 Activity，管理导航与全屏
│
├── fragment/                          # View 层
│   ├── CameraFragment.kt              # 相机预览与控制页面
│   ├── PreviewFragment.kt             # 照片预览页面
│   ├── PreviewDialogFragment.kt       # 弹窗预览（快速查看）
│   └── SettingsFragment.kt            # 设置页面（待实现）
│
├── viewmodel/                         # ViewModel 层（待创建）
│   ├── CameraViewModel.kt             # 相机状态与操作逻辑
│   └── PreviewViewModel.kt            # 预览页状态
│
├── data/                              # Repository 层
│   ├── CameraRepository.kt            # CameraX 封装、拍照、相机控制
│   ├── SettingsRepository.kt          # 应用设置读写（待实现）
│   └── model/
│       └── PhotoInfo.kt               # 照片信息数据模型（待实现）
│
├── callback/
│   └── TackPhotoCallback.kt           # 拍照结果回调接口
│
├── presentation/                      # Navigation Safe Args（手动/生成）
│   ├── CameraFragmentDirections.kt
│   └── PreviewFragmentArgs.kt
│
└── utils/
    ├── LogUtil.kt                     # 日志工具
    ├── PermissionsUtil.kt             # 权限检查与申请
    └── FileUtil.kt                    # 文件操作（待实现）
```

---

## 四、核心模块设计

### 4.1 CameraViewModel（待创建）

**职责**：管理相机 UI 状态，处理用户操作事件，协调 Repository。

```
CameraViewModel
├── State（StateFlow）
│   ├── flashMode: FlashMode          // 当前闪光灯模式
│   ├── isFrontCamera: Boolean        // 当前摄像头方向
│   ├── isGridEnabled: Boolean        // 网格线开关
│   ├── lastPhotoFile: File?          // 最近拍摄照片
│   └── aspectRatio: AspectRatio      // 当前预览比例
│
└── Action（方法）
    ├── capturePhoto()                // 触发拍照
    ├── switchCamera()                // 切换摄像头（修复重启逻辑）
    ├── toggleFlash()                 // 闪光灯循环切换
    ├── toggleGrid()                  // 网格线切换
    └── onPhotoSaved(file: File)      // 拍照成功回调处理
```

**实现要点**：
- 使用 `StateFlow` 而非 `LiveData`，与 Kotlin Coroutines 配合更好。
- `capturePhoto()` 在 `viewModelScope` 内启动协程，调用 `CameraRepository.takePhoto()`。
- `switchCamera()` 需同时更新 `cameraSelector` 并通知 View 层重新调用 `startCamera()`。

---

### 4.2 CameraRepository（已存在，需完善）

**职责**：封装 CameraX 所有 API，提供相机生命周期管理、拍照、相机参数控制。

**需完善的能力**：

1. **相机切换修复**：
   ```
   fun switchCamera(previewView, lifecycleOwner):
       1. 更新 cameraSelector
       2. cameraProvider.unbindAll()
       3. 重新执行 bindToLifecycle（绑定 Preview + ImageCapture）
   ```

2. **点击对焦**：
   ```
   fun setFocusPoint(x: Float, y: Float, meteringPointFactory):
       1. 构建 FocusMeteringAction
       2. camera.cameraControl.startFocusAndMetering(action)
       3. 返回 ListenableFuture 结果
   ```

3. **双指缩放**：
   ```
   fun setZoom(scaleFactor: Float):
       1. 获取 camera.cameraInfo.zoomState
       2. 计算新的 zoomRatio（当前 * scaleFactor）
       3. clamp 到 [minZoom, maxZoom]
       4. camera.cameraControl.setZoomRatio(newZoom)
   ```

4. **规范文件保存**：
   ```
   fun createPhotoFile(): File
       路径: MediaStore 或 Environment.DIRECTORY_DCIM + "/MyCamera/"
       命名: "YYYY-MM-DD_HH-mm-ss.jpg"
       API >= 29: 使用 MediaStore API 写入相册
       API < 29:  直接写入 DCIM/MyCamera/ + 通知 MediaScanner
   ```

---

### 4.3 PhotoInfo 数据模型（待创建）

```kotlin
data class PhotoInfo(
    val id: Long,
    val filePath: String,
    val fileName: String,
    val fileSize: Long,
    val width: Int,
    val height: Int,
    val createTime: Long,
    val latitude: Double?,
    val longitude: Double?
)
```

---

### 4.4 SettingsRepository（待创建）

**存储方案**：使用 `SharedPreferences`（封装为 `SettingsManager` 单例）。

```
SettingsRepository
├── photoQuality: Int          // 70 / 85 / 100
├── saveFormat: String         // "JPEG" / "PNG"
├── saveDirectory: String      // 存储路径
├── gridType: GridType         // NONE / GRID_3X3 / GOLDEN_RATIO
├── aspectRatio: AspectRatio   // RATIO_16_9 / RATIO_4_3 / RATIO_1_1
└── levelEnabled: Boolean      // 水平仪开关
```

---

### 4.5 FileUtil（待创建）

**职责**：文件路径管理、MediaStore 写入、目录创建、文件删除。

```
FileUtil
├── getSaveDirectory(context): File        // 获取 DCIM/MyCamera 目录
├── generateFileName(): String             // 生成时间戳文件名
├── saveToMediaStore(context, file): Uri   // API 29+ 写入相册
├── notifyMediaScanner(context, file)      // API < 29 通知扫描
└── createThumbnail(file, w, h): Bitmap   // 生成缩略图（从 CameraFragment 抽离）
```

---

## 五、导航设计

### 5.1 导航图（nav_graph.xml）

```
startDestination: CameraFragment
│
├── CameraFragment (mainFragment)
│   └── action → PreviewFragment（携带 photoPath: String）
│
└── PreviewFragment
    └── popBackStack → CameraFragment
```

**Settings 页面扩展**（待实现）：
```
CameraFragment
└── action → SettingsFragment
    └── popBackStack → CameraFragment
```

### 5.2 参数传递

- `CameraFragment → PreviewFragment`：通过 Navigation Safe Args 传递 `photoPath: String`。
- Safe Args 推荐由 Gradle 插件自动生成，当前为手动实现，后续应接入 `navigation-safe-args-gradle-plugin`。

---

## 六、UI 设计规范

### 6.1 界面层次

```
MainActivity（全屏宿主）
└── NavHostFragment
    ├── CameraFragment
    │   ├── PreviewView（全屏相机预览）
    │   ├── 顶部控制栏（闪光灯 / 网格 / 切换摄像头）
    │   ├── 对焦框视图（覆盖在 PreviewView 上）
    │   └── 底部控制栏（缩略图 / 快门 / 模式切换）
    │
    ├── PreviewFragment
    │   ├── ImageView（全屏图片）
    │   ├── AppBarLayout + MaterialToolbar（顶部，可隐藏）
    │   └── 底部操作栏（分享 / 删除，可隐藏）
    │
    └── SettingsFragment（待实现）
        └── PreferenceScreen 或 RecyclerView 列表
```

### 6.2 手势处理层

`CameraFragment` 在 `PreviewView` 上叠加 `GestureDetector` 与 `ScaleGestureDetector`：

```
PreviewView.setOnTouchListener:
    ScaleGestureDetector → onScale → setZoom()
    GestureDetector → onSingleTapUp → setFocusPoint()
    GestureDetector → onLongPress → lockFocus()
```

---

## 七、权限管理设计

### 7.1 权限分级

| 权限 | 类型 | 申请时机 |
|------|------|----------|
| CAMERA | 必须 | 应用启动时 |
| WRITE_EXTERNAL_STORAGE（API ≤28） | 必须 | 应用启动时 |
| READ_MEDIA_IMAGES（API ≥33） | 必须 | 访问相册时 |
| ACCESS_FINE_LOCATION | 可选 | 首次拍照时弹出询问 |
| RECORD_AUDIO | 预留 | 视频功能启用时 |

### 7.2 申请流程

```
应用启动
   │
   ▼
检查 CAMERA 权限
   ├── 已授权 → 初始化相机
   └── 未授权 → ActivityResultContracts.RequestMultiplePermissions
                  ├── 用户授权 → 初始化相机
                  └── 用户拒绝
                       ├── shouldShowRationale=true → 显示说明对话框 → 再次请求
                       └── 永久拒绝 → 跳转系统设置引导
```

---

## 八、文件存储设计

### 8.1 存储路径策略

| API 版本 | 存储方式 | 路径 |
|----------|----------|------|
| API ≥ 29 | MediaStore API | `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` |
| API < 29 | File API + MediaScanner | `Environment.DIRECTORY_DCIM/MyCamera/` |

### 8.2 文件命名

```
格式：YYYY-MM-DD_HH-mm-ss.jpg
示例：2026-05-30_14-25-30.jpg
```

### 8.3 FileProvider 配置

```xml
<!-- AndroidManifest.xml -->
<provider
    android:name="androidx.core.content.FileProvider"
    android:authorities="${applicationId}.fileprovider"
    android:exported="false"
    android:grantUriPermissions="true">
    <meta-data
        android:name="android.support.FILE_PROVIDER_PATHS"
        android:resource="@xml/file_paths" />
</provider>
```

```xml
<!-- res/xml/file_paths.xml -->
<paths>
    <external-path name="my_images" path="DCIM/MyCamera/" />
    <external-files-path name="my_files" path="Pictures/" />
</paths>
```

---

## 九、已知问题与修复计划

| 问题 | 优先级 | 修复方案 |
|------|--------|----------|
| 相机切换后预览停止 | 高 | `switchCamera()` 完成 unbindAll 后重新调用 `startCamera()` |
| 分享功能 FileUriExposedException | 高 | 配置 FileProvider，使用 `FileProvider.getUriForFile()` |
| MainActivity 残留死代码 | 中 | 清理未使用变量与方法 |
| Android 13+ 缺少媒体权限 | 中 | 补充 READ_MEDIA_IMAGES 声明与运行时申请 |
| 照片未保存至 DCIM/MyCamera | 中 | 重写 `createPhotoFile()`，按 API 版本分支处理 |
| 全屏 API 使用废弃方法 | 低 | 迁移到 `WindowInsetsController`（API 30+）+ 向下兼容 |
| 无 ViewModel，逻辑在 Fragment | 低 | 逐步引入 CameraViewModel，迁移状态与业务逻辑 |

---

## 十、后续扩展规划

1. **视频录制**：引入 CameraX `VideoCapture` 用例，复用现有 `CameraRepository` 架构。
2. **人像模式**：调用 Camera2 扩展 API（`CameraExtensionsManager`）。
3. **夜景模式**：同上，使用 Camera2 扩展。
4. **专业模式**：通过 `Camera2Interop` 手动控制 ISO、快门速度、白平衡等参数。
5. **Settings 模块**：使用 `PreferenceFragmentCompat` 或自定义列表实现设置页面。
