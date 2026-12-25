# 圣诞树 · 网页版（PWA / A 方案）

同一棵树的网页版，目标是让 iPhone 用 Safari 打开、添加到主屏幕、断网也能跑。
代码来自安卓版 `D:\AI-代码-skill-软件\Android\圣诞树手机版\assets\webroot\`，改动只有四处，安卓版一行没动。

---

## 一、这一版改了什么（相对安卓版）

| 改动 | 位置 | 为什么 |
|---|---|---|
| 去掉 `#modeFab,#modeSheet{display:none!important}` | `index.html` 原第 59 行 | 安卓壳用原生菜单，所以把网页自带的设置抽屉藏了；网页版没有原生菜单，必须放出来 |
| 加 manifest / apple-touch-icon / apple-mobile-web-app 系列标签 | `<head>` | 让 Safari 能"添加到主屏幕"、独立全屏运行 |
| 加"轻触进入"遮罩 + 音频解锁 | `</body>` 前 | iOS 没有安卓 `setMediaPlaybackRequiresUserGesture(false)`，音频必须用户手势解锁 |
| 加 `window.__bgmCmd.unlock()` | 音频模块 | 手势那次点击里做一次音量 0 的 play→pause，激活音频元素 |
| 强制 `xmas.mode = 'popup'` | `<head>` 最早一段脚本 | 页面默认 `'widget'`（Windows 桌面挂件形态），手机里会走挂件样式，且背景写到 `xmas.bg.widget` 导致设置回读不到 |
| 升 SW 版本到 `xmas-v2` | `sw.js` | 改了 index.html 必须同步升版本，否则老缓存里的旧页面会被一直返回 |

**设置菜单和照片选择不用重写**——网页里本来就有整套（`#modeSheet` 28 个控件：

---

## 二、部署（任选一条，都是静态托管）

目录里全是静态文件，没有后端。**必须在 https 下**，否则 Safari 不给摄像头。

### 路线 1：GitHub Pages（免费、有 https）

```powershell
cd D:\AI-代码-skill-软件\PWA-圣诞树
git init
git add .
git commit -m "xmas pwa"
git branch -M main
git remote add origin https://github.com/<你的账号>/xmas-pwa.git
git push -u origin main
```

然后在仓库 Settings → Pages → Source 选 `main` / `root`，等一分钟，地址是
`https://<账号>.github.io/xmas-pwa/`

### 路线 2：Cloudflare Pages（拖拽上传，免费）

登录 Cloudflare → Workers & Pages → Create → Pages → Upload assets → 把整个目录拖进去 → 部署。

### 路线 3：本机临时给同一 WiFi 的人看

```powershell
python -m http.server 18081 --bind 0.0.0.0 --directory "D:\AI-代码-skill-软件\PWA-圣诞树"
```
然后对方访问 `http://<你的电脑IP>:18081/`。
**注意：http 下 Safari 不给摄像头**，手势会废，只能看画面。要测手势必须 https。

---

## 三、iPhone 上怎么装

1. **用 Safari 打开链接**（在微信里点无效，Safari 才有"添加到主屏幕"）
2. 等页面加载完（首次约 38 MB，5G 下几十秒）
3. 点底部「分享」→「添加到主屏幕」→ 添加
4. 从桌面图标启动，看到「轻触进入」→ 点一下（这一步在解锁音频，不是装饰）
5. 左下角 🎄 按钮 = 设置抽屉

---

## 四、预检结果（WebKit 内核，相当于 Safari 的引擎）

跑法：Playwright + WebKit，iPhone 13 设备档案，本地 `http://127.0.0.1:18081/`。

| 项目 | 结果 |
|---|---|
| 页面加载 | 1.4 s |
| JS 报错 | **0 个** pageerror / 0 个 console error |
| manifest 合法性 | ✅ name/display=standalone/orientation=landscape/icons=2 |
| Service Worker | ✅ active，scope 正确 |
| 预缓存 | ✅ **20/20 全部成功**，`precacheFailed=[]` |
| **断网重开** | ✅ **页面打开、树在、祝福语在、SW active** |
| 进入遮罩 | ✅ 显示 → 点击 → 消失，`unlocked=true` |
| 设置抽屉 | ✅ 28 个控件，`#modeFab` 可见、点击后 `#modeSheet` visible |
| 照片选择 | ✅ `#photoFile` = `type=file accept=image/* multiple`，点「添加图片」→ input 被点击 |
| 设置项巡检（`__xmasCmd` + `__xmasState`） | ✅ **36/36 全绿**（背景 9 / 配色 7 / 祝福语 5 / 曲目 7 / 音量 5 / 帧率 3），与安卓真机口径一致 |
| 帧率 | WebKit headless **7.9 fps**；Edge/Chromium 同页 **60.2 fps** → 低帧率是 headless 无 GPU 的软件渲染假象，**不代表真机** |
| 摄像头 | headless 无相机，点开关后 `camTip="这个环境不支持摄像头"`，优雅失败、无报错 |
| 手势 worker | `__handWorkerOk=false`、`results=null`（无摄像头不启动推理），**真机有相机时的表现未验证** |

截图在 `预检截图\`：`01_online.png`（在线+抽屉）、`02_offline.png`（断网重开）、`03_after_settings.png`、`webkit_final.png`、`msedge_final.png`。

---

## 五、上线后的维护规矩（很重要）

**每次改 `index.html`，必须同时把 `sw.js` 里的 `VERSION` 改一下**（`xmas-v2` → `xmas-v3`）。

原因：SW 是 cache-first，页面从缓存拿。不升版本号，老用户永远看到旧页面，改什么都"没生效"。改完 sw.js 后，用户下次打开会自动下新版。

---

## 六、已知限制（写清楚，别当成 bug）

1. **iOS 系统权限这一层，本地预检测不了**。PWA 添加到主屏幕后 `getUserMedia` 能不能起来、授权弹窗长什么样，只有真 iPhone 能回答。这是 A 方案的最大不确定项。
2. **缓存可能被系统清**。清了以后白屏，必须重新联网打开一次；此时如果托管地址已经下线，就救不回来。
3. **音乐必须点一下**（iOS 硬限制），已经做成「轻触进入」。
4. **帧率真机未实测**。WebKit headless 的数字没参考价值，必须在真机上确认。
5. **手势 worker 在 WebKit 里是否正常初始化，未验证**（无摄像头环境测不出来）。
6. 首屏 38 MB，其中两个 wasm（8.99 + 8.86 MB）其实只需要一个、音乐 12.9 MB 可精简到 2 首。若要压体积，改 `sw.js` 的 `ASSETS` 清单 + 删文件即可，但页面的 MediaPipe 会自己挑 SIMD/nosimd，删错了会加载失败——**没实测过，别乱删**。

---

## 七、文件清单

```
index.html                774 KB   主页面（含 PWA 补丁）
manifest.webmanifest      492 B    PWA 清单
sw.js                     3.4 KB   离线缓存
icon-192.png / icon-512.png / icon.png / apple-touch-icon.png
assets/hand/              手势模型（wasm 17.9 MB + task 8.0 MB + worker）
assets/audio/             7 首音乐，12.9 MB
预检截图/                  预检证据
---
合计 38.36 MB / 16 个资源文件
```

---

## 八、安卓版没动

安卓版仍在 `D:\AI-代码-skill-软件\Android\圣诞树手机版\`，1.3.4（versionCode 9）。
本目录是**独立副本**，改这边不影响安卓包。

生成日期：2026-12-25
预检环境：Windows / Playwright 1.66.1 / WebKit 2413 / Edge（Chromium）
