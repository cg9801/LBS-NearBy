
(function (global) {
  'use strict';

  var SCRIPT_ID = 'amap-sdk';
  var TIMEOUT_MS = 8000;

  function load() {
    return new Promise(function (resolve, reject) {
      var cfg = global.LBS_AMAP || {};
      if (!cfg.key) {
        reject(new Error('NO_KEY'));
        return;
      }
      if (global.AMap && global.AMap.Map) {
        resolve(global.AMap);
        return;
      }

      // 安全密钥必须在引入 SDK 之前写好（顺序反了会鉴权失败）
      if (cfg.securityJsCode) {
        global._AMapSecurityConfig = { securityJsCode: cfg.securityJsCode };
      }

      var settled = false;
      function done(fn, arg) {
        if (settled) { return; }
        settled = true;
        clearTimeout(timer);
        fn(arg);
      }

      var timer = setTimeout(function () {
        done(reject, new Error('TIMEOUT'));
      }, TIMEOUT_MS);

      global._amapInit = function () {
        if (global.AMap && global.AMap.Map) {
          done(resolve, global.AMap);
        } else {
          done(reject, new Error('SDK_INVALID'));
        }
      };

      var old = document.getElementById(SCRIPT_ID);
      if (old) { old.parentNode.removeChild(old); }

      var s = document.createElement('script');
      s.id = SCRIPT_ID;
      s.async = true;
      s.src = 'https://webapi.amap.com/maps?v=2.0&key=' + encodeURIComponent(cfg.key)
        + '&plugin=AMap.Scale,AMap.ToolBar&callback=_amapInit';
      s.onerror = function () { done(reject, new Error('SCRIPT_ERROR')); };
      document.head.appendChild(s);
    });
  }

  global.AmapLoader = { load: load };
})(window);
