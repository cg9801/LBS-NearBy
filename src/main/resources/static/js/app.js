/* ============================================================
   C 端 H5 · 地图 + 商家聚合列表
   状态由 phase / loading / 数据驱动，地图是命令式的，挂在非响应式属性上
   ============================================================ */
(function () {
  'use strict';

  var PRESETS = [
    { key: 'gz_tower', label: '广州塔', lat: 23.1065, lng: 113.3245 },
    { key: 'zhu_xin', label: '珠江新城', lat: 23.1195, lng: 113.3200 },
    { key: 'bei_jing', label: '北京路', lat: 23.1250, lng: 113.2640 }
  ];
  var CATEGORIES = ['ALL', '快餐', '咖啡', '火锅', '甜品', '茶饮'];
  var GEO_OPTS = { enableHighAccuracy: false, timeout: 5000, maximumAge: 60000 };
  var WATCHDOG_MS = 8000;
  var PAGE_SIZE = 8;   // 列表一页 8 家，剩下的点「查看更多」再加载

  function uid() {
    var k = 'lbs_uid';
    var v = localStorage.getItem(k);
    if (!v) {
      v = 'u_' + Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
      localStorage.setItem(k, v);
    }
    return v;
  }

  function api(url, opts) {
    opts = opts || {};
    opts.headers = Object.assign({ 'X-User-Id': uid() }, opts.headers || {});
    return fetch(url, opts).then(function (r) { return r.json(); });
  }

  Vue.createApp({
    template: '#tpl',

    data: function () {
      return {
        phase: 'LOCATING',          // LOCATING → READY | EMPTY
        loading: false,
        position: null,             // { label, lat, lng, real }
        stores: [],                 // 后端聚合结果（受 radius 影响）
        visibleCount: PAGE_SIZE,    // 列表已展开多少家
        claiming: {},               // couponId -> true
        toast: null,
        mapOk: null,                // null=未尝试 true=成功 false=降级
        mapError: '地图加载失败，',
        locating: false,
        locationOpen: false,        // 位置切换面板
        highlightId: null,
        pointKey: 0,
        presets: PRESETS,
        categories: CATEGORIES,
        radiusOptions: [
          { label: '1km', value: 1000 },
          { label: '3km', value: 3000 },
          { label: '5km', value: 5000 }
        ],
        filters: { radius: 5000, category: 'ALL', sort: 'distance' },
        uid: uid()
      };
    },

    computed: {
      /** 分类与排序在前端做：切分类不重拉接口，只重画 marker 与卡片 */
      visibleStores: function () {
        var cat = this.filters.category;
        var list = this.stores.filter(function (s) {
          return cat === 'ALL' || s.store.category === cat;
        });
        if (this.filters.sort === 'couponCount') {
          list = list.slice().sort(function (a, b) {
            return b.coupons.length - a.coupons.length || a.distanceMeters - b.distanceMeters;
          });
        }
        return list;
      },

      /** 列表一页 8 家；地图和聚合点仍用全量 visibleStores，不然地图会跟着分页变空 */
      pagedStores: function () {
        return this.visibleStores.slice(0, this.visibleCount);
      }
    },

    watch: {
      visibleStores: function () {
        var self = this;
        this.visibleCount = PAGE_SIZE;   // 筛条件/位置变了，回到第一页
        this.$nextTick(function () {
          self.observeCards();
          self.updateMarkers();
        });
      }
    },

    methods: {
      /* ---------------- 数据 ---------------- */
      reload: function () {
        var self = this;
        var p = this.position;
        if (!p) { return; }
        this.loading = true;
        var url = '/api/coupons/nearby?lat=' + p.lat + '&lng=' + p.lng
          + '&radius=' + this.filters.radius + '&sort=distance';
        return api(url).then(function (res) {
          self.loading = false;
          if (res.code !== 0) {
            self.stores = [];
            self.phase = 'EMPTY';
            self.flash(res.message || '查询失败', 'err');
            return;
          }
          self.stores = res.data || [];
          self.phase = self.stores.length ? 'READY' : 'EMPTY';
          self.pointKey++;
          self.centerMap();
        }).catch(function () {
          self.loading = false;
          self.phase = 'EMPTY';
          self.flash('网络开小差了', 'err');
        });
      },

      /** 列表每次多放 8 家，地图不跟着变（marker 始终是全量） */
      loadMore: function () {
        var self = this;
        this.visibleCount += PAGE_SIZE;
        this.$nextTick(function () { self.observeCards(); });
      },

      /* ---------------- 定位 ---------------- */
      tryGeolocate: function (isManual) {
        var self = this;
        if (!navigator.geolocation) {
          if (isManual) { self.flash('当前浏览器不支持定位', 'err'); }
          return;
        }
        this.locating = true;
        var settled = false;
        var watchdog = setTimeout(function () {
          if (!settled) {
            settled = true;
            self.locating = false;
            if (isManual) { self.flash('定位超时，用模拟点', 'err'); }
          }
        }, WATCHDOG_MS);

        navigator.geolocation.getCurrentPosition(function (pos) {
          if (settled) { return; }
          settled = true;
          clearTimeout(watchdog);
          self.locating = false;
          self.position = {
            label: '当前位置', real: true,
            lat: pos.coords.latitude, lng: pos.coords.longitude
          };
          self.reload().then(function () {
            if (!self.stores.length) {
              self.flash('你附近没有可领的券，已切到广州塔', 'err');
              self.usePreset(PRESETS[0], true);
            } else {
              self.flash('定位成功', 'ok');
            }
          });
        }, function (err) {
          if (settled) { return; }
          settled = true;
          clearTimeout(watchdog);
          self.locating = false;
          if (isManual) {
            self.flash(err && err.code === 1 ? '定位被拒绝，用模拟点' : '定位失败，用模拟点', 'err');
          }
        }, GEO_OPTS);
      },

      usePreset: function (p, silent) {
        this.position = { label: p.label, lat: p.lat, lng: p.lng, real: false };
        this.phase = 'LOCATING';
        var self = this;
        return this.reload().then(function () {
          if (!silent) { self.flash('已切到 ' + p.label, 'ok'); }
        });
      },

      /* ---------------- 位置切换面板 ---------------- */
      toggleLocation: function () {
        this.locationOpen = !this.locationOpen;
      },

      pickPreset: function (p) {
        this.locationOpen = false;
        this.usePreset(p);
      },

      pickCurrent: function () {
        this.locationOpen = false;
        this.tryGeolocate(true);
      },

      /* ---------------- 地图选点（双击触发） ---------------- */
      pickPoint: function (lat, lng) {
        // 地图 dblclick 和原生兜底可能同时触发同一个点，600ms 内只认第一次
        var now = Date.now();
        if (this._lastPick && now - this._lastPick < 600) { return; }
        this._lastPick = now;
        this.position = { label: '地图选点', lat: lat, lng: lng, real: false };
        this.phase = 'LOCATING';
        var self = this;
        this.reload().then(function () {
          self.flash('已定位到地图选点', 'ok');
        });
      },

      /* ---------------- 筛选 ---------------- */
      setRadius: function (r) {
        if (this.filters.radius === r) { return; }
        this.filters.radius = r;
        if (this._circle) { this._circle.setRadius(r); }
        this.reload();
      },

      /* ---------------- 地图 ---------------- */
      loadMap: function () {
        var self = this;
        AmapLoader.load().then(function (AMap) {
          self._AMap = AMap;
          var c = Coord.wgs84ToGcj02(self.position.lng, self.position.lat);
          self._map = new AMap.Map('map', {
            zoom: 13, center: c, viewMode: '2D',
            mapStyle: 'amap://styles/whitesmoke',
            doubleClickZoom: false      // 双击留给「切换定位」，否则会顺带放大一屏
          });
          self._circle = new AMap.Circle({
            center: c,
            radius: self.filters.radius,
            strokeColor: '#3B82F6',
            strokeWeight: 2,
            strokeOpacity: .9,
            strokeDasharray: [8, 8],
            fillColor: '#3B82F6',
            fillOpacity: .08,
            bubble: true        // 5km 圈会盖住大半个地图，必须让点击穿透到地图
          });
          self._me = new AMap.CircleMarker({
            center: c, radius: 7,
            strokeColor: '#fff', strokeWeight: 2,
            fillColor: '#2b6ef2', fillOpacity: 1, zIndex: 120,
            bubble: true
          });
          self._map.add([self._circle, self._me]);
          self.mapOk = true;
          self.updateMarkers();
          // 缩放后重新按屏幕网格聚合
          self._map.on('zoomend', function () { self.updateMarkers(); });
          // 选点模式：点地图任意位置 -> 设为我的定位（GCJ-02 转回 WGS-84 再请求）
          // 双击地图空白处 = 切换定位（单击太容易误触，只用双击）
          self._map.on('dblclick', function (e) {
            var wgs = Coord.gcj02ToWgs84(e.lnglat.getLng(), e.lnglat.getLat());
            self.pickPoint(wgs[1], wgs[0]);
          });
          // 兜底：覆盖物（5km 圈、marker）可能吃掉事件，再挂一个原生 dblclick。
          // 点在商家气泡/聚合点上不算（那是「看这家店」），靠 closest 排除。
          var mapEl = document.getElementById('map');
          if (mapEl && self._map.containerToLngLat) {
            mapEl.addEventListener('dblclick', function (e) {
              var t = e.target;
              if (t && t.closest && t.closest('.amap-marker')) { return; }
              try {
                var rect = mapEl.getBoundingClientRect();
                var lnglat = self._map.containerToLngLat(
                  new AMap.Pixel(e.clientX - rect.left, e.clientY - rect.top));
                if (!lnglat) { return; }
                var wgs = Coord.gcj02ToWgs84(lnglat.getLng(), lnglat.getLat());
                self.pickPoint(wgs[1], wgs[0]);
              } catch (err) { /* 换算失败就交给地图事件 */ }
            });
          }
        }).catch(function (e) {
          self.mapOk = false;
          self.mapError = (e && e.message === 'NO_KEY')
            ? '地图未配置 Key，'
            : '地图加载失败，';
        });
      },

      centerMap: function () {
        if (!this._map || !this.position) { return; }
        var c = Coord.wgs84ToGcj02(this.position.lng, this.position.lat);
        this._map.setCenter(c);
        if (this._me) { this._me.setCenter(c); }
        if (this._circle) { this._circle.setCenter(c); }
      },

      updateMarkers: function () {
        if (!this._map || !this._AMap) { return; }
        var self = this;
        var AMap = this._AMap;
        if (this._markers) {
          this._map.remove(this._markers);
        }
        this._markers = [];

        // 按屏幕网格聚合：5km 内几百家店平铺会糊成一片。
        // 不用 AMap.MarkerCluster 插件是因为它只吃 {lnglat} 数据、点不了商家卡片；
        // 自己按像素网格分桶，点多的格子画一个数字气泡，点少的格子保留商家气泡。
        var zoom = this._map.getZoom();
        var grid = zoom >= 16 ? 48 : 64;
        var buckets = {};
        this.visibleStores.forEach(function (s) {
          var gcj = Coord.wgs84ToGcj02(s.store.lng, s.store.lat);
          var px = self._map.lngLatToContainer(new AMap.LngLat(gcj[0], gcj[1]));
          var key = Math.floor(px.getX() / grid) + ':' + Math.floor(px.getY() / grid);
          (buckets[key] = buckets[key] || []).push({ s: s, gcj: gcj });
        });

        Object.keys(buckets).forEach(function (key) {
          var list = buckets[key];
          if (list.length === 1) {
            var one = list[0];
            var marker = new AMap.Marker({
              position: one.gcj,
              anchor: 'bottom-center',
              extData: { id: one.s.store.id },
              content: self.pinHtml(one.s)
            });
            marker.on('click', function () { self.highlightStore(one.s.store.id); });
            self._markers.push(marker);
            return;
          }
          var lng = 0, lat = 0;
          list.forEach(function (x) { lng += x.gcj[0]; lat += x.gcj[1]; });
          var center = [lng / list.length, lat / list.length];
          var cluster = new AMap.Marker({
            position: center,
            anchor: 'center',
            zIndex: 100,
            extData: { cluster: true },
            content: '<div class="pin cluster">' + list.length + '</div>'
          });
          cluster.on('click', function () {
            self._map.setZoomAndCenter(Math.min(18, self._map.getZoom() + 2), center);
          });
          self._markers.push(cluster);
        });

        if (this._markers.length) {
          this._map.add(this._markers);
        }
      },

      pinHtml: function (s) {
        var active = this.highlightId === s.store.id ? ' active' : '';
        return '<div class="pin' + active + '">' + s.coupons.length + ' 券</div>';
      },

      /** 点 marker -> 高亮卡片并滚动过去；目标在没展开的页里就先展开 */
      highlightStore: function (id) {
        var list = this.visibleStores;
        for (var i = 0; i < list.length; i++) {
          if (list[i].store.id === id && i >= this.visibleCount) {
            this.visibleCount = Math.ceil((i + 1) / PAGE_SIZE) * PAGE_SIZE;
            break;
          }
        }
        this.highlightId = id;
        this.refreshPins();
        var self = this;
        this.$nextTick(function () {
          var el = self._cardRefs && self._cardRefs[id];
          if (el && el.scrollIntoView) {
            el.scrollIntoView({ behavior: 'smooth', block: 'center' });
          }
        });
      },

      refreshPins: function () {
        if (!this._markers) { return; }
        var self = this;
        this._markers.forEach(function (m) {
          var meta = m.getExtData() || {};
          if (meta.cluster || meta.id === undefined) { return; }   // 聚合点不参与单店高亮
          var s = self.stores.filter(function (x) { return x.store.id === meta.id; })[0];
          if (s) { m.setContent(self.pinHtml(s)); }
        });
      },

      setCardRef: function (id, el) {
        if (!this._cardRefs) { this._cardRefs = {}; }
        if (el) { this._cardRefs[id] = el; } else { delete this._cardRefs[id]; }
      },

      /** 列表滚动 -> 反向高亮 marker（没有地图就不做，否则纯视觉噪音） */
      observeCards: function () {
        var self = this;
        if (!this.mapOk) { return; }
        if (!('IntersectionObserver' in window) || !this._cardRefs) { return; }
        if (this._io) { this._io.disconnect(); }
        // root 必须指向列表容器：页面本身不滚了，再用 viewport 当 root 永远判不准
        var root = this.$refs.listScroll || null;
        this._io = new IntersectionObserver(function (entries) {
          entries.forEach(function (e) {
            if (e.isIntersecting) {
              var id = Number(e.target.getAttribute('data-store-id'));
              if (id) {
                self.highlightId = id;
                self.refreshPins();
              }
            }
          });
        }, { root: root, rootMargin: '-45% 0px -45% 0px' });
        Object.keys(this._cardRefs).forEach(function (id) {
          self._io.observe(self._cardRefs[id]);
        });
      },

      /* ---------------- 领券 ---------------- */
      claim: function (s, cp) {
        var self = this;
        if (cp.claimed || this.claiming[cp.id]) { return; }
        this.claiming[cp.id] = true;
        var p = this.position;
        api('/api/coupons/' + cp.id + '/claim?lat=' + p.lat + '&lng=' + p.lng, { method: 'POST' })
          .then(function (res) {
            self.claiming[cp.id] = false;
            if (res.code === 0 || res.code === 4001) {
              // 一张券全店通用：同券在其它门店卡片里也一起置灰，并记住是在哪家店领的
              self.markClaimed(cp.id, s.store);
              self.flash(res.code === 0 ? '领取成功，到店出示即可' : '你已经领过这张券了',
                res.code === 0 ? 'ok' : 'err');
            } else {
              self.flash(res.message || '领取失败', 'err');
              if (res.code === 4003) { self.reload(); }   // 下架了，刷新列表
            }
          })
          .catch(function () {
            self.claiming[cp.id] = false;
            self.flash('网络异常，稍后再试', 'err');
          });
      },

      markClaimed: function (couponId, store) {
        this.stores.forEach(function (s) {
          s.coupons.forEach(function (c) {
            if (c.id === couponId) {
              c.claimed = true;
              c.claimedStoreId = store.id;
              c.claimedStoreName = store.name;
            }
          });
        });
      },

      /** 这张券是在「别的门店」领的 -> 给一句说明，免得以为领了多张 */
      otherStoreClaim: function (s) {
        for (var i = 0; i < s.coupons.length; i++) {
          var c = s.coupons[i];
          if (c.claimed && c.claimedStoreId && c.claimedStoreId !== s.store.id) {
            var name = c.claimedStoreName || '其他门店';
            return '已在「' + name + '」领过这张券 · 全部门店可用，不能重复领';
          }
        }
        return '';
      },

      /* ---------------- 展示 ---------------- */
      distText: function (s) {
        var m = s.distanceMeters || 0;
        if (m <= 100) { return '就在附近'; }
        return (m / 1000).toFixed(1) + 'km';
      },

      couponValue: function (c) {
        if (c.type === 'DISCOUNT') {
          return (Math.round(Number(c.discountRate || 1) * 100) / 10) + '折';
        }
        return Number(c.discountAmount) + '元';
      },

      couponCond: function (c) {
        if (c.type === 'DISCOUNT') { return ''; }
        return ' 满' + Number(c.thresholdAmount) + '可用';
      },

      flash: function (msg, type) {
        var self = this;
        this.toast = { msg: msg, type: type || 'ok' };
        clearTimeout(this._t);
        this._t = setTimeout(function () { self.toast = null; }, 2000);
      }
    },

    mounted: function () {
      var self = this;
      this._cardRefs = {};
      this._markers = [];
      this.usePreset(PRESETS[0], true).then(function () {
        self.loadMap();                         // 地图和列表互不阻塞
      });
      setTimeout(function () { self.tryGeolocate(false); }, 400);
    }
  }).mount('#app');
})();
