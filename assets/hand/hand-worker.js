// 手势识别 worker（经典 worker，内部用动态 import 加载 ESM 包）。
// 说明：MediaPipe 的 vision_bundle.mjs 在 worker 里会用 importScripts 加载 wasm 胶水，
// 而"模块 worker"禁止 importScripts（实测报 "Module scripts don't support importScripts()"），
// 所以这里用经典 worker + 动态 import：既能按需加载 ESM，又保留了 importScripts 能力。
//
// 2026-12-23：换成官方预训练的手势分类模型 GestureRecognizer（gesture_recognizer.task）。
// 它一条流水线里就把"手掌检测 → 21 关键点 → 手势分类"全做完，直接输出 Open_Palm / Closed_Fist 等类别名，
// 不再需要我们按"伸了几根手指"自己猜张掌/握拳——那套几何规则正是之前时灵时不灵的根因。
// 关键点照旧一起带回来，左右扇动的轨迹判断继续用，不受影响。
let FilesetResolver = null;
let GestureRecognizer = null;
let lm = null;
let busy = false;
let loading = null;

function loadBundle() {
  if (!loading) {
    loading = import('./vision_bundle.mjs').then(function (m) {
      FilesetResolver = m.FilesetResolver;
      GestureRecognizer = m.GestureRecognizer;
      if (!GestureRecognizer) throw new Error('bundle 里没有 GestureRecognizer，需要升级 vision_bundle.mjs');
    });
  }
  return loading;
}

async function createLm(fileset, delegate) {
  return await GestureRecognizer.createFromOptions(fileset, {
    baseOptions: { modelAssetPath: './gesture_recognizer.task', delegate: delegate },
    runningMode: 'VIDEO',
    numHands: 1,
    // 这三项只管"手能不能被锁住"：检测低了容易漏，跟踪低了每帧都重跑手掌检测（慢十倍）。
    // 2026-12-24 实测：用户坐在桌前做动作的 970 帧里，有 53% 的帧根本没检测到手；
    // 而"看到手"的帧里官方置信度中位 0.79，说明不是手太模糊，是检测阈值卡在 0.5 把弱的滤掉了。
    // 检测/存在两项降到 0.35（只影响"要不要认为这是手"），跟踪维持 0.4 不动
    // （跟踪一低，每帧都要重跑手掌检测，耗时翻几倍）。
    minHandDetectionConfidence: 0.35,
    minHandPresenceConfidence: 0.35,
    minTrackingConfidence: 0.4
  });
}

async function init(delegate) {
  try {
    await loadBundle();
    const fileset = await FilesetResolver.forVisionTasks('./wasm');
    const want = delegate || 'CPU';
    try {
      lm = await createLm(fileset, want);
      postMessage({ type: 'ready', delegate: want });
    } catch (e) {
      // GPU 委托在个别老驱动上建不起来 → 回退 CPU，绝不留在"没有模型"的状态
      if (want === 'CPU') throw e;
      lm = await createLm(fileset, 'CPU');
      postMessage({ type: 'ready', delegate: 'CPU', fallback: String((e && e.message) || e).slice(0, 120) });
    }
  } catch (e) {
    postMessage({ type: 'fatal', msg: String((e && e.message) || e).slice(0, 300) });
  }
}

self.onmessage = async function (e) {
  const m = e.data || {};
  if (m.type === 'init') { init(m.delegate); return; }
  if (m.type === 'frame') {
    // 无论能不能跑，都要回一条消息给主线程：以前这里直接 return，
    // 主线程的"忙"标记就一直挂着，表现就是手势用着用着彻底不动了。
    if (!lm || busy) { try { m.bitmap && m.bitmap.close(); } catch (x) {} postMessage({ type: 'skip', id: m.id }); return; }
    busy = true;
    const t0 = performance.now();
    try {
      const out = lm.recognizeForVideo(m.bitmap, m.ts);
      const lms = (out && out.landmarks && out.landmarks.length)
        ? out.landmarks[0].map(function (p) { return { x: p.x, y: p.y, z: p.z }; })
        : null;
      // 官方分类结果：categoryName 是 Open_Palm / Closed_Fist / Pointing_Up / Victory / Thumb_Up…
      // 有手但姿势不在 8 类里时给 'None'，没手时 gestures 为空。
      let gname = null, gscore = null;
      try {
        const gs = (out && out.gestures) || [];
        if (gs.length && gs[0] && gs[0][0]) {
          gname = gs[0][0].categoryName || null;
          if (typeof gs[0][0].score === 'number') gscore = gs[0][0].score;
        }
      } catch (x) {}
      // 左右手 + 置信度：主线程拿它做最后一道"这真的是手"的过滤
      var hs = (out && (out.handedness || out.handednesses)) || [];
      var sc = null;
      if (hs.length && hs[0]) sc = (hs[0][0] && typeof hs[0][0].score === 'number') ? hs[0][0].score : (typeof hs[0].score === 'number' ? hs[0].score : null);
      postMessage({ type: 'result', id: m.id, landmarks: lms, gesture: gname, gestureScore: gscore, score: sc, ms: Math.round(performance.now() - t0) });
    } catch (err) {
      postMessage({ type: 'error', id: m.id, msg: String((err && err.message) || err).slice(0, 200) });
    } finally {
      try { m.bitmap.close(); } catch (x) {}
      busy = false;
    }
  }
};
