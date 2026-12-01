/* ============================================================
   B 端管理后台（单页，原生表格 + fetch + 弹窗）
   ============================================================ */
(function () {
  'use strict';

  function api(url, opts) {
    opts = opts || {};
    opts.headers = Object.assign({ 'Content-Type': 'application/json; charset=utf-8' }, opts.headers || {});
    if (opts.body && typeof opts.body !== 'string') { opts.body = JSON.stringify(opts.body); }
    return fetch(url, opts).then(function (r) { return r.json(); });
  }

  // datetime-local <-> ISO
  function toInput(v) { return v ? String(v).slice(0, 16) : ''; }
  function fromInput(v) { return v ? (v.length === 16 ? v + ':00' : v) : null; }

  var EMPTY_COUPON = {
    title: '', type: 'CASH', thresholdAmount: 100, discountAmount: 10, discountRate: null,
    totalStock: 100, remainingStock: 100,
    claimStartAt: '', claimEndAt: '', validFrom: '', validTo: '',
    status: 'DRAFT', description: '', storeIds: [], productIds: []
  };

  Vue.createApp({
    template: '#tpl',

    data: function () {
      return {
        tab: 'coupons',
        coupons: [],
        stores: [],
        products: [],
        keyword: '',
        statusFilter: '',
        toast: null,
        saving: false,

        couponDialog: { show: false, id: null, form: JSON.parse(JSON.stringify(EMPTY_COUPON)), cityFilter: '' },
        storeDialog: { show: false, id: null, form: { name: '', address: '', city: '广州', category: '快餐', rating: 4.5, lat: 23.1065, lng: 113.3245, status: 1 } }
      };
    },

    computed: {
      cities: function () {
        var set = {};
        this.stores.forEach(function (s) { set[s.city] = 1; });
        return Object.keys(set);
      },
      dialogStores: function () {
        var city = this.couponDialog.cityFilter;
        var self = this;
        return this.stores.filter(function (s) { return !city || s.city === city; });
      }
    },

    methods: {
      /* ---------- 数据 ---------- */
      loadCoupons: function () {
        var self = this;
        var q = '?keyword=' + encodeURIComponent(this.keyword || '') +
                '&status=' + encodeURIComponent(this.statusFilter || '');
        return api('/api/admin/coupons' + q).then(function (res) {
          if (res.code !== 0) { self.flash(res.message, 'err'); return; }
          self.coupons = res.data;
        });
      },
      loadStores: function () {
        var self = this;
        return api('/api/admin/stores').then(function (res) { self.stores = res.data || []; });
      },
      loadProducts: function () {
        var self = this;
        return api('/api/admin/products').then(function (res) { self.products = res.data || []; });
      },

      /* ---------- 展示 ---------- */
      faceValue: function (c) {
        if (c.type === 'DISCOUNT') { return '打' + (Number(c.discountRate) * 10) + '折'; }
        return '满' + Number(c.thresholdAmount) + '减' + Number(c.discountAmount);
      },
      statusText: function (s) {
        return { ONLINE: '已上架', OFFLINE: '已下架', DRAFT: '草稿' }[s] || s;
      },

      /* ---------- 券弹窗 ---------- */
      openCoupon: function (id) {
        var self = this;
        this.couponDialog.cityFilter = '';
        if (!id) {
          this.couponDialog.id = null;
          this.couponDialog.form = JSON.parse(JSON.stringify(EMPTY_COUPON));
          this.couponDialog.show = true;
          return;
        }
        api('/api/admin/coupons/' + id).then(function (res) {
          if (res.code !== 0) { self.flash(res.message, 'err'); return; }
          var c = res.data.coupon;
          var f = self.couponDialog.form;
          f.title = c.title; f.type = c.type;
          f.thresholdAmount = c.thresholdAmount; f.discountAmount = c.discountAmount;
          f.discountRate = c.discountRate; f.totalStock = c.totalStock;
          f.remainingStock = c.remainingStock;
          f.claimStartAt = toInput(c.claimStartAt); f.claimEndAt = toInput(c.claimEndAt);
          f.validFrom = c.validFrom; f.validTo = c.validTo;
          f.status = c.status; f.description = c.description;
          f.storeIds = res.data.storeIds.slice();
          f.productIds = res.data.productIds.slice();
          self.couponDialog.id = id;
          self.couponDialog.show = true;
        });
      },

      toggleStore: function (id) {
        var ids = this.couponDialog.form.storeIds;
        var i = ids.indexOf(id);
        if (i >= 0) { ids.splice(i, 1); } else { ids.push(id); }
      },
      toggleProduct: function (id) {
        var ids = this.couponDialog.form.productIds;
        var i = ids.indexOf(id);
        if (i >= 0) { ids.splice(i, 1); } else { ids.push(id); }
      },
      has: function (list, id) { return list.indexOf(id) >= 0; },

      saveCoupon: function () {
        var self = this;
        var f = this.couponDialog.form;
        if (!f.title) { self.flash('标题不能为空', 'err'); return; }
        if (!f.claimStartAt || !f.claimEndAt) { self.flash('领取时间窗不能为空', 'err'); return; }

        var payload = {
          title: f.title,
          type: f.type,
          thresholdAmount: f.type === 'CASH' ? Number(f.thresholdAmount || 0) : 0,
          discountAmount: f.type === 'CASH' ? Number(f.discountAmount || 0) : null,
          discountRate: f.type === 'DISCOUNT' ? Number(f.discountRate || 0.9) : null,
          totalStock: Number(f.totalStock || 0),
          remainingStock: Number(f.remainingStock || 0),
          claimStartAt: fromInput(f.claimStartAt),
          claimEndAt: fromInput(f.claimEndAt),
          validFrom: f.validFrom,
          validTo: f.validTo,
          status: f.status,
          description: f.description
        };

        this.saving = true;
        var isNew = !this.couponDialog.id;
        var url = isNew ? '/api/admin/coupons' : '/api/admin/coupons/' + this.couponDialog.id;
        var method = isNew ? 'POST' : 'PUT';

        api(url, { method: method, body: payload }).then(function (res) {
          if (res.code !== 0) { throw new Error(res.message); }
          var id = isNew ? res.data : self.couponDialog.id;
          return api('/api/admin/coupons/' + id + '/stores', { method: 'PUT', body: f.storeIds })
            .then(function (r) {
              if (r.code !== 0) { throw new Error(r.message); }
              return api('/api/admin/coupons/' + id + '/products', { method: 'PUT', body: f.productIds });
            })
            .then(function (r) {
              if (r.code !== 0) { throw new Error(r.message); }
              self.saving = false;
              self.couponDialog.show = false;
              self.flash(isNew ? '券已创建' : '券已保存', 'ok');
              self.loadCoupons();
            });
        }).catch(function (e) {
          self.saving = false;
          self.flash(e.message || '保存失败', 'err');
        });
      },

      toggleStatus: function (c) {
        var self = this;
        var payload = {
          title: c.title, type: c.type,
          thresholdAmount: c.thresholdAmount, discountAmount: c.discountAmount,
          discountRate: c.discountRate, totalStock: c.totalStock,
          remainingStock: c.remainingStock,
          claimStartAt: c.claimStartAt, claimEndAt: c.claimEndAt,
          validFrom: c.validFrom, validTo: c.validTo,
          status: c.status === 'ONLINE' ? 'OFFLINE' : 'ONLINE',
          description: c.description
        };
        api('/api/admin/coupons/' + c.id, { method: 'PUT', body: payload }).then(function (res) {
          if (res.code !== 0) { self.flash(res.message, 'err'); return; }
          self.flash(c.status === 'ONLINE' ? '已下架' : '已上架', 'ok');
          self.loadCoupons();
        });
      },

      /* ---------- 门店弹窗 ---------- */
      openStore: function (id) {
        var self = this;
        if (!id) {
          this.storeDialog.id = null;
          this.storeDialog.form = { name: '', address: '', city: '广州', category: '快餐', rating: 4.5, lat: 23.1065, lng: 113.3245, status: 1 };
          this.storeDialog.show = true;
          return;
        }
        var s = this.stores.filter(function (x) { return x.id === id; })[0];
        if (!s) { return; }
        this.storeDialog.id = id;
        this.storeDialog.form = {
          name: s.name, address: s.address, city: s.city,
          category: s.category || '其他', rating: Number(s.rating || 4.5),
          lat: Number(s.lat), lng: Number(s.lng), status: s.status
        };
        this.storeDialog.show = true;
      },

      useMyLocation: function () {
        var self = this;
        if (!navigator.geolocation) { self.flash('浏览器不支持定位', 'err'); return; }
        navigator.geolocation.getCurrentPosition(function (pos) {
          self.storeDialog.form.lat = Number(pos.coords.latitude.toFixed(7));
          self.storeDialog.form.lng = Number(pos.coords.longitude.toFixed(7));
          self.flash('已填入当前位置', 'ok');
        }, function () {
          self.flash('定位失败/被拒绝', 'err');
        }, { timeout: 5000 });
      },

      saveStore: function () {
        var self = this;
        var f = this.storeDialog.form;
        if (!f.name || !f.address || !f.city) { self.flash('门店名/地址/城市都不能为空', 'err'); return; }
        var isNew = !this.storeDialog.id;
        var url = isNew ? '/api/admin/stores' : '/api/admin/stores/' + this.storeDialog.id;
        api(url, { method: isNew ? 'POST' : 'PUT', body: {
          name: f.name, address: f.address, city: f.city,
          category: f.category, rating: Number(f.rating),
          lat: Number(f.lat), lng: Number(f.lng), status: Number(f.status)
        } }).then(function (res) {
          if (res.code !== 0) { self.flash(res.message, 'err'); return; }
          self.storeDialog.show = false;
          self.flash(isNew ? '门店已添加' : '门店已保存', 'ok');
          self.loadStores();
        });
      },

      /* ---------- 提示 ---------- */
      flash: function (msg, type) {
        var self = this;
        this.toast = { msg: msg, type: type || 'ok' };
        clearTimeout(this._t);
        this._t = setTimeout(function () { self.toast = null; }, 2200);
      }
    },

    mounted: function () {
      this.loadCoupons();
      this.loadStores();
      this.loadProducts();
    }
  }).mount('#app');
})();
