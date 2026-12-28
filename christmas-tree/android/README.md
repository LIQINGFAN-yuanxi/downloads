# 圣诞树 · 安卓端（WebView 壳）

同一份页面逻辑，外套一层原生 WebView，全屏横屏运行，前置摄像头做手势识别。

- 包名：`com.xmas.tree`
- targetSdk 34 / minSdk 24
- 无 Gradle 依赖，用 aapt2 + javac + d8 + apksigner 直接打包

---

## 一、目录

```
AndroidManifest.xml                  权限、横屏、摄像头
src/com/xmas/tree/MainActivity.java  WebView 壳：本地 HTTP 服务、摄像头授权、选图、返回键
res/mipmap-*/ic_launcher.png         应用图标
assets/webroot/index.html            页面本体（与网页版同源）
assets/webroot/icon.png              页面内图标
build.ps1 / build_ascii.ps1          命令行打包脚本
```

**手势模型不在仓库里**（约 26 MB）。构建前从仓库根复制：

```powershell
Copy-Item ..\..\assets\hand -Destination assets\webroot\assets\ -Recurse
```

音乐已在 `assets/webroot/assets/audio/`（与网页版共用同一批 CC BY 曲目），
若你的检出里没有，从仓库根 `assets/audio/` 复制过去。

---

## 二、为什么页面不走 `file://`

`file://` 会被浏览器判为非安全上下文，`getUserMedia` 直接拒绝，
MediaPipe 的 Worker / WASM / `.task` 也会加载失败。

所以 App 启动时在 `127.0.0.1` 起一个极简 HTTP 服务（随机端口，只读 `assets/webroot`），
页面走 `http://127.0.0.1:<port>/index.html?mode=popup`。
HTTP 起不来时回落到 `https://appassets.local` + `shouldInterceptRequest`。

---

## 三、构建

需要 Android SDK 的 `aapt2`、`d8`、`apksigner`、`zipalign`，以及 JDK 17。

先自行生成调试签名（仓库不含任何密钥）：

```powershell
keytool -genkeypair -keystore debug.keystore -alias androiddebugkey `
  -storepass android -keypass android -keyalg RSA -keysize 2048 `
  -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
```

然后：

```powershell
.\build.ps1
```

脚本会依次做 compile → link → javac → d8 → zipalign → apksigner，产物在根目录 `圣诞树-手机版_v1.apk`。
`build_ascii.ps1` 是同一流程的纯 ASCII 版（避免中文路径在部分工具链上出问题）。

---

## 四、权限

- `CAMERA`：手势识别
- `INTERNET`：本地 HTTP 服务与页面加载
- 选图走 `ACTION_OPEN_DOCUMENT`，不需要存储权限

页面采集的画面**只在本机推理，不上传**。

---

## 五、已知限制

1. 画布是 16:9 固定 backing（1152×648），锁定横屏，竖屏会严重变形。
2. 手势在低光、手离镜头过近时检出率下降，属正常。
3. 首次启动会申请相机权限，拒绝后手势功能不可用，其余正常。

---

## 六、许可

本端代码为 MIT（见仓库根 `LICENSE`）；音乐 CC BY 4.0、MediaPipe Apache-2.0，
署名与条款见仓库根 `CREDITS.md` 与 `NOTICE`。
