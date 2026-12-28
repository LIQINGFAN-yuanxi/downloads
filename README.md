# 圣诞树 · 手势交互场景（三端开源）

一套用**手势扇动**切换冬日场景的圣诞树交互作品，同一份页面逻辑跑在三个形态上：

- **电脑端**：单个 HTML 文件，双击即开，无依赖
- **安卓端**：Java 壳 + 内嵌 WebView 的 APK 工程
- **网页版（PWA）**：Safari / Chrome「添加到主屏幕」，断网也能跑

手势识别用 MediaPipe Tasks Vision 在本机推理，**不上传画面**。全部素材可自由分发。

线上网页版：https://liqingfan-yuanxi.github.io/downloads/

---

## 一、三端在哪里

```
index.html                  网页版（PWA）主页面，同时是安卓端与电脑端的同源代码
sw.js                       网页版离线缓存（改 index.html 必须同步升 VERSION）
manifest.webmanifest        网页版 PWA 清单
assets/hand/                手势模型（WASM + task），Apache-2.0
assets/audio/               6 首背景音乐，CC BY 4.0
christmas-tree/pc/          电脑端单文件版
christmas-tree/android/     安卓端源码工程
```

---

## 二、电脑端

`christmas-tree/pc/index.html` 是**完全自包含**的单文件页面：Canvas 2D 渲染、手势逻辑、
5 张场景图全部内联，不需要服务器。

```powershell
# 直接双击打开；若要用手势必须走 http(s)，file:// 下浏览器不给摄像头
python -m http.server 18080 --directory christmas-tree/pc
# 然后访问 http://127.0.0.1:18080/
```

音乐在同目录的 `assets/audio/` 下，若只想单文件拷走，音乐会缺失，其余功能不受影响。

---

## 三、安卓端

```
christmas-tree/android/
  AndroidManifest.xml
  src/com/xmas/tree/MainActivity.java     WebView 壳（权限、摄像头、音频、返回键）
  res/                                    图标与主题
  assets/webroot/                         页面本体（index.html + audio 等）
  build.ps1 / build_ascii.ps1             无 Gradle 的命令行打包脚本
```

构建要点（脚本里已实现，无需 Gradle）：

```
aapt2 compile + link  →  javac  →  d8  →  zipalign  →  apksigner
```

签名：仓库**不含密钥**。自己构建时先生成一个调试密钥：

```powershell
keytool -genkeypair -keystore debug.keystore -alias androiddebugkey `
  -storepass android -keypass android -keyalg RSA -keysize 2048 `
  -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
```

手势模型（`assets/webroot/assets/hand/`，约 26 MB）**未入库**，避免仓库膨胀。
从本仓库根目录的 `assets/hand/` 复制过去即可：

```powershell
Copy-Item ..\..\assets\hand -Destination assets\webroot\assets\ -Recurse
```

---

## 四、网页版（PWA）

目录根就是站点根，纯静态、无后端，**必须 https**（否则 Safari 不给摄像头）。

iPhone 安装：Safari 打开链接 → 分享 → 添加到主屏幕 → 从图标启动 →
点一下「轻触进入」（这一步在解锁音频，iOS 硬限制）→ 左下角 🎄 打开设置抽屉。

本地起服务测试：

```powershell
python -m http.server 18081 --bind 0.0.0.0
```

**维护规矩**：每次改 `index.html`，必须把 `sw.js` 里的 `VERSION` 升一位
（`xmas-v4` → `xmas-v5`）。SW 是 cache-first，不升版本老用户永远看旧页面。

---

## 五、功能

- 手势扇动切换场景（MediaPipe 手部关键点，本机推理）
- 6 套冬日场景：雪夜末班车、云隙月光、宇宙星云、雪山湖面等
- 圣诞树绘制、彩灯、顶部星呼吸、飘雪
- 祝福语文字图层 + 自定义照片贴入（本地读取，不上传）
- 设置面板：背景、配色、祝福语、曲目、音量、帧率、摄像头开关
- 背景音乐 6 首可切、可关、可调音量
- 全部状态存 localStorage，关掉再开保持原样

---

## 六、素材与许可

| 内容 | 许可 | 说明 |
|---|---|---|
| 页面逻辑 / 安卓壳 / 脚本 / 图标 | **MIT** | 见 `LICENSE` |
| 6 首背景音乐 | **CC BY 4.0** | Kevin MacLeod (incompetech.com)，逐曲署名见 `CREDITS.md` |
| 手势模型 MediaPipe | **Apache-2.0** | 见 `NOTICE` |
| 5 张内嵌场景图 | 本项目生成 | 开源前已整体替换，原始来源不明版本未入库 |
| 字体 | 系统字体 | 无内嵌字体，无版权风险 |

使用或再分发时，请至少保留 `LICENSE`、`CREDITS.md`、`NOTICE` 三个文件。

---

## 七、已知限制

1. **iOS 摄像头权限**这一层只能在真 iPhone 上验证，本地预检覆盖不到。
2. **PWA 缓存可能被系统清理**，清后需重新联网打开一次。
3. **音乐必须一次用户手势**才能播放（iOS 硬限制），已做成「轻触进入」。
4. 手势模型在 Safari 下的表现**未在真机实测**。
5. 电脑端若用 `file://` 打开，手势不可用（浏览器安全限制），画面与音乐正常。

---

## 八、致谢

- 音乐：**Kevin MacLeod** (incompetech.com)
- 手势推理：**Google MediaPipe**
- 架构参考：**Grand Luxury Tree** by Pan Wang (MIT)

许可与署名细节见 `CREDITS.md`。
