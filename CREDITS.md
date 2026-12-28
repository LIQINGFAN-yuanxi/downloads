# 素材署名与来源

本仓库里的音乐与手势模型均为第三方材料，各自适用原许可。逐项列明如下。

---

## 一、背景音乐（6 首）

作者均为 **Kevin MacLeod (incompetech.com)**，采用 **Creative Commons Attribution 4.0** 许可。
该许可允许复制、再分发、改编，并允许商业用途，条件是保留可见署名。

| 文件 | 曲目 | 许可 |
|---|---|---|
| `assets/audio/01_piano.mp3` | Deck the Halls A | CC BY 4.0 |
| `assets/audio/02_musicbox.mp3` | Oh, Christmas Tree | CC BY 4.0 |
| `assets/audio/03_jazz.mp3` | Up on a Housetop | CC BY 4.0 |
| `assets/audio/04_waltz.mp3` | Adeste Fideles Waltz | CC BY 4.0 |
| `assets/audio/05_silentnight.mp3` | Silent Night | CC BY 4.0 |
| `assets/audio/06_jingle.mp3` | Jingle Bells | CC BY 4.0 |

按许可要求，完整署名如下（逐曲一段，可整段引用）：

```
Deck the Halls A  Kevin MacLeod (incompetech.com)
Licensed under Creative Commons: By Attribution 4.0
https://creativecommons.org/licenses/by/4.0/

Oh, Christmas Tree  Kevin MacLeod (incompetech.com)
Licensed under Creative Commons: By Attribution 4.0
https://creativecommons.org/licenses/by/4.0/

Up on a Housetop  Kevin MacLeod (incompetech.com)
Licensed under Creative Commons: By Attribution 4.0
https://creativecommons.org/licenses/by/4.0/

Adeste Fideles Waltz  Kevin MacLeod (incompetech.com)
Licensed under Creative Commons: By Attribution 4.0
https://creativecommons.org/licenses/by/4.0/

Silent Night  Kevin MacLeod (incompetech.com)
Licensed under Creative Commons: By Attribution 4.0
https://creativecommons.org/licenses/by/4.0/

Jingle Bells  Kevin MacLeod (incompetech.com)
Licensed under Creative Commons: By Attribution 4.0
https://creativecommons.org/licenses/by/4.0/
```

说明：

- 本仓库内的 mp3 为从 incompetech 官网下载的原始文件，仅转码为 96 kbps 立体声以适配移动端体积，**未做剪辑、变调或其他改编**。
- 若你要在自己的项目里继续使用这些音乐，请保留上述署名，或直接去 https://incompetech.com/music/royalty-free/ 重新下载。

---

## 二、手势识别（MediaPipe Tasks Vision）

- 组件：`@mediapipe/tasks-vision`
- 许可：Apache License 2.0
- 来源：https://github.com/google-ai-edge/mediapipe
- 目录（PWA 版）：`assets/hand/`

完整许可与额外条款见 **NOTICE**。

---

## 三、场景与图标图像

本仓库 `index.html` 内嵌的 5 张位图（画框纹理、雪夜末班车、云隙月光、宇宙星云、Merry Christmas 字标）
均为本项目在 2026-12-28 重新生成的图像，不入库为独立文件，直接以 base64 内嵌在页面中。
原版本页面的内嵌图来源无法核实，已在开源前全部替换。

应用图标（`icon*.png`、`apple-touch-icon.png`、安卓 `res/mipmap-*`）为本项目自制。

---

## 四、页面与壳代码

- Canvas 渲染、手势交互、设置面板、祝福语等页面逻辑：本项目原创，MIT（见 LICENSE）
- 安卓端 `MainActivity.java` 与构建脚本：本项目原创，MIT

架构上参考过开源的 3D 手势圣诞树项目 **Grand Luxury Tree**
（https://github.com/timo8848/gesture-Christmas_tree-3d_with_photo ，MIT，Copyright (c) 2025 Pan Wang），
但本实现为 Canvas 2D 单文件重写，未包含该项目的任何代码或素材，故未在其基础上派生。
若日后引入其代码，须按 MIT 保留其版权与许可声明。

---

## 五、字体

页面只使用系统字体栈（`Microsoft YaHei` / `PingFang SC` / `system-ui` / `sans-serif`），
未内嵌任何字体文件，不涉及字体版权。
