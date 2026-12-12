/**
 * 小一二 · 根据参考立绘手描的 Canvas 形象（不加载任何图片文件）
 * 贴纸结构：一体梨形身、深褐圆耳、点眼、猫嘴、腮红、蝴蝶结
 */
(function (global) {
  const C = {
    stroke: '#5C4033',
    fur: '#FFFDFB',
    ear: '#4A3428',
    blush: '#FFB8C9',
    bow: '#F8A5C2',
    bowCenter: '#E85A7A',
    eye: '#3D2914',
    line: 3.6
  };

  /**
   * 一体梨：上半大头 + 中间收一点 + 下半圆肚子（下半段必须可见，才是「有身体」）
   */
  function pearBody(ctx) {
    ctx.beginPath();
    ctx.moveTo(48, 108);
    ctx.bezierCurveTo(48, 62, 152, 62, 152, 108);
    ctx.bezierCurveTo(152, 132, 128, 148, 100, 150);
    ctx.bezierCurveTo(72, 148, 48, 132, 48, 108);
    ctx.closePath();
    ctx.fillStyle = C.fur;
    ctx.fill();
    ctx.strokeStyle = C.stroke;
    ctx.lineWidth = C.line;
    ctx.lineJoin = 'round';
    ctx.stroke();
  }

  function ears(ctx) {
    [[62, 56], [138, 56]].forEach(function (p) {
      ctx.beginPath();
      ctx.arc(p[0], p[1], 17, 0, Math.PI * 2);
      ctx.fillStyle = C.ear;
      ctx.fill();
      ctx.strokeStyle = C.stroke;
      ctx.lineWidth = C.line - 0.4;
      ctx.stroke();
    });
  }

  /** 领下蝴蝶结（与 hero 领结位置一致；粉色标女生） */
  function bow(ctx) {
    ctx.fillStyle = C.bow;
    ctx.strokeStyle = C.stroke;
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.moveTo(86, 106);
    ctx.quadraticCurveTo(100, 100, 114, 106);
    ctx.lineTo(111, 114);
    ctx.quadraticCurveTo(100, 110, 89, 114);
    ctx.closePath();
    ctx.fill();
    ctx.stroke();
    ctx.beginPath();
    ctx.arc(100, 108, 4.5, 0, Math.PI * 2);
    ctx.fillStyle = C.bowCenter;
    ctx.fill();
    ctx.stroke();
  }

  function blush(ctx, alpha) {
    ctx.fillStyle = C.blush;
    ctx.globalAlpha = alpha == null ? 0.88 : alpha;
    [[72, 100], [128, 100]].forEach(function (p) {
      ctx.beginPath();
      ctx.ellipse(p[0], p[1], 13, 9, 0, 0, Math.PI * 2);
      ctx.fill();
    });
    ctx.globalAlpha = 1;
  }

  function eyesNormal(ctx, blink) {
    if (blink) {
      ctx.strokeStyle = C.stroke;
      ctx.lineWidth = 2.8;
      ctx.lineCap = 'round';
      ctx.beginPath();
      ctx.moveTo(74, 88);
      ctx.lineTo(90, 88);
      ctx.moveTo(110, 88);
      ctx.lineTo(126, 88);
      ctx.stroke();
      return;
    }
    [[82, 88], [118, 88]].forEach(function (p) {
      ctx.beginPath();
      ctx.arc(p[0], p[1], 5.5, 0, Math.PI * 2);
      ctx.fillStyle = C.eye;
      ctx.fill();
    });
  }

  function eyesHappy(ctx) {
    ctx.strokeStyle = C.eye;
    ctx.lineWidth = 3;
    ctx.lineCap = 'round';
    ctx.beginPath();
    ctx.arc(82, 92, 6, Math.PI * 1.15, Math.PI * 1.85);
    ctx.stroke();
    ctx.beginPath();
    ctx.arc(118, 92, 6, Math.PI * 1.15, Math.PI * 1.85);
    ctx.stroke();
  }

  function eyesSleep(ctx) {
    ctx.strokeStyle = C.stroke;
    ctx.lineWidth = 2.8;
    ctx.lineCap = 'round';
    ctx.beginPath();
    ctx.moveTo(74, 88);
    ctx.lineTo(90, 88);
    ctx.moveTo(110, 88);
    ctx.lineTo(126, 88);
    ctx.stroke();
  }

  function mouthNormal(ctx) {
    ctx.strokeStyle = C.stroke;
    ctx.lineWidth = 2.6;
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    ctx.beginPath();
    ctx.moveTo(94, 110);
    ctx.lineTo(98, 114);
    ctx.lineTo(102, 110);
    ctx.stroke();
  }

  function mouthHappy(ctx) {
    ctx.fillStyle = C.bowCenter;
    ctx.strokeStyle = C.stroke;
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.arc(100, 112, 8, 0.2 * Math.PI, 0.8 * Math.PI);
    ctx.closePath();
    ctx.fill();
    ctx.stroke();
  }

  function mouthWilt(ctx) {
    ctx.beginPath();
    ctx.arc(100, 118, 5, 1.15 * Math.PI, 1.85 * Math.PI);
    ctx.stroke();
  }

  function arms(ctx, wave) {
    ctx.fillStyle = C.fur;
    ctx.strokeStyle = C.stroke;
    ctx.lineWidth = C.line - 0.2;
    ctx.beginPath();
    ctx.ellipse(52, 118, 11, 14, 0, 0, Math.PI * 2);
    ctx.fill();
    ctx.stroke();
    ctx.save();
    ctx.translate(148, 118);
    if (wave) ctx.rotate(-0.25 * Math.sin(wave));
    ctx.beginPath();
    ctx.ellipse(0, 0, 11, 14, 0, 0, Math.PI * 2);
    ctx.fill();
    ctx.stroke();
    ctx.restore();
  }

  function feet(ctx) {
    ctx.fillStyle = C.fur;
    ctx.strokeStyle = C.stroke;
    ctx.lineWidth = C.line - 0.2;
    [[84, 148], [116, 148]].forEach(function (p) {
      ctx.beginPath();
      ctx.ellipse(p[0], p[1], 13, 8, 0, 0, Math.PI * 2);
      ctx.fill();
      ctx.stroke();
      ctx.fillStyle = C.ear;
      ctx.beginPath();
      ctx.ellipse(p[0], p[1], 6, 4, 0, 0, Math.PI * 2);
      ctx.fill();
      ctx.fillStyle = C.fur;
    });
  }

  function snot(ctx, t) {
    const s = 1 + 0.08 * Math.sin(t * 4);
    ctx.save();
    ctx.translate(128, 82);
    ctx.scale(s, s);
    ctx.fillStyle = '#D4ECFF';
    ctx.strokeStyle = C.stroke;
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.arc(0, 0, 9, 0, Math.PI * 2);
    ctx.fill();
    ctx.stroke();
    ctx.fillStyle = '#E8F4FF';
    ctx.beginPath();
    ctx.arc(4, 0, 5, 0, Math.PI * 2);
    ctx.fill();
    ctx.restore();
  }

  /**
   * @param {CanvasRenderingContext2D} ctx
   * @param {number} size css pixel size (square)
   * @param {{ mood?: string, blink?: boolean, t?: number, saturate?: number }} opt
   */
  function paint(ctx, size, opt) {
    opt = opt || {};
    const mood = opt.mood || 'normal';
    const blink = !!opt.blink;
    const t = opt.t || 0;
    const sat = opt.saturate == null ? 1 : opt.saturate;

    ctx.save();
    ctx.clearRect(0, 0, size, size);
    ctx.filter = sat < 1 ? 'saturate(' + sat + ')' : 'none';
    const sc = size / 200;
    ctx.scale(sc, sc);

    ctx.fillStyle = 'rgba(92,64,51,0.07)';
    ctx.beginPath();
    ctx.ellipse(100, 172, 50, 14, 0, 0, Math.PI * 2);
    ctx.fill();

    ears(ctx);
    pearBody(ctx);
    bow(ctx);
    blush(ctx, mood === 'wilt' ? 0.55 : 0.88);
    arms(ctx, mood === 'play' ? t * 8 : 0);

    if (mood === 'sleep') eyesSleep(ctx);
    else if (mood === 'happy' || mood === 'play') eyesHappy(ctx);
    else eyesNormal(ctx, blink);

    if (mood === 'happy' || mood === 'play') mouthHappy(ctx);
    else if (mood === 'wilt') mouthWilt(ctx);
    else if (mood === 'sleep') {
      ctx.beginPath();
      ctx.arc(100, 114, 3.5, 0, Math.PI * 2);
      ctx.stroke();
    } else mouthNormal(ctx);

    feet(ctx);
    if (mood === 'sleep') snot(ctx, t);

    if (mood === 'happy' || mood === 'play') {
      ctx.font = '14px sans-serif';
      ctx.fillText('✨', 148, 52);
      ctx.fillText('♥', 40, 56);
    }

    ctx.restore();
  }

  global.YierCanvas = { paint: paint, colors: C };
})(typeof window !== 'undefined' ? window : globalThis);