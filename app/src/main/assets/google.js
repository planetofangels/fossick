(() => {
  if (window.__circle) return;
  window.__circle = true;
  const style = document.createElement('style');
  // top bar, and the cookie question (hidden, not answered)
  style.textContent = '#qslc, #xe7COe, #KjcHPc { display: none !important } html, body { overflow: auto !important; position: static !important }';
  document.documentElement.append(style);
  const picture = 'data:image/jpeg;base64,__IMAGE__';
  const run = () => {
    const button = document.querySelector('#W0wltc, #L2AGLb');
    const dialog = button && (button.closest('[role=dialog]') || button.closest('#CXQnmb'));
    if (dialog) dialog.style.setProperty('display', 'none', 'important');
    // Google's own preview needs cookies from a second site, so show the local picture
    for (const i of document.querySelectorAll('img[src^="https://lens.usercontent.google.com/image"]')) i.src = picture;
  };
  run();
  new MutationObserver(run).observe(document.documentElement, { childList: true, subtree: true });
})();
