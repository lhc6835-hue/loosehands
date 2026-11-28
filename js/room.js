// ---------- arenas: geometry, hazards, breakables, doodled backgrounds ----------
import { R, TAU, clamp } from './util.js';
import { INK, PAPER, GREY, LIGHT, ACCENT, GOLD, hatch, inkLine, inkRect, inkCircle, jit, text, FONT_T } from './draw.js';

export class Room {
  constructor(stage, kind, rng, o = {}) {
    this.stage = stage; this.kind = kind; this.rng = rng;
    const W = o.width || (kind === 'boss' ? 1800 : kind === 'elite' ? 1700 : kind === 'menu' ? 1280 : rng.int(1500, 1900));
    this.x1 = 0; this.x2 = W; this.floor = 0;
    this.platforms = []; this.hazards = []; this.props = [];
    this.theme = ['desk', 'kitchen', 'class', 'garage'][stage % 4];
    if (kind !== 'menu' && kind !== 'boss' && kind !== 'tutorial') {
      const np = rng.int(0, 2);
      for (let i = 0; i < np; i++) {
        const w = rng.int(220, 320);
        const x = W * (np === 1 ? 0.5 : (i === 0 ? 0.3 : 0.7)) - w / 2 + rng.range(-80, 80);
        this.platforms.push({ x1: x, x2: x + w, y: -rng.pick([170, 200, 230]) });
      }
      const hz = o.hazards || [];
      if (hz.length && rng.chance(0.6)) {
        const type = rng.pick(hz);
        const n = rng.int(1, 2);
        for (let i = 0; i < n; i++) {
          const w = type === 'stove' ? 150 : rng.int(110, 170);
          const x = W * (n === 1 ? rng.pick([0.33, 0.67]) : i === 0 ? 0.25 : 0.75) - w / 2;
          this.hazards.push({ type, x1: x, x2: x + w, t: rng.range(0, 4), state: 'off', hitCD: new Map() });
        }
      }
      const nprops = rng.int(1, 3);
      for (let i = 0; i < nprops; i++) {
        const x = rng.range(150, W - 150);
        if (this.hazards.some((h) => x > h.x1 - 60 && x < h.x2 + 60)) continue;
        this.props.push(makeProp(this.theme, x, rng));
      }
    }
    if (kind === 'boss') this.platforms.push({ x1: 260, x2: 500, y: -220 }, { x1: W - 500, x2: W - 260, y: -220 });
    // background doodles
    this.bg = [];
    const n = Math.ceil(W / 260) + 2;
    for (let i = 0; i < n; i++) this.bg.push({ x: -200 + i * 300 + rng.range(-60, 60), y: rng.range(-60, 30), k: rng.int(0, 5), s: rng.range(0.8, 1.3), seed: rng.range(0, 99), depth: rng.pick([0.35, 0.5, 0.65]) });
    this.bg.sort((a, b) => a.depth - b.depth);
  }
  groundBelow(x, y) {
    let g = this.floor;
    for (const p of this.platforms) if (x >= p.x1 && x <= p.x2 && p.y >= y - 2 && p.y < g) g = p.y;
    return g;
  }
  hazardAhead(x, dir, dist = 70) {
    for (const h of this.hazards) {
      if (h.type === 'stove' && h.state === 'off') continue;
      const nx = x + dir * dist;
      if ((dir > 0 && x < h.x1 && nx > h.x1 - 10) || (dir < 0 && x > h.x2 && nx < h.x2 + 10)) return h;
    }
    return null;
  }
  onPlatform(c) { return this.platforms.some((p) => Math.abs(c.y - p.y) < 2 && c.x >= p.x1 - 6 && c.x <= p.x2 + 6); }
  update(dt, game) {
    for (const h of this.hazards) {
      if (h.type === 'stove') {
        h.t += dt;
        const cyc = h.t % 6;
        const prev = h.state;
        h.state = cyc < 3.2 ? 'off' : cyc < 4.3 ? 'warn' : 'on';
        if (h.state === 'on' && prev !== 'on') game.cam.shake(0.08);
        if (h.state === 'on' && Math.random() < 0.5) game.fx.add({ type: 'streak', x: R.range(h.x1, h.x2), y: -8, vx: 0, vy: -R.range(300, 600), life: 0.25, size: 3, color: ACCENT });
      }
      for (const [k, v] of h.hitCD) { if (v - dt <= 0) h.hitCD.delete(k); else h.hitCD.set(k, v - dt); }
    }
  }
  hazardAt(c) {
    for (const h of this.hazards) {
      const foot = c.w * 0.3; // feet, not just the center point
      if (c.x + foot < h.x1 + 4 || c.x - foot > h.x2 - 4) continue;
      if (c.y < this.floor - 10) continue;
      if (h.type === 'tacks' || (h.type === 'stove' && h.state === 'on')) return h;
    }
    return null;
  }
  // parallax background (drawn in world space)
  drawBack(ctx, cam) {
    const t = this.theme;
    // far wall lines
    for (const b of this.bg) {
      const ox = (cam.x - 640) * (1 - b.depth);
      ctx.save(); ctx.translate(b.x + ox, -40 + b.y * 0.5 + (cam.y + 200) * (1 - b.depth) * 0.6); ctx.scale(b.s * b.depth * 1.6, b.s * b.depth * 1.6);
      ctx.globalAlpha = 0.25 + b.depth * 0.35;
      drawBgItem(ctx, t, b.k, b.seed);
      ctx.restore();
    }
    ctx.globalAlpha = 1;
  }
  drawStage(ctx) {
    const W = this.x2;
    // floor
    ctx.fillStyle = hatch(ctx, 'diag');
    ctx.fillRect(this.x1 - 800, this.floor, W + 1600, 600);
    ctx.fillStyle = 'rgba(251,250,246,0.35)'; ctx.fillRect(this.x1 - 800, this.floor, W + 1600, 600);
    inkLine(ctx, this.x1 - 800, this.floor, this.x2 + 800, this.floor, { lw: 5, seed: 3, amp: 1 });
    // walls
    for (const [x, d] of [[this.x1, -1], [this.x2, 1]]) {
      ctx.fillStyle = hatch(ctx, 'cross');
      ctx.fillRect(d < 0 ? x - 800 : x, -1500, 800, 1500);
      inkLine(ctx, x, -1500, x, this.floor, { lw: 5, seed: x, amp: 1 });
    }
    // platforms
    for (const p of this.platforms) drawPlatform(ctx, this.theme, p);
    // hazards
    for (const h of this.hazards) drawHazard(ctx, h, this.floor);
  }
  drawProps(ctx) { for (const p of this.props) if (!p.dead) drawProp(ctx, p); }
}

function makeProp(theme, x, rng) {
  const kinds = { desk: ['books', 'cup', 'box'], kitchen: ['jar', 'box', 'cup'], class: ['books', 'box', 'jar'], garage: ['box', 'can', 'box'] }[theme];
  const kind = rng.pick(kinds);
  const sz = { books: [80, 62], cup: [50, 58], box: [70, 64], jar: [54, 66], can: [48, 70] }[kind];
  return { kind, x, y: 0, w: sz[0], h: sz[1], hp: 18, seed: rng.range(0, 99), dead: false, shake: 0 };
}
function drawProp(ctx, p) {
  ctx.save(); ctx.translate(p.x + (p.shake > 0 ? jit(p.seed + p.shake * 99, 3) : 0), p.y);
  const w = p.w, h = p.h;
  if (p.kind === 'books') {
    const n = 3; const bh = h / n;
    for (let i = 0; i < n; i++) inkRect(ctx, -w / 2 + (i % 2 ? 6 : -4), -bh * (i + 1), w - 4, bh - 2, { fill: i === 1 ? '#e9e7de' : PAPER, lw: 3, seed: p.seed + i, r: 3 });
  } else if (p.kind === 'cup') {
    inkRect(ctx, -w / 2, -h, w, h, { fill: PAPER, lw: 3, seed: p.seed, r: 8 });
    ctx.strokeStyle = INK; ctx.lineWidth = 3; ctx.beginPath(); ctx.arc(w / 2 + 6, -h * 0.55, 11, -1.4, 1.4); ctx.stroke();
    for (let i = 0; i < 3; i++) inkLine(ctx, -w / 2 + 12 + i * 12, -h - 4, -w / 2 + 12 + i * 12 + 4, -h - 18, { lw: 2, seed: p.seed + i });
  } else if (p.kind === 'box') {
    inkRect(ctx, -w / 2, -h, w, h, { fill: '#efe6d2', lw: 3, seed: p.seed, r: 3 });
    inkLine(ctx, -w / 2, -h * 0.75, w / 2, -h * 0.75, { lw: 2, seed: p.seed + 2 });
    inkLine(ctx, -6, -h, -6, -h * 0.75, { lw: 2, seed: p.seed + 3 });
  } else if (p.kind === 'jar') {
    inkRect(ctx, -w / 2, -h, w, h, { fill: '#eef3f4', lw: 3, seed: p.seed, r: 12 });
    inkRect(ctx, -w / 2 - 3, -h - 10, w + 6, 12, { fill: PAPER, lw: 3, seed: p.seed + 4, r: 3 });
  } else {
    inkRect(ctx, -w / 2, -h, w, h, { fill: '#e6e8ec', lw: 3, seed: p.seed, r: 4 });
    inkLine(ctx, -w / 2, -h * 0.3, w / 2, -h * 0.3, { lw: 2, seed: p.seed + 2 });
    inkLine(ctx, -w / 2, -h * 0.7, w / 2, -h * 0.7, { lw: 2, seed: p.seed + 5 });
  }
  ctx.restore();
}
function drawPlatform(ctx, theme, p) {
  const w = p.x2 - p.x1;
  if (theme === 'desk' || theme === 'class') { // ruler
    inkRect(ctx, p.x1, p.y, w, 20, { fill: '#f6efd6', lw: 4, seed: p.x1, r: 3 });
    ctx.strokeStyle = INK; ctx.lineWidth = 2; ctx.beginPath();
    for (let x = p.x1 + 12; x < p.x2 - 6; x += 12) { ctx.moveTo(x, p.y); ctx.lineTo(x, p.y + ((x - p.x1) % 60 < 12 ? 10 : 5)); }
    ctx.stroke();
  } else { // shelf board with brackets
    inkRect(ctx, p.x1, p.y, w, 16, { fill: '#ece4d2', lw: 4, seed: p.x1, r: 2 });
    for (const x of [p.x1 + 24, p.x2 - 24]) { inkLine(ctx, x, p.y + 16, x, p.y + 40, { lw: 3, seed: x }); inkLine(ctx, x, p.y + 40, x + (x < (p.x1 + p.x2) / 2 ? 18 : -18), p.y + 16, { lw: 3, seed: x + 1 }); }
  }
}
function drawHazard(ctx, h, floor) {
  if (h.type === 'tacks') {
    for (let x = h.x1 + 12; x < h.x2 - 6; x += 22) {
      ctx.fillStyle = PAPER; ctx.strokeStyle = INK; ctx.lineWidth = 2.5;
      ctx.beginPath(); ctx.moveTo(x - 8, floor - 2); ctx.lineTo(x, floor - 22); ctx.lineTo(x + 8, floor - 2); ctx.closePath(); ctx.fill(); ctx.stroke();
      ctx.beginPath(); ctx.ellipse(x, floor - 4, 10, 4, 0, 0, TAU); ctx.fillStyle = ACCENT; ctx.fill(); ctx.stroke();
    }
  } else if (h.type === 'stove') {
    const cx = (h.x1 + h.x2) / 2, w = h.x2 - h.x1;
    ctx.save();
    const hot = h.state === 'on' ? 1 : h.state === 'warn' ? 0.5 + 0.5 * Math.sin(h.t * 30) : 0;
    ctx.strokeStyle = hot > 0 ? ACCENT : INK; ctx.lineWidth = 4;
    for (let i = 0; i < 3; i++) { ctx.beginPath(); ctx.ellipse(cx, floor - 3, w * 0.5 - i * 18, 7 - i * 2, 0, 0, TAU); ctx.globalAlpha = 0.5 + hot * 0.5; ctx.stroke(); }
    if (h.state === 'on') {
      ctx.globalAlpha = 1; ctx.fillStyle = ACCENT;
      for (let i = 0; i < 6; i++) { const x = h.x1 + 14 + i * (w - 28) / 5, fh = 30 + Math.sin(h.t * 25 + i * 2) * 12; ctx.beginPath(); ctx.moveTo(x - 9, floor); ctx.quadraticCurveTo(x - 6, floor - fh * 0.6, x, floor - fh); ctx.quadraticCurveTo(x + 6, floor - fh * 0.6, x + 9, floor); ctx.fill(); }
      ctx.fillStyle = GOLD;
      for (let i = 0; i < 6; i++) { const x = h.x1 + 14 + i * (w - 28) / 5, fh = 16 + Math.sin(h.t * 31 + i) * 6; ctx.beginPath(); ctx.moveTo(x - 5, floor); ctx.quadraticCurveTo(x, floor - fh, x + 5, floor); ctx.fill(); }
    }
    ctx.restore();
  }
}

// ---------- background doodle items per theme ----------
function drawBgItem(ctx, theme, k, seed) {
  ctx.strokeStyle = '#8a8983'; ctx.lineWidth = 3; ctx.lineCap = 'round'; ctx.lineJoin = 'round'; ctx.fillStyle = PAPER;
  const L = (x1, y1, x2, y2) => inkLine(ctx, x1, y1, x2, y2, { lw: 3, color: '#8a8983', seed: seed + x1 + y2, amp: 0.8 });
  const B = (x, y, w, h, r = 6) => inkRect(ctx, x, y, w, h, { fill: PAPER, lw: 3, color: '#8a8983', seed: seed + x + y, r, amp: 0.8 });
  if (theme === 'desk') {
    if (k === 0) { // pencil
      B(-160, -240, 260, 34, 4); ctx.beginPath(); ctx.moveTo(100, -240); ctx.lineTo(150, -223); ctx.lineTo(100, -206); ctx.stroke(); ctx.fillStyle = '#8a8983'; ctx.beginPath(); ctx.moveTo(138, -228); ctx.lineTo(150, -223); ctx.lineTo(138, -218); ctx.fill(); B(-190, -240, 30, 34, 6);
    } else if (k === 1) { // lamp
      L(0, 0, 0, -300); L(0, -300, 70, -360); ctx.beginPath(); ctx.moveTo(40, -390); ctx.lineTo(130, -330); ctx.lineTo(70, -300); ctx.closePath(); ctx.fill(); ctx.stroke(); B(-50, -14, 100, 14, 4);
    } else if (k === 2) { // paper clip
      ctx.beginPath(); ctx.moveTo(-60, -200); ctx.lineTo(60, -200); ctx.arc(60, -215, 15, Math.PI / 2, -Math.PI / 2, true); ctx.lineTo(-50, -230); ctx.arc(-50, -220, 10, -Math.PI / 2, Math.PI / 2, true); ctx.lineTo(40, -210); ctx.stroke();
    } else if (k === 3) { // stacked sticky notes
      B(-60, -220, 110, 110, 2); B(-40, -240, 110, 110, 2); L(-20, -200, 50, -200); L(-20, -180, 40, -180);
    } else if (k === 4) { // eraser
      B(-70, -90, 140, 60, 10); L(-20, -90, -20, -30);
    } else { // mug of pens
      B(-40, -130, 80, 130, 10); L(-20, -130, -40, -230); L(0, -130, 10, -250); L(20, -130, 45, -215);
    }
  } else if (theme === 'kitchen') {
    if (k === 0 || k === 3) { for (let i = 0; i < 4; i++) for (let j = 0; j < 4; j++) B(-120 + i * 60, -420 + j * 60, 58, 58, 3); }
    else if (k === 1) { L(0, -500, 0, -360); ctx.beginPath(); ctx.ellipse(0, -330, 50, 30, 0, 0, TAU); ctx.fill(); ctx.stroke(); L(50, -330, 120, -350); }
    else if (k === 2) { B(-90, -380, 180, 380, 12); L(-90, -250, 90, -250); L(70, -330, 70, -290); L(70, -200, 70, -140); }
    else if (k === 4) { L(-10, -420, -10, -280); ctx.beginPath(); ctx.ellipse(-10, -260, 22, 30, 0, 0, TAU); ctx.fill(); ctx.stroke(); L(40, -420, 40, -260); L(28, -260, 52, -260); }
    else { B(-60, -120, 120, 120, 16); ctx.beginPath(); ctx.ellipse(0, -120, 60, 14, 0, 0, TAU); ctx.fill(); ctx.stroke(); }
  } else if (theme === 'class') {
    if (k === 0) { inkRect(ctx, -200, -430, 400, 240, { fill: '#e4e9e4', lw: 4, color: '#8a8983', seed, r: 4 }); L(-160, -380, -60, -380); L(-160, -350, 20, -350); ctx.beginPath(); ctx.arc(110, -330, 40, 0, TAU); ctx.stroke(); }
    else if (k === 1) { ctx.beginPath(); ctx.arc(0, -420, 50, 0, TAU); ctx.fill(); ctx.stroke(); L(0, -420, 0, -450); L(0, -420, 22, -410); }
    else if (k === 2) { B(-90, -120, 180, 20, 4); L(-70, -100, -70, 0); L(70, -100, 70, 0); B(-60, -200, 120, 80, 6); }
    else if (k === 3) { ctx.beginPath(); ctx.arc(0, -300, 80, 0, TAU); ctx.fill(); ctx.stroke(); L(-80, -300, 80, -300); ctx.beginPath(); ctx.ellipse(0, -300, 35, 80, 0, 0, TAU); ctx.stroke(); L(0, -220, 0, -150); B(-50, -150, 100, 16, 4); }
    else if (k === 4) { for (let i = 0; i < 5; i++) B(-100 + i * 42, -260 + (i % 2) * 10, 38, 150 - (i % 2) * 10, 3); }
    else { B(-60, -420, 120, 160, 4); L(-40, -390, 40, -390); L(-40, -360, 30, -360); L(-40, -330, 35, -330); }
  } else {
    if (k === 0) { B(-150, -380, 300, 14, 2); B(-150, -230, 300, 14, 2); B(-120, -340, 70, 110, 3); B(-30, -320, 90, 90, 3); B(70, -300, 60, 70, 3); }
    else if (k === 1) { ctx.beginPath(); ctx.arc(0, -300, 26, 0.6, TAU - 0.6); ctx.stroke(); L(18, -282, 110, -190); L(30, -300, 120, -205); }
    else if (k === 2) { for (let i = 0; i < 6; i++) for (let j = 0; j < 5; j++) { ctx.beginPath(); ctx.arc(-100 + i * 40, -440 + j * 40, 3, 0, TAU); ctx.stroke(); } }
    else if (k === 3) { B(-70, -160, 140, 160, 6); L(-70, -110, 70, -110); B(-20, -150, 40, 20, 3); }
    else if (k === 4) { ctx.beginPath(); ctx.arc(0, -70, 70, 0, TAU); ctx.fill(); ctx.stroke(); ctx.beginPath(); ctx.arc(0, -70, 30, 0, TAU); ctx.stroke(); }
    else { B(-30, -200, 60, 200, 8); B(-40, -220, 80, 26, 6); }
  }
}
