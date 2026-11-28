// ---------- ink drawing toolkit: line boil, blobs, hands, hand-lettering ----------
import { hash2, clamp, TAU, noise1 } from './util.js';

export const INK = '#1c1c1e';
export const PAPER = '#fbfaf6';
export const PAPER2 = '#f1efe7';
export const GREY = '#bdbcb5';
export const LIGHT = '#dcdbd3';
export const ACCENT = '#ff4a3d';
export const GOLD = '#ffc23d';
export const BLUE = '#3d8bff';
export const GREEN = '#33c27a';
export const FONT_T = '"Permanent Marker", "Comic Sans MS", cursive';
export const FONT_H = '"Patrick Hand", "Comic Sans MS", cursive';

export const Boil = { tick: 0, enabled: true, fps: 10 };
export function updateBoil(t) { Boil.tick = Boil.enabled ? Math.floor(t * Boil.fps) : 0; }
export function jit(seed, amp = 1) { return (hash2(seed * 1.731 + 0.13, Boil.tick * 3.17 + 0.71) * 2 - 1) * amp; }

// quadratic-midpoint smooth closed curve through flat point list
export function smoothClosed(p, pts) {
  const n = pts.length / 2;
  const mx = (i) => (pts[2 * (i % n)] + pts[2 * ((i + 1) % n)]) / 2;
  const my = (i) => (pts[2 * (i % n) + 1] + pts[2 * ((i + 1) % n) + 1]) / 2;
  p.moveTo(mx(0), my(0));
  for (let i = 1; i <= n; i++) p.quadraticCurveTo(pts[2 * (i % n)], pts[2 * (i % n) + 1], mx(i), my(i));
  p.closePath();
}

// dense closed Catmull-Rom sampling (curve passes through every control point)
export function catmullClosed(pts, seg = 5) {
  const n = pts.length / 2, out = [];
  const P = (i, k) => pts[2 * (((i % n) + n) % n) + k];
  for (let i = 0; i < n; i++) {
    for (let s = 0; s < seg; s++) {
      const t = s / seg, t2 = t * t, t3 = t2 * t;
      for (let k = 0; k < 2; k++) {
        const p0 = P(i - 1, k), p1 = P(i, k), p2 = P(i + 1, k), p3 = P(i + 2, k);
        out.push(0.5 * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3));
      }
    }
  }
  return out;
}
export function polyPath(d) {
  const p = new Path2D();
  p.moveTo(d[0], d[1]);
  for (let i = 2; i < d.length; i += 2) p.lineTo(d[i], d[i + 1]);
  p.closePath();
  return p;
}
// pen-pressure stroke: width swells and thins along the line like a real marker
export function pressureStroke(ctx, d, lw, seed, closed = true) {
  const n = d.length / 2, run = 3;
  ctx.lineCap = 'round'; ctx.lineJoin = 'round';
  const last = closed ? n : n - 1;
  for (let i = 0; i < last; i += run) {
    const pr = 0.86 + 0.28 * (noise1(i * 0.09 + seed * 0.37) * 0.5 + 0.5) + jit(seed + i, 0.03);
    ctx.lineWidth = lw * pr;
    ctx.beginPath();
    ctx.moveTo(d[2 * i], d[2 * i + 1]);
    for (let k = 1; k <= run && i + k <= last; k++) { const j = (i + k) % n; ctx.lineTo(d[2 * j], d[2 * j + 1]); }
    ctx.stroke();
  }
}

export const SHAPES = {
  // normalized x (-1..1 of half width), y (0..-1 of height), feet at y=0
  // traced from the original sketch (1:1 box, dome peaks slightly toward facing side, flares near the bottom)
  blob: [-0.95, -0.12, -1.0, -0.27, -0.98, -0.40, -0.94, -0.51, -0.88, -0.61, -0.79, -0.70, -0.67, -0.79, -0.50, -0.88, -0.30, -0.95, -0.04, -0.995, 0.22, -1.0, 0.45, -0.98, 0.62, -0.93, 0.75, -0.86, 0.84, -0.76, 0.90, -0.65, 0.95, -0.53, 0.98, -0.42, 1.0, -0.31, 0.99, -0.21, 0.95, -0.12, 0.48, -0.17, 0.0, -0.185, -0.42, -0.16],
  tall: [-0.70, -0.14, -0.86, -0.50, -0.78, -0.84, -0.42, -1.02, 0.02, -1.06, 0.44, -1.0, 0.76, -0.84, 0.86, -0.5, 0.74, -0.14, 0.4, -0.2, 0, -0.21, -0.4, -0.2],
  wide: [-0.92, -0.16, -1.02, -0.40, -0.92, -0.66, -0.58, -0.88, 0.0, -0.96, 0.58, -0.88, 0.92, -0.66, 1.02, -0.40, 0.92, -0.16, 0.45, -0.2, 0, -0.22, -0.45, -0.2],
  spiky: [-0.80, -0.16, -0.97, -0.44, -1.05, -0.62, -0.84, -0.74, -0.80, -0.96, -0.52, -0.92, -0.32, -1.12, -0.08, -0.98, 0.18, -1.14, 0.38, -0.96, 0.70, -1.0, 0.78, -0.76, 1.04, -0.6, 0.94, -0.42, 0.86, -0.16, 0.45, -0.2, 0, -0.21, -0.45, -0.2],
  round: [-0.84, -0.20, -1.0, -0.5, -0.80, -0.86, -0.36, -1.03, 0.1, -1.04, 0.56, -0.92, 0.9, -0.62, 0.96, -0.34, 0.8, -0.16, 0.4, -0.2, 0, -0.22, -0.4, -0.2],
  ghost: [-0.9, -0.05, -0.96, -0.46, -0.84, -0.78, -0.5, -0.98, 0, -1.03, 0.5, -0.98, 0.84, -0.78, 0.96, -0.46, 0.9, -0.05, 0.6, -0.16, 0.32, 0.0, 0.02, -0.16, -0.28, 0.0, -0.6, -0.16],
  crown: [-0.84, -0.16, -0.98, -0.46, -0.9, -0.8, -0.8, -1.12, -0.54, -0.9, -0.28, -1.16, 0, -0.92, 0.28, -1.16, 0.54, -0.9, 0.8, -1.12, 0.9, -0.8, 0.98, -0.46, 0.84, -0.16, 0.45, -0.2, 0, -0.21, -0.45, -0.2],
};

const patterns = {};
export function hatch(ctx, type) {
  if (patterns[type]) return patterns[type];
  const c = document.createElement('canvas');
  const s = type === 'dots' ? 12 : 14;
  c.width = c.height = s;
  const g = c.getContext('2d');
  g.fillStyle = type === 'dark' ? '#55544f' : PAPER; g.fillRect(0, 0, s, s);
  g.strokeStyle = type === 'dark' ? '#3a3936' : '#8e8d86'; g.lineWidth = 1.6; g.lineCap = 'round';
  if (type === 'diag' || type === 'cross' || type === 'dark') {
    g.beginPath(); g.moveTo(-2, s + 2); g.lineTo(s + 2, -2); g.moveTo(-2, 2); g.lineTo(2, -2); g.moveTo(s - 2, s + 2); g.lineTo(s + 2, s - 2); g.stroke();
  }
  if (type === 'cross') { g.beginPath(); g.moveTo(-2, -2); g.lineTo(s + 2, s + 2); g.stroke(); }
  if (type === 'dots') { g.fillStyle = '#8e8d86'; g.beginPath(); g.arc(3, 3, 1.5, 0, TAU); g.arc(9, 9, 1.5, 0, TAU); g.fill(); }
  if (type === 'lines') { g.beginPath(); g.moveTo(0, 4); g.lineTo(s, 4); g.moveTo(0, 11); g.lineTo(s, 11); g.stroke(); }
  if (type === 'grey') { g.fillStyle = '#d6d5cd'; g.fillRect(0, 0, s, s); }
  patterns[type] = ctx.createPattern(c, 'repeat');
  return patterns[type];
}

/**
 * Draw a blob creature body (legs + body + face). Origin = feet center.
 * o: {w,h,sq,lean,facing,legL,legR,legSpread,fill,lw,seed,shape,eyes,ink,noLegs,flash}
 */
export function drawBlob(ctx, o) {
  const w = o.w, h = o.h, hw = w / 2, facing = o.facing || 1;
  const sq = clamp(o.sq || 0, -0.12, 0.36), lean = o.lean || 0;
  const sx = 1 + sq * 0.75, sy = 1 - sq;
  const seed = o.seed || 1, amp = (o.jitter ?? 0.6) * Math.max(0.8, Math.sqrt(w / 74));
  const shape = SHAPES[o.shape || 'blob'];
  const lw = o.lw || 4;
  const ink = o.flash ? PAPER : (o.ink || INK);
  const fill = o.flash ? INK : (o.fill || PAPER);
  // control points: static hand-made wobble + boiling jitter
  const pts = new Array(shape.length);
  for (let i = 0; i < shape.length; i += 2) {
    const nx = shape[i] * facing, ny = shape[i + 1];
    let x = nx * hw * sx, y = ny * h * sy;
    x += lean * -y * facing * 0.38;
    const wob = (hash2(seed, i) * 2 - 1) * 0.35;
    pts[i] = x + wob + jit(seed + i * 3.1, amp);
    pts[i + 1] = y + (hash2(seed + 9, i) * 2 - 1) * 0.25 + jit(seed + i * 5.7, amp * 0.8);
  }
  const bodyD = catmullClosed(pts, 5);
  const parts = [];
  if (!o.noLegs) {
    const spread = (o.legSpread || 0.70) * hw * sx;
    const lh = h * (o.legH || 0.17) * sy, lwid = hw * 0.5 * sx;
    const legOff = [o.legL || [0, 0], o.legR || [0, 0]];
    for (let k = 0; k < 2; k++) {
      const cx = (k === 0 ? -spread : spread) * facing + legOff[k][0] * facing;
      const lift = legOff[k][1];
      const x0 = cx - lwid / 2, x1 = cx + lwid / 2, y0 = -lh - h * 0.12, y1 = -lift;
      const j = (q) => jit(seed + 40 + k * 10 + q, amp * 0.5);
      const lp = [x0 + j(1), y0, x0 + j(2) - 0.5, y1 - lh * 0.45, x0 + 2 + j(3), y1 - 1.5, (x0 + x1) / 2 + j(4), y1 + 0.8 + j(5) * 0.4, x1 - 2 + j(6), y1 - 1.5, x1 + 0.5 + j(7), y1 - lh * 0.45, x1 + j(8), y0];
      parts.push(catmullClosed(lp, 4));
    }
  }
  parts.push(bodyD);
  ctx.lineJoin = 'round'; ctx.lineCap = 'round';
  ctx.strokeStyle = ink;
  parts.forEach((d, i) => pressureStroke(ctx, d, lw * 2, seed + i * 17));
  // a tiny pen lift/overshoot where the stroke started (like the sketch)
  if (!o.noLegs && o.eyes !== false) {
    const bx = pts[0], by = pts[1];
    ctx.lineWidth = lw * 1.1; ctx.beginPath(); ctx.moveTo(bx - facing * 1, by + 2); ctx.lineTo(bx - facing * (3 + jit(seed, 1)), by + 7); ctx.stroke();
  }
  ctx.fillStyle = fill;
  const paths = parts.map(polyPath);
  for (const p of paths) ctx.fill(p);
  if (o.pattern) { ctx.fillStyle = o.pattern; ctx.globalAlpha *= 0.9; ctx.fill(paths[paths.length - 1]); for (let i = 0; i < paths.length - 1; i++) ctx.fill(paths[i]); ctx.globalAlpha /= 0.9; }
  if (o.eyes !== false) drawFace(ctx, o, sx, sy, o.flash ? ink : (o.faceInk || ink));
}

export function drawFace(ctx, o, sx, sy, ink) {
  const w = o.w, h = o.h, hw = w / 2, facing = o.facing || 1;
  const e = o.eyes || {};
  const lean = o.lean || 0;
  const ey = -h * (o.eyeY || 0.54) * sy;
  const lookX = (e.lookX || 0) * 2, lookY = (e.lookY || 0) * 2;
  const baseX = (o.eyeX ?? 0.08) * hw * facing * sx + lean * -ey * facing * 0.38;
  const sp = (o.eyeSpread || 0.21) * hw * sx;
  const er = o.eyeR || 2.4;
  const elw = 2.6 * Math.max(1, er / 2.9);
  ctx.fillStyle = ink; ctx.strokeStyle = ink; ctx.lineWidth = elw; ctx.lineCap = 'round';
  const type = e.type || 'dot';
  for (let k = -1; k <= 1; k += 2) {
    const x = baseX + k * sp + lookX, y = ey + lookY;
    ctx.beginPath();
    if (type === 'blink' || type === 'focus') { ctx.moveTo(x - er * 1.3, y); ctx.lineTo(x + er * 1.3, y); ctx.stroke(); }
    else if (type === 'hurt') { // > <
      const d = -k * facing;
      ctx.moveTo(x - er * 1.2 * d, y - er * 1.2); ctx.lineTo(x + er * 1.2 * d, y); ctx.lineTo(x - er * 1.2 * d, y + er * 1.2); ctx.stroke();
    } else if (type === 'dead') {
      ctx.moveTo(x - er * 1.3, y - er * 1.3); ctx.lineTo(x + er * 1.3, y + er * 1.3); ctx.moveTo(x + er * 1.3, y - er * 1.3); ctx.lineTo(x - er * 1.3, y + er * 1.3); ctx.stroke();
    } else if (type === 'happy') {
      ctx.arc(x, y + er * 0.6, er * 1.3, Math.PI * 1.1, Math.PI * 1.9); ctx.stroke();
    } else if (type === 'big') {
      ctx.arc(x, y, er * 1.7, 0, TAU); ctx.fill();
    } else { ctx.ellipse(x + jit(k * 3 + 1, 0.25), y + jit(k * 5 + 2, 0.25), er * 1.05, er * 0.95, jit(k + 7, 0.4), 0, TAU); ctx.fill(); }
    if (e.brow) { // angry brows
      const bx = x, by = y - er * 3.2;
      ctx.beginPath();
      const inner = k * facing < 0 ? 1 : -1; // inner side lower
      ctx.moveTo(bx - er * 2 * k, by - er * (inner > 0 ? 0.1 : 1.0) * (e.brow));
      ctx.lineTo(bx + er * 2 * k, by + er * (inner > 0 ? 1.0 : 0.1) * (e.brow));
      ctx.lineWidth = elw * 0.92; ctx.stroke();
    }
  }
  if (e.mouth) {
    const mx = baseX + lookX, my = ey + er * 4;
    ctx.beginPath(); ctx.lineWidth = elw * 0.92;
    if (e.mouth === 'o') { ctx.ellipse(mx, my + 2, er * 1.2, er * 1.6, 0, 0, TAU); ctx.stroke(); }
    else if (e.mouth === 'grin') { ctx.moveTo(mx - er * 2.5, my); ctx.quadraticCurveTo(mx, my + er * 2.5, mx + er * 2.5, my); ctx.stroke(); }
    else if (e.mouth === 'teeth') { ctx.moveTo(mx - er * 3, my); ctx.lineTo(mx + er * 3, my); for (let i = -2; i <= 2; i++) { ctx.moveTo(mx + i * er * 1.2, my); ctx.lineTo(mx + i * er * 1.2 + er * 0.6, my + er * 1.4); } ctx.stroke(); }
    else { ctx.moveTo(mx - er * 2, my + 1); ctx.lineTo(mx + er * 2, my); ctx.stroke(); }
  }
}

// ---------- cartoon mitten hands (thumb + 3 stubby fingers) ----------
const FIST = [-0.8, 0.35, -0.84, -0.22, -0.58, -0.6, 0.05, -0.68, 0.6, -0.62, 0.9, -0.36, 0.82, -0.13, 0.96, 0.06, 0.86, 0.25, 0.9, 0.44, 0.68, 0.64, 0.0, 0.7, -0.55, 0.6];
const PALM = [-0.75, 0.5, -0.85, -0.05, -0.6, -0.55, 0.05, -0.62, 0.5, -0.45, 0.58, 0.3, 0.25, 0.62];
function capsule(x1, y1, x2, y2, hw, out = []) {
  const a = Math.atan2(y2 - y1, x2 - x1), n = 5;
  for (let i = 0; i <= n; i++) { const t = a - Math.PI / 2 + (i / n) * Math.PI; out.push(x2 + Math.cos(t) * hw, y2 + Math.sin(t) * hw); }
  for (let i = 0; i <= n; i++) { const t = a + Math.PI / 2 + (i / n) * Math.PI; out.push(x1 + Math.cos(t) * hw, y1 + Math.sin(t) * hw); }
  return out;
}
function scalePts(arr, r, seed, amp) {
  const o = new Array(arr.length);
  for (let i = 0; i < arr.length; i++) o[i] = arr[i] * r + jit(seed + i * 1.7, amp);
  return o;
}
export function drawHand(ctx, x, y, r, o = {}) {
  const vx = o.vx || 0, vy = o.vy || 0;
  const sp = Math.hypot(vx, vy);
  const blur = o.blur ?? 1;
  const st = clamp((sp - 380) / 1700, 0, 1.4) * blur;
  const vang = Math.atan2(vy, vx);
  const lw = (o.lw || 4) * 0.72;
  const ink = o.flash ? PAPER : (o.ink || INK), fill = o.flash ? INK : (o.fill || PAPER);
  const seed = o.seed || 0, amp = 0.3;
  const facing = o.facing || 1;
  const ang = o.ang ?? (facing > 0 ? 0 : Math.PI);
  const pose = o.pose || 'fist';
  ctx.save();
  ctx.translate(x, y);
  // hand-drawn smear ghosts for very fast motion
  if (st > 0.3) {
    for (let i = 3; i >= 1; i--) {
      const k = i / 4;
      ctx.globalAlpha = (o.alpha ?? 1) * 0.26 * (1 - k);
      ctx.fillStyle = ink;
      ctx.beginPath(); ctx.ellipse(-Math.cos(vang) * r * st * 2.2 * k, -Math.sin(vang) * r * st * 2.2 * k, r * (1 - k * 0.3), r * 0.8 * (1 - k * 0.3), vang, 0, TAU); ctx.fill();
    }
  }
  ctx.globalAlpha = o.alpha ?? 1;
  // smear stretch along velocity
  if (st > 0.02) { ctx.rotate(vang); ctx.translate(-r * st * 0.5, 0); ctx.scale(1 + st * 0.85, 1 / (1 + st * 0.3)); ctx.rotate(-vang); }
  ctx.rotate(ang);
  if (Math.cos(ang) < 0) ctx.scale(1, -1); // keep thumb on top
  ctx.strokeStyle = ink; ctx.fillStyle = fill;
  const finish = (dList) => {
    for (let i = 0; i < dList.length; i++) pressureStroke(ctx, dList[i], lw * 2, seed + i * 7);
    ctx.fillStyle = fill;
    for (const d of dList) ctx.fill(polyPath(d));
    if (o.glow) { ctx.globalAlpha = (o.alpha ?? 1) * (o.glowA ?? 0.6); ctx.fillStyle = o.glow; for (const d of dList) ctx.fill(polyPath(d)); ctx.globalAlpha = o.alpha ?? 1; }
  };
  if (pose === 'open') {
    const parts = [catmullClosed(scalePts(PALM, r, seed, amp), 4)];
    for (let i = 0; i < 3; i++) { const yy = (-0.36 + i * 0.36) * r, spread = (i - 1) * 0.16 * r; parts.push(capsule(0.35 * r, yy, 1.12 * r, yy + spread, 0.17 * r)); }
    parts.push(capsule(-0.15 * r, -0.45 * r, 0.2 * r, -1.0 * r, 0.18 * r));
    finish(parts);
  } else if (pose === 'point') {
    const parts = [catmullClosed(scalePts(FIST, r * 0.92, seed, amp), 4), capsule(0.5 * r, -0.3 * r, 1.35 * r, -0.36 * r, 0.17 * r)];
    finish(parts);
  } else {
    finish([catmullClosed(scalePts(FIST, r, seed, amp), 4)]);
    // finger creases
    ctx.lineWidth = lw * 0.8; ctx.lineCap = 'round';
    ctx.beginPath();
    ctx.moveTo(0.8 * r, -0.12 * r); ctx.lineTo(0.6 * r, -0.1 * r);
    ctx.moveTo(0.83 * r, 0.25 * r); ctx.lineTo(0.62 * r, 0.27 * r);
    ctx.stroke();
    // thumb tucked across the front of the fist
    finish([capsule(-0.25 * r, -0.36 * r, 0.42 * r, -0.3 * r, 0.21 * r)]);
  }
  ctx.restore();
}

// ---------- hand-lettering ----------
export function text(ctx, s, x, y, size, o = {}) {
  ctx.save();
  ctx.font = `${o.weight || ''} ${size}px ${o.font || FONT_H}`;
  ctx.textAlign = o.align || 'center';
  ctx.textBaseline = o.base || 'middle';
  if (o.alpha !== undefined) ctx.globalAlpha *= o.alpha;
  if (o.rot) { ctx.translate(x, y); ctx.rotate(o.rot); x = 0; y = 0; }
  if (o.wobble) {
    // per-letter boil
    const chars = [...String(s)];
    const widths = chars.map((c) => ctx.measureText(c).width);
    const tw = widths.reduce((a, b) => a + b, 0) + (o.spacing || 0) * (chars.length - 1);
    let cx = o.align === 'left' ? x : o.align === 'right' ? x - tw : x - tw / 2;
    ctx.textAlign = 'left';
    chars.forEach((c, i) => {
      ctx.save();
      const wy = jit(i * 7.7 + (o.seed || 0), o.wobble * 1.2);
      const wr = jit(i * 3.3 + 11 + (o.seed || 0), o.wobble * 0.035);
      ctx.translate(cx + widths[i] / 2, y + wy); ctx.rotate(wr);
      if (o.outline) { ctx.lineWidth = o.outline; ctx.strokeStyle = o.outlineColor || PAPER; ctx.lineJoin = 'round'; ctx.strokeText(c, -widths[i] / 2, 0); }
      if (o.shadow) { ctx.fillStyle = o.shadow; ctx.fillText(c, -widths[i] / 2 + (o.shadowOff || 4), (o.shadowOff || 4)); }
      ctx.fillStyle = o.color || INK; ctx.fillText(c, -widths[i] / 2, 0);
      ctx.restore();
      cx += widths[i] + (o.spacing || 0);
    });
  } else {
    if (o.outline) { ctx.lineWidth = o.outline; ctx.strokeStyle = o.outlineColor || PAPER; ctx.lineJoin = 'round'; ctx.strokeText(s, x, y); }
    if (o.shadow) { ctx.fillStyle = o.shadow; ctx.fillText(s, x + (o.shadowOff || 3), y + (o.shadowOff || 3)); }
    ctx.fillStyle = o.color || INK; ctx.fillText(s, x, y);
  }
  ctx.restore();
}
export function measure(ctx, s, size, font = FONT_H) {
  ctx.save(); ctx.font = `${size}px ${font}`; const w = ctx.measureText(s).width; ctx.restore(); return w;
}

// ---------- wobbly primitives ----------
export function inkLine(ctx, x1, y1, x2, y2, o = {}) {
  const seed = o.seed || 0, amp = o.amp ?? 1.2;
  const len = Math.hypot(x2 - x1, y2 - y1);
  const n = Math.max(1, Math.min(8, Math.floor(len / 60)));
  const nx = -(y2 - y1) / (len || 1), ny = (x2 - x1) / (len || 1);
  ctx.beginPath();
  ctx.moveTo(x1 + jit(seed, amp), y1 + jit(seed + 1, amp));
  for (let i = 1; i <= n; i++) {
    const t = i / n;
    const off = i < n ? jit(seed + i * 7, amp * 1.4) : 0;
    ctx.lineTo(x1 + (x2 - x1) * t + nx * off + (i === n ? jit(seed + 99, amp) : 0), y1 + (y2 - y1) * t + ny * off + (i === n ? jit(seed + 98, amp) : 0));
  }
  ctx.lineWidth = o.lw || 3; ctx.strokeStyle = o.color || INK; ctx.lineCap = 'round'; ctx.lineJoin = 'round';
  if (o.dash) ctx.setLineDash(o.dash);
  ctx.stroke();
  if (o.dash) ctx.setLineDash([]);
}
export function inkRectPath(x, y, w, h, seed = 0, amp = 1.5, r = 6) {
  const p = new Path2D();
  const j = (k) => jit(seed + k, amp);
  const x0 = x + j(1), y0 = y + j(2), x1 = x + w + j(3), y1 = y + j(4), x2 = x + w + j(5), y2 = y + h + j(6), x3 = x + j(7), y3 = y + h + j(8);
  p.moveTo(x0 + r, y0);
  p.quadraticCurveTo((x0 + x1) / 2, (y0 + y1) / 2 + j(9) * 0.6, x1 - r, y1);
  p.quadraticCurveTo(x1, y1, x1, y1 + r);
  p.quadraticCurveTo((x1 + x2) / 2 + j(10) * 0.6, (y1 + y2) / 2, x2, y2 - r);
  p.quadraticCurveTo(x2, y2, x2 - r, y2);
  p.quadraticCurveTo((x2 + x3) / 2, (y2 + y3) / 2 + j(11) * 0.6, x3 + r, y3);
  p.quadraticCurveTo(x3, y3, x3, y3 - r);
  p.quadraticCurveTo((x3 + x0) / 2 + j(12) * 0.6, (y3 + y0) / 2, x0, y0 + r);
  p.quadraticCurveTo(x0, y0, x0 + r, y0);
  p.closePath();
  return p;
}
export function inkRect(ctx, x, y, w, h, o = {}) {
  const p = inkRectPath(x, y, w, h, o.seed || 0, o.amp ?? 1.5, o.r ?? 8);
  if (o.shadow) { ctx.save(); ctx.translate(o.shadow, o.shadow); ctx.fillStyle = INK; ctx.fill(p); ctx.restore(); }
  if (o.fill) { ctx.fillStyle = o.fill; ctx.fill(p); }
  if (o.pattern) { ctx.fillStyle = o.pattern; ctx.fill(p); }
  if (o.lw !== 0) { ctx.lineWidth = o.lw || 3; ctx.strokeStyle = o.color || INK; ctx.lineJoin = 'round'; if (o.dash) ctx.setLineDash(o.dash); ctx.stroke(p); if (o.dash) ctx.setLineDash([]); }
  return p;
}
export function inkCircle(ctx, x, y, r, o = {}) {
  const pts = [], n = o.n || 14, seed = o.seed || 0, amp = o.amp ?? 1.2;
  for (let i = 0; i < n; i++) { const a = (i / n) * TAU; pts.push(x + Math.cos(a) * r + jit(seed + i, amp), y + Math.sin(a) * r + jit(seed + i + 50, amp)); }
  const p = new Path2D(); smoothClosed(p, pts);
  if (o.shadow) { ctx.save(); ctx.translate(o.shadow, o.shadow); ctx.fillStyle = INK; ctx.fill(p); ctx.restore(); }
  if (o.fill) { ctx.fillStyle = o.fill; ctx.fill(p); }
  if (o.lw !== 0) { ctx.lineWidth = o.lw || 3; ctx.strokeStyle = o.color || INK; if (o.dash) ctx.setLineDash(o.dash); ctx.stroke(p); if (o.dash) ctx.setLineDash([]); }
  return p;
}
export function star(ctx, x, y, r1, r2, n, rot = 0) {
  ctx.beginPath();
  for (let i = 0; i < n * 2; i++) {
    const a = rot + (i / (n * 2)) * TAU, r = i % 2 ? r2 : r1;
    if (i === 0) ctx.moveTo(x + Math.cos(a) * r, y + Math.sin(a) * r); else ctx.lineTo(x + Math.cos(a) * r, y + Math.sin(a) * r);
  }
  ctx.closePath();
}
// paper background with faint ruled lines
export function paper(ctx, w, h, o = {}) {
  ctx.fillStyle = o.color || PAPER; ctx.fillRect(0, 0, w, h);
  if (o.lines !== false) {
    ctx.strokeStyle = 'rgba(80,120,200,0.09)'; ctx.lineWidth = 1.5;
    const off = (o.offY || 0) % 32;
    ctx.beginPath();
    for (let y = -off + 32; y < h; y += 32) { ctx.moveTo(0, y); ctx.lineTo(w, y); }
    ctx.stroke();
    if (o.margin !== false) { ctx.strokeStyle = 'rgba(255,80,80,0.14)'; ctx.beginPath(); const mx = (o.marginX ?? 90) - (o.offX || 0); ctx.moveTo(mx, 0); ctx.lineTo(mx, h); ctx.stroke(); }
  }
}
