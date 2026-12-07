# CLAUDE.md — BaseApp / MyCamera 项目工作手册

> 更新日期：2026-12-07
> 代码基线：`master` 分支，最新提交 `8a65f53`（2026-05-30），工作区包含未提交的相机修复与视频录制改动
> 本次状态：P0 问题已修复；`assembleDebug`、`testDebugUnitTest` 通过；照片存储设备测试通过；2026-12-07 修复“拍照保存失败”，并在 Android 16 模拟器完成拍照 → MediaStore → 缩略图 → 预览页端到端验证；车机端仍受摄像头黑帧限制
> 文档原则：**以代码为准**。`docs/` 下旧进度文档存在历史偏差，冲突时看本文与源码。

---

## 1. 一句话认识项目

一个基于 **Android CameraX** 的轻量相机 Demo：Kotlin + XML View + ViewBinding + Navigation，单 Activity + 两个 Fragment。拍照、录像、闪光灯、前后摄切换、点击对焦、双指缩放、九宫格、照片预览/分享/删除均已实现；照片现在会写入系统相册 `DCIM/MyCamera`。

- 工程名：`MyCamera`（`settings.gradle`）
- 包名 / applicationId：`com.example.mycamera`
- 应用名：`基础相机`
- SDK：`minSdk 24` / `targetSdk 36` / `compileSdk 36`
- 构建：Gradle 9.1.0 + AGP 9.0.0 + Kotlin 2.0.21（AGP 内置 Kotlin）+ Java 11

**仍然没有**：应用内相册页、设置页、MVVM ViewModel、视频播放页、人像/夜景/专业模式。

---

## 2. 构建与运行（先看这里）

本机默认 `JAVA_HOME` 指向 JDK 1.8，Gradle 9.1 会报 `Gradle requires JVM 17 or later`。必须先切到 Android Studio 自带 JBR：

```powershell
$env:JAVA_HOME = "D:\Tools\Android Studio-2025\IDE\jbr"
cd D:\study\program\GitHub\BaseApp
.\gradlew.bat :app:assembleDebug --console=plain
```

常用命令：

```powershell
# 单元测试
.\gradlew.bat :app:testDebugUnitTest --console=plain

# 设备仪器测试（需设备在线）
.\gradlew.bat :app:connectedDebugAndroidTest --console=plain

# 安装
adb install -r app\build\outputs\apk\debug\app-debug.apk

# 清理
.\gradlew.bat clean
```

- JDK：`D:\Tools\Android Studio-2025\IDE\jbr`（OpenJDK 21.0.8）
- SDK：`D:\SDK\AndroidStudio`（见 `local.properties`）
- APK：`app\build\outputs\apk\debug\app-debug.apk`
- `local.properties` 与 `.idea/` 属于本机环境文件，不要提交。

---

## 3. 目录与文件职责

```
BaseApp/
├── CLAUDE.md                     # 本文（给后续 Agent/开发者的项目手册）
├── ReadMe.md                     # 产品/功能/UI 说明（偏需求，不是实现现状）
├── 进度描述.md                    # 个人随手记录（2026-04-08），信息很少
├── docs/
│   ├── fix_report.md             # ★ 相机修复报告（含 2026-12-07 保存失败根因与验证）
│   ├── impl_progress.md          # 功能清单与 Bug 记录（含 2026-05-30 历史条目）
│   ├── backlog.md                # BL-01~BL-08 未实现功能与预研
│   ├── requirements.md           # 需求基线
│   ├── architecture.md           # 目标架构（部分未落地）
│   ├── test_cases.md             # 手工测试用例
│   └── progress.md               # 2026-05-30 旧快照，已过期
├── app/src/main/java/com/example/mycamera/
│   ├── MainActivity.kt           # 单 Activity 宿主；OnBackPressedDispatcher 处理返回
│   ├── MyApplication.kt          # 启动时 PhotoFileManager.init()
│   ├── fragment/
│   │   ├── CameraFragment.kt     # ★ 核心页面：预览、拍照、录像、手势、缩略图、权限
│   │   ├── PreviewFragment.kt    # 照片预览：Glide、分享、删除、全屏
│   │   └── PreviewDialogFragment.kt # 弹窗预览，未接入导航 = 死代码
│   ├── data/
│   │   ├── CameraRepository.kt   # CameraX 封装：绑定/切换、拍照、录像、对焦、变焦、闪光灯
│   │   └── PhotoStorage.kt       # ★ 照片统一落盘：MediaStore / 公共 DCIM / 私有降级
│   ├── manager/
│   │   └── PhotoFileManager.kt   # 存储路径单例（Pictures / Videos + 公共目录查询）
│   ├── callback/TackPhotoCallback.kt # 拍照回调：onSuccess(reference) / onFailed()
│   ├── presentation/             # 手写 Navigation Directions / Args
│   ├── ui/GridOverlayView.kt     # 自绘九宫格
│   ├── ui/theme/                 # Compose 主题模板（未使用）
│   └── utils/
│       ├── LogUtil.kt            # 分级日志，Debug 才输出
│       ├── PhotoNaming.kt        # ★ 照片/视频统一命名
│       └── PermissionsUtil.kt    # 旧式权限工具，基本未使用
└── app/src/
    ├── test/java/com/example/mycamera/PhotoNamingTest.kt          # 命名规则单测
    └── androidTest/java/com/example/mycamera/PhotoStorageInstrumentedTest.kt
                                                                    # MediaStore 全链路设备测试
```

资源重点：

- `res/layout/fragment_camera.xml`：`PreviewView` + 九宫格 + 对焦框 + 顶部栏 + 拍照/视频模式 + 录制指示器 + 底部控制栏。
- `res/layout/fragment_preview.xml`：大图 + `MaterialToolbar` + 分享/删除/关闭。
- `res/navigation/nav_graph.xml`：`mainFragment` → `previewFragment`，参数名为 `photoUri`。
- `res/xml/file_paths.xml`：私有 `Pictures/`、私有根目录、公共 `DCIM/MyCamera/`。
- `res/values/themes.xml`：`Base.Theme.MyCamera`（MaterialComponents 公共主题）与 `Theme.MyCamera`。
- `res/values-v27/themes.xml`：API 27+ 的 `windowLightNavigationBar` 覆盖。
- `res/values/styles.xml`：缩略图圆角、对话框动画。

---

## 4. 运行时链路

### 4.1 启动

`MyApplication.onCreate()` → `PhotoFileManager.init()` 写入 `PICTURES_PATH` / `VIDEOS_PATH` → `MainActivity` 载入 `nav_graph` → `CameraFragment.onViewCreated()`：

1. 创建 `CameraRepository`。
2. 有 `CAMERA` 权限时，`binding.previewView.post { startCamera() }`，等 `PreviewView` attach 后再绑定，避免 `display == null`。
3. 无权限时申请 `CAMERA + RECORD_AUDIO`；Android 13+ 追加 `READ_MEDIA_IMAGES`，Android 12 及以下追加 `READ_EXTERNAL_STORAGE`；API ≤28 再追加 `WRITE_EXTERNAL_STORAGE`。
4. 初始化手势、点击监听、加载最近照片/视频缩略图。

`CameraRepository.startCamera()`：

- 绑定 `Preview` + `ImageCapture` + `VideoCapture<Recorder>`。
- `ImageCapture` 的 `targetRotation` 使用 `previewView.display?.rotation ?: Surface.ROTATION_0`。
- 绑定失败会记录日志并重新抛出，由 `CameraFragment` 统一 Toast。
- `switchCamera()` 失败会回滚 `cameraSelector`，避免一直绑定失败。

### 4.2 拍照

`btnCapture` → `CameraFragment.capturePhoto()`：

1. `isCapturing` 防重复点击，禁用快门，启动 8 秒超时。
2. `CameraRepository.takePhoto()` → `PhotoStorage.createTarget()`。
3. API 29+：只准备集合 URI + `ContentValues`（`DCIM/MyCamera`、`IS_PENDING=1`），由 CameraX 向 `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` 插入新行；**不要把单张图片 URI 传给 `OutputFileOptions.Builder` 的第二个参数**。
4. API 24–28：有写权限写公共 `DCIM/MyCamera`；无权限降级私有 `Pictures`。
5. `ImageCapture.takePicture()` 使用集合 URI（MediaStore）或目标文件（文件模式）。
6. `onImageSaved` → 从 `outputFileResults.savedUri` 取真实 URI → `PhotoStorage.markSaved()` → `TackPhotoCallback.onSuccess(reference)`。
7. 成功回调中才播放快门动画、Toast、Glide 更新缩略图。
8. `onError` → `PhotoStorage.discard()` → `onFailed()`。
9. 超时 → 恢复按钮，提示“拍照超时，请重试”。

进入页面或媒体权限刚授予时，`loadLatestMediaPreview()` 会在 IO 线程查询最新照片（`PhotoStorage.latestItem`）和最新私有视频，按时间戳取更新的一条显示；不要求用户先拍一张。若相机权限已存在但媒体权限缺失（覆盖安装/升级），`mediaPermissionLauncher` 会单独补申请。

`reference` 可能是 `content://media/...` 或文件绝对路径。

### 4.3 录像

切到「视频」模式 → `btnCapture` 变停止图标 → `CameraRepository.startVideoRecording()`：

- 输出到 `getExternalFilesDir("Videos")`，文件名 `VID_yyyy-MM-dd_HH-mm-ss.mp4`。
- 监听 `VideoRecordEvent.Start/Finalize`。
- 录制中显示红点闪烁 + `HH:MM` 计时。
- 录制中禁止切摄像头、切拍照/视频模式（Toast `recording_busy`）。
- 结束后 `MediaMetadataRetriever` 抽第一帧做缩略图。

> 视频仍在应用私有目录，未进系统相册；视频播放页未实现，点击视频缩略图只提示“视频预览功能开发中”。

### 4.4 预览页

`nav_graph` 的 `previewFragment` 接收 `photoUri` → `PreviewFragment`：

- 先校验空值与 `PhotoStorage.exists()`。
- Glide 加载，自动 EXIF、采样、`content://`。
- 分享走 `PhotoStorage.shareUri()`：`content://` 直接使用，文件路径走 FileProvider。
- 删除走 `PhotoStorage.delete()`，二次确认。
- 点击图片用 `WindowInsetsControllerCompat` 切换全屏。

### 4.5 权限

`CameraFragment.requiredPermissions`：

- 始终：`CAMERA`、`RECORD_AUDIO`。
- API ≤28：追加 `WRITE_EXTERNAL_STORAGE`。

`hasCameraPermission()` 只检查 `CAMERA`；`READ_MEDIA_IMAGES` 不再阻塞相机启动，但仍在 Manifest 中声明，供后续相册使用。

---

## 5. 当前进度（按代码核对）

### 5.1 已实现且可用

| 模块 | 实现位置 | 说明 |
|------|----------|------|
| 实时预览 | `CameraRepository.startCamera` | CameraX `PreviewView`，绑定 lifecycle；首次 attach 后启动 |
| 拍照 | `CameraFragment.capturePhoto` + `PhotoStorage` | 系统相册 `DCIM/MyCamera`（API 29+），规范命名，成功后才提示 |
| 最近媒体缩略图 | `CameraFragment.loadLatestMediaPreview` | 进入相机自动取最新照片/视频；重装后经 MediaStore + 媒体读取权限恢复旧照片 |
| 拍照超时保护 | `CameraFragment.startCaptureTimeout` | 8 秒无回调恢复按钮 |
| 闪光灯三态 | `CameraRepository.toggleFlashMode` | OFF→ON→AUTO |
| 前后摄切换 | `CameraRepository.switchCamera` | 失败回滚 selector |
| 点击对焦 | `CameraRepository.setFocus` | `FocusMeteringAction`，3 秒自动取消 |
| 双指缩放 | `CameraRepository.scaleZoom` | `zoomRatio` 边界限制 |
| 九宫格 | `GridOverlayView` + `toggleGrid` | 状态不持久化 |
| 视频录制 | `startVideoRecording / stopVideoRecording` | 计时、红点、停止图标、保存 Toast |
| 视频缩略图 | `updateLastVideoPreview` | 抽首帧、居中裁剪、200×200 |
| 照片预览 | `PreviewFragment` | Glide、EXIF、content://、全屏 |
| 分享 | `PhotoStorage.shareUri` | content:// 或 FileProvider |
| 删除 | `PhotoStorage.delete` | 二次确认，失败提示 |
| 权限引导 | `showPermissionSettingsDialog` | 永久拒绝后跳设置 |
| 导航 | `nav_graph.xml` + 手写 Args | 相机 ↔ 预览，参数 `photoUri` |
| 返回键 | `MainActivity` `OnBackPressedDispatcher` | 相机页退出，其他页 pop |

### 5.2 部分实现 / 有偏差

- **拍照端到端**：2026-12-07 已在 Pixel_4 AVD / Android 16 上验证通过（MediaStore `DCIM/MyCamera`，201,577 字节，缩略图与预览页正常）；原测试车机 `E04_E245-A2` 仍因摄像头黑帧无法完成。
- **视频存储**：仍在应用私有 `Videos`，未进系统相册；视频缩略图可显示，但点击只提示开发中。
- **预览页运行时**：已在模拟器完成点击缩略图验证；车机端仍未验证。
- **EXIF**：依赖 Glide 显示方向；拍照没有主动写时间/GPS/设备信息。
- **预览比例**：未实现 16:9 / 4:3 / 1:1 切换，仍是 `FILL_CENTER`。
- **全屏沉浸**：预览页已用 WindowInsets；相机页仍没有隐藏系统栏。
- **权限**：`READ_MEDIA_IMAGES` 声明未使用；API ≤28 存储权限被拒绝时降级私有目录。
- **架构**：没有 ViewModel，业务逻辑集中在 `CameraFragment`；`PermissionsUtil`、`PreviewDialogFragment` 属未使用代码。
- **测试**：新增命名单测与照片存储设备测试；`ExampleUnitTest` / `ExampleInstrumentedTest` 模板仍在。

### 5.3 未实现（对应 `docs/backlog.md`）

| 编号 | 功能 | 依赖/备注 |
|------|------|-----------|
| BL-01 | 相册/图库入口 | 需 `GalleryFragment` + RecyclerView + MediaStore 查询 |
| BL-05 | 设置页 | 需 SharedPreferences/DataStore；质量、格式、比例、网格、水平仪 |
| BL-06 | 视频播放页 | 需 Media3/ExoPlayer |
| BL-02/03 | 人像 / 夜景 | CameraX Extensions，设备覆盖有限 |
| BL-04 | 专业模式 | Camera2Interop 手动 ISO/快门/白平衡 |
| BL-07/08 | 水平仪 / 黄金分割 | 传感器 + GridOverlayView 扩展 |
| — | 曝光补偿、长按 AF/AE 锁定、JPEG/PNG 切换 | 需求有、代码无 |

---

## 6. 已知问题与技术债

### 6.1 已在 2026-12-03 修复

1. Material 主题与控件不匹配：`Theme.MaterialComponents.DayNight.NoActionBar`。
2. `READ_MEDIA_IMAGES` 阻塞相机：只以 `CAMERA` 为门槛。
3. 照片不进系统相册：`PhotoStorage` + MediaStore / 公共 DCIM / 私有降级。
4. 协程泄漏与 `binding!!`：统一 `viewLifecycleOwner.lifecycleScope`，回调判空。
5. 拍照提示时序错误：只在 `onImageSaved` 后提示成功。
6. 录像目录不一致、录制中可切换：`Videos` 常量 + `isRecording()` 守卫。
7. 预览页 EXIF：Glide 加载。
8. 缩略图点击无响应：照片进入预览页。
9. 废弃 API：WindowInsetsControllerCompat、OnBackPressedDispatcher。
10. `nav_graph` `tools:layout` 错误。
11. `navigation-safe-args-generator` 无效运行时依赖已删除。
12. 首次启动 `PreviewView.display == null` 导致绑定 NPE。
13. 相机绑定异常无界面反馈；切换摄像头失败不回滚。
14. 最近照片可能取到 pending 行；查询增加 `IS_PENDING = 0`。
15. 对焦框 drawable 使用 VectorDrawable 不支持的 `<circle>`，圆环实际不显示；改为圆弧 `path`，同时修复 lint `MissingPrefix`。
16. `windowLightNavigationBar` 的 API 27 lint 错误；基础主题拆到 `Base.Theme.MyCamera`，API 27+ 在 `values-v27/themes.xml` 中覆盖。
17. 录像计时 `String.format` 默认 Locale 警告；改为 `Locale.US`。
18. **2026-12-07 拍照保存失败**：原先把单张图片 URI 当作 CameraX `OutputFileOptions.Builder` 的集合 URI，CameraX `insert` 失败；改为传 `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` + `ContentValues`，并从 `savedUri` 读取真实 URI。

### 6.2 仍需关注

1. **车机摄像头黑帧**：`ImageCapture.takePicture` 停在 `takePictureInternal`，无回调；拍照验证需换设备。
2. **失败/超时清理不精确**：CameraX 内部 `insert` 后即使写入失败也会把 `IS_PENDING` 置 0，`PhotoStorage.discard` 只能按 `DISPLAY_NAME` + `RELATIVE_PATH` 删除，同秒连拍极端情况下可能匹配不到实际失败行；拍照 8 秒超时路径也不会主动清理 CameraX 可能已插入的空行。
3. **预览页/录像未做最终真机验收**：设备已离线。
4. **API 24–28 同秒连拍同名覆盖**：文件模式直接 `File(dir, name)`；MediaStore 会自动重命名。
5. **CameraX 1.4.0-alpha04**：alpha 版本，建议升级稳定版并回归。
6. **Compose 依赖未使用**：模板残留，增加构建体积。
7. **根 `build.gradle` 声明未使用 Kotlin/Safe Args 插件**：不影响构建。
8. **硬编码颜色/日志**：部分颜色值、`Log.e` 未统一到资源/LogUtil。
9. **媒体读取权限**：`READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE` 现在用于进入相机时恢复旧照片；用户拒绝后不影响拍照，但重装前的公共照片不会显示。
10. **旧文档**：`docs/progress.md` 已过期；`docs/impl_progress.md` 的 16/16 完成度包含历史偏差，需以本手册和 `fix_report.md` 为准。

---

## 7. 改代码时的约定

- **分层**：CameraX 相关放 `CameraRepository`；Fragment 只做视图、手势、动画、导航。
- **存储**：照片统一走 `PhotoStorage`，不要直接拼 `DCIM` 路径；视频暂走 `PhotoFileManager.VIDEOS_DIR_PATH`。
- **命名**：照片/视频统一走 `PhotoNaming`。
- **生命周期**：Fragment 异步统一 `viewLifecycleOwner.lifecycleScope`；不要用裸 `CoroutineScope(...)`。
- **ViewBinding**：`_binding` + `binding get() = _binding!!`；异步回调先 `_binding ?: return`。
- **导航**：Safe Args 插件未启用；带参数时手写 `presentation/` 下的 `NavArgs` / `NavDirections`，并保持 `nav_graph.xml` 参数名一致。
- **权限**：`CAMERA` 是硬门槛；`RECORD_AUDIO` 可选；媒体/存储权限不要阻塞相机启动。
- **资源**：新增文案放 `strings.xml`；尺寸放 `dimens.xml`；圆角缩略图复用 `ThumbnailShapeAppearance`。
- **主题**：Material 控件必须在 `Theme.MaterialComponents.*` 下使用。
- **系统栏避让**：相机顶部控件不要只靠固定 margin；`CameraFragment.applyTopControlsInsets()` 用 `WindowInsets` 叠加状态栏/刘海安全区。预览页 `AppBarLayout` 同样用 `PreviewFragment.applyTopBarInsets()`，新增顶部悬浮控件时复用该思路。
- **日志**：优先 `LogUtil`；`CameraRepository` 仍保留部分 `android.util.Log`，新代码尽量统一。
- **构建**：任何命令行构建先设 `JAVA_HOME` 到 JBR。

---

## 8. 建议的下一步

**第一优先：完成车机验收**

1. 车机恢复在线后复测拍照 → 系统相册 → 缩略图 → 预览 → 分享 → 删除；模拟器已验证的链路不能替代车机 Camera HAL 验证。
2. 在同一设备验证录像开始/停止、计时、缩略图、保存路径。
3. 验证录制中切摄像头/切模式被拦截。

**第二优先：稳定性**

4. 给拍照超时增加 pending 行清理，并处理迟到回调，避免误报成功。
5. API 24–28 文件模式增加同秒重名保护。
6. 升级 CameraX 到稳定版，回归预览/拍照/录像。

**第三优先：核心闭环**

7. 实现 BL-01 相册页（RecyclerView 网格 + MediaStore 查询 + 视频播放入口）。
8. 实现 BL-05 设置页（网格开关、预览比例、照片质量）。
9. 视频写入系统相册（MediaStore.Video）并接入播放页。

**第四优先：清理**

10. 移除未使用 Compose 依赖、根 `build.gradle` 未使用插件。
11. 把剩余硬编码颜色/文案归入资源。
12. 移除或启用 `READ_MEDIA_IMAGES`。

---

## 9. 文档地图（哪些能信）

| 文件 | 内容 | 可信度 |
|------|------|--------|
| `CLAUDE.md` | 本手册，2026-12-07 修复后现状 | ★★★★★ 最新 |
| `docs/fix_report.md` | 本次修复清单、改法、验证、风险 | ★★★★★ 最新 |
| `docs/impl_progress.md` | F-01~F-16 功能清单、B-01~B-11 Bug 记录 | ★★★☆ 历史较全，但“已完成”需对照代码 |
| `docs/backlog.md` | BL-01~BL-08 未实现功能与预研 | ★★★★ 规划参考 |
| `docs/requirements.md` | 需求基线 | ★★★★ 需求口径 |
| `docs/architecture.md` | 目标架构（含未创建的 ViewModel 等） | ★★★ 设计意图，非现状 |
| `docs/test_cases.md` | 手工测试用例 | ★★★ 可作验收清单 |
| `docs/progress.md` | 2026-05-30 旧快照 | ★ 已过期 |
| `ReadMe.md` | 产品功能/UI 说明 | ★★ 偏需求，不是实现现状 |
| `进度描述.md` | 个人零散记录 | ★ 信息量极低 |

---

## 10. 本次核对与验证记录

- 阅读范围：`settings.gradle`、根/模块 `build.gradle`、`libs.versions.toml`、`AndroidManifest.xml`、主要 Kotlin 源文件、布局/导航/values/xml 资源、`docs/` 文档、`ReadMe.md`、`进度描述.md`。
- 构建：`JAVA_HOME` 指向 JBR 后 `:app:assembleDebug` **BUILD SUCCESSFUL**。
- 单元测试：`:app:testDebugUnitTest` **BUILD SUCCESSFUL**；`PhotoNamingTest` 2 个用例通过。
- Lint：`:app:lintDebug` 修复 4 个 error 后 **BUILD SUCCESSFUL**，剩余 warning 主要是依赖版本、未使用权限等。
- 设备测试：2026-12-07 在 Pixel_4 AVD（Android 16 / API 36）运行 `:app:connectedDebugAndroidTest`，Starting 2 tests / Finished 2 tests，全部通过。
- 模拟器端到端：安装启动、默认后摄预览、点击快门、Toast“照片已保存”、MediaStore 行 `DCIM/MyCamera/2026-12-07_08-25-00.jpg`（`is_pending=0`，201,577 字节）、缩略图、点击进入预览页均正常。
- 重装恢复缩略图：卸载旧 App 后安装新 APK，授予相机/录音/媒体读取权限，进入相机页自动显示旧照片 `content://media/external/images/media/36`；放入有效 MP4 到私有 `Videos` 后重启，可显示视频首帧缩略图。
- 车机冒烟（历史）：安装启动、权限弹窗、Material 首页、九宫格切换、CameraX 绑定、拍照超时提示均已验证；摄像头黑帧导致拍照端到端未完成。
- 未完成：车机拍照/预览/录像复测（设备离线）；视频播放页仍未实现。
- 车机设备：`E04_E245-A2`，Android 11 / API 30，2560×1600，应用运行在 user 10。
- 模拟器：`Pixel_4`，Android 16 / API 36，1080×2280。
- Git：工作区有未提交改动；`docs/backlog.md` 与 3 个新 drawable 为修复前已有未提交内容。
