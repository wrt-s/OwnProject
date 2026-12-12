/** 小一二 · 纯 SVG 形象（无位图）。export 给动效页用。 */
(function (root, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else root.YierSvg = api;
})(typeof globalThis !== 'undefined' ? globalThis : this, function () {
  const STROKE = '#5C4033';
  const FUR = '#FFFDFB';
  const EAR = '#4A3428';
  const BLUSH = '#FFB8C9';
  const BOW = '#F8A5C2';
  const BOW_C = '#E85A7A';

  function el(tag, attrs, children) {
    let s = '<' + tag;
    if (attrs) {
      Object.keys(attrs).forEach(function (k) {
        const v = attrs[k];
        if (v != null && v !== '') s += ' ' + k + '="' + String(v).replace(/"/g, '&quot;') + '"';
      });
    }
    s += '>';
    if (children) s += children;
    s += '</' + tag + '>';
    return s;
  }

  /** @param {'normal'|'happy'|'sleep'|'wilt'|'play'} mood */
  function draw(mood) {
    mood = mood || 'normal';
    const asleep = mood === 'sleep';
    const happy = mood === 'happy' || mood === 'play';
    const wilt = mood === 'wilt';

    let eyeL, eyeR, mouth, snotOp = '0', sparkleOp = '0', bodyFill = FUR;
    if (asleep) {
      eyeL = el('path', { d: 'M74 96 H90', stroke: STROKE, 'stroke-width': '2.8', 'stroke-linecap': 'round', fill: 'none' });
      eyeR = el('path', { d: 'M110 96 H126', stroke: STROKE, 'stroke-width': '2.8', 'stroke-linecap': 'round', fill: 'none' });
      mouth = el('path', { d: 'M96 118 Q100 121 104 118', stroke: STROKE, 'stroke-width': '2.4', fill: 'none', 'stroke-linecap': 'round' });
      snotOp = '1';
    } else if (happy) {
      eyeL = el('path', { d: 'M76 96 Q82 90 88 96', stroke: '#3D2914', 'stroke-width': '3', fill: 'none', 'stroke-linecap': 'round' });
      eyeR = el('path', { d: 'M112 96 Q118 90 124 96', stroke: '#3D2914', 'stroke-width': '3', fill: 'none', 'stroke-linecap': 'round' });
      mouth = el('path', {
        d: 'M88 112 Q100 124 112 112 Q100 118 88 112',
        fill: '#E85A7A',
        stroke: STROKE,
        'stroke-width': '2',
        'stroke-linejoin': 'round'
      });
      sparkleOp = '1';
    } else if (wilt) {
      eyeL = el('circle', { cx: '82', cy: '98', r: '4.5', fill: '#3D2914' });
      eyeR = el('circle', { cx: '118', cy: '98', r: '4.5', fill: '#3D2914' });
      mouth = el('path', { d: 'M92 122 Q100 118 108 122', stroke: STROKE, 'stroke-width': '2.6', fill: 'none', 'stroke-linecap': 'round' });
      bodyFill = '#F5F0EA';
    } else {
      eyeL = el('circle', { cx: '82', cy: '96', r: '5.5', fill: '#3D2914' });
      eyeR = el('circle', { cx: '118', cy: '96', r: '5.5', fill: '#3D2914' });
      mouth = el('path', {
        d: 'M90 118 Q94 124 98 118 Q102 124 106 118',
        fill: 'none',
        stroke: STROKE,
        'stroke-width': '2.8',
        'stroke-linecap': 'round',
        'stroke-linejoin': 'round'
      });
    }

    const lids = asleep ? '' : (
      el('rect', { class: 'yier-eyelid', x: '73', y: '89', width: '18', height: '13', rx: '6', fill: FUR, style: 'transform-origin:82px 96px' }) +
      el('rect', { class: 'yier-eyelid', x: '109', y: '89', width: '18', height: '13', rx: '6', fill: FUR, style: 'transform-origin:118px 96px' })
    );

    const playArm = mood === 'play'
      ? el('ellipse', { cx: '152', cy: '108', rx: '11', ry: '13', fill: FUR, stroke: STROKE, 'stroke-width': '3', class: 'yier-arm-wave' })
      : el('ellipse', { cx: '148', cy: '118', rx: '11', ry: '14', fill: FUR, stroke: STROKE, 'stroke-width': '3' });

    return (
      '<svg class="yier-svg" viewBox="0 0 200 200" width="200" height="200" xmlns="http://www.w3.org/2000/svg">' +
      el('ellipse', { cx: '100', cy: '172', rx: '50', ry: '14', fill: 'rgba(92,64,51,.08)' }) +
      el('g', { class: 'yier-body' },
        el('path', {
          d: 'M48 108 C48 62 152 62 152 108 C152 132 128 148 100 150 C72 148 48 132 48 108 Z',
          fill: bodyFill,
          stroke: STROKE,
          'stroke-width': '4',
          'stroke-linejoin': 'round'
        }) +
        el('circle', { cx: '62', cy: '56', r: '17', fill: EAR, stroke: STROKE, 'stroke-width': '3' }) +
        el('circle', { cx: '138', cy: '56', r: '17', fill: EAR, stroke: STROKE, 'stroke-width': '3' }) +
        el('path', { d: 'M86 44 Q100 34 114 44 L110 54 Q100 49 90 54 Z', fill: BOW, stroke: STROKE, 'stroke-width': '2' }) +
        el('circle', { cx: '100', cy: '46', r: '5', fill: BOW_C, stroke: STROKE, 'stroke-width': '2' }) +
        el('ellipse', { cx: '72', cy: '108', rx: '13', ry: '9', fill: BLUSH, opacity: wilt ? '0.55' : '0.9' }) +
        el('ellipse', { cx: '128', cy: '108', rx: '13', ry: '9', fill: BLUSH, opacity: wilt ? '0.55' : '0.9' }) +
        el('g', { class: 'yier-eyes' }, eyeL + eyeR + lids) +
        el('g', { class: 'yier-mouth' }, mouth) +
        el('ellipse', { cx: '52', cy: '118', rx: '11', ry: '14', fill: bodyFill, stroke: STROKE, 'stroke-width': '3' }) +
        playArm +
        el('ellipse', { cx: '84', cy: '148', rx: '13', ry: '8', fill: bodyFill, stroke: STROKE, 'stroke-width': '3' }) +
        el('ellipse', { cx: '116', cy: '148', rx: '13', ry: '8', fill: bodyFill, stroke: STROKE, 'stroke-width': '3' }) +
        el('ellipse', { cx: '84', cy: '148', rx: '6', ry: '4', fill: EAR, opacity: '0.85' }) +
        el('ellipse', { cx: '116', cy: '148', rx: '6', ry: '4', fill: EAR, opacity: '0.85' })
      ) +
      el('g', { class: 'yier-snot', opacity: snotOp },
        el('circle', { cx: '128', cy: '86', r: '10', fill: '#D4ECFF', stroke: STROKE, 'stroke-width': '2' }) +
        el('circle', { cx: '132', cy: '86', r: '6', fill: '#E8F4FF' })
      ) +
      el('g', { class: 'yier-sparkle', opacity: sparkleOp },
        '<text x="152" y="52" font-size="16">✨</text><text x="36" y="56" font-size="12">♥</text>'
      ) +
      '</svg>'
    );
  }

  return { draw: draw, STROKE: STROKE };
});