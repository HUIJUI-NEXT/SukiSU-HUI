/*
 * Ambient field: drifting particles plus a slow breathing ring, drawn on one canvas.
 *
 * Same philosophy as the app: one draw loop, no DOM nodes, nothing allocated per particle.
 * Particle positions are a pure function of the clock and a golden-ratio seed, so the field looks
 * scattered without a table and the page costs no layout work while it idles.
 *
 * Respects prefers-reduced-motion and the Page Visibility API: the loop stops entirely when the
 * tab is hidden, so a background tab is not burning frames.
 */
(() => {
  const canvas = document.getElementById('field');
  if (!canvas) return;

  const ctx = canvas.getContext('2d', { alpha: true });
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (reduce) { canvas.remove(); return; }

  const COUNT = 44;
  const PERIOD = 26000;
  const GOLDEN = 0.6180339887;

  let w = 0, h = 0, dpr = 1;

  function resize() {
    dpr = Math.min(window.devicePixelRatio || 1, 2);
    w = canvas.clientWidth;
    h = canvas.clientHeight;
    canvas.width = Math.floor(w * dpr);
    canvas.height = Math.floor(h * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  let raf = 0;
  let start = performance.now();

  function frame(now) {
    const t = ((now - start) % PERIOD) / PERIOD;   // 0..1
    ctx.clearRect(0, 0, w, h);

    // Breathing ring near the top centre.
    const cx = w * 0.5, cy = h * 0.18;
    const r = Math.min(w, h) * 0.32;
    const breath = 0.5 + 0.5 * Math.sin(t * Math.PI * 2);
    ctx.beginPath();
    ctx.arc(cx, cy, r * (0.94 + 0.06 * breath), 0, Math.PI * 2);
    ctx.strokeStyle = `rgba(57,197,187,${0.05 + 0.05 * breath})`;
    ctx.lineWidth = 1.2;
    ctx.stroke();

    // Particle field.
    for (let i = 0; i < COUNT; i++) {
      const seed = (i + 1) * GOLDEN;
      const bx = ((seed * 7.31) % 1) * w;
      const by = ((seed * 13.77) % 1) * h;
      const phase = (t + seed) % 1;
      const x = bx + Math.sin(phase * Math.PI * 2 + seed * 12) * w * 0.02;
      const y = by - phase * h * 0.07;
      const twinkle = 0.25 + 0.75 * ((Math.sin(phase * Math.PI * 6 + seed * 9) + 1) / 2);
      const rad = 0.7 + seed * 2.0;
      ctx.beginPath();
      ctx.arc(x, y, rad, 0, Math.PI * 2);
      ctx.fillStyle = `rgba(0,229,192,${0.10 * twinkle})`;
      ctx.fill();
    }

    raf = requestAnimationFrame(frame);
  }

  function play() {
    if (!raf) raf = requestAnimationFrame(frame);
  }
  function stop() {
    if (raf) { cancelAnimationFrame(raf); raf = 0; }
  }

  document.addEventListener('visibilitychange', () => {
    if (document.hidden) stop(); else { start = performance.now() - 1; play(); }
  });

  window.addEventListener('resize', resize, { passive: true });

  resize();
  play();
})();

/* Reveal cards as they scroll into view. One IntersectionObserver, no scroll handler. */
(() => {
  const targets = document.querySelectorAll('.card, .palette, .qr');
  if (!targets.length) return;

  if (!('IntersectionObserver' in window) ||
      window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    return;
  }

  targets.forEach((el, i) => {
    el.style.opacity = '0';
    el.style.transform = 'translateY(16px)';
    el.style.transition = `opacity .5s ease ${(i % 6) * 60}ms, transform .5s cubic-bezier(.22,0,.18,1) ${(i % 6) * 60}ms`;
  });

  const io = new IntersectionObserver((entries) => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue;
      entry.target.style.opacity = '1';
      entry.target.style.transform = 'translateY(0)';
      io.unobserve(entry.target);
    }
  }, { rootMargin: '0px 0px -12% 0px', threshold: 0.08 });

  targets.forEach(el => io.observe(el));
})();
