(() => {
  if (window.__look) return;
  window.__look = true;
  const style = document.createElement('style');
  // top bars and the notice that covers the text box
  style.textContent = '.ask-mobile-topbar, .ask-left-header, .ask-center-header, .toast:has(#usage-metrics-notice) { display: none !important }';
  document.documentElement.append(style);
})();
