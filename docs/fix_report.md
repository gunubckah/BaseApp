# BaseApp / MyCamera 修复报告

> 修复日期：2026-12-03（初版）；2026-12-07 追加“拍照保存失败”、最新媒体缩略图及预览页顶部避让修复  
> 分支：`master`（基线提交 `8a65f53`，2026-05-30）  
> 工程：`D:\study\program\GitHub\BaseApp`  
> 包名：`com.example.mycamera`  
> 结论：P0 级 6 项问题已全部处理，P1 级 9 项中 5 项修复、3 项部分改善、1 项保留；`assembleDebug`、`testDebugUnitTest`、`lintDebug` 通过；照片存储链路已通过设备端 instrumentation 测试。2026-12-07 进一步修复“点击拍照后提示保存失败”，并在 Android 16 模拟器上完成拍照 → MediaStore 落盘 → 缩略图 → 预览页的端到端验证，详见第九节。车机端仍受摄像头黑帧限制，未完成真机复测。

---

## 一、修复清单

### P0（阻塞/高风险）

| 编号 | 问题 | 状态 | 验证方式 |
|------|------|------|----------|
| P0-1 | AppCompat 主题与 Material 控件不匹配，预览页可能 inflate 崩溃 | ✅ 已修复 | 真机启动首页正常；构建通过 |
| P0-2 | Android 13+ 把 `READ_MEDIA_IMAGES` 当作相机启动前置条件 | ✅ 已修复 | 代码核对；权限回调只以 CAMERA 为门槛 |
| P0-3 | 照片写入应用私有目录，系统相册不可见 | ✅ 已修复 | 设备端 instrumentation 全链路通过 |
| P0-4 | 裸 `CoroutineScope` 泄漏 + `binding!!` 空指针风险 | ✅ 已修复 | 代码核对；构建通过 |
| P0-5 | 拍照未完成就提示“已保存”，失败也提示成功 | ✅ 已修复 | 代码核对；真机超时分支已验证 |
| P0-6 | 录像目录名不一致，录制中可切摄像头/模式 | ✅ 已修复 | 代码核对；构建通过 |

### P1（体验/一致性）

| 编号 | 问题 | 状态 | 说明 |
|------|------|------|------|
| P1-7 | 预览页未按 EXIF 旋转 | ✅ 已修复 | 改用 Glide 加载，自动处理 EXIF 与采样 |
| P1-8 | 缩略图可点击但无响应 | ✅ 已修复 | 照片可进入预览页；视频仍提示“开发中” |
| P1-9 | `systemUiVisibility`、`onBackPressed()` 废弃 | ✅ 已修复 | 改用 `WindowInsetsControllerCompat`、`OnBackPressedDispatcher` |
| P1-10 | `nav_graph` 的 `tools:layout` 写错 | ✅ 已修复 | 改为 `fragment_camera` |
| P1-11 | 依赖混杂，`navigation-safe-args-generator` 作为运行时依赖 | 🟡 部分修复 | 已删除无效运行时依赖；CameraX alpha、未使用 Compose 依赖保留 |
| P1-12 | 根 `build.gradle` 声明未使用的 Kotlin/Safe Args 插件 | ⬜ 未处理 | 不影响当前构建，留待依赖统一时清理 |
| P1-13 | 中文文案硬编码 | 🟡 部分改善 | 权限、拍照、录像、删除、分享等文案已入 `strings.xml`；颜色值和少量日志仍硬编码 |
| P1-14 | 单测/仪器测试是模板 | 🟡 部分改善 | 新增 `PhotoNamingTest`、`PhotoStorageInstrumentedTest`；模板测试仍在 |
| P1-15 | 文档与代码不一致 | ✅ 已修复 | 新增本报告，更新 `CLAUDE.md`，追加 `docs/impl_progress.md` 记录 |

### 额外修复（排查中发现）

| 问题 | 状态 | 说明 |
|------|------|------|
| 首次进入 `PreviewView.display == null`，`setTargetRotation` 触发 NPE，相机绑定失败 | ✅ 已修复 | `display?.rotation ?: Surface.ROTATION_0`，并改为 `previewView.post { startCamera() }` |
| 相机绑定异常只写日志，界面无反馈 | ✅ 已修复 | `CameraRepository.startCamera` 记录后重新抛出，由 Fragment 统一 Toast |
| 切换前置摄像头失败后 selector 停在错误状态 | ✅ 已修复 | `switchCamera` 失败时回滚到原 selector |
| 最近照片查询可能取到未发布的 pending 行 | ✅ 已修复 | MediaStore 查询增加 `IS_PENDING = 0` |
| 拍照超时后按钮永久禁用 | ✅ 已修复 | 8 秒超时恢复按钮，提示“拍照超时，请重试” |
| 对焦框 drawable 使用 VectorDrawable 不支持的 `<circle>`，圆环实际不显示 | ✅ 已修复 | 改为两段圆弧 `path`；`lintDebug` 的 3 个 `MissingPrefix` 错误消除 |
| `windowLightNavigationBar` 在 minSdk 24 下触发 lint `NewApi` | ✅ 已修复 | 基础主题拆到 `Base.Theme.MyCamera`，API 27+ 在 `values-v27/themes.xml` 中覆盖，lint 通过 |
| 录像计时 `String.format` 使用默认 Locale | ✅ 已修复 | 改为 `Locale.US`，消除 `DefaultLocale` 警告 |

---

## 二、关键行为变化

| 场景 | 修复前 | 修复后 |
|------|--------|--------|
| 照片保存位置 | `Android/data/.../files/Pictures` | API 29+：`DCIM/MyCamera`（MediaStore）；API 24–28：公共 DCIM + 媒体扫描，无权限时降级私有 Pictures |
| 照片引用 | 文件绝对路径 | `content://`（MediaStore）或文件绝对路径，预览/分享/删除统一走 `PhotoStorage` |
| 文件命名 | `JPEG_yyyyMMdd_HHmmss_随机.jpg` | `yyyy-MM-dd_HH-mm-ss.jpg`；视频 `VID_yyyy-MM-dd_HH-mm-ss.mp4` |
| 拍照提示 | 发起拍照后立即提示成功 | 仅在 `onImageSaved` 后提示成功；失败/超时单独提示 |
| 相机启动权限 | CAMERA + READ_MEDIA_IMAGES + RECORD_AUDIO 全部满足 | 仅 CAMERA 是硬门槛；录音可选；API ≤28 才申请写存储 |
| 预览页图片加载 | 两次 Bitmap 解码，不处理 EXIF | Glide 加载，自动 EXIF、采样、content:// |
| 预览页全屏 | `systemUiVisibility` | `WindowInsetsControllerCompat` |
| 返回键 | 重写 `onBackPressed()` | `OnBackPressedDispatcher` |
| 录像中操作 | 可切摄像头、切拍照/视频模式 | Toast 拦截，录制中禁止切换 |

---

## 三、逐项修复说明

### 1. 主题与 Material 控件（P0-1）

**问题**：`themes.xml` 使用 `Theme.AppCompat.DayNight.NoActionBar`，但布局中包含 `MaterialToolbar`、`MaterialButton`、`ShapeableImageView`。Material 组件在 AppCompat 主题下 inflate 可能抛出“The style on this component requires your app theme to be Theme.MaterialComponents”。

**修改**：

- `app/src/main/res/values/themes.xml`
  - 父主题改为 `Theme.MaterialComponents.DayNight.NoActionBar`。
  - 补齐 `colorPrimary`、`colorPrimaryVariant`、`colorOnPrimary`、`colorSecondary`、`colorSecondaryVariant`、`colorOnSecondary`。
  - 状态栏透明、导航栏黑色、浅色图标配置。
- `app/src/main/res/values/styles.xml`
  - 删除未使用且重复的 `Theme.CameraApp`，仅保留缩略图圆角与对话框动画样式。

**验证**：真机安装后首页正常显示，未出现主题 inflate 崩溃；预览页代码路径已能编译，但因设备离线未做最终点击验证。

---

### 2. 权限门槛（P0-2）

**问题**：`CameraFragment.allPermissionsGranted()` 把 `READ_MEDIA_IMAGES` 纳入相机启动条件。Android 13+ 用户拒绝“照片和视频”权限后，相机完全无法使用；而当前拍照写自己的 MediaStore 条目并不需要该权限。

**修改**：

- `CameraFragment.requiredPermissions`：
  - 始终申请 `CAMERA`、`RECORD_AUDIO`。
  - 仅 API ≤28 追加 `WRITE_EXTERNAL_STORAGE`。
- `hasCameraPermission()` 只检查 `CAMERA`。
- 权限回调只以 `CAMERA` 是否授予决定是否启动相机；录音/存储在拒绝时不影响预览。
- `READ_MEDIA_IMAGES` 仍保留在 Manifest 中，供后续相册读取使用，但不再阻塞启动。

**验证**：代码核对；真机首次启动弹出相机+录音权限，允许后进入相机页。

---

### 3. 照片进入系统相册（P0-3）

**问题**：原 `CameraRepository.createPhotoFile()` 写 `getExternalFilesDir("Pictures")`，系统相册不可见，卸载即丢失。

**修改**：

- 新增 `data/PhotoStorage.kt`，统一创建、发布、查询、删除、分享：
  - API 29+：只准备 `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` 集合 URI 与 `DISPLAY_NAME`、`MIME_TYPE`、`RELATIVE_PATH=DCIM/MyCamera`、`IS_PENDING=1` 等 `ContentValues`，由 CameraX 负责 `insert` 新行；保存成功后由 CameraX 将 `IS_PENDING` 置 `0`，`PhotoStorage.markSaved()` 再幂等更新一次。
  - API 24–28：有 `WRITE_EXTERNAL_STORAGE` 时写公共 `DCIM/MyCamera`，并用 `MediaScannerConnection.scanFile` 通知相册；无权限时降级到应用私有 `Pictures`。
- 新增 `utils/PhotoNaming.kt`，统一命名：
  - 照片：`yyyy-MM-dd_HH-mm-ss.jpg`
  - 视频：`VID_yyyy-MM-dd_HH-mm-ss.mp4`
- `TackPhotoCallback` 回调参数由文件路径改为 `reference: String`，支持 `content://` 与绝对路径。
- `CameraRepository.takePhoto()`：
  - 通过 `PhotoStorage.createTarget()` 创建输出目标。
  - MediaStore 目标使用 `ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)`；第二个参数必须是**集合 URI**，不能是单张图片 URI。
  - 仅 `onImageSaved` 读取 `outputFileResults.savedUri`，调用 `markSaved` 并回调成功；`onError` 调用 `discard` 后回调失败。
- `PreviewFragment` 的加载、分享、删除全部走 `PhotoStorage`。
- `file_paths.xml` 增加公共相册路径：
  - `<external-path name="my_dcim" path="DCIM/MyCamera/" />`

**验证**：

- 设备端 `PhotoStorageInstrumentedTest` 覆盖“创建 → 写入 → 发布 → 查询最近一张 → 生成分享 URI → 删除 → 确认不存在”，在应用进程/user 10 内通过。
- 真机点击拍照时日志已输出 `content://media/external/images/media/...`，说明 MediaStore 目标创建成功；但摄像头无有效取流，`onImageSaved` 未回调。

---

### 4. 协程与视图生命周期（P0-4）

**问题**：`CameraFragment` 多处使用裸 `CoroutineScope(Dispatchers.Main/IO).launch`，页面销毁后回调仍可能访问 `binding.ivLastPhoto`；`binding!!` 存在 NPE 风险；Handler 消息通道持有 Fragment。

**修改**：

- 删除裸 `CoroutineScope`，统一使用 `viewLifecycleOwner.lifecycleScope`。
- `CameraFragment` 所有异步回调先 `_binding ?: return`。
- 删除自定义 Handler 消息通道；拍照结果直接在主线程回调中处理。
- `updateLastPhotoPreview` 改用 Glide，移除自写照片缩略图解码与 EXIF 处理。
- `updateLastVideoPreview` 的 IO 抽帧放在 `withContext(Dispatchers.IO)`，回主线程后再次判空。
- `onDestroyView` 取消拍照超时、录制计时、红点动画，并调用 `cameraRepository.cleanup()`。

**验证**：构建通过；代码中已无裸 `CoroutineScope`。

---

### 5. 拍照反馈时序与超时（P0-5）

**问题**：原 `takePhoto()` 在发起 `takePicture()` 后立即返回文件，Fragment 随即提示“照片已保存”并播放动画；真正保存是异步的，失败也会提示成功。

**修改**：

- `CameraRepository.takePhoto()` 改为无返回值，结果只通过 `TackPhotoCallback` 返回。
- `onImageSaved` 中先 `markSaved`，再 `onSuccess(reference)`。
- `onError` 中 `discard`，再 `onFailed()`。
- `CameraFragment.capturePhoto()`：
  - 增加 `isCapturing` 防重复点击。
  - 拍照期间禁用快门按钮。
  - 成功回调后才播放快门动画、Toast、更新缩略图。
  - 失败回调恢复按钮并提示失败。
  - 增加 8 秒超时保护：`CAPTURE_TIMEOUT_MS = 8000L`，超时恢复按钮并提示 `photo_capture_timeout`。

**验证**：真机点击快门后，日志显示 `开始拍照` 与 MediaStore URI；8 秒后出现“拍照超时，请重试”，证明超时保护生效。由于设备摄像头无有效取流，未出现 `onImageSaved`。

---

### 6. 录像目录与录制态保护（P0-6）

**问题**：

- `PhotoFileManager.VIDEOS_DIR_PATH = "videos"`，`CameraRepository` 却用字面量 `"Videos"`，目录不一致。
- 录像中允许切摄像头、切拍照/视频模式，可能触发重绑或状态错乱。
- `cleanup()` 中有无用的 `cameraExecutor` 引用。

**修改**：

- `VIDEOS_DIR_PATH` 改为 `"Videos"`。
- `CameraRepository.createVideoFile()` 使用 `PhotoFileManager.VIDEOS_DIR_PATH` 与 `PhotoNaming.videoFileName()`。
- `CameraFragment.switchCamera()`、`switchCaptureMode()` 均先判断 `cameraRepository.isRecording()`，录制中 Toast `recording_busy` 并返回。
- `CameraRepository.cleanup()` 只停止录制并清空引用。

**验证**：构建通过；未在真机完成录像验证（设备摄像头黑帧，且设备已离线）。

---

### 7. 预览页 EXIF、全屏与分享（P1-7 / P1-9）

**问题**：原预览页两次 Bitmap 解码且不处理 EXIF，竖拍照片可能横着；全屏使用废弃 `systemUiVisibility`。

**修改**：

- `PreviewFragment.loadImage()` 改用 `Glide.with(this).load(photoReference).into(ivPreview)`，自动处理 EXIF、采样、`content://`。
- 全屏切换改用：
  - `WindowCompat.getInsetsController(window, window.decorView)`
  - `WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`
  - `hide/show(WindowInsetsCompat.Type.systemBars())`
- `onDestroyView` 恢复系统栏，避免影响相机页。
- 分享统一走 `PhotoStorage.shareUri()`：
  - `content://` 直接使用。
  - 文件路径走 `FileProvider`。
- 删除统一走 `PhotoStorage.delete()`，失败提示 `delete_failed`。
- 进入页面先校验空值与 `PhotoStorage.exists()`，不存在则返回。

**验证**：构建通过；未完成真机预览页点击验证（设备离线）。

---

### 8. 导航参数与废弃 API（P1-8 / P1-9 / P1-10）

**修改**：

- 导航参数由 `photoPath` 改名为 `photoUri`：
  - `nav_graph.xml`
  - `PreviewFragmentArgs.kt`
  - `CameraFragmentDirections.kt`
- `nav_graph.xml` 的 `mainFragment` `tools:layout` 改为 `fragment_camera`。
- `MainActivity` 删除 `onBackPressed()` 重写，改用 `OnBackPressedDispatcher`：
  - 当前在相机页：`finish()`。
  - 其他页面：`popBackStack()`。
- `CameraFragment` 缩略图点击：
  - 照片：`navigate(actionCameraFragmentToPreviewFragment(reference))`。
  - 视频：提示 `video_preview_unavailable`。

**验证**：构建通过；导航参数与手写 Directions/Args 一致。

---

### 9. 依赖与测试（P1-11 / P1-14）

**修改**：

- 删除 `app/build.gradle` 中无效的运行时依赖：
  - `implementation("androidx.navigation:navigation-safe-args-generator:2.7.7")`
  - 项目使用手写 `CameraFragmentDirections` / `PreviewFragmentArgs`，不需要该运行时库。
- 新增单元测试 `app/src/test/java/com/example/mycamera/PhotoNamingTest.kt`：
  - 验证照片命名 `1970-01-01_00-00-00.jpg`。
  - 验证视频命名 `VID_1970-01-01_00-00-00.mp4`。
- 新增设备测试 `app/src/androidTest/java/com/example/mycamera/PhotoStorageInstrumentedTest.kt`：
  - 在应用进程内创建 MediaStore pending 行。
  - 写入字节、发布、查询最近一张、生成分享 URI、删除、确认不存在。
  - 不依赖相机硬件，可在无摄像头/黑帧设备运行。

**验证**：

- `:app:assembleDebug` BUILD SUCCESSFUL。
- `:app:testDebugUnitTest` BUILD SUCCESSFUL。
- `:app:connectedDebugAndroidTest` 在设备在线时 “Starting 2 tests / Finished 2 tests”，全部通过（模板仪器测试 + 照片存储测试）。
- 后续为 `PhotoStorage.latest` 增加 `IS_PENDING = 0` 过滤并重新构建通过；该过滤加入后尚未再次上机复跑仪器测试。

---

## 四、验证记录

| 验证项 | 命令/方式 | 结果 |
|--------|-----------|------|
| Debug 构建 | `.\gradlew.bat :app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| 单元测试 | `.\gradlew.bat :app:testDebugUnitTest` | ✅ BUILD SUCCESSFUL；`PhotoNamingTest` 2 个用例通过 |
| Android Lint | `.\gradlew.bat :app:lintDebug` | ✅ 修复 4 个 lint error 后 BUILD SUCCESSFUL（剩余 warning 主要是依赖版本、未使用权限等） |
| 设备仪器测试 | `.\gradlew.bat :app:connectedDebugAndroidTest` | ✅ 设备在线时 2 个测试通过 |
| 安装启动 | `adb install -r app-debug.apk` + 启动 | ✅ 首页正常，无主题崩溃 |
| 权限流程 | 首次启动 | ✅ 弹出相机+录音权限，允许后进入相机页 |
| 九宫格切换 | 真机点击模式按钮 | ✅ 显示/隐藏正常 |
| CameraX 绑定 | logcat | ✅ 用例 ATTACHED，`CameraDevice.onOpened()` |
| 拍照超时保护 | 真机点击快门 | ✅ 8 秒后提示“拍照超时，请重试” |
| 拍照端到端（车机） | 真机点击快门 | ⚠️ 未完成：摄像头黑帧，`takePictureInternal` 后无回调 |
| 拍照端到端（模拟器） | Pixel_4 AVD / Android 16，点击快门 | ✅ 保存成功，MediaStore `DCIM/MyCamera` 有 201,577 字节照片 |
| 预览页运行时 | 模拟器点击缩略图 | ✅ 进入“照片预览”，Glide 大图正常显示 |
| 录像端到端 | 真机录像 | ⚠️ 未完成：设备摄像头黑帧/离线 |

**设备信息**：车型设备 `E04_E245-A2`，Android 11（API 30），物理分辨率 2560×1600，应用运行在 user 10。设备后来 USB 断开，`adb devices` 无在线设备，因此 UI 冒烟验证与预览页验证未能继续。

---

## 五、真机排查记录

### 1. 首次启动相机绑定失败

日志：

```text
相机启动失败：Attempt to invoke virtual method
'int android.view.Display.getRotation()' on a null object reference
```

原因：`onViewCreated` 中立即启动相机，`PreviewView` 尚未 attach，`display` 为 null，`ImageCapture.Builder().setTargetRotation(previewView.display.rotation)` 触发 NPE，导致 `ImageCapture` 未创建。

修复：

- `CameraRepository.startCamera()` 使用 `previewView.display?.rotation ?: Surface.ROTATION_0`。
- `CameraFragment.onViewCreated()` 改为 `binding.previewView.post { startCamera() }`。

修复后日志显示 CameraX 用例 ATTACHED、`CameraDevice.onOpened()`，绑定成功。

### 2. 预览黑屏、拍照不回调

- 点击快门后日志：
  - `CameraFragment: 开始拍照流程`
  - `CameraRepository: 开始拍照: content://media/external/images/media/...`
- 8 秒后触发超时提示。
- Camera2 日志只到 `ImageCapture: takePictureInternal`，没有 `onImageSaved` / `onError`。
- 预览始终黑屏。

判断：车机摄像头没有有效取流，`ImageCapture` 无法完成，回调不返回；不是应用崩溃。应用侧已加超时保护，但不能把该设备当作拍照成功验证环境。

### 3. 尝试注入测试照片失败

- 通过 `adb shell content insert` 向 MediaStore 插入照片，并 push 到 `/sdcard/DCIM/MyCamera/`。
- 应用查询仍返回 null。
- 原因：设备有多个用户，应用运行在 user 10，shell 插入的是 user 0 的 MediaStore；`content insert --user 10` 未成功。
- 结论：不能靠 shell 注入验证应用内 MediaStore 查询。

### 4. 改用设备端 instrumentation 测试

新增 `PhotoStorageInstrumentedTest`，在应用进程/user 10 内直接验证：

1. `PhotoStorage.createTarget()` 创建 MediaStore pending 行。
2. 向 `content://` 写入字节。
3. `PhotoStorage.markSaved()` 发布。
4. `PhotoStorage.exists()` 为 true。
5. `PhotoStorage.latest()` 返回该行。
6. `PhotoStorage.shareUri()` 返回可用 URI。
7. `PhotoStorage.delete()` 删除成功。
8. 删除后 `exists()` 为 false。

该测试在设备在线时通过，证明 MediaStore 创建、发布、查询、分享、删除链路可用。

---

## 六、遗留问题与风险

| 级别 | 问题 | 影响 | 建议 |
|------|------|------|------|
| 高 | 车机摄像头黑帧，`ImageCapture.takePicture` 无回调 | 无法在该设备完成拍照端到端验收 | 换一台摄像头正常的 Android 设备验证；或检查车机 Camera HAL/取流配置 |
| 中 | 拍照超时后 MediaStore pending 行不会删除 | 长时间使用可能残留不可见空条目 | 为 `CameraRepository` 增加取消/清理接口；超时后删除 pending 行，并防止迟到回调误报成功 |
| 中 | 预览页 UI 未在真机点击验证 | 只能确认编译与主题修复，不能确认 Glide/全屏/分享实际表现 | 设备恢复在线后手工点击缩略图，或补充针对 `PreviewFragment` 的 Espresso 测试 |
| 中 | 录像端到端未验证 | 无法确认车机录像可用性 | 在摄像头正常设备验证开始/停止、计时、缩略图、保存路径 |
| 低 | API 24–28 同一秒内连拍可能同名覆盖 | 文件模式直接 `File(dir, name)`，同秒会覆盖 | 文件模式增加存在性检查与序号后缀；MediaStore 会自动重命名 |
| 低 | `READ_MEDIA_IMAGES` 已声明但当前未使用 | 应用商店权限审核可能被问询 | 相册功能落地前移除，或明确使用场景 |
| 低 | CameraX 仍为 `1.4.0-alpha04` | alpha 版本存在 API/行为变动风险 | 升级到稳定版（如 1.4.x 正式版）并回归 |
| 低 | Compose 依赖、根 `build.gradle` 未使用插件仍在 | 增加构建体积与维护噪音 | 单独做依赖清理，避免和功能修复混在一起 |
| 低 | 部分颜色值、日志仍硬编码 | 主题适配与维护性一般 | 后续统一到 `colors.xml` / `LogUtil` |

---

## 七、复现与验收步骤

### 构建

```powershell
$env:JAVA_HOME = "D:\Tools\Android Studio-2025\IDE\jbr"
cd D:\study\program\GitHub\BaseApp
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
```

### 安装

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

### 设备测试（需设备在线）

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest --console=plain
```

### 手工验收

1. 首次启动，授予相机与录音权限，确认首页正常、无崩溃。
2. 确认预览画面正常（依赖设备摄像头取流）。
3. 拍照，确认快门动画、Toast、缩略图在保存完成后出现。
4. 打开系统相册，确认 `DCIM/MyCamera` 下出现 `yyyy-MM-dd_HH-mm-ss.jpg`。
5. 点击缩略图进入预览页，确认方向正确、分享可用、删除有二次确认。
6. 切到视频模式录像，确认计时、红点、停止按钮、保存 Toast 与视频缩略图。
7. 录像中尝试切摄像头/切拍照模式，确认被 Toast 拦截。

---

## 八、改动文件清单

### 新增

- `app/src/main/java/com/example/mycamera/data/PhotoStorage.kt`
- `app/src/main/java/com/example/mycamera/utils/PhotoNaming.kt`
- `app/src/test/java/com/example/mycamera/PhotoNamingTest.kt`
- `app/src/androidTest/java/com/example/mycamera/PhotoStorageInstrumentedTest.kt`
- `docs/fix_report.md`（本文件）

### 修改

- `MainActivity.kt`
- `callback/TackPhotoCallback.kt`
- `data/CameraRepository.kt`
- `fragment/CameraFragment.kt`
- `fragment/PreviewFragment.kt`
- `manager/PhotoFileManager.kt`
- `presentation/CameraFragmentDirections.kt`
- `presentation/PreviewFragmentArgs.kt`
- `res/layout/fragment_camera.xml`
- `res/drawable/ic_focus.xml`
- `res/navigation/nav_graph.xml`
- `res/values/dimens.xml`
- `res/values/strings.xml`
- `res/values/styles.xml`
- `res/values/themes.xml`
- `res/values-v27/themes.xml`（新增，API 27+ 导航栏图标配置）
- `res/xml/file_paths.xml`
- `app/build.gradle`
- `CLAUDE.md`
- `docs/impl_progress.md`

> 提交状态：以上改动均未提交，当前工作区可直接 review。`docs/backlog.md` 与 3 个新 drawable 为修复前已有的未提交内容，本报告未将其计入本次修复范围。

---

## 九、2026-12-07 追加：点击拍照提示“保存失败”

### 1. 现象

点击快门后，界面没有出现“照片已保存”，而是提示“保存失败”；日志中 `CameraRepository` 进入 `onError`，MediaStore 没有出现可用的新照片。

### 2. 根因

`CameraRepository.takePhoto()` 原先把 `PhotoStorage.createTarget()` 预插入得到的**单张图片 URI**（形如 `content://media/external/images/media/<id>`）传给了 CameraX：

```kotlin
ImageCapture.OutputFileOptions.Builder(
    context.contentResolver,
    target.uri,          // 错误：单张图片 URI
    ContentValues()
)
```

CameraX 1.4.0-alpha04 的这个重载，第二个参数语义是 `saveCollection`，要求传**集合 URI**。其内部 `JpegBytes2Disk.copyFileToMediaStore()` 执行的是：

```java
uri = contentResolver.insert(options.getSaveCollection(), values);
```

把单张图片 URI 当成集合 URI 再 `insert`，MediaProvider 插入失败，CameraX 抛出 `ImageCaptureException`，最终回调 `onError`，Fragment 显示 `photo_save_failed`。

同时，旧的预插入行在失败后可能残留为不可见的 pending 空记录。

### 3. 修复

- `PhotoStorage.createTarget()`：API 29+ 不再预插入 MediaStore 行，只返回集合 URI 所需的 `ContentValues`（`DISPLAY_NAME`、`MIME_TYPE`、`RELATIVE_PATH=DCIM/MyCamera`、`IS_PENDING=1`）。
- `CameraRepository.takePhoto()`：改为向集合 URI 插入，由 CameraX 创建新行：

```kotlin
ImageCapture.OutputFileOptions.Builder(
    context.contentResolver,
    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
    requireNotNull(target.contentValues)
).build()
```

- `onImageSaved`：从 `outputFileResults.savedUri` 读取 CameraX 真正写入的 URI；MediaStore 分支若为 `null` 则清理并回调失败，否则以该 `content://` URI 作为照片引用。
- `PhotoStorage.markSaved(context, target, savedUri)`：接收 CameraX 返回的 URI，API 29+ 再置一次 `IS_PENDING=0`（幂等保护）；API 24–28 公共文件仍走 `MediaScannerConnection.scanFile`。
- `PhotoStorage.discard()`：MediaStore 分支不再依赖预插入 URI，失败时按 `DISPLAY_NAME` + `RELATIVE_PATH LIKE 'DCIM/MyCamera%'` 清理 CameraX 可能已插入的失败行。
- `PhotoStorageInstrumentedTest`：同步改为模拟 CameraX 的行为——向集合 URI 插入 `target.contentValues`，写入字节、发布、查询、分享、删除。

### 4. 照片实际存储位置

| 系统版本 / 条件 | 写入方式 | 实际位置 | 应用内引用 | 系统相册 |
|---|---|---|---|---|
| API 29+ | MediaStore `Images.Media.EXTERNAL_CONTENT_URI`，`RELATIVE_PATH=DCIM/MyCamera` | `/storage/emulated/0/DCIM/MyCamera/yyyy-MM-dd_HH-mm-ss.jpg`（即 `/sdcard/DCIM/MyCamera/...`） | `content://media/external/images/media/<id>` | 可见 |
| API 24–28，有 `WRITE_EXTERNAL_STORAGE` | 直接写公共目录 + `MediaScannerConnection.scanFile` | `/storage/emulated/0/DCIM/MyCamera/yyyy-MM-dd_HH-mm-ss.jpg` | 文件绝对路径 | 可见 |
| API 24–28，无写权限 | 降级写应用私有目录 | `Android/data/com.example.mycamera/files/Pictures/yyyy-MM-dd_HH-mm-ss.jpg` | 文件绝对路径 | 不可见，分享走 FileProvider |

视频仍写入 `Android/data/com.example.mycamera/files/Videos/VID_yyyy-MM-dd_HH-mm-ss.mp4`，暂未进系统相册。

### 5. 后续相册开发如何读取

API 29+ 直接查 MediaStore，不要依赖固定文件路径：

```kotlin
val projection = arrayOf(
    MediaStore.Images.Media._ID,
    MediaStore.Images.Media.DISPLAY_NAME,
    MediaStore.Images.Media.DATE_ADDED
)
val selection =
    "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND " +
        "${MediaStore.Images.Media.IS_PENDING} = 0"
val args = arrayOf("DCIM/MyCamera%")

contentResolver.query(
    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
    projection,
    selection,
    args,
    "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC"
)?.use { cursor ->
    while (cursor.moveToNext()) {
        val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
        val uri = ContentUris.withAppendedId(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id
        )
        // 交给 Glide / 预览页 / 分享
    }
}
```

现有 `PhotoStorage.latest()` 已按同样条件查询最近一张，可直接作为相册列表查询的模板；建议后续在 `PhotoStorage` 增加 `list()`，返回 `List<PhotoItem>`（`uri`、`displayName`、`dateAdded`），相册页只负责 RecyclerView 与点击跳转。API 24–28 的私有降级目录需要同时扫描 `Pictures` 目录，避免漏掉无存储权限时拍的照片。

### 6. 验证结果（2026-12-07）

| 验证项 | 命令 / 方式 | 结果 |
|---|---|---|
| Debug 构建 | `:app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| 单元测试 | `:app:testDebugUnitTest` | ✅ BUILD SUCCESSFUL |
| 仪器测试编译 | `:app:compileDebugAndroidTestKotlin` | ✅ BUILD SUCCESSFUL |
| 仪器测试运行 | `:app:connectedDebugAndroidTest`（Pixel_4 AVD，Android 16 / API 36） | ✅ Starting 2 tests / Finished 2 tests，全部通过 |
| 应用安装启动 | `adb install -r app-debug.apk` + 启动 | ✅ 相机预览正常（模拟器虚拟场景） |
| 拍照端到端 | 点击快门 | ✅ 日志 `照片保存成功: content://media/external/images/media/36`，Toast“照片已保存” |
| MediaStore 记录 | `content query` | ✅ `_display_name=2026-12-07_08-25-00.jpg`，`relative_path=DCIM/MyCamera/`，`is_pending=0`，`_size=201577` |
| 文件落盘 | `adb pull /sdcard/DCIM/MyCamera/2026-12-07_08-25-00.jpg` | ✅ 201,577 字节，图片内容正常 |
| 缩略图 | 拍照后等待 Glide 加载 | ✅ 左下角显示刚拍照片 |
| 预览页 | 点击缩略图 | ✅ 进入“照片预览”，大图正常显示，分享/删除/关闭按钮可见 |

### 7. 本轮改动文件

- `app/src/main/java/com/example/mycamera/data/PhotoStorage.kt`
- `app/src/main/java/com/example/mycamera/data/CameraRepository.kt`
- `app/src/androidTest/java/com/example/mycamera/PhotoStorageInstrumentedTest.kt`
- `docs/fix_report.md`
- `CLAUDE.md`
- `docs/impl_progress.md`

### 8. 遗留风险

- 车机 `E04_E245-A2` 仍离线，且此前存在摄像头黑帧，无法在原始问题设备上复测；本轮验证环境为 Android 16 模拟器，与车机 Android 11 存在版本差异。
- MediaStore 失败清理按 `DISPLAY_NAME` 匹配；同一秒内连续拍照时，MediaStore 可能给后一张自动加后缀，极端失败场景下清理可能匹配不到实际失败行。后续可改为在 `onError` 中按插入时间窗口 + `_size=0` 辅助定位，或升级 CameraX 后使用更明确的错误信息。
- 拍照 8 秒超时路径仍不会主动清理 CameraX 可能已插入的 pending/空行；该问题在 2026-12-03 报告中已记录，尚未处理。

---

## 十、2026-12-07 追加：相机顶部控件避开状态栏

### 1. 现象

相机页左上角闪光灯、右上角切换摄像头图标距离屏幕顶部过近，在状态栏较高的机型上与状态栏图标/区域发生小部分重合。

### 2. 原因

`fragment_camera.xml` 的 `top_controls` 只使用固定 `layout_marginTop=24dp`。这个值恰好接近部分设备的状态栏高度，状态栏更高时按钮就会压到状态栏区域；固定 margin 无法适配不同状态栏高度和刘海屏。

### 3. 修改

- `fragment_camera.xml`：`top_controls` 的基础间距改为 `spacing_small`（8dp），只保留视觉呼吸空间。
- `CameraFragment.kt`：新增 `applyTopControlsInsets()`，通过 `ViewCompat.setOnApplyWindowInsetsListener` 读取 `systemBars + displayCutout` 的顶部 inset，并叠加到 `top_controls` 的 `paddingTop`：
  - 普通状态栏：8dp 基础间距 + 状态栏高度；
  - 刘海/挖孔屏：8dp + 刘海安全区；
  - 状态栏隐藏时：只保留 8dp，不会留下多余空白。
- 使用 `basePaddingTop + safeTop` 的方式，避免 inset 多次回调导致 padding 累加。

### 4. 验证

- `:app:assembleDebug`：BUILD SUCCESSFUL。
- Pixel_4 AVD / Android 16 / 1080×2280 实测：
  - 修改前 `top_controls` 按钮 bounds 顶部为 `66px`，与状态栏底部基本齐平；
  - 修改后按钮 bounds 顶部为 `88px`，状态栏底部约 `66px`，留出约 `22px`（8dp）间隙；
  - 截图确认闪光灯、切换摄像头图标完整位于状态栏下方，预览画面正常。

### 5. 改动文件

- `app/src/main/res/layout/fragment_camera.xml`
- `app/src/main/java/com/example/mycamera/fragment/CameraFragment.kt`
- `docs/fix_report.md`

---

## 十一、2026-12-07 追加：进入相机自动恢复最新照片/视频缩略图

### 1. 现象

安装新版本 App 后进入相机页，左下角缩略图位置是空的；之前的照片和视频没有自动显示，需要重新拍一张才会出现。

### 2. 原因

- `CameraFragment.loadLastImage()` 只在 `onViewCreated()` 调用一次，而且只查照片，不查视频。
- Manifest 虽然声明了 `READ_MEDIA_IMAGES`，但运行时权限列表没有申请它；Android 13+ 重装后，旧照片不再属于当前 App，MediaStore 查询会被过滤为空。
- API 29–32 同样需要 `READ_EXTERNAL_STORAGE` 才能读取重装前的公共照片；原逻辑也没有申请。
- 视频只存在应用私有 `Android/data/com.example.mycamera/files/Videos/`，进入相机页时没有读取；如果卸载重装，该目录会随应用数据一起删除，旧视频本身无法恢复。

### 3. 修改

- `CameraFragment.requiredPermissions` 增加可选媒体读取权限：
  - Android 13+：`READ_MEDIA_IMAGES`
  - Android 12 及以下：`READ_EXTERNAL_STORAGE`
  - 这些权限被拒绝不会阻塞相机启动，只是无法显示旧照片。
- 增加 `mediaPermissionLauncher`：如果相机权限已经存在、但媒体读取权限缺失（覆盖安装/升级的常见情况），单独补申请媒体权限，避免因为“相机已授权”而永远不再触发权限申请。
- 权限回调中，相机权限授予后再次调用 `loadLatestMediaPreview()`，避免首次启动时权限还没授予、查询结果为空。
- `loadLatestMediaPreview()` 改为在 `Dispatchers.IO` 中查询：
  - `PhotoStorage.latestItem(context)`：返回最新照片的 `content://` 或文件路径 + 时间戳；
  - `latestVideo(context)`：扫描 `PhotoFileManager.VIDEOS_DIR_PATH`，取最近一个非空 `mp4/3gp/mkv`；
  - 两者按时间戳比较，显示更新的一条。
- `PhotoStorage.latestItem()` 新增；原 `latest()` 保留并委托给它，现有测试不受影响。
- 视频缩略图仍用 `MediaMetadataRetriever` 抽首帧，照片仍用 Glide。

### 4. 验证

- `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin`：BUILD SUCCESSFUL。
- Pixel_4 AVD / Android 16：
  - 先拍照生成 `content://media/external/images/media/36`；
  - 卸载旧 App、安装新 APK，仅授予相机/录音/媒体读取权限；
  - 启动相机页，日志输出 `最近媒体: content://media/external/images/media/36`，左下角自动显示旧照片缩略图；
  - 撤销媒体读取权限后重启，系统弹出 “Allow 基础相机 to access photos and videos on this device?”；点击 “Allow all” 后日志输出同一 URI，缩略图自动补上；
  - 向应用私有 `Videos` 放入一个有效 MP4 后重启，日志输出视频路径，左下角显示视频首帧缩略图，证明照片/视频按时间取最新的逻辑生效。

### 5. 平台限制

- 用户拒绝媒体读取权限时，重装前的公共照片无法读取，这是 Android 分区存储的限制；此时仍可正常拍照，拍完的新照片会立即显示。
- 视频目前保存在应用私有目录，卸载重装会删除；如果要做到“重装后视频仍在”，需要后续把视频也写入 `MediaStore.Video`。

### 6. 改动文件

- `app/src/main/java/com/example/mycamera/data/PhotoStorage.kt`
- `app/src/main/java/com/example/mycamera/fragment/CameraFragment.kt`
- `docs/fix_report.md`
- `CLAUDE.md`
- `docs/impl_progress.md`

## 十二、2026-12-07 追加：照片预览页顶部工具栏避开状态栏

### 1. 现象

从相机页点击左下角缩略图进入“照片预览”后，左上角返回按钮和“照片预览”标题距离屏幕顶部过近，与状态栏图标区域重合，部分机型上会被状态栏遮挡。

### 2. 原因

`fragment_preview.xml` 使用 `AppBarLayout + MaterialToolbar` 作为顶部栏，但没有处理系统栏 inset。

在 Android 15+（targetSdk 36）强制沉浸式布局下，`CoordinatorLayout` 内容会绘制到状态栏下方；`AppBarLayout` 默认从 `y=0` 开始，`MaterialToolbar` 也因此顶到状态栏区域。相机页此前已通过 `WindowInsets` 给 `top_controls` 加顶部间距，但预览页没有同步处理。

### 3. 修复

在 `PreviewFragment` 中新增 `applyTopBarInsets()`：

- 通过 `ViewCompat.setOnApplyWindowInsetsListener` 监听 `appBarLayout`；
- 读取 `WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()` 的顶部 inset；
- 使用 `basePaddingTop + safeTop` 设置 `AppBarLayout` 的 `paddingTop`；
- 在 `onViewCreated()` 中、加载图片前调用。

这样工具栏整体下移到状态栏下方，而不是只移动标题文字；返回按钮和标题仍保持在同一水平线上。

### 4. 验证

- `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin`：BUILD SUCCESSFUL。
- Pixel_4 AVD / Android 16（1080×2280）：
  - 进入照片预览页，`appBarLayout` bounds 为 `[0,66][1080,220]`，工具栏从状态栏底部（约 `66px`）开始；
  - 返回按钮 bounds 为 `[0,66][154,220]`，标题“照片预览” bounds 为 `[198,103][421,183]`，均完整位于状态栏下方；
  - 截图确认返回按钮、标题与状态栏不再重合。

### 5. 改动文件

- `app/src/main/java/com/example/mycamera/fragment/PreviewFragment.kt`
- `docs/fix_report.md`
- `CLAUDE.md`
