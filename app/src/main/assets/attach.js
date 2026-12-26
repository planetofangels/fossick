(() => {
  if (window.__circle) return;
  window.__circle = true;
  const image = '__IMAGE__';
  const bytes = Uint8Array.from(atob(image), (c) => c.charCodeAt(0));
  const prompt = __PROMPT__;
  const model = __MODEL__.trim().toLowerCase();
  let attached = !image, filled = false, tries = 0, picking = model ? 0 : 99;
  const words = __WORDS__;
  const label = (e) => (e.innerText || '').trim().toLowerCase();
  // Duck.ai forgets the model between visits. Gives up after a few tries and keeps its default.
  const pickModel = () => {
    const current = [...document.querySelectorAll('button')].find((b) => (/luna|haiku|gpt|mistral|gemma|claude|mini|oss/.test(label(b)) || words.some((w) => label(b).includes(w))) && label(b).length < 30);
    if (!current) return tries > 30;
    if (label(current).includes(model) || model.includes(label(current))) return true;
    if (++picking > 8) return true;
    const option = [...document.querySelectorAll('li,label,button,[role=option],[role=menuitemradio],[role=radio]')]
      .filter((e) => e !== current && label(e).includes(model))
      .sort((a, b) => label(a).length - label(b).length)[0];
    (option || current).click();
    return false;
  };
  const tick = () => {
    if (picking < 9 && !pickModel()) {
      if (++tries < 600) setTimeout(tick, 400);
      return;
    }
    picking = 99;
    const input = [...document.querySelectorAll('input[type=file]')].find((i) => !i.accept || /image|jpe?g/.test(i.accept));
    if (input && !attached) {
      const data = new DataTransfer();
      data.items.add(new File([bytes], 'image.jpg', { type: 'image/jpeg' }));
      input.files = data.files;
      input.dispatchEvent(new Event('change', { bubbles: true }));
      attached = true;
    }
    const box = document.querySelector('textarea');
    if (box && !filled) {
      if (!box.value) {
        Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(box, prompt);
        box.dispatchEvent(new Event('input', { bubbles: true }));
      }
      filled = true;
    }
    if (!(attached && filled) && ++tries < 600) setTimeout(tick, 500);
  };
  tick();
})();
