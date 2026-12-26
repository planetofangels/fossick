(() => {
  if (window.__brave || location.pathname !== '/ask') return;
  window.__brave = true;
  const image = '__IMAGE__', prompt = __PROMPT__;
  const shown = () => document.querySelector('form img, img[src^="blob:"], img[src^="data:image/jpeg"]');
  let tries = 0;
  const attach = () => {
    const input = document.querySelector('input[type=file][accept*=image]'), text = document.querySelector('#tap-input-field');
    if (input && text) {
      if (!text.value) {
        Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(text, prompt);
        text.dispatchEvent(new Event('input', { bubbles: true }));
      }
      if (shown()) return;
      const bytes = Uint8Array.from(atob(image), (c) => c.charCodeAt(0)), data = new DataTransfer();
      data.items.add(new File([bytes], 'image.jpg', { type: 'image/jpeg' }));
      input.files = data.files;
      input.dispatchEvent(new Event('change', { bubbles: true }));
    }
    // the page may not listen yet
    if (++tries < 8) setTimeout(attach, 1200);
  };
  setTimeout(attach, 400);
})();
