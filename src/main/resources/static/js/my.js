/* ============================================================
   「我的券」页逻辑
   - uid 与 C 端同源（localStorage.lbs_uid），领过的券一定查得到
   - 坐标只用来算「最近可用门店」距离，定位失败回退到广州塔
   ============================================================ */
(function () {
  'use strict';

  var FALLBACK = { label: '广州塔', lat: 23.1065, lng: 113.3245 };

  function uid() {
    // ?uid=xxx 方便演示/分享某个账号的券；正常走 localStorage 同一个 uid
    var fromUrl = new URLSearchParams(location.search).get('uid');
    if (fromUrl) { return fromUrl; }
    var k = 'lbs_uid';
    var v = localStorage.getItem(k);
    if (!v) {
      v = 'u_' + Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
      localStorage.setItem(k, v);
    }
    return v;
  }

  function api(url) {
    return fetch(url, { headers: { 'X-User-Id': uid() } }).then(function (r) { return r.json(); });
  }

  Vue.createApp({
    template: '#tpl',

    data: function () {
      return {
        loading: true,
        tab: 'all',
        tabs: [
          { key: 'all', label: '全部' },
          { key: 'usable', label: '可用' },
          { key: 'invalid', label: '已失效' }
        ],
        summary: { total: 0, usable: 0, expired: 0, list: [] },
        position: null
      };
    },

    computed: {
      visible: function () {
        var list = this.summary.list || [];
        if (this.tab === 'usable') {
          return list.filter(function (c) { return c.usable; });
        }
        if (this.tab === 'invalid') {
          return list.filter(function (c) { return !c.usable; });
        }
        return list;
      }
    },

    methods: {
      /** 定位失败或超时都回退到广州塔，别让页面卡着 */
      locate: function () {
        return new Promise(function (resolve) {
          if (!navigator.geolocation) { resolve(FALLBACK); return; }
          var settled = false;
          var timer = setTimeout(function () {
            if (!settled) { settled = true; resolve(FALLBACK); }
          }, 5000);
          navigator.geolocation.getCurrentPosition(function (pos) {
            if (settled) { return; }
            settled = true;
            clearTimeout(timer);
            resolve({ label: '当前位置', lat: pos.coords.latitude, lng: pos.coords.longitude });
          }, function () {
            if (settled) { return; }
            settled = true;
            clearTimeout(timer);
            resolve(FALLBACK);
          }, { enableHighAccuracy: false, timeout: 5000, maximumAge: 60000 });
        });
      },

      load: function () {
        var self = this;
        var p = this.position || FALLBACK;
        this.loading = true;
        return api('/api/my/coupons?lat=' + p.lat + '&lng=' + p.lng).then(function (res) {
          self.loading = false;
          if (res.code === 0 && res.data) {
            self.summary = res.data;
          }
        }).catch(function () {
          self.loading = false;
        });
      },

      valueText: function (c) {
        if (c.type === 'DISCOUNT') {
          return (Math.round(Number(c.discountRate || 1) * 100) / 10) + '折';
        }
        return Number(c.discountAmount) + '元';
      },

      condText: function (c) {
        if (c.type === 'DISCOUNT') { return '无门槛'; }
        return '满' + Number(c.thresholdAmount) + '可用';
      },

      distText: function (m) {
        if (m === null || m === undefined) { return '—'; }
        if (m <= 100) { return '就在附近'; }
        return (m / 1000).toFixed(1) + 'km';
      },

      fmt: function (s) {
        if (!s) { return '—'; }
        return String(s).replace('T', ' ').slice(0, 16);
      },

      badgeText: function (c) {
        if (c.usable) { return '可用'; }
        if (c.expired) { return '已过期'; }
        return '已下架';
      },

      badgeClass: function (c) {
        if (c.usable) { return 'ok'; }
        if (c.expired) { return 'off'; }
        return 'warn';
      }
    },

    mounted: function () {
      var self = this;
      this.locate().then(function (p) {
        self.position = p;
        self.load();
      });
    }
  }).mount('#app');
})();
