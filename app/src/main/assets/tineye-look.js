(() => {
  if (window.__look || !location.pathname.startsWith('/search')) return;
  window.__look = true;
  const style = document.createElement('style');
  style.textContent = 'header.header-gradient-bg, #app > .fixed.bottom-0 { display: none !important }';
  document.documentElement.append(style);
})();
