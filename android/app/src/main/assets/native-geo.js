// Sostituisce la posizione del browser con il GPS vero del tablet (letto dall'APK).
// Il sito usa navigator.geolocation come sempre: non va modificato.
(function () {
  if (window.__nativeGeoInstalled || !window.AndroidGeo) return;
  window.__nativeGeoInstalled = true;

  var last = null, lastErr = null, watchers = {}, waiting = [], nextId = 1;

  function makePos(p) {
    return {
      coords: {
        latitude: p.lat, longitude: p.lng, accuracy: p.acc,
        altitude: p.alt, altitudeAccuracy: null,
        heading: p.heading, speed: p.speed
      },
      timestamp: p.ts
    };
  }
  function makeErr(code, msg) {
    return { code: code, message: msg, PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 };
  }

  // Chiamate dall'APK
  window.__nativeGeo = function (p) {
    last = p; lastErr = null;
    var pos = makePos(p);
    Object.keys(watchers).forEach(function (id) { try { watchers[id].ok(pos); } catch (e) {} });
    var w = waiting; waiting = [];
    w.forEach(function (x) { clearTimeout(x.t); try { x.ok(pos); } catch (e) {} });
  };
  window.__nativeGeoError = function (code, msg) {
    lastErr = makeErr(code, msg);
    Object.keys(watchers).forEach(function (id) { var f = watchers[id].err; if (f) try { f(lastErr); } catch (e) {} });
    var w = waiting; waiting = [];
    w.forEach(function (x) { clearTimeout(x.t); if (x.err) try { x.err(lastErr); } catch (e) {} });
  };

  var geo = {
    getCurrentPosition: function (ok, err, opt) {
      opt = opt || {};
      var maxAge = typeof opt.maximumAge === 'number' ? opt.maximumAge : 0;
      if (last && (Date.now() - last.ts) <= Math.max(maxAge, 5000)) { setTimeout(function () { ok(makePos(last)); }, 0); return; }
      try { AndroidGeo.start(); } catch (e) {}
      var timeout = typeof opt.timeout === 'number' && opt.timeout !== Infinity ? opt.timeout : 60000;
      var x = { ok: ok, err: err };
      x.t = setTimeout(function () {
        waiting = waiting.filter(function (y) { return y !== x; });
        if (last && err == null) { ok(makePos(last)); return; }
        if (err) err(makeErr(3, 'Timeout'));
      }, timeout);
      waiting.push(x);
    },
    watchPosition: function (ok, err) {
      var id = nextId++;
      watchers[id] = { ok: ok, err: err };
      try { AndroidGeo.start(); } catch (e) {}
      if (last) setTimeout(function () { if (watchers[id]) ok(makePos(last)); }, 0);
      else if (lastErr && err) setTimeout(function () { if (watchers[id]) err(lastErr); }, 0);
      return id;
    },
    clearWatch: function (id) { delete watchers[id]; }
  };

  try {
    Object.defineProperty(navigator, 'geolocation', { value: geo, configurable: true });
  } catch (e) {
    try { navigator.geolocation.getCurrentPosition = geo.getCurrentPosition;
          navigator.geolocation.watchPosition = geo.watchPosition;
          navigator.geolocation.clearWatch = geo.clearWatch; } catch (e2) {}
  }
  try { AndroidGeo.start(); } catch (e) {}
})();
