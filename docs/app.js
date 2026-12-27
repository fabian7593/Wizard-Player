// Wizard Player: landing. Without JavaScript the page still reads whole and every link works.
(() => {
  const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const $ = (s, e = document) => e.querySelector(s);
  const $$ = (s, e = document) => [...e.querySelectorAll(s)];

  // Copy buttons
  $$("[data-copy]").forEach((button) => {
    const label = button.textContent;
    button.addEventListener("click", async () => {
      const source = document.getElementById(button.dataset.copy);
      try {
        await navigator.clipboard.writeText(source.textContent);
        button.textContent = button.dataset.done;
        setTimeout(() => { button.textContent = label; }, 2000);
      } catch {
        // No permission to copy: leave the text selected, ready for Ctrl + C
        getSelection().selectAllChildren(source);
      }
    });
  });

  // The TV clip: it can always be paused, and it waits when the visitor asked for less motion
  const clip = $("#clip");
  const pause = $("#pause");
  if (clip && pause) {
    const paint = () => { pause.textContent = clip.paused ? pause.dataset.play : pause.dataset.pause; };
    pause.hidden = false;
    pause.addEventListener("click", () => (clip.paused ? clip.play() : clip.pause()));
    clip.addEventListener("play", paint);
    clip.addEventListener("pause", paint);
    if (calm) { clip.removeAttribute("autoplay"); clip.pause(); }
    paint();
  }

  // Wizard Skull looks at the pointer
  const eyes = $$("#skull .eye");
  if (eyes.length && !calm && matchMedia("(hover: hover)").matches) {
    let waiting = false;
    addEventListener("pointermove", (e) => {
      if (waiting) return;
      waiting = true;
      requestAnimationFrame(() => {
        waiting = false;
        const box = $("#skull").getBoundingClientRect();
        const dx = e.clientX - (box.left + box.width / 2);
        const dy = e.clientY - (box.top + box.height * 0.55);
        const far = Math.max(1, Math.hypot(dx, dy));
        const reach = Math.min(1, far / 260);
        eyes.forEach((eye) => eye.setAttribute("transform", `translate(${398 + (dx / far) * 26 * reach * eye.dataset.side} ${598 + (dy / far) * 15 * reach})`));
      });
    }, { passive: true });
  }

  // The lab: a setting, its real capture and its line of code
  const screen = $("#lab-screen");
  const paintCode = (code) => {
    const out = $("#lab-code");
    out.replaceChildren(...code.split(/(«[^»]*»)/).map((part) => {
      if (!part.startsWith("«")) return document.createTextNode(part);
      const strong = document.createElement("b");
      strong.textContent = part.slice(1, -1);
      return strong;
    }));
  };
  const choose = (input) => {
    screen.src = input.dataset.img;
    screen.alt = input.dataset.alt;
    $("#lab-skull").src = input.dataset.skull;
    $("#lab-line").textContent = input.dataset.line;
    paintCode(input.dataset.code);
  };
  const inputs = $$(".controls input");
  inputs.forEach((input) => input.addEventListener("change", () => choose(input)));
  const first = inputs.find((i) => i.checked);
  if (first) choose(first);
  addEventListener("load", () => inputs.forEach((i) => { new Image().src = i.dataset.img; new Image().src = i.dataset.skull; }));

  // The video loads only when somebody wants it
  const player = $("#player");
  const open = (seconds) => {
    const frame = document.createElement("iframe");
    frame.src = `https://www.youtube-nocookie.com/embed/${player.dataset.video}?autoplay=1&rel=0&start=${seconds}`;
    frame.title = player.dataset.title;
    frame.allow = "autoplay; encrypted-media; picture-in-picture; fullscreen";
    frame.allowFullscreen = true;
    const box = $("#player") || $("#open-player");
    const holder = document.createElement("div");
    holder.className = "player";
    holder.id = "open-player";
    holder.append(frame);
    box.replaceWith(holder);
    frame.focus();
  };
  if (player) {
    const plain = (e) => e.button === 0 && !e.ctrlKey && !e.metaKey && !e.shiftKey;
    player.addEventListener("click", (e) => { if (plain(e)) { e.preventDefault(); open(0); } });
    $$(".chapters a").forEach((a) => a.addEventListener("click", (e) => {
      if (!plain(e)) return;
      e.preventDefault();
      open(a.dataset.at);
      $("#open-player").scrollIntoView({ block: "nearest", behavior: calm ? "auto" : "smooth" });
    }));
  }
})();
