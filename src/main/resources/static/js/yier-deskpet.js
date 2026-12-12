/**
 * 小一二 · 桌宠式渲染（Canvas + 位图帧，非 SVG）
 */
(function (global) {
  const MOODS = {
    idle: ['hero.webp', 'hero.png', 'hero.jpg'],
    happy: ['happy.jpg', 'happy.webp', 'play.jpg'],
    play: ['play.jpg', 'play.webp'],
    sleep: ['sleep.webp', 'sleep.png'],
    wilt: ['wilt.webp', 'wilt.png']
  };

  function tryLoad(src) {
    return new Promise(function (resolve) {
      const img = new Image();
      img.onload = function () { resolve(img); };
      img.onerror = function () { resolve(null); };
      img.src = src;
    });
  }

  async function resolveMood(bases, names) {
    for (let i = 0; i < bases.length; i++) {
      for (let j = 0; j < names.length; j++) {
        const img = await tryLoad(bases[i] + names[j]);
        if (img) return img;
      }
    }
    return null;
  }

  function DeskPet(options) {
    this.canvas = options.canvas;
    this.ctx = this.canvas.getContext('2d');
    this.bases = options.bases || ['/img/yier/', 'img/yier/'];
    this.onBubble = options.onBubble || function () {};
    this.mood = 'idle';
    this.frames = {};
    this.t = 0;
    this.bob = 0;
    this.blinkT = 0;
    this.blinking = false;
    this.drag = { active: false, dx: 0, dy: 0 };
    this.moodUntil = 0;
    this.scale = options.scale || 1;
    this._loop = this._loop.bind(this);
  }

  DeskPet.prototype.init = async function () {
    const self = this;
    const keys = Object.keys(MOODS);
    for (let i = 0; i < keys.length; i++) {
      const k = keys[i];
      self.frames[k] = await resolveMood(self.bases, MOODS[k]);
    }
    if (!self.frames.idle) {
      throw new Error('缺少 hero 立绘，请放在 static/img/yier/hero.webp');
    }
    self._fitCanvas();
    window.addEventListener('resize', function () { self._fitCanvas(); });
    requestAnimationFrame(self._loop);
    return self;
  };

  DeskPet.prototype._fitCanvas = function () {
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const rect = this.canvas.getBoundingClientRect();
    const w = rect.width || 200;
    const h = rect.height || 200;
    this.canvas.width = Math.floor(w * dpr);
    this.canvas.height = Math.floor(h * dpr);
    this.ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    this.viewW = w;
    this.viewH = h;
  };

  DeskPet.prototype.setMood = function (mood, ms) {
    if (this.frames[mood] || mood === 'idle') {
      this.mood = mood;
      this.moodUntil = ms ? Date.now() + ms : 0;
    }
  };

  DeskPet.prototype.poke = function (act) {
    const map = {
      feed: { m: 'idle', text: '嗯嗯～好吃呀！', ms: 2200 },
      groom: { m: 'happy', text: '香香的～', ms: 2500 },
      play: { m: 'play', text: '好开心呀～', ms: 2800 },
      sleep: { m: 'sleep', text: '呼噜…', ms: 5000 },
      happy: { m: 'happy', text: '爱你们～', ms: 3000 },
      wilt: { m: 'wilt', text: '陪陪人家嘛…', ms: 4000 }
    };
    const cfg = map[act] || map.happy;
    this.setMood(cfg.m, cfg.ms);
    this.onBubble(cfg.text);
    this.bob = 1;
  };

  DeskPet.prototype._currentFrame = function () {
    const now = Date.now();
    if (this.moodUntil && now > this.moodUntil && this.mood !== 'idle') {
      this.mood = 'idle';
      this.moodUntil = 0;
    }
    const img = this.frames[this.mood] || this.frames.idle;
    return img || this.frames.idle;
  };

  DeskPet.prototype._loop = function (ts) {
    this.t = ts || 0;
    const dt = 0.016;
    this.bob += dt;
    this.blinkT += dt;
    if (this.blinkT > 2.8) {
      this.blinkT = 0;
      this.blinking = true;
      setTimeout(() => { this.blinking = false; }, 100);
    }

    const ctx = this.ctx;
    const w = this.viewW;
    const h = this.viewH;
    ctx.clearRect(0, 0, w, h);

    const img = this._currentFrame();
    if (!img) {
      requestAnimationFrame(this._loop);
      return;
    }

    const mood = this.mood;
    let bounce = Math.sin(this.bob * 2.2) * 4;
    let rot = Math.sin(this.bob * 1.1) * 0.04;
    if (mood === 'sleep') {
      bounce = Math.sin(this.bob * 0.8) * 2;
      rot = -0.08;
    } else if (mood === 'happy' || mood === 'play') {
      bounce = Math.sin(this.bob * 4) * 7;
      rot = Math.sin(this.bob * 2) * 0.06;
    } else if (mood === 'wilt') {
      bounce = Math.sin(this.bob * 0.6) * 1.5;
      rot = 0.02;
    }

    const scale = this.scale * (1 + (mood === 'happy' ? 0.02 * Math.sin(this.bob * 5) : 0));
    const iw = img.width;
    const ih = img.height;
    const max = Math.min(w * 0.92, h * 0.92);
    const ratio = Math.min(max / iw, max / ih);
    const dw = iw * ratio * scale;
    const dh = ih * ratio * scale;
    const cx = w / 2;
    const cy = h * 0.52 + bounce;

    ctx.save();
    ctx.translate(cx, cy);
    ctx.rotate(rot);
    if (mood === 'wilt') ctx.filter = 'saturate(0.82)';
    ctx.drawImage(img, -dw / 2, -dh / 2, dw, dh);
    ctx.filter = 'none';

    if (this.blinking && mood !== 'sleep') {
      ctx.fillStyle = 'rgba(255,253,251,0.92)';
      ctx.beginPath();
      ctx.ellipse(-dw * 0.14, -dh * 0.08, dw * 0.11, dh * 0.04, 0, 0, Math.PI * 2);
      ctx.ellipse(dw * 0.14, -dh * 0.08, dw * 0.11, dh * 0.04, 0, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.restore();

    requestAnimationFrame(this._loop);
  };

  DeskPet.prototype.bindDrag = function (handle) {
    const self = this;
    const el = handle || this.canvas.parentElement;
    if (!el) return;
    el.style.touchAction = 'none';
    function pt(e) {
      if (e.touches && e.touches[0]) return { x: e.touches[0].clientX, y: e.touches[0].clientY };
      return { x: e.clientX, y: e.clientY };
    }
    function start(e) {
      if (e.target.closest && e.target.closest('button')) return;
      const p = pt(e);
      const r = el.getBoundingClientRect();
      self.drag.active = true;
      self.drag.dx = p.x - r.left;
      self.drag.dy = p.y - r.top;
      e.preventDefault();
    }
    function move(e) {
      if (!self.drag.active) return;
      const p = pt(e);
      el.style.left = (p.x - self.drag.dx) + 'px';
      el.style.top = (p.y - self.drag.dy) + 'px';
      el.style.right = 'auto';
      el.style.bottom = 'auto';
      e.preventDefault();
    }
    function end() { self.drag.active = false; }
    el.addEventListener('mousedown', start);
    el.addEventListener('touchstart', start, { passive: false });
    window.addEventListener('mousemove', move);
    window.addEventListener('touchmove', move, { passive: false });
    window.addEventListener('mouseup', end);
    window.addEventListener('touchend', end);
  };

  global.YierDeskPet = {
    DeskPet: DeskPet,
    MOODS: MOODS
  };
})(typeof window !== 'undefined' ? window : globalThis);