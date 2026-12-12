(function () {
  const canvas = document.getElementById('petCanvas');
  if (!canvas || !window.YierCanvas) return;
  const ctx = canvas.getContext('2d');
  const bubble = document.getElementById('bubble');
  let mood = 'normal';
  let blink = false;
  let t0 = performance.now();
  let bounce = 0;
  const TEXT = {
    normal: '今天也要乖乖的～',
    happy: '好开心呀！',
    play: '再玩一下嘛～',
    sleep: '呼噜…',
    wilt: '有点想你们…'
  };

  function draw() {
    const t = (performance.now() - t0) / 1000;
    const r = canvas.getBoundingClientRect();
    const w = r.width;
    const h = r.height;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    if (canvas.width !== Math.floor(w * dpr)) {
      canvas.width = Math.floor(w * dpr);
      canvas.height = Math.floor(h * dpr);
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, h);
    const bob = mood === 'sleep' ? Math.sin(t * 0.9) * 3 : Math.sin(t * 2.2) * (mood === 'happy' || mood === 'play' ? 6 : 4);
    const size = Math.min(w, h) * 0.9;
    const cx = w / 2;
    const cy = h * 0.52 + bob + bounce;
    ctx.save();
    ctx.translate(cx, cy);
    ctx.rotate(mood === 'sleep' ? -0.07 : Math.sin(t * 1.1) * 0.035);
    ctx.translate(-size / 2, -size / 2);
    YierCanvas.paint(ctx, size, {
      mood: mood === 'normal' && bounce > 0.5 ? 'happy' : mood,
      blink: blink,
      t: t,
      saturate: mood === 'wilt' ? 0.82 : 1
    });
    ctx.restore();
    bounce *= 0.92;
    requestAnimationFrame(draw);
  }

  function setMood(m) {
    mood = m;
    bubble.textContent = TEXT[m] || '';
    if (m === 'happy' || m === 'play') bounce = 8;
  }

  setInterval(function () {
    blink = true;
    setTimeout(function () { blink = false; }, 100);
  }, 2800);

  document.querySelectorAll('[data-m]').forEach(function (b) {
    b.addEventListener('click', function () { setMood(b.getAttribute('data-m')); });
  });
  const feed = document.getElementById('btnFeed');
  if (feed) feed.addEventListener('click', function () {
    bounce = 12;
    bubble.textContent = '嗯嗯～好吃！';
  });
  canvas.addEventListener('click', function () { setMood('happy'); });
  window.addEventListener('resize', function () {});
  requestAnimationFrame(draw);
})();