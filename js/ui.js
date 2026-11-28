// ---------- hand-drawn UI widgets (canvas) ----------
import { input } from './input.js';
import { sfx } from './audio.js';
import { INK, PAPER, ACCENT, GOLD, text, inkRect, FONT_T, FONT_H, jit } from './draw.js';
import { clamp, damp } from './util.js';

export class Menu {
  constructor(items, o = {}) {
    this.items = items; // {label, x,y,w,h, onClick, disabled, sub, color}
    this.focus = o.focus || 0; this.vertical = o.vertical ?? true; this.cols = o.cols || 1;
    this.hover = items.map(() => 0);
    this.onBack = o.onBack;
    this.enabled = true;
    this.lastMouse = -1;
  }
  update(dt) {
    if (!this.enabled) return;
    const n = this.items.length; if (!n) return;
    const prev = this.focus;
    const step = (d) => { let f = this.focus; for (let i = 0; i < n; i++) { f = (f + d + n) % n; if (!this.items[f].hidden) break; } this.focus = f; };
    if (this.cols > 1) {
      if (input.pressed('right')) step(1); if (input.pressed('left')) step(-1);
      if (input.pressed('down')) { const f = this.focus + this.cols; if (f < n) this.focus = f; }
      if (input.pressed('up')) { const f = this.focus - this.cols; if (f >= 0) this.focus = f; }
    } else if (this.vertical) { if (input.pressed('down')) step(1); if (input.pressed('up')) step(-1); }
    else { if (input.pressed('right')) step(1); if (input.pressed('left')) step(-1); }
    // mouse
    const m = input.mouse;
    let over = -1;
    this.items.forEach((it, i) => { if (!it.hidden && m.x > it.x && m.x < it.x + it.w && m.y > it.y && m.y < it.y + it.h) over = i; });
    if (over >= 0 && (m.moved || m.pressed)) this.focus = over;
    if (this.focus !== prev) sfx('uiMove');
    const it = this.items[this.focus];
    if ((input.pressed('confirm') || (m.pressed && over === this.focus)) && it && !it.hidden) {
      if (it.disabled) sfx('deny'); else { sfx('ui'); it.press = 1; it.onClick && it.onClick(it); }
    }
    if (input.pressed('back') && this.onBack && !input.pressed('confirm')) { sfx('uiBack'); this.onBack(); }
    this.items.forEach((it, i) => { this.hover[i] = damp(this.hover[i], i === this.focus ? 1 : 0, 18, dt); if (it.press) it.press = Math.max(0, it.press - dt * 5); });
  }
  draw(ctx) {
    this.items.forEach((it, i) => { if (!it.hidden) (it.draw || drawButton)(ctx, it, this.hover[i], i === this.focus, i); });
  }
}

export function drawButton(ctx, it, h, focused, i) {
  const lift = h * 4 - (it.press || 0) * 4;
  const x = it.x, y = it.y - lift;
  ctx.save();
  const big = it.big;
  inkRect(ctx, x, y, it.w, it.h, { fill: it.disabled ? '#e9e8e2' : focused ? (it.color || INK) : PAPER, lw: big ? 4 : 3, seed: i * 13 + 1, shadow: 4 + lift, r: 10 });
  const col = focused ? (it.color ? INK : PAPER) : (it.disabled ? '#9b9a94' : INK);
  if (it.icon) it.icon(ctx, x + it.h * 0.55, y + it.h / 2, it.h * 0.6, focused);
  text(ctx, it.label, x + it.w / 2 + (it.icon ? it.h * 0.25 : 0), y + it.h / 2 + 1, it.size || (big ? 34 : 26), { font: big ? FONT_T : FONT_H, color: col, wobble: focused ? 1 : 0, seed: i * 5 });
  if (it.sub) text(ctx, it.sub, x + it.w - 14, y + it.h / 2 + 1, 20, { align: 'right', color: focused ? (it.color ? INK : GOLD) : '#77766f' });
  ctx.restore();
}

export function keycap(ctx, label, x, y, o = {}) {
  ctx.save();
  ctx.font = `20px ${FONT_H}`;
  const w = Math.max(32, ctx.measureText(label).width + 18);
  inkRect(ctx, x - w / 2, y - 16, w, 32, { fill: o.fill || PAPER, lw: 2.5, seed: label.length * 7 + x, shadow: 3, r: 6 });
  text(ctx, label, x, y + 1, 19, { color: INK });
  ctx.restore();
  return w;
}

export function slider(ctx, x, y, w, v, focused, seed = 0) {
  inkRect(ctx, x, y - 7, w, 14, { fill: PAPER, lw: 2.5, seed, r: 7 });
  if (v > 0.01) inkRect(ctx, x + 2, y - 5, (w - 4) * v, 10, { fill: focused ? ACCENT : INK, lw: 0, seed: seed + 3, r: 5 });
  ctx.save(); ctx.beginPath(); ctx.arc(x + w * v, y, focused ? 13 : 11, 0, Math.PI * 2); ctx.fillStyle = PAPER; ctx.fill(); ctx.lineWidth = 3; ctx.strokeStyle = INK; ctx.stroke(); ctx.restore();
}
