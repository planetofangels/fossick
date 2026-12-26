(() => {
  if (window.__cookies) return;
  window.__cookies = true;
  // the cookie questions of Bing and Yandex (hidden, not answered)
  const style = document.createElement('style');
  style.textContent = '#bnp_container, #bnp_cookie_banner, .bnp_overlay_wrapper, [class*="gdpr-popup"], [id*="gdpr-popup"] { display: none !important } html, body { overflow: auto !important }';
  document.documentElement.append(style);
})();
