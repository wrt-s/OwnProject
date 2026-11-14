/* Love H5 — shared subpage chrome + auth */
(function (global) {
  const LovePage = {
    currentUser: null,
    _ready: null,

    api: async function (url, opts) {
      const options = Object.assign({ credentials: 'same-origin' }, opts || {});
      const res = await fetch(url, options);
      const data = await res.json().catch(() => ({ code: res.status, message: '请求失败' }));
      if (data.code === 401 && !String(url).includes('/api/auth/')) {
        location.replace('/login');
        throw new Error('unauthorized');
      }
      return data;
    },

    paintAvatar: function (el, url, fallback) {
      if (!el) return;
      while (el.firstChild) el.removeChild(el.firstChild);
      const photo = !!(url && String(url).trim());
      el.classList.toggle('has-photo', photo);
      if (photo) {
        const img = document.createElement('img');
        img.alt = '';
        img.src = url;
        el.appendChild(img);
      } else {
        el.textContent = fallback || '💕';
      }
    },

    toast: function (msg, ms) {
      let el = document.getElementById('toast');
      if (!el) {
        el = document.createElement('div');
        el.id = 'toast';
        el.className = 'toast';
        el.setAttribute('role', 'status');
        document.body.appendChild(el);
      }
      el.textContent = msg;
      el.classList.add('show');
      clearTimeout(el._t);
      el._t = setTimeout(() => el.classList.remove('show'), ms || 2200);
    },

    normalizeUser: function (u) {
      let role = (u.role || 'ORDERER').toUpperCase();
      if (role === 'ADMIN') role = 'CHEF';
      if (role === 'USER') role = 'ORDERER';
      return {
        id: u.id || u.userId,
        nickname: u.nickname || 'Love 用户',
        phone: u.phone || '',
        role,
        roleLabel: u.roleLabel || (role === 'CHEF' ? '做餐方' : '点单方'),
        avatarUrl: u.avatarUrl
      };
    },

    persistUser: function (u) {
      localStorage.setItem('love_user', JSON.stringify(u));
      localStorage.setItem('love_user_id', String(u.id));
    },

    getCurrentUser: function () {
      return this.currentUser;
    },

    getUserId: function () {
      if (this.currentUser && this.currentUser.id != null) return Number(this.currentUser.id);
      const cached = localStorage.getItem('love_user_id');
      return cached ? Number(cached) : null;
    },

    isChef: function () {
      const u = this.currentUser;
      return !!(u && (u.role === 'CHEF' || u.role === 'ADMIN'));
    },

    formatOrderPrice: function (o) {
      if (!o) return '0 爱心币';
      if (o.priceSummary) return o.priceSummary;
      const pt = String(o.priceType || '').trim();
      if (/\d/.test(pt) && (pt.includes('+') || pt.includes('币') || pt.includes('亲') || pt.includes('抱'))) {
        return pt.replace(/\+/g, ' + ');
      }
      const total = o.totalPrice ?? o.totalAmount ?? o.amount ?? 0;
      if (pt === '多币种') return '多币种';
      return total + ' ' + (pt || '爱心币');
    },

    back: function (fallback) {
      // Use window.history so page scripts cannot shadow History API
      // (ai-chat previously used let history = [] for chat messages).
      const fb = fallback || '/';
      try {
        if (window.history.length > 1) {
          window.history.back();
          return;
        }
      } catch (e) {}
      location.href = fb;
    },

    requireAuth: async function () {
      try {
        const r = await this.api('/api/auth/me');
        if (r.code === 200 && r.data) {
          this.currentUser = this.normalizeUser(r.data);
          this.persistUser(this.currentUser);
          document.body.classList.toggle('is-chef', this.isChef());
          try { LovePage.startHeartbeat(); } catch (e) {}
          try { LovePage.bindLocationReport(); LovePage.reportLocation({ force: false }); } catch (e) {}
          return this.currentUser;
        }
      } catch (e) {}
      location.replace('/login');
      return null;
    },

    requireChef: async function () {
      const u = await this.requireAuth();
      if (!u) return null;
      if (!this.isChef()) {
        this.toast('仅做餐方可访问');
        setTimeout(() => { location.replace('/?denied=chef'); }, 600);
        return null;
      }
      return u;
    },

    /** Boot helper: await LovePage.ready({ chefOnly: true }) */
    markOfflineBeacon: function () {
      try {
        if (navigator.sendBeacon) navigator.sendBeacon('/api/online/offline');
        else fetch('/api/online/offline', { method: 'POST', credentials: 'same-origin', keepalive: true }).catch(() => {});
      } catch (e) {}
    },
    bindOfflineBeacon: function () {
      if (window.__loveOfflineBound) return;
      window.__loveOfflineBound = true;
      window.addEventListener('pagehide', () => LovePage.markOfflineBeacon());
    },
    startHeartbeat: function () {
      if (this._hbTimer) clearInterval(this._hbTimer);
      this.bindOfflineBeacon();
      const ping = () => {
        fetch('/api/online/heartbeat', { method: 'POST', credentials: 'same-origin' }).catch(() => {
          fetch('/api/online/record', { method: 'POST', credentials: 'same-origin' }).catch(() => {});
        });
      };
      ping();
      this._hbTimer = setInterval(ping, 30000);
    },
    stopHeartbeat: function () {
      if (this._hbTimer) { clearInterval(this._hbTimer); this._hbTimer = null; }
    },
    /** CHEF：解析同家庭点单方 userId（家庭 partner 优先） */
    resolveOrdererUserId: async function () {
      try {
        const r = await this.api('/api/online/partner');
        const d = r && r.code === 200 ? r.data : null;
        if (d && d.userId) return Number(d.userId);
        const p = d && Array.isArray(d.partners) ? d.partners.find(x => x && x.userId) : null;
        if (p) return Number(p.userId);
      } catch (e) {}
      try {
        const r = await this.api('/api/online/family');
        const list = (r && r.data && r.data.orderers) || [];
        if (list[0] && list[0].userId) return Number(list[0].userId);
      } catch (e) {}
      return null;
    },
  loadPartnerOnline: async function () {
    const nameEl = document.getElementById('partnerOnlineName');
    const metaEl = document.getElementById('partnerOnlineMeta');
    const dotEl = document.getElementById('partnerOnlineDot');
    if (!nameEl) return;
    try {
      const r = await this.api('/api/online/partner');
      const d = (r && r.code === 200 && r.data) ? r.data : null;
      if (!d) {
        nameEl.textContent = '点单方';
        this.paintAvatar(document.getElementById('partnerOnlineAvatar'), '', '🍜');
        if (metaEl) metaEl.textContent = '暂无状态';
        if (dotEl) dotEl.style.background = '#bbb';
        return;
      }
      const online = !!d.online;
      nameEl.textContent = d.nickname || '点单方';
      this.paintAvatar(document.getElementById('partnerOnlineAvatar'), d.avatarUrl, '🍜');
      if (metaEl) metaEl.textContent = online ? '在线' : ('离线 · ' + (d.lastSeenText || d.lastSeen || '暂无记录'));
      if (dotEl) dotEl.style.background = online ? 'var(--ok, #22c55e)' : '#bbb';
    } catch (e) {
      if (metaEl) metaEl.textContent = '状态获取失败';
    }
  },
  ready: function (opts) {
      opts = opts || {};
      document.body.classList.add('love-sub');
      if (this._ready) return this._ready;
      this._ready = (async () => {
        const u = opts.chefOnly ? await this.requireChef() : await this.requireAuth();
        return u;
      })();
      return this._ready;
    },


    /** Geolocation silent report (no background tracking). Prefer native LoveNative bridge in App. */
    _locReporting: false,
    _locLastAt: 0,

    hasNativeGeo: function () {
      try {
        return !!(window.LoveNative && typeof window.LoveNative.getLocation === 'function');
      } catch (e) { return false; }
    },

    /** Resolve {lat,lng,accuracy,status?} via native bridge or browser geolocation. */
    acquireCoords: function (opts) {
      opts = opts || {};
      const force = !!opts.force;
      // Fast UX: ~8–12s, never wait ~28s by default
      const timeout = opts.timeout != null ? opts.timeout : (force ? 10000 : 8000);
      const self = this;
      const onRefine = typeof opts.onRefine === 'function' ? opts.onRefine : null;
      if (self.hasNativeGeo()) {
        return new Promise((resolve) => {
          const id = 'n' + Date.now() + '_' + Math.floor(Math.random() * 1e6);
          if (!window.__loveNativeLocCallbacks) {
            window.__loveNativeLocCallbacks = {};
            window.__loveNativeLocRefineCbs = window.__loveNativeLocRefineCbs || {};
            window.__loveNativeLocResult = function (reqId, jsonStr) {
              try {
                const cb = window.__loveNativeLocCallbacks[reqId];
                delete window.__loveNativeLocCallbacks[reqId];
                if (!cb) return;
                let data = null;
                try { data = typeof jsonStr === 'string' ? JSON.parse(jsonStr) : jsonStr; } catch (e) {}
                cb(data);
              } catch (e) {}
            };
            window.__loveNativeLocRefine = function (reqId, jsonStr) {
              try {
                const cb = window.__loveNativeLocRefineCbs && window.__loveNativeLocRefineCbs[reqId];
                if (!cb) return;
                let data = null;
                try { data = typeof jsonStr === 'string' ? JSON.parse(jsonStr) : jsonStr; } catch (e) {}
                cb(data);
              } catch (e) {}
            };
          }
          const timer = setTimeout(() => {
            if (!window.__loveNativeLocCallbacks[id]) return;
            delete window.__loveNativeLocCallbacks[id];
            try { if (window.__loveNativeLocRefineCbs) delete window.__loveNativeLocRefineCbs[id]; } catch (e) {}
            resolve({ ok: false, reason: 'timeout', source: 'native' });
          }, timeout + 1500);
          window.__loveNativeLocCallbacks[id] = function (data) {
            clearTimeout(timer);
            if (data && data.ok) {
              resolve({
                ok: true,
                lat: Number(data.lat),
                lng: Number(data.lng),
                accuracy: data.accuracy != null ? Number(data.accuracy) : null,
                source: 'native',
                provider: data.provider || null,
                status: data.status || null
              });
            } else {
              resolve({ ok: false, reason: (data && data.reason) || 'error', source: 'native', status: data && data.status });
            }
          };
          if (onRefine) {
            window.__loveNativeLocRefineCbs = window.__loveNativeLocRefineCbs || {};
            window.__loveNativeLocRefineCbs[id] = function (data) {
              try {
                if (!data || !data.ok) return;
                onRefine({
                  ok: true,
                  lat: Number(data.lat),
                  lng: Number(data.lng),
                  accuracy: data.accuracy != null ? Number(data.accuracy) : null,
                  source: 'native',
                  provider: data.provider || null,
                  status: data.status || 'refined'
                });
              } catch (e) {}
            };
            // cleanup refine cb after max refine window
            setTimeout(() => {
              try { if (window.__loveNativeLocRefineCbs) delete window.__loveNativeLocRefineCbs[id]; } catch (e) {}
            }, timeout + 8000);
          }
          try {
            window.LoveNative.getLocation(id, true, timeout);
          } catch (e) {
            clearTimeout(timer);
            delete window.__loveNativeLocCallbacks[id];
            resolve({ ok: false, reason: 'error', source: 'native' });
          }
        });
      }
      // Browser / WebView geolocation fallback
      return new Promise((resolve) => {
        if (!navigator.geolocation) {
          resolve({ ok: false, reason: 'unsupported' });
          return;
        }
        navigator.geolocation.getCurrentPosition(
          (pos) => resolve({
            ok: true,
            lat: pos.coords.latitude,
            lng: pos.coords.longitude,
            accuracy: pos.coords.accuracy,
            source: 'browser'
          }),
          (err) => {
            let reason = 'error';
            const code = err && err.code != null ? Number(err.code) : 0;
            if (code === 1) reason = 'denied';
            else if (code === 2) reason = 'unavailable';
            else if (code === 3) reason = 'timeout';
            const insecure = (location.protocol === 'http:' && location.hostname !== 'localhost' && location.hostname !== '127.0.0.1');
            resolve({ ok: false, reason, code, insecure: !!insecure, message: err && err.message, source: 'browser' });
          },
          { enableHighAccuracy: true, timeout: timeout, maximumAge: force ? 0 : 30000 }
        );
      });
    },

    reportLocation: function (opts) {
      opts = opts || {};
      const self = this;
      const force = !!opts.force;
      const minInterval = opts.minIntervalMs != null ? opts.minIntervalMs : 60000;
      const now = Date.now();
      // Return shape: { ok, reason?, lat?, lng?, accuracy?, changed? }
      if (!force && self._locLastAt && (now - self._locLastAt) < minInterval) {
        return Promise.resolve({ ok: false, reason: 'skipped' });
      }
      if (self._locReporting && !force) return Promise.resolve({ ok: false, reason: 'busy' });
      self._locReporting = true;
      return (async () => {
        try {
          // Skip browser geolocation unsupported check when native bridge exists
          if (!self.hasNativeGeo() && !navigator.geolocation) {
            if (opts.toastOnError) self.toast('当前环境不支持定位');
            return { ok: false, reason: 'unsupported' };
          }
          const timeout = opts.timeoutMs != null ? opts.timeoutMs : (force ? 10000 : 8000);
          const reportOnce = async (coords) => {
            const r = await self.api('/api/family-location/report', {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({
                lat: coords.lat,
                lng: coords.lng,
                accuracy: coords.accuracy,
                status: coords.status || null,
                provider: coords.provider || null
              })
            });
            return r;
          };
          const pos = await self.acquireCoords({
            force: force,
            timeout: timeout,
            onRefine: async (refined) => {
              try {
                const rr = await reportOnce(refined);
                if (rr && rr.code === 200) self._locLastAt = Date.now();
              } catch (e) {}
            }
          });
          if (!pos || !pos.ok) {
            if (opts.toastOnError) {
              const r = pos && pos.reason;
              let msg = '定位失败';
              if (r === 'denied') msg = '定位被拒绝（请开系统位置权限；App 请装含原生定位的新版）';
              else if (r === 'timeout') msg = '定位超时（请到开阔处重试）';
              else if (r === 'unavailable') msg = '定位不可用（请打开手机定位服务）';
              self.toast(msg);
            }
            return Object.assign({ ok: false }, pos || { reason: 'error' });
          }
          const lat = pos.lat;
          const lng = pos.lng;
          const accuracy = pos.accuracy;
          const status = pos.status || null;
          const r = await reportOnce(pos);
          if (r && r.code === 200) {
            self._locLastAt = Date.now();
            const changed = r.changed !== false;
            const locStatus = r.locStatus || status || null;
            // Prefer server-kept coords when coarse was rejected
            const outLat = (r.data && r.data.lat != null) ? Number(r.data.lat) : lat;
            const outLng = (r.data && r.data.lng != null) ? Number(r.data.lng) : lng;
            const outAcc = (r.data && r.data.accuracy != null) ? Number(r.data.accuracy) : accuracy;
            return {
              ok: true,
              lat: outLat,
              lng: outLng,
              accuracy: outAcc,
              changed: !!changed,
              source: pos.source || 'browser',
              status: locStatus,
              provider: pos.provider || null
            };
          }
          if (opts.toastOnError) self.toast((r && r.message) || '位置上报失败');
          return { ok: false, reason: 'http' };
        } catch (e) {
          if (opts.toastOnError) self.toast('位置上报失败');
          return { ok: false, reason: 'error' };
        } finally {
          self._locReporting = false;
        }
      })();
    },

    bindLocationReport: function () {
      if (window.__loveLocBound) return;
      window.__loveLocBound = true;
      const kick = () => {
        try { LovePage.reportLocation({ force: false }); } catch (e) {}
      };
      document.addEventListener('visibilitychange', () => {
        if (document.visibilityState === 'visible') kick();
      });
      window.addEventListener('pageshow', (ev) => { kick(); });
    },
    escapeHtml: function (s) {
      return String(s == null ? '' : s)
        .replace(/&/g, '&amp;').replace(/</g, '&lt;')
        .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
    },

_dialogState: null,

    _ensureDialogDom: function () {
      let mask = document.getElementById('loveDialogMask');
      if (mask) return mask;
      mask = document.createElement('div');
      mask.id = 'loveDialogMask';
      mask.className = 'confirm-mask';
      mask.innerHTML =
        '<div class="confirm-box" id="loveDialogBox" role="dialog" aria-modal="true" aria-labelledby="loveDialogMsg">' +
          '<div class="confirm-msg" id="loveDialogMsg"></div>' +
          '<div class="confirm-sub" id="loveDialogSub"></div>' +
          '<div class="confirm-prompt" id="loveDialogPromptWrap" hidden>' +
            '<input id="loveDialogInput" type="text" autocomplete="off">' +
          '</div>' +
          '<div class="confirm-actions" id="loveDialogActions">' +
            '<button type="button" class="cancel-btn" id="loveDialogCancel">取消</button>' +
            '<button type="button" class="ok-btn" id="loveDialogOk">确定</button>' +
          '</div>' +
        '</div>';
      document.body.appendChild(mask);
      mask.addEventListener('click', function (e) {
        if (e.target === mask) LovePage._finishDialog(false);
      });
      document.getElementById('loveDialogCancel').addEventListener('click', function () {
        LovePage._finishDialog(false);
      });
      document.getElementById('loveDialogOk').addEventListener('click', function () {
        LovePage._acceptDialog();
      });
      document.getElementById('loveDialogInput').addEventListener('keydown', function (e) {
        if (e.key === 'Enter') {
          e.preventDefault();
          LovePage._acceptDialog();
        }
      });
      return mask;
    },

    _acceptDialog: function () {
      const st = this._dialogState;
      if (!st || !st.open) return;
      if (st.type === 'prompt') {
        const el = document.getElementById('loveDialogInput');
        this._finishDialog(el ? el.value : '');
      } else {
        this._finishDialog(true);
      }
    },

    _finishDialog: function (result, flags) {
      flags = flags || {};
      const st = this._dialogState;
      if (!st || !st.open || st.closing) return;
      st.closing = true;
      if (st.type === 'prompt' && result === false) result = null;
      const mask = document.getElementById('loveDialogMask');
      if (mask) mask.classList.remove('show');
      if (st.onKey) window.removeEventListener('keydown', st.onKey);
      if (st.onPop) window.removeEventListener('popstate', st.onPop);
      const resolve = st.resolve;
      const pushed = st.pushed && !flags.fromPop;
      st.open = false;
      st.resolve = null;
      st.pushed = false;
      const done = function () {
        if (typeof resolve === 'function') resolve(result);
      };
      if (pushed) {
        let finished = false;
        const finishOnce = function () {
          if (finished) return;
          finished = true;
          window.removeEventListener('popstate', onPopAfter);
          done();
        };
        const onPopAfter = function () { finishOnce(); };
        window.addEventListener('popstate', onPopAfter);
        try { history.back(); } catch (e) { finishOnce(); return; }
        setTimeout(finishOnce, 280);
      } else {
        done();
      }
    },

    dialog: function (opts) {
      const self = this;
      opts = opts || {};
      if (this._dialogState && this._dialogState.open) {
        this._finishDialog(false, { fromPop: true });
      }
      return new Promise(function (resolve) {
        const mask = self._ensureDialogDom();
        const type = opts.type || 'confirm';
        const msgEl = document.getElementById('loveDialogMsg');
        const subEl = document.getElementById('loveDialogSub');
        const wrap = document.getElementById('loveDialogPromptWrap');
        const input = document.getElementById('loveDialogInput');
        const cancelBtn = document.getElementById('loveDialogCancel');
        const okBtn = document.getElementById('loveDialogOk');
        const actions = document.getElementById('loveDialogActions');
        const box = document.getElementById('loveDialogBox');

        msgEl.textContent = opts.message != null ? String(opts.message) : '';
        const sub = opts.sub != null ? String(opts.sub) : '';
        subEl.textContent = sub;
        subEl.hidden = !sub;

        const isPrompt = type === 'prompt';
        const isAlert = type === 'alert';
        wrap.hidden = !isPrompt;
        if (isPrompt) {
          input.value = opts.defaultValue != null ? String(opts.defaultValue) : '';
          if (opts.placeholder) input.setAttribute('placeholder', opts.placeholder);
          else input.removeAttribute('placeholder');
        }
        cancelBtn.textContent = opts.cancelText || '取消';
        okBtn.textContent = opts.okText || '确定';
        cancelBtn.hidden = !!isAlert;
        actions.classList.toggle('single', !!isAlert);
        okBtn.classList.toggle('danger', !!opts.danger);
        box.setAttribute('aria-labelledby', 'loveDialogMsg');

        const st = {
          open: true,
          closing: false,
          type: type,
          resolve: resolve,
          pushed: false,
          onKey: null,
          onPop: null
        };
        self._dialogState = st;
        st.onKey = function (e) {
          if (e.key === 'Escape') {
            e.preventDefault();
            self._finishDialog(false);
          }
        };
        st.onPop = function () {
          self._finishDialog(false, { fromPop: true });
        };
        window.addEventListener('keydown', st.onKey);
        try {
          history.pushState({ loveDialog: 1 }, '');
          st.pushed = true;
          window.addEventListener('popstate', st.onPop);
        } catch (e) {}
        mask.classList.add('show');
        setTimeout(function () {
          try {
            if (isPrompt) input.focus();
            else okBtn.focus();
          } catch (e) {}
        }, 30);
      });
    },

    alert: function (msg, opts) {
      return this.dialog(Object.assign({ type: 'alert', message: msg, okText: '确定' }, opts || {}));
    },

    confirm: function (msg, opts) {
      return this.dialog(Object.assign({ type: 'confirm', message: msg, okText: '确定', cancelText: '取消' }, opts || {}));
    },

    prompt: function (msg, opts) {
      return this.dialog(Object.assign({ type: 'prompt', message: msg, okText: '确定', cancelText: '取消' }, opts || {}));
    },

    CART_LS_KEY: 'love_cart',

    readCart: function () {
      try {
        const saved = JSON.parse(localStorage.getItem(this.CART_LS_KEY) || '[]');
        return (Array.isArray(saved) ? saved : []).map(function (it) {
          if (!it || typeof it !== 'object') return null;
          const dishId = Number(it.dishId != null ? it.dishId : it.id);
          if (!Number.isFinite(dishId) || dishId <= 0) return null;
          const qty = Math.max(1, Math.min(99, Number(it.quantity != null ? it.quantity : it.qty) || 1));
          const priceNum = Number(it.price);
          const recRaw = it.blindBoxRecordId != null ? Number(it.blindBoxRecordId) : 0;
          const recId = Number.isFinite(recRaw) && recRaw > 0 ? recRaw : null;
          const row = {
            dishId: dishId,
            dishName: String(it.dishName || it.name || ('#' + dishId)),
            price: Number.isFinite(priceNum) ? priceNum : (it.price != null ? it.price : 0),
            priceType: it.priceType || '爱心币',
            quantity: qty,
            remark: it.remark || ''
          };
          if (recId) {
            row.blindBoxRecordId = recId;
            if (it.originalPrice != null) row.originalPrice = Number(it.originalPrice);
            if (it.discountPrice != null) row.discountPrice = Number(it.discountPrice);
            if (it.expiresAt) row.expiresAt = it.expiresAt;
            if (row.discountPrice != null && Number.isFinite(row.discountPrice)) row.price = row.discountPrice;
          }
          return row;
        }).filter(Boolean);
      } catch (e) { return []; }
    },

    writeCart: function (items) {
      const cart = Array.isArray(items) ? items : [];
      try {
        localStorage.setItem(this.CART_LS_KEY, JSON.stringify(cart));
        localStorage.setItem('love_cart_updated_at', String(Date.now()));
      } catch (e) {}
      try {
        fetch('/api/cart/sync', {
          method: 'POST',
          credentials: 'same-origin',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ items: cart })
        }).catch(function () {});
      } catch (e2) {}
      return cart;
    },

    /** Merge regular (non-promo) lines into the cart. Never copy 盲盒 8 折 fields. */
    mergeRegularCartItems: function (existing, added) {
      const cart = (existing || []).slice();
      (added || []).forEach(function (raw) {
        const dishId = Number(raw && (raw.dishId != null ? raw.dishId : raw.id));
        if (!Number.isFinite(dishId) || dishId <= 0) return;
        const qty = Math.max(1, Math.min(99, Number(raw.quantity != null ? raw.quantity : raw.qty) || 1));
        const priceNum = Number(raw.price);
        const row = {
          dishId: dishId,
          dishName: String(raw.dishName || raw.name || ('#' + dishId)),
          price: Number.isFinite(priceNum) ? priceNum : 0,
          priceType: raw.priceType || '爱心币',
          quantity: qty,
          remark: raw.remark || ''
        };
        const exist = cart.find(function (it) { return Number(it.dishId) === dishId && !it.blindBoxRecordId; });
        if (exist) {
          exist.quantity = Math.min(99, (Number(exist.quantity) || 1) + qty);
          exist.dishName = row.dishName;
          exist.price = row.price;
          exist.priceType = row.priceType;
          if (row.remark && !exist.remark) exist.remark = row.remark;
        } else {
          cart.push(row);
        }
      });
      return cart;
    },

    /**
     * 再来一单：服务端按现价校验后写入购物车，不自动提交。
     * @returns {Promise<object>} API result
     */
    reorderOrder: async function (orderId, opts) {
      opts = opts || {};
      const r = await this.api('/api/order/reorder/' + orderId, { method: 'POST' });
      if (!r || r.code !== 200) {
        this.toast((r && r.message) || '再来一单失败');
        return r;
      }
      const added = (r.data && (r.data.added || r.data.items)) || [];
      const skipped = (r.data && r.data.skipped) || [];
      if (added.length) {
        this.writeCart(this.mergeRegularCartItems(this.readCart(), added));
      }
      const addedText = added.map(function (i) {
        return (i.dishName || i.name || '菜品') + ' ×' + (i.quantity || 1);
      }).join('、');
      const skippedText = skipped.map(function (s) {
        return (s.dishName || s.name || '菜品') + '（' + (s.reason || '无法加入') + '）';
      }).join('\n');
      if (!added.length) {
        await this.alert('没有可加入的菜品', { sub: skippedText || '订单里没有可点的菜' });
        return r;
      }
      let sub = addedText + '\n按现价加入，未沿用历史价格和盲盒折扣。';
      if (skippedText) sub += '\n\n以下未能加入：\n' + skippedText;
      const go = await this.confirm('已加入购物车', {
        sub: sub,
        okText: '去购物车',
        cancelText: '先留在这'
      });
      if (go) {
        if (typeof opts.onGoCart === 'function') opts.onGoCart();
        else location.href = '/?openCart=1';
      }
      return r;
    },

    prefersReducedMotion: function () {
      try {
        return !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);
      } catch (e) { return false; }
    },

    burstFx: function (originEl, symbols) {
      if (this.prefersReducedMotion()) return;
      const bits = symbols && symbols.length ? symbols : ['✨', '💕', '✦'];
      const layer = document.createElement('div');
      layer.className = 'fx-burst';
      layer.setAttribute('aria-hidden', 'true');
      let x = window.innerWidth / 2, y = window.innerHeight / 3;
      if (originEl && originEl.getBoundingClientRect) {
        const r = originEl.getBoundingClientRect();
        x = r.left + r.width / 2;
        y = r.top + r.height / 2;
      }
      const n = Math.min(10, bits.length * 4);
      for (let i = 0; i < n; i++) {
        const el = document.createElement('span');
        el.className = 'fx-burst-bit';
        el.textContent = bits[i % bits.length];
        const ang = (-100 + (i - n / 2) * 18) * Math.PI / 180;
        const dist = 56 + Math.random() * 36;
        el.style.left = x + 'px';
        el.style.top = y + 'px';
        el.style.setProperty('--dx', Math.cos(ang) * dist + 'px');
        el.style.setProperty('--dy', Math.sin(ang) * dist + 'px');
        layer.appendChild(el);
      }
      document.body.appendChild(layer);
      setTimeout(function () { if (layer.parentNode) layer.remove(); }, 800);
    },

    orderProgressHtml: function (status) {
      const alias = { confirmed: 'pending', received: 'pending', preparing: 'cooking', delivered: 'ready' };
      const raw = String(status || '').trim().toLowerCase();
      const ns = alias[raw] || raw;
      if (ns === 'cancelled' || ns === 'canceled') {
        return '<div class="order-progress is-cancelled"><span class="op-cancelled">已取消</span></div>';
      }
      const steps = ['待接单', '制作中', '待取餐', '完成'];
      const idxMap = { pending: 0, cooking: 1, ready: 2, completed: 3 };
      const current = Object.prototype.hasOwnProperty.call(idxMap, ns) ? idxMap[ns] : -1;
      const items = steps.map(function (label, i) {
        let cls = '';
        if (current >= 0 && i < current) cls = 'done';
        else if (current >= 0 && i === current) cls = (ns === 'completed' ? 'done current' : 'current');
        return '<li class="' + cls + '"><span class="op-dot"></span><span class="op-lab">' + label + '</span></li>';
      }).join('');
      return '<ol class="order-progress" aria-label="订单进度">' + items + '</ol>';
    },
  };

  global.LovePage = LovePage;
  // aliases used by older page scripts
  global.showNotification = function (msg) { LovePage.toast(msg); };
  global.toast = function (msg, ms) { LovePage.toast(msg, ms); };
  global.loveAlert = function (msg, opts) { return LovePage.alert(msg, opts); };
  global.loveConfirm = function (msg, opts) { return LovePage.confirm(msg, opts); };
  global.lovePrompt = function (msg, opts) { return LovePage.prompt(msg, opts); };
})(window);
