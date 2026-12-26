(() => {
  if (window.__look) return;
  window.__look = true;
  const style = document.createElement('style');
  style.textContent = `[data-testid="duckai-top-toolbar"], [data-testid="duckai-tos-inline-disclaimer"],
    button[aria-label="Show sidebar"], button[aria-label="Open settings"], button[aria-label="Delete chat"], button[aria-label^="New chat" i],
    aside:has(a[target="_blank"]), [role="note"]:has(a[href*="ai-chat-privacy"]),
    .circle-hide { display: none !important }`;
  document.documentElement.append(style);
  const hide = (e) => e && e.classList.add('circle-hide');
  const notice = /zero provider visibility|zero data retention|anonymi[sz]ed by d|anonymi[sz]es your chats|automatically scanned for illegal/i;
  let queued = false;
  const run = () => {
    queued = false;
    const title = [...document.querySelectorAll('h1')].find((h) => /^Duck\.ai/.test(h.innerText));
    if (title) hide(title.parentElement);
    for (const t of document.querySelectorAll('[role=tablist], [id$="-tablist"], [id*="-tab-how-duckai"]')) hide(t.closest('[id$="-tablist"]')?.parentElement || t);
    for (const b of document.querySelectorAll('button')) if (/^(new|new chat|voice chat)$/i.test(b.innerText.trim())) hide(b);
    // the line about privacy above a chat, whatever the language
    for (const b of document.querySelectorAll('div > span > button[type=button]')) {
      const span = b.parentElement;
      if (/DuckDuckGo/.test(span.textContent) && span.textContent.length < 260 && span.parentElement.childElementCount === 2) hide(span.parentElement);
    }
    for (const e of document.querySelectorAll('p, span, button, a')) {
      const text = e.textContent;
      if (text.length < 260 && notice.test(text)) {
        const p = e.parentElement;
        hide(e.closest('button') || (p && p.textContent.length < text.length + 12 ? p : e));
      }
    }
  };
  run();
  new MutationObserver(() => { if (!queued) { queued = true; setTimeout(run, 150); } }).observe(document.documentElement, { childList: true, subtree: true });
})();
