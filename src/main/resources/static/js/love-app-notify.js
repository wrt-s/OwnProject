/* Love App notifications: poll + LoveNative status-bar.
 * Order system types stay silent unless server writes them (APP_SYSTEM_NOTIFY_ENABLED).
 * Anniversary (ANNIVERSARY) and Todo (TODO) reminders always show when present.
 */
(function (global) {
  const STORAGE_AFTER = 'love_app_notify_after_id';
  const ALLOW_NATIVE_TYPES = { ANNIVERSARY: true, TODO: true };

  function hasNative() {
    try {
      return !!(global.LoveNative && typeof global.LoveNative.showNotification === 'function');
    } catch (e) {
      return false;
    }
  }

  const LoveAppNotify = {
    _timer: null,
    _afterId: 0,
    _busy: false,

    isNativeApp: function () {
      return hasNative();
    },

    start: function () {
      if (this._timer) return;
      try {
        const saved = parseInt(localStorage.getItem(STORAGE_AFTER) || '0', 10);
        if (!Number.isNaN(saved) && saved > 0) this._afterId = saved;
      } catch (e) {}
      this.register();
      this.poll();
      this._timer = setInterval(() => this.poll(), 25000);
    },

    stop: function () {
      if (this._timer) {
        clearInterval(this._timer);
        this._timer = null;
      }
    },

    register: async function () {
      if (!hasNative()) return;
      try {
        if (typeof LoveNative.requestNotifyPermission === 'function') {
          try { LoveNative.requestNotifyPermission(); } catch (e) {}
        }
        const deviceId = typeof LoveNative.getDeviceId === 'function' ? LoveNative.getDeviceId() : null;
        const appVersion = typeof LoveNative.getAppVersion === 'function' ? LoveNative.getAppVersion() : null;
        if (!deviceId) return;
        await fetch('/api/app/device/register', {
          method: 'POST',
          credentials: 'same-origin',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ deviceId, platform: 'android', appVersion })
        });
      } catch (e) {
        console.warn('LoveAppNotify.register', e);
      }
    },

    poll: async function () {
      if (this._busy) return;
      this._busy = true;
      try {
        let deviceId = '';
        try {
          if (hasNative() && typeof LoveNative.getDeviceId === 'function') {
            deviceId = LoveNative.getDeviceId() || '';
          }
        } catch (e) {}
        const q = '/api/app/notifications/poll?afterId=' + encodeURIComponent(this._afterId || 0)
          + '&limit=20' + (deviceId ? ('&deviceId=' + encodeURIComponent(deviceId)) : '');
        const resp = await fetch(q, { credentials: 'same-origin' });
        if (!resp.ok) return;
        const json = await resp.json();
        if (!json || json.code !== 200 || !Array.isArray(json.data)) return;
        const ids = [];
        for (const n of json.data) {
          if (!n || n.id == null) continue;
          if (n.id > this._afterId) this._afterId = n.id;
          ids.push(n.id);
          const typ = String(n.type || '').toUpperCase();
          if (ALLOW_NATIVE_TYPES[typ]) {
            this.showNative(n.title || 'Love 提醒', n.body || '', String(n.id));
          }
        }
        try { localStorage.setItem(STORAGE_AFTER, String(this._afterId)); } catch (e) {}
        if (ids.length) {
          try {
            await fetch('/api/app/notifications/read', {
              method: 'POST',
              credentials: 'same-origin',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ ids })
            });
          } catch (e) {}
        }
      } catch (e) {
        /* ignore transient network */
      } finally {
        this._busy = false;
      }
    },

    showNative: function (title, body, tag) {
      if (!hasNative()) return false;
      try {
        LoveNative.showNotification(String(title || 'Love'), String(body || ''), String(tag || 'love'));
        return true;
      } catch (e) {
        return false;
      }
    },

    requestNativePermission: function () {
      if (hasNative() && typeof LoveNative.requestNotifyPermission === 'function') {
        try { LoveNative.requestNotifyPermission(); } catch (e) {}
      }
    }
  };

  global.LoveAppNotify = LoveAppNotify;
  global.openAppNotifications = function () {};
})(window);
