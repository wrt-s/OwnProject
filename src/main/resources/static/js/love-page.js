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
          try { LovePage.checkFedInbox(); } catch (e) {}
          return this.currentUser;
        }
      } catch (e) {}
      location.replace('/login');
      return null;
    },

    requireChef: async function (opts) {
      opts = opts || {};
      const u = await this.requireAuth();
      if (!u) return null;
      if (!this.isChef()) {
        const msg = opts.message || '仅做餐方可访问';
        const denied = opts.denied || 'chef';
        this.toast(msg);
        setTimeout(() => { location.replace('/?denied=' + encodeURIComponent(denied)); }, 600);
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
      if (this._playInviteTimer) clearInterval(this._playInviteTimer);
      this._playInviteTimer = setInterval(function () {
        try { LovePage.checkPlayInvites({ fromPoll: true }); } catch (e) {}
      }, 20000);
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
        const u = opts.chefOnly ? await this.requireChef(opts) : await this.requireAuth();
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
    enhanceSelects: function (root) {
      const scope = (root && root.querySelectorAll) ? root : document;
      const self = this;
      scope.querySelectorAll('select').forEach(function (sel) { self.enhanceSelect(sel); });
    },

    enhanceSelect: function (select) {
      if (!select || select.dataset.lpEnhanced === '1') return;
      if (select.multiple || Number(select.getAttribute('size') || 0) > 1) return;
      select.dataset.lpEnhanced = '1';

      const wrap = document.createElement('div');
      wrap.className = 'lp-select';
      if (select.parentNode) {
        select.parentNode.insertBefore(wrap, select);
      }
      wrap.appendChild(select);
      select.classList.add('lp-select-native');
      select.tabIndex = -1;
      select.setAttribute('aria-hidden', 'true');

      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'lp-select-trigger';
      const labelEl = document.createElement('span');
      labelEl.className = 'lp-select-label';
      const caret = document.createElement('span');
      caret.className = 'lp-select-caret';
      caret.setAttribute('aria-hidden', 'true');
      btn.appendChild(labelEl);
      btn.appendChild(caret);
      wrap.appendChild(btn);

      const titleOf = function () {
        const aria = (select.getAttribute('aria-label') || '').trim();
        if (aria) return aria;
        if (select.id) {
          const lab = document.querySelector('label[for="' + select.id + '"]');
          if (lab && lab.textContent) return lab.textContent.trim();
        }
        const field = select.closest('.lp-field');
        const fieldLab = field && field.querySelector('label');
        if (fieldLab && fieldLab.textContent) return fieldLab.textContent.trim();
        return '请选择';
      };

      const sync = function () {
        const opt = select.options[select.selectedIndex];
        labelEl.textContent = opt ? String(opt.textContent || opt.value || '请选择') : '请选择';
        btn.disabled = !!select.disabled;
        wrap.classList.toggle('is-disabled', !!select.disabled);
        btn.setAttribute('aria-label', titleOf());
        btn.setAttribute('aria-haspopup', 'listbox');
        btn.setAttribute('aria-expanded', wrap.classList.contains('is-open') ? 'true' : 'false');
      };
      sync();
      wrap._lpSync = sync;

      try {
        const desc = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value');
        if (desc && desc.get && desc.set) {
          Object.defineProperty(select, 'value', {
            get: function () { return desc.get.call(this); },
            set: function (v) { desc.set.call(this, v); sync(); },
            configurable: true
          });
        }
      } catch (e) {}

      select.addEventListener('change', sync);
      const mo = new MutationObserver(sync);
      mo.observe(select, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['disabled', 'value']
      });

      const self = this;
      btn.addEventListener('click', function (e) {
        e.preventDefault();
        e.stopPropagation();
        if (select.disabled) return;
        self.openSelectSheet(select, btn, wrap, titleOf());
      });
    },

    closeSelectSheet: function () {
      const mask = document.getElementById('lpSelectMask');
      if (!mask) return;
      const wrap = mask._lpWrap;
      if (wrap) {
        wrap.classList.remove('is-open');
        const btn = wrap.querySelector('.lp-select-trigger');
        if (btn) btn.setAttribute('aria-expanded', 'false');
      }
      if (mask._lpKey) {
        document.removeEventListener('keydown', mask._lpKey);
      }
      if (mask.parentNode) mask.parentNode.removeChild(mask);
    },

    openSelectSheet: function (select, btn, wrap, title) {
      this.closeSelectSheet();
      wrap.classList.add('is-open');
      if (btn) btn.setAttribute('aria-expanded', 'true');
      if (typeof wrap._lpSync === 'function') wrap._lpSync();

      const mask = document.createElement('div');
      mask.id = 'lpSelectMask';
      mask.className = 'lp-select-mask';
      mask._lpWrap = wrap;

      const sheet = document.createElement('div');
      sheet.className = 'lp-select-sheet';
      sheet.setAttribute('role', 'dialog');
      sheet.setAttribute('aria-modal', 'true');

      const handle = document.createElement('div');
      handle.className = 'handle';
      handle.setAttribute('aria-hidden', 'true');
      sheet.appendChild(handle);

      const hd = document.createElement('div');
      hd.className = 'hd';
      const hdTitle = document.createElement('span');
      hdTitle.textContent = title || '请选择';
      const closeBtn = document.createElement('button');
      closeBtn.type = 'button';
      closeBtn.className = 'x';
      closeBtn.setAttribute('aria-label', '关闭');
      closeBtn.textContent = '×';
      hd.appendChild(hdTitle);
      hd.appendChild(closeBtn);
      sheet.appendChild(hd);

      const list = document.createElement('div');
      list.className = 'lp-select-options';
      list.setAttribute('role', 'listbox');
      const opts = Array.from(select.options || []);
      opts.forEach(function (opt, idx) {
        const item = document.createElement('button');
        item.type = 'button';
        item.className = 'lp-select-option' + (opt.selected ? ' is-selected' : '') + (opt.disabled ? ' is-disabled' : '');
        item.setAttribute('role', 'option');
        item.setAttribute('aria-selected', opt.selected ? 'true' : 'false');
        const text = document.createElement('span');
        text.textContent = String(opt.textContent || opt.value || '');
        const check = document.createElement('span');
        check.className = 'lp-select-check';
        check.setAttribute('aria-hidden', 'true');
        check.textContent = opt.selected ? '✓' : '';
        item.appendChild(text);
        item.appendChild(check);
        if (opt.disabled) item.disabled = true;
        item.addEventListener('click', function () {
          if (opt.disabled) return;
          const value = opt.value;
          if (select.value !== value) {
            select.value = value;
            select.dispatchEvent(new Event('change', { bubbles: true }));
          } else if (typeof wrap._lpSync === 'function') {
            wrap._lpSync();
          }
          LovePage.closeSelectSheet();
        });
        list.appendChild(item);
        item._lpIndex = idx;
      });
      sheet.appendChild(list);

      const cancel = document.createElement('button');
      cancel.type = 'button';
      cancel.className = 'lp-select-cancel';
      cancel.textContent = '取消';
      sheet.appendChild(cancel);

      mask.appendChild(sheet);
      document.body.appendChild(mask);

      const selected = list.querySelector('.is-selected');
      if (selected && selected.scrollIntoView) {
        try { selected.scrollIntoView({ block: 'nearest' }); } catch (e) {}
      }

      const onKey = function (ev) {
        if (ev.key === 'Escape') {
          ev.preventDefault();
          LovePage.closeSelectSheet();
        }
      };
      mask._lpKey = onKey;
      document.addEventListener('keydown', onKey);
      mask.addEventListener('click', function (ev) {
        if (ev.target === mask) LovePage.closeSelectSheet();
      });
      closeBtn.addEventListener('click', function () { LovePage.closeSelectSheet(); });
      cancel.addEventListener('click', function () { LovePage.closeSelectSheet(); });
    },

    /** 打开 App 时检查是否被对方喂了一口，同一条记录只弹一次。 */
    _fedInboxBusy: false,
    _fedInboxRecord: null,
    checkFedInbox: function () {
      const self = this;
      if (self._fedInboxBusy) return Promise.resolve(null);
      self._fedInboxBusy = true;
      return (async function () {
        try {
          const r = await self.api('/api/feeding-game/unread');
          const d = (r && r.code === 200 && r.data) ? r.data : null;
          const rec = d && (d.record || (Array.isArray(d.items) && d.items[0]));
          if (!rec || !rec.id) {
            self._fedInboxBusy = false;
            try { self.checkPlayInvites(); } catch (e) {}
            return null;
          }
          self.ensureFedInboxUi();
          try {
            await self.api('/api/feeding-game/ack', {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ id: rec.id })
            });
          } catch (e) {}
          self.showFedInbox(rec);
          return rec;
        } catch (e) {
          self._fedInboxBusy = false;
          return null;
        }
      })();
    },
    ensureFedInboxUi: function () {
      if (document.getElementById('fedInboxStyle')) return;
      const css = document.createElement('style');
      css.id = 'fedInboxStyle';
      css.textContent = [
        '#fedInboxMask{z-index:80}',
        '.fed-inbox-stage{position:relative;height:168px;margin:4px 0 8px;border-radius:18px;overflow:hidden;',
        'background:linear-gradient(180deg,#FFF7F9,#FCE8EE 62%,#F7F4F5);border:1px solid var(--rose-line,#F3D5DC)}',
        '.fed-mouth{position:absolute;left:50%;bottom:14px;transform:translateX(-50%);font-size:64px;line-height:1;z-index:2;',
        'filter:drop-shadow(0 4px 6px rgba(180,40,70,.12))}',
        '.fed-mouth.open{transform:translateX(-50%) scale(1.18)}',
        '.fed-mouth.yum{animation:fedYum .45s ease}',
        '.fed-food{position:absolute;left:50%;top:10px;transform:translateX(-50%);font-size:36px;z-index:3;line-height:1}',
        '.fed-inbox-stage.play .fed-food{animation:fedFly .75s cubic-bezier(.2,.75,.25,1) forwards}',
        '.fed-crumb{position:absolute;left:50%;top:58%;font-size:12px;z-index:4;pointer-events:none;opacity:0}',
        '.fed-inbox-stage.play .fed-crumb{animation:fedCrumb .7s ease-out forwards}',
        '.fed-inbox-title{font-size:18px;font-weight:800;margin:8px 0 4px}',
        '.fed-inbox-msg{color:var(--muted,#6b6466);font-size:13px;line-height:1.5;margin-bottom:14px;white-space:pre-line}',
        '@keyframes fedFly{0%{transform:translate(-50%,0) rotate(-18deg) scale(1);opacity:1}',
        '62%{transform:translate(-50%,78px) rotate(12deg) scale(.7);opacity:1}',
        '100%{transform:translate(-50%,102px) rotate(0) scale(.2);opacity:0}}',
        '@keyframes fedYum{0%{transform:translateX(-50%) scale(1)}40%{transform:translateX(-50%) scale(1.26) rotate(-7deg)}100%{transform:translateX(-50%) scale(1)}}',
        '@keyframes fedCrumb{0%{opacity:1;transform:translate(0,0) rotate(0)}100%{opacity:0;transform:translate(var(--cx),var(--cy)) rotate(var(--cr))}}',
        '@media (prefers-reduced-motion: reduce){',
        '.fed-inbox-stage.play .fed-food,.fed-mouth.yum,.fed-inbox-stage.play .fed-crumb{animation:none !important}',
        '.fed-inbox-stage.reduce .fed-food{top:auto;bottom:46px;opacity:1;transform:translateX(-50%) scale(.85)}',
        '.fed-mouth.open{transform:translateX(-50%)}',
        '}'
      ].join('\n');
      document.head.appendChild(css);
      const mask = document.createElement('div');
      mask.className = 'lp-modal-mask';
      mask.id = 'fedInboxMask';
      mask.setAttribute('role', 'dialog');
      mask.setAttribute('aria-label', '被喂了一口');
      mask.innerHTML = [
        '<div class="lp-modal" onclick="event.stopPropagation()">',
        '<div class="handle"></div>',
        '<div style="text-align:center;padding:4px 0 0">',
        '<div class="fed-inbox-stage" id="fedInboxStage">',
        '<div class="fed-food" id="fedInboxFood" aria-hidden="true">🍜</div>',
        '<div class="fed-mouth" id="fedInboxMouth" aria-hidden="true">😋</div>',
        '</div>',
        '<div class="fed-inbox-title" id="fedInboxTitle">被喂了一口</div>',
        '<div class="fed-inbox-msg" id="fedInboxMsg"></div>',
        '</div>',
        '<button class="lp-btn block" type="button" id="fedInboxBackBtn">一键回喂</button>',
        '<button class="lp-btn block ghost" type="button" id="fedInboxCloseBtn" style="margin-top:8px">关掉</button>',
        '</div>'
      ].join('');
      document.body.appendChild(mask);
      mask.addEventListener('click', function (ev) {
        if (ev.target === mask) LovePage.closeFedInbox();
      });
      document.getElementById('fedInboxCloseBtn').addEventListener('click', function () {
        LovePage.closeFedInbox();
      });
      document.getElementById('fedInboxBackBtn').addEventListener('click', function () {
        LovePage.replyFedInbox();
      });
    },
    showFedInbox: function (rec) {
      const self = this;
      self.ensureFedInboxUi();
      self._fedInboxRecord = rec || null;
      const mask = document.getElementById('fedInboxMask');
      const stage = document.getElementById('fedInboxStage');
      const mouth = document.getElementById('fedInboxMouth');
      const food = document.getElementById('fedInboxFood');
      const title = document.getElementById('fedInboxTitle');
      const msg = document.getElementById('fedInboxMsg');
      const backBtn = document.getElementById('fedInboxBackBtn');
      const foods = ['🍓','🍰','🍩','🥟','🍜','🍙','🍪','🍎','🍇','🍦'];
      const foodIcon = foods[Math.floor(Math.random() * foods.length)];
      const feeder = (rec && (rec.feederNickname || rec.feederName)) || '对方';
      const score = rec && rec.score != null ? rec.score : 0;
      const bites = rec && (rec.foodCount != null ? rec.foodCount : rec.eaten);
      title.textContent = '被喂了一口';
      let line = feeder + ' 喂了你一口';
      if (score != null) line += ' · 得分 ' + score;
      if (bites != null && bites !== '') line += ' · 喂到 ' + bites;
      msg.textContent = line;
      if (backBtn) {
        backBtn.disabled = false;
        backBtn.textContent = '一键回喂';
      }
      // clear old crumbs
      stage.querySelectorAll('.fed-crumb').forEach(function (n) { n.remove(); });
      stage.classList.remove('play','reduce');
      food.textContent = foodIcon;
      food.removeAttribute('style');
      const reduce = self.prefersReducedMotion && self.prefersReducedMotion();
      if (reduce) {
        stage.classList.add('reduce');
        mouth.textContent = '😋';
        mouth.classList.remove('open','yum');
      } else {
        mouth.textContent = '😌';
        mouth.classList.remove('open','yum');
        for (let i = 0; i < 7; i++) {
          const c = document.createElement('span');
          c.className = 'fed-crumb';
          c.textContent = i % 2 ? '✨' : '🍪';
          c.style.setProperty('--cx', (Math.random() * 90 - 45) + 'px');
          c.style.setProperty('--cy', (18 + Math.random() * 46) + 'px');
          c.style.setProperty('--cr', (Math.random() * 240 - 120) + 'deg');
          c.style.animationDelay = (280 + i * 40) + 'ms';
          stage.appendChild(c);
        }
        void stage.offsetWidth;
        stage.classList.add('play');
        setTimeout(function () {
          mouth.textContent = '😮';
          mouth.classList.add('open');
        }, 280);
        setTimeout(function () {
          mouth.textContent = '😋';
          mouth.classList.remove('open');
          mouth.classList.add('yum');
          if (self.burstFx) self.burstFx(mouth, ['💕','✨','🍽']);
        }, 720);
      }
      mask.classList.add('show');
    },
    closeFedInbox: function (opts) {
      opts = opts || {};
      const mask = document.getElementById('fedInboxMask');
      if (mask) mask.classList.remove('show');
      const mouth = document.getElementById('fedInboxMouth');
      if (mouth) mouth.classList.remove('open','yum');
      const rec = this._fedInboxRecord;
      this._fedInboxRecord = null;
      this._fedInboxBusy = false;
      try {
        document.dispatchEvent(new CustomEvent('love-fed-inbox', {
          detail: { action: opts.action || 'close', record: rec }
        }));
      } catch (e) {}
      // 若还有下一口服一下再弹
      if (!opts.skipNext) {
        const self = this;
        setTimeout(function () { try { self.checkFedInbox(); } catch (e) {} }, 280);
      }
    },
    /** 口味 / 出题邀请：打开 App 或轮询时弹出，同一条只提示一次。 */
    _playInviteBusy: false,
    checkPlayInvites: function (opts) {
      const self = this;
      if (self._fedInboxBusy || self._playInviteBusy) return Promise.resolve(null);
      const fed = document.getElementById('fedInboxMask');
      if (fed && fed.classList.contains('show')) return Promise.resolve(null);
      const play = document.getElementById('playInviteMask');
      if (play && play.classList.contains('show')) return Promise.resolve(null);
      const path = (location.pathname || '').replace(/\/+$/, '') || '/';
      self._playInviteBusy = true;
      return (async function () {
        try {
          if (path !== '/taste') {
            const tr = await self.api('/api/taste/pending-invite');
            const td = (tr && tr.code === 200) ? tr.data : null;
            if (td && td.hasInvite) {
              try {
                await self.api('/api/taste/ack-invite', {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json' },
                  body: '{}'
                });
              } catch (e) {}
              self.showPlayInvite(td);
              return td;
            }
          }
          if (path !== '/quiz') {
            const qr = await self.api('/api/quiz/pending-invite');
            const qd = (qr && qr.code === 200) ? qr.data : null;
            if (qd && qd.hasInvite) {
              try {
                await self.api('/api/quiz/ack-invite', {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json' },
                  body: JSON.stringify({ id: qd.id })
                });
              } catch (e) {}
              self.showPlayInvite(qd);
              return qd;
            }
          }
          if (path !== '/dream') {
            const dr = await self.api('/api/dream/pending-invite');
            const dd = (dr && dr.code === 200) ? dr.data : null;
            if (dd && dd.hasInvite) {
              try {
                await self.api('/api/dream/ack-invite', {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json' },
                  body: JSON.stringify({ id: dd.id })
                });
              } catch (e) {}
              self.showPlayInvite(dd);
              return dd;
            }
          }
          self._playInviteBusy = false;
          return null;
        } catch (e) {
          self._playInviteBusy = false;
          return null;
        }
      })();
    },
    ensurePlayInviteUi: function () {
      if (document.getElementById('playInviteMask')) return;
      if (!document.getElementById('playInviteStyle')) {
        const css = document.createElement('style');
        css.id = 'playInviteStyle';
        css.textContent = [
          '#playInviteMask{z-index:90;align-items:center;justify-content:center;',
          'background:rgba(44,41,42,.58);padding:20px 16px calc(20px + var(--safe-bottom,0px))}',
          '#playInviteMask .play-invite-card{width:100%;max-width:360px;position:relative;overflow:hidden;text-align:center;',
          'background:linear-gradient(180deg,#fff 0%,#FFF7F9 58%,#FCE8EE 100%);border:1px solid var(--rose-line,#F3D5DC);',
          'border-radius:24px;padding:20px 18px 16px;box-shadow:0 18px 40px rgba(180,40,70,.22);',
          'animation:playInvitePop .45s cubic-bezier(.2,1.1,.32,1) both}',
          '#playInviteMask .play-invite-stage{position:relative;height:176px;margin:0 0 12px;border-radius:18px;overflow:hidden;',
          'background:radial-gradient(circle at 50% 28%,#fff 0%,#FFE6EE 58%,#F8D5DE 100%);border:1px solid #F3D5DC}',
          '#playInviteMask .pi-glow{position:absolute;left:50%;top:42%;width:160px;height:160px;margin:-80px 0 0 -80px;border-radius:50%;',
          'background:radial-gradient(circle,rgba(255,255,255,.95) 0%,rgba(232,90,122,.2) 55%,transparent 70%);',
          'animation:piPulse 1.6s ease-in-out infinite}',
          '#playInviteMask .pi-spark{position:absolute;font-size:14px;line-height:1;opacity:0;animation:piSpark 1.4s ease-in-out infinite}',
          '#playInviteMask .pi-hero{position:absolute;left:50%;top:38%;transform:translate(-50%,-50%);font-size:64px;line-height:1;z-index:2;',
          'filter:drop-shadow(0 8px 10px rgba(180,40,70,.18));animation:piHeroIn .7s cubic-bezier(.2,1.2,.32,1) both}',
          '#playInviteMask .pi-orbit{position:absolute;left:50%;top:68%;display:flex;gap:8px;transform:translateX(-50%);z-index:3}',
          '#playInviteMask .pi-chip{background:#fff;border:1px solid #F3D5DC;border-radius:999px;padding:5px 9px;font-size:12px;font-weight:800;',
          'white-space:nowrap;box-shadow:0 4px 10px rgba(180,40,70,.1);animation:piChipIn .5s ease both}',
          '#playInviteMask .pi-opt{width:36px;height:36px;border-radius:12px;background:#fff;border:1px solid #F3D5DC;display:flex;',
          'align-items:center;justify-content:center;font-weight:800;font-size:14px;color:#E85A7A;',
          'box-shadow:0 4px 10px rgba(180,40,70,.1);animation:piChipIn .5s ease both}',
          '#playInviteMask .pi-ribbon{position:absolute;top:10px;left:50%;transform:translateX(-50%);z-index:4;background:#E85A7A;color:#fff;',
          'font-size:11px;font-weight:800;letter-spacing:.08em;border-radius:999px;padding:3px 10px}',
          '#playInviteMask .play-invite-title{font-size:20px;font-weight:800;margin:4px 0 6px}',
          '#playInviteMask .play-invite-msg{color:var(--muted,#6b6466);font-size:13px;line-height:1.55;margin-bottom:14px;white-space:pre-line}',
          '@keyframes playInvitePop{0%{transform:scale(.82) translateY(18px);opacity:0}100%{transform:scale(1) translateY(0);opacity:1}}',
          '@keyframes piHeroIn{0%{transform:translate(-50%,-70%) scale(.3) rotate(-18deg);opacity:0}',
          '70%{transform:translate(-50%,-46%) scale(1.12) rotate(6deg);opacity:1}',
          '100%{transform:translate(-50%,-50%) scale(1) rotate(0);opacity:1}}',
          '@keyframes piPulse{0%,100%{transform:scale(.9);opacity:.7}50%{transform:scale(1.15);opacity:1}}',
          '@keyframes piSpark{0%,100%{opacity:0;transform:translateY(8px) scale(.6)}40%{opacity:1;transform:translateY(-4px) scale(1)}}',
          '@keyframes piChipIn{0%{opacity:0;transform:translateY(16px) scale(.8)}100%{opacity:1;transform:translateY(0) scale(1)}}',
          '@media (prefers-reduced-motion: reduce){',
          '#playInviteMask .play-invite-card,#playInviteMask .pi-hero,#playInviteMask .pi-glow,#playInviteMask .pi-spark,',
          '#playInviteMask .pi-chip,#playInviteMask .pi-opt{animation:none !important}',
          '#playInviteMask .pi-hero{transform:translate(-50%,-50%)}',
          '#playInviteMask .pi-spark{opacity:.7}',
          '}'
        ].join('\n');
        document.head.appendChild(css);
      }
      const mask = document.createElement('div');
      mask.className = 'lp-modal-mask';
      mask.id = 'playInviteMask';
      mask.setAttribute('role', 'dialog');
      mask.setAttribute('aria-label', '玩法邀请');
      mask.innerHTML = [
        '<div class="play-invite-card" onclick="event.stopPropagation()">',
        '<div class="play-invite-stage" id="playInviteStage" aria-hidden="true"></div>',
        '<div class="play-invite-title" id="playInviteTitle">邀请</div>',
        '<div class="play-invite-msg" id="playInviteMsg"></div>',
        '<button class="lp-btn block" type="button" id="playInviteGoBtn">去看看</button>',
        '<button class="lp-btn block ghost" type="button" id="playInviteCloseBtn" style="margin-top:8px">关掉</button>',
        '</div>'
      ].join('');
      document.body.appendChild(mask);
      mask.addEventListener('click', function (ev) {
        if (ev.target === mask) LovePage.closePlayInvite();
      });
      document.getElementById('playInviteCloseBtn').addEventListener('click', function () {
        LovePage.closePlayInvite();
      });
      document.getElementById('playInviteGoBtn').addEventListener('click', function () {
        const inv = LovePage._playInvite || {};
        const jump = inv.jumpPath || (inv.type === 'quiz' ? '/quiz' : (inv.type === 'dream' ? '/dream' : '/taste'));
        LovePage.closePlayInvite({ skipNext: true });
        location.href = jump;
      });
    },
    fillPlayInviteStage: function (kind) {
      const stage = document.getElementById('playInviteStage');
      if (!stage) return;
      const isQuiz = kind === 'quiz';
      const isDream = kind === 'dream';
      const sparks = isDream
        ? [[12, 16, '✨', 0], [78, 18, '🌙', 180], [16, 72, '✦', 90], [84, 68, '✨', 280], [8, 42, '💭', 220], [88, 40, '💕', 60]]
        : isQuiz
        ? [[12, 16, '✨', 0], [78, 18, '💕', 180], [16, 72, '✦', 90], [84, 68, '✨', 280], [8, 42, '✏️', 220], [88, 40, '❓', 60]]
        : [[12, 16, '✨', 0], [78, 18, '💕', 180], [16, 72, '✦', 90], [84, 68, '✨', 280], [8, 42, '🍓', 220], [88, 40, '💫', 60]];
      const sparkHtml = sparks.map(function (s) {
        return '<span class="pi-spark" style="left:' + s[0] + '%;top:' + s[1] + '%;animation-delay:' + s[3] + 'ms">' + s[2] + '</span>';
      }).join('');
      let orbit;
      if (isDream) {
        orbit = [['🌙', '梦话'], ['💭', '听听'], ['💕', '贴贴']].map(function (c, i) {
          return '<span class="pi-chip" style="animation-delay:' + (220 + i * 80) + 'ms">' + c[0] + ' ' + c[1] + '</span>';
        }).join('');
      } else if (isQuiz) {
        orbit = ['A', 'B', 'C', 'D'].map(function (k, i) {
          return '<span class="pi-opt" style="animation-delay:' + (220 + i * 80) + 'ms">' + k + '</span>';
        }).join('');
      } else {
        const chips = [['🍮', '偏甜'], ['🧂', '偏咸'], ['🥬', '清淡']];
        orbit = chips.map(function (c, i) {
          return '<span class="pi-chip" style="animation-delay:' + (220 + i * 80) + 'ms">' + c[0] + ' ' + c[1] + '</span>';
        }).join('');
      }
      stage.innerHTML =
        '<div class="pi-ribbon">' + (isDream ? '来听梦' : (isQuiz ? '来答题' : '来选口味')) + '</div>' +
        '<div class="pi-glow"></div>' + sparkHtml +
        '<div class="pi-hero">' + (isDream ? '🌙' : (isQuiz ? '❓' : '🍜')) + '</div>' +
        '<div class="pi-orbit">' + orbit + '</div>';
    },
    showPlayInvite: function (inv) {
      const self = this;
      self.ensurePlayInviteUi();
      self._playInvite = inv || {};
      const title = document.getElementById('playInviteTitle');
      const msg = document.getElementById('playInviteMsg');
      const go = document.getElementById('playInviteGoBtn');
      const kind = (inv && inv.type) || 'taste';
      const isQuiz = kind === 'quiz';
      const isDream = kind === 'dream';
      title.textContent = (inv && inv.title) || (isDream ? '梦话分享' : (isQuiz ? '答题邀请' : '今日口味邀请'));
      msg.textContent = (inv && inv.message) || (isDream ? '对方发来一段梦话' : (isQuiz ? '对方出了一题，来答一下' : '对方选了今日口味，也来选一个'));
      if (go) go.textContent = isDream ? '去看看' : (isQuiz ? '去答题' : '去选口味');
      self.fillPlayInviteStage(kind);
      const mask = document.getElementById('playInviteMask');
      const card = mask.querySelector('.play-invite-card');
      mask.classList.remove('show');
      if (card) {
        card.style.animation = 'none';
        void card.offsetWidth;
        card.style.animation = '';
      }
      mask.classList.add('show');
      if (self.burstFx) {
        self.burstFx(document.getElementById('playInviteStage'), isDream ? ['🌙', '✨', '💭', '💕'] : (isQuiz ? ['❓', '✨', '✏️', '💕'] : ['🍜', '✨', '💕', '🍮']));
      }
    },
    closePlayInvite: function (opts) {
      opts = opts || {};
      const mask = document.getElementById('playInviteMask');
      if (mask) mask.classList.remove('show');
      this._playInvite = null;
      this._playInviteBusy = false;
      if (opts.skipNext) return;
      const self = this;
      setTimeout(function () { try { self.checkPlayInvites(); } catch (e) {} }, 280);
    },
    replyFedInbox: async function () {
      const self = this;
      const btn = document.getElementById('fedInboxBackBtn');
      if (btn) { btn.disabled = true; btn.textContent = '回喂中…'; }
      const uid = self.getUserId && self.getUserId();
      try {
        const r = await self.api('/api/feeding-game/save', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ userId: uid, quickFeed: true })
        });
        if (r && r.code === 200) {
          const d = r.data || {};
          const name = d.targetNickname || '对方';
          const score = d.score != null ? d.score : '';
          self.toast(r.message ? (r.message + (score !== '' ? (' · 得分 ' + score) : '')) : ('已回喂' + name));
          self.closeFedInbox({ action: 'replied', skipNext: false });
        } else {
          self.toast((r && r.message) || '回喂失败');
          if (btn) { btn.disabled = false; btn.textContent = '一键回喂'; }
        }
      } catch (e) {
        self.toast('网络错误');
        if (btn) { btn.disabled = false; btn.textContent = '一键回喂'; }
      }
    },
  };

  global.LovePage = LovePage;

  function bootLoveSelects() {
    try { LovePage.enhanceSelects(document); } catch (e) {}
    if (window.__lpSelectObs) return;
    window.__lpSelectObs = new MutationObserver(function (mutations) {
      mutations.forEach(function (m) {
        m.addedNodes.forEach(function (n) {
          if (!n || n.nodeType !== 1) return;
          if (n.tagName === 'SELECT') LovePage.enhanceSelect(n);
          else if (n.querySelectorAll) n.querySelectorAll('select').forEach(function (s) { LovePage.enhanceSelect(s); });
        });
      });
    });
    window.__lpSelectObs.observe(document.documentElement, { childList: true, subtree: true });
  }
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', bootLoveSelects);
  } else {
    bootLoveSelects();
  }

  // aliases used by older page scripts
  global.showNotification = function (msg) { LovePage.toast(msg); };
  global.toast = function (msg, ms) { LovePage.toast(msg, ms); };
  global.loveAlert = function (msg, opts) { return LovePage.alert(msg, opts); };
  global.loveConfirm = function (msg, opts) { return LovePage.confirm(msg, opts); };
  global.lovePrompt = function (msg, opts) { return LovePage.prompt(msg, opts); };
})(window);
