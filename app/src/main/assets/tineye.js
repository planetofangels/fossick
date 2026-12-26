(() => {
  if (window.__circle || !/^\/?$/.test(location.pathname)) return;
  window.__circle = true;
  let tries = 0;
  const tick = () => {
    const input = document.querySelector('#upload-box, input[type=file]');
    if (!input) { if (++tries < 100) setTimeout(tick, 200); return; }
    const data = new DataTransfer();
    data.items.add(new File([Uint8Array.from(atob('__IMAGE__'), (c) => c.charCodeAt(0))], 'image.jpg', { type: 'image/jpeg' }));
    input.files = data.files;
    input.dispatchEvent(new Event('change', { bubbles: true }));
  };
  setTimeout(tick, 600);
})();
