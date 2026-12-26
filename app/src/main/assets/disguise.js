(() => {
  const same = (proto, name, value) => {
    const own = Object.getOwnPropertyDescriptor(proto, name);
    if (own && own.get) Object.defineProperty(proto, name, { ...own, get: { [name]() { return value; } }[name] });
  };
  const wrap = (proto, name, make) => {
    if (!proto || typeof proto[name] !== 'function') return;
    const original = proto[name];
    const next = make(original);
    Object.defineProperty(next, 'name', { value: name });
    Object.defineProperty(next, 'length', { value: original.length });
    proto[name] = next;
  };
  // the most ordinary Android phone
  same(Navigator.prototype, 'hardwareConcurrency', 8);
  same(Navigator.prototype, 'deviceMemory', 8);
  same(Navigator.prototype, 'maxTouchPoints', 5);
  same(Navigator.prototype, 'platform', 'Linux armv81');
  for (const [k, v] of Object.entries({ width: 412, height: 915, availWidth: 412, availHeight: 915, colorDepth: 24, pixelDepth: 24 })) same(Screen.prototype, k, v);
  same(window, 'devicePixelRatio', 2.625);
  same(window, 'outerWidth', 412);
  same(window, 'outerHeight', 915);
  if (window.BatteryManager) {
    same(BatteryManager.prototype, 'level', 1);
    same(BatteryManager.prototype, 'charging', true);
    same(BatteryManager.prototype, 'chargingTime', 0);
    same(BatteryManager.prototype, 'dischargingTime', Infinity);
  }
  if (window.NetworkInformation) {
    same(NetworkInformation.prototype, 'type', 'wifi');
    same(NetworkInformation.prototype, 'effectiveType', '4g');
    same(NetworkInformation.prototype, 'rtt', 50);
    same(NetworkInformation.prototype, 'downlink', 10);
    same(NetworkInformation.prototype, 'downlinkMax', Infinity);
  }
  // graphics chip
  for (const gl of [window.WebGLRenderingContext, window.WebGL2RenderingContext]) {
    wrap(gl && gl.prototype, 'getParameter', (original) => function (p) {
      if (p === 0x9245) return 'WebKit';
      if (p === 0x9246) return 'WebKit WebGL';
      return original.apply(this, arguments);
    });
  }
  // canvas and audio: tiny changes, different on every search
  const seed = crypto.getRandomValues(new Uint32Array(1))[0];
  const noise = (data) => {
    let x = seed || 1;
    for (let i = 0; i < data.length; i += 4) {
      x ^= x << 13; x ^= x >>> 17; x ^= x << 5;
      if ((x & 63) === 0 && data[i + 3] === 255) data[i + (x >>> 8 & 1)] ^= 1;
    }
  };
  const read = CanvasRenderingContext2D.prototype.getImageData;
  const copy = (canvas) => {
    const c = document.createElement('canvas');
    c.width = canvas.width; c.height = canvas.height;
    if (!c.width || !c.height || c.width * c.height > 4e6) return canvas;
    const x = c.getContext('2d');
    x.drawImage(canvas, 0, 0);
    const pixels = read.call(x, 0, 0, c.width, c.height);
    noise(pixels.data);
    x.putImageData(pixels, 0, 0);
    return c;
  };
  wrap(CanvasRenderingContext2D.prototype, 'getImageData', (original) => function () {
    const pixels = original.apply(this, arguments);
    noise(pixels.data);
    return pixels;
  });
  for (const name of ['toDataURL', 'toBlob']) {
    wrap(HTMLCanvasElement.prototype, name, (original) => function () {
      let from = this;
      try { from = copy(this); } catch (e) { /* a protected canvas throws below as usual */ }
      return original.apply(from, arguments);
    });
  }
  wrap(window.AudioBuffer && AudioBuffer.prototype, 'getChannelData', (original) => function () {
    const data = original.apply(this, arguments);
    if (!this.__n) { Object.defineProperty(this, '__n', { value: 1 }); for (let i = seed % 97; i < data.length; i += 97) data[i] += (seed % 13 - 6) * 1e-8; }
    return data;
  });
})();
