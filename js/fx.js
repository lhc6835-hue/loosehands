// ---------- visual effects: camera, particles, swing trails, afterimages, decals ----------
import { TAU, clamp, lerp, damp, noise1, R } from './util.js';
import { INK, PAPER, ACCENT, GOLD, star, smoothClosed, jit, text, FONT_T, FONT_H } from './draw.js';

export class Camera {
  constructor() {
    this.x = 640; this.y = 360; this.zoom = 1; this.tz = 1;
    this.trauma = 0; this.sx = 0; this.sy = 0; this.rot = 0; this.t = 0;
    this.kx = 0; this.ky = 0; this.zk = 0; this.shakeMul = 1;
    this.px = 640; this.py = 360; this.bounds = null; this.focus = null; this.focusT = 0;
  }
  snap(x, y) { this.x = this.px = x; this.y = this.py = y; }
  shake(a) { this.trauma = clamp(this.trauma + a, 0, 1); }
  kick(dx, dy) { this.kx += dx; this.ky += dy; }
  punchZoom(z) { this.zk = Math.max(this.zk, z); }
  update(dt, realDt, tx, ty) {
    this.px = this.x; this.py = this.y;
    if (this.focus && this.focusT > 0) { this.focusT -= realDt; tx = this.focus.x; ty = this.focus.y; }
    this.x = damp(this.x, tx, 7, dt);
    this.y = damp(this.y, ty, 5, dt);
    const z = this.tz + this.zk;
    this.zoom = damp(this.zoom, z, 10, realDt);
    this.zk = damp(this.zk, 0, 5, realDt);
    if (this.bounds) {
      const hw = 640 / this.zoom, hh = 360 / this.zoom, b = this.bounds;
      if (b.x2 - b.x1 > hw * 2) this.x = clamp(this.x, b.x1 + hw, b.x2 - hw); else this.x = (b.x1 + b.x2) / 2;
      this.y = clamp(this.y, b.y1 + hh, b.y2 - hh);
    }
  }
  updateShake(realDt) {
    this.t += realDt;
    this.trauma = Math.max(0, this.trauma - realDt * 1.5);
    const s = this.trauma * this.trauma * 22 * this.shakeMul;
    this.sx = noise1(this.t * 28 + 3) * s;
    this.sy = noise1(this.t * 28 + 77) * s;
    this.rot = noise1(this.t * 20 + 140) * this.trauma * this.trauma * 0.035 * this.shakeMul;
    this.kx = damp(this.kx, 0, 16, realDt); this.ky = damp(this.ky, 0, 16, realDt);
  }
  apply(ctx, alpha = 1) {
    const x = lerp(this.px, this.x, alpha), y = lerp(this.py, this.y, alpha);
    ctx.translate(640, 360);
    ctx.rotate(this.rot);
    ctx.scale(this.zoom, this.zoom);
    ctx.translate(-x + this.sx + this.kx, -y + this.sy + this.ky);
  }
  toScreen(wx, wy) { return { x: (wx - this.x - this.sx - this.kx) * this.zoom + 640, y: (wy - this.y - this.sy - this.ky) * this.zoom + 360 }; }
}

export class FX {
  constructor() { this.parts = []; this.trails = []; this.ghosts = []; this.decals = []; this.pops = []; this.lines = []; }
  clear() { this.parts.length = 0; this.trails.length = 0; this.ghosts.length = 0; this.decals.length = 0; this.pops.length = 0; this.lines.length = 0; }

  add(p) {
    if (this.parts.length > 600) this.parts.shift();
    p.life = p.life ?? 0.5; p.max = p.life; p.vx = p.vx || 0; p.vy = p.vy || 0; p.rot = p.rot || 0; p.vr = p.vr || 0; p.g = p.g || 0; p.drag = p.drag ?? 0;
    this.parts.push(p); return p;
  }
  // ---- presets ----
  hitSpark(x, y, dir = 1, power = 1) {
    // central burst star
    this.add({ type: 'burst', x, y, size: 26 + power * 14, life: 0.12 + power * 0.04, rot: R.range(0, TAU) });
    this.add({ type: 'ring', x, y, size: 10, grow: 260 + power * 160, life: 0.18 + power * 0.05, lw: 5 });
    const n = 4 + Math.floor(power * 4);
    for (let i = 0; i < n; i++) {
      const a = (dir > 0 ? 0 : Math.PI) + R.range(-0.9, 0.9);
      const sp = R.range(500, 1100) * (0.7 + power * 0.4);
      this.add({ type: 'streak', x, y, vx: Math.cos(a) * sp, vy: Math.sin(a) * sp, life: R.range(0.08, 0.16), size: R.range(3, 5), drag: 8 });
    }
    for (let i = 0; i < 2 + power * 2; i++) {
      const a = R.range(0, TAU), sp = R.range(150, 420);
      this.add({ type: 'star', x, y, vx: Math.cos(a) * sp + dir * 120, vy: Math.sin(a) * sp - 120, g: 900, life: R.range(0.25, 0.45), size: R.range(5, 9), rot: R.range(0, TAU), vr: R.range(-12, 12), drag: 2 });
    }
  }
  inkBurst(x, y, dir = 1, n = 8, spd = 1) {
    for (let i = 0; i < n; i++) {
      const a = -Math.PI / 2 + dir * R.range(0.1, 1.3) + R.range(-0.5, 0.5);
      const sp = R.range(220, 620) * spd;
      this.add({ type: 'drop', x, y, vx: Math.cos(a) * sp, vy: Math.sin(a) * sp, g: 1800, life: R.range(0.4, 0.9), size: R.range(3, 8), drag: 0.5, splat: true });
    }
  }
  dust(x, y, n = 4, dir = 0, big = 1) {
    for (let i = 0; i < n; i++) {
      const vx = (dir ? dir * R.range(40, 220) : R.range(-160, 160)) * big;
      this.add({ type: 'puff', x: x + R.range(-8, 8), y: y - R.range(0, 6), vx, vy: -R.range(10, 90), life: R.range(0.25, 0.45), size: R.range(6, 12) * big, drag: 5 });
    }
  }
  ring(x, y, size, grow, life, lw = 4, color = INK) { this.add({ type: 'ring', x, y, size, grow, life, lw, color }); }
  shockLine(x, y, dir, life = 0.25) { // ground shock lines
    for (let i = 0; i < 5; i++) this.add({ type: 'streak', x, y: y - R.range(0, 20), vx: dir * R.range(500, 900), vy: 0, life, size: 4, drag: 4 });
  }
  speedLines(x, y, n = 14, r0 = 120, color = INK) {
    for (let i = 0; i < n; i++) {
      const a = (i / n) * TAU + R.range(-0.15, 0.15);
      this.add({ type: 'radial', x, y, a, r0: r0 * R.range(0.8, 1.3), len: R.range(80, 240), life: R.range(0.12, 0.22), size: R.range(2, 5), color });
    }
  }
  debris(x, y, n, dir = 0) {
    for (let i = 0; i < n; i++) {
      this.add({ type: 'chip', x, y, vx: R.range(-300, 300) + dir * 200, vy: -R.range(200, 700), g: 1800, life: R.range(0.6, 1.1), size: R.range(4, 10), rot: R.range(0, TAU), vr: R.range(-15, 15), drag: 0.3 });
    }
  }
  sparkle(x, y, color = GOLD) {
    for (let i = 0; i < 6; i++) { const a = R.range(0, TAU), sp = R.range(60, 200); this.add({ type: 'star', x, y, vx: Math.cos(a) * sp, vy: Math.sin(a) * sp, life: 0.5, size: 6, color, drag: 4, rot: a, vr: 6 }); }
  }
  pop(x, y, txt, o = {}) {
    if (this.pops.length > 40) this.pops.shift();
    this.pops.push({ x: x + R.range(-10, 10), y, vy: o.vy ?? -260, vx: o.vx ?? R.range(-40, 40), txt, life: o.life || 0.7, max: o.life || 0.7, size: o.size || 26, color: o.color || INK, font: o.font || FONT_T, rot: R.range(-0.15, 0.15) });
  }
  trail(o) { const t = { pts: [], life: o.life || 0.13, w: o.w || 22, color: o.color || INK, dead: false, owner: o.owner, open: true }; this.trails.push(t); return t; }
  ghost(drawFn, life = 0.25, o = {}) { if (this.ghosts.length > 40) this.ghosts.shift(); this.ghosts.push({ draw: drawFn, life, max: life, color: o.color }); }
  splat(x, y, size = 1, wall = 0) {
    if (this.decals.length > 70) this.decals.shift();
    const pts = [], n = 10;
    for (let i = 0; i < n; i++) { const a = (i / n) * TAU; const r = (i % 2 ? 0.55 : 1) * R.range(0.7, 1.2) * 12 * size; pts.push(Math.cos(a) * r, Math.sin(a) * r * (wall ? 1 : 0.35)); }
    const p = new Path2D(); smoothClosed(p, pts);
    const dots = []; for (let i = 0; i < 3; i++) dots.push([R.range(-30, 30) * size, R.range(-4, 4) * (wall ? 6 : 1), R.range(1.5, 4)]);
    this.decals.push({ x, y, p, dots, a: 0.85, life: 14 });
  }

  update(dt) {
    for (let i = this.parts.length - 1; i >= 0; i--) {
      const p = this.parts[i];
      p.life -= dt;
      if (p.life <= 0) {
        if (p.splat && p.y > -2) this.splat(p.x, 0, p.size / 6);
        this.parts.splice(i, 1); continue;
      }
      p.vy += p.g * dt;
      if (p.drag) { const d = Math.exp(-p.drag * dt); p.vx *= d; p.vy *= d; }
      p.x += p.vx * dt; p.y += p.vy * dt; p.rot += p.vr * dt;
      if (p.grow) p.size += p.grow * dt * (p.life / p.max);
      if ((p.type === 'drop' || p.type === 'chip') && p.y > 0 && p.vy > 0) {
        if (p.type === 'drop') { this.splat(p.x, 0, p.size / 7); this.parts.splice(i, 1); continue; }
        p.y = 0; p.vy *= -0.35; p.vx *= 0.6; p.vr *= 0.5;
      }
    }
    for (let i = this.trails.length - 1; i >= 0; i--) {
      const t = this.trails[i];
      for (const q of t.pts) q.age += dt;
      while (t.pts.length && t.pts[0].age > t.life) t.pts.shift();
      if (!t.open && t.pts.length === 0) this.trails.splice(i, 1);
    }
    for (let i = this.ghosts.length - 1; i >= 0; i--) { this.ghosts[i].life -= dt; if (this.ghosts[i].life <= 0) this.ghosts.splice(i, 1); }
    for (let i = this.pops.length - 1; i >= 0; i--) {
      const p = this.pops[i]; p.life -= dt; p.vy += 900 * dt; p.y += p.vy * dt; p.x += p.vx * dt;
      if (p.life <= 0) this.pops.splice(i, 1);
    }
    for (let i = this.decals.length - 1; i >= 0; i--) { const d = this.decals[i]; d.life -= dt; if (d.life < 3) d.a = 0.85 * d.life / 3; if (d.life <= 0) this.decals.splice(i, 1); }
  }

  drawDecals(ctx) {
    ctx.fillStyle = INK;
    for (const d of this.decals) {
      ctx.globalAlpha = d.a * 0.9;
      ctx.save(); ctx.translate(d.x, d.y); ctx.fill(d.p);
      for (const [x, y, r] of d.dots) { ctx.beginPath(); ctx.arc(x, y, r, 0, TAU); ctx.fill(); }
      ctx.restore();
    }
    ctx.globalAlpha = 1;
  }
  drawGhosts(ctx) {
    for (const g of this.ghosts) { ctx.save(); g.draw(ctx, (g.life / g.max), g.color); ctx.restore(); }
  }
  drawTrails(ctx) {
    for (const t of this.trails) {
      const pts = t.pts; const n = pts.length;
      if (n < 2) continue;
      const L = [], Rr = [];
      for (let i = 0; i < n; i++) {
        const p = pts[i];
        const a = pts[Math.max(0, i - 1)], b = pts[Math.min(n - 1, i + 1)];
        let dx = b.x - a.x, dy = b.y - a.y; const d = Math.hypot(dx, dy) || 1; dx /= d; dy /= d;
        const k = i / (n - 1);
        const fade = 1 - p.age / t.life;
        const w = t.w * Math.pow(k, 0.9) * clamp(fade, 0, 1) * 0.5;
        L.push([p.x - dy * w, p.y + dx * w]); Rr.push([p.x + dy * w * 0.35, p.y - dx * w * 0.35]);
      }
      ctx.beginPath();
      ctx.moveTo(L[0][0], L[0][1]);
      for (let i = 1; i < n; i++) ctx.lineTo(L[i][0], L[i][1]);
      for (let i = n - 1; i >= 0; i--) ctx.lineTo(Rr[i][0], Rr[i][1]);
      ctx.closePath();
      ctx.fillStyle = t.color; ctx.globalAlpha = 0.92; ctx.fill();
      // thin speed strands
      ctx.globalAlpha = 0.6; ctx.strokeStyle = t.color; ctx.lineWidth = 1.6; ctx.lineCap = 'round';
      for (const off of [1.6, 2.3]) {
        ctx.beginPath();
        for (let i = Math.floor(n * 0.3); i < n; i++) {
          const x = lerp(pts[i].x, L[i][0], off), y = lerp(pts[i].y, L[i][1], off);
          if (i === Math.floor(n * 0.3)) ctx.moveTo(x, y); else ctx.lineTo(x, y);
        }
        ctx.stroke();
      }
      ctx.globalAlpha = 1;
    }
  }
  drawParts(ctx) {
    for (const p of this.parts) {
      const k = p.life / p.max;
      ctx.save();
      ctx.translate(p.x, p.y);
      const col = p.color || INK;
      switch (p.type) {
        case 'burst': {
          const s = p.size * (k > 0.6 ? lerp(1.25, 0.6, (k - 0.6) / 0.4) : k / 0.6 * 1.1);
          ctx.rotate(p.rot); star(ctx, 0, 0, s, s * 0.35, 6); ctx.fillStyle = INK; ctx.fill();
          star(ctx, 0, 0, s * 0.6, s * 0.2, 6); ctx.fillStyle = PAPER; ctx.fill();
          break;
        }
        case 'ring': ctx.globalAlpha = k; ctx.lineWidth = (p.lw || 4) * k + 0.5; ctx.strokeStyle = col; ctx.beginPath(); ctx.arc(0, 0, p.size, 0, TAU); ctx.stroke(); break;
        case 'streak': {
          const a = Math.atan2(p.vy, p.vx), sp = Math.hypot(p.vx, p.vy);
          ctx.rotate(a); ctx.strokeStyle = col; ctx.lineWidth = p.size * k + 0.5; ctx.lineCap = 'round';
          ctx.beginPath(); ctx.moveTo(0, 0); ctx.lineTo(-Math.min(90, sp * 0.06), 0); ctx.stroke(); break;
        }
        case 'star': ctx.rotate(p.rot); star(ctx, 0, 0, p.size * Math.min(1, k * 2), p.size * 0.4 * Math.min(1, k * 2), 4); ctx.fillStyle = col; ctx.fill(); break;
        case 'drop': { const sp = Math.hypot(p.vx, p.vy); ctx.rotate(Math.atan2(p.vy, p.vx)); ctx.fillStyle = col; ctx.beginPath(); ctx.ellipse(0, 0, p.size * (1 + sp / 900), p.size / (1 + sp / 2500), 0, 0, TAU); ctx.fill(); break; }
        case 'puff': ctx.globalAlpha = k; ctx.strokeStyle = col; ctx.lineWidth = 2.5; ctx.beginPath(); ctx.arc(0, 0, p.size * (1.6 - k * 0.6), 0, TAU); ctx.stroke(); break;
        case 'chip': ctx.rotate(p.rot); ctx.globalAlpha = Math.min(1, k * 3); ctx.fillStyle = PAPER; ctx.strokeStyle = INK; ctx.lineWidth = 2; ctx.fillRect(-p.size / 2, -p.size / 3, p.size, p.size * 0.66); ctx.strokeRect(-p.size / 2, -p.size / 3, p.size, p.size * 0.66); break;
        case 'radial': {
          const r = p.r0 + (1 - k) * 160;
          ctx.strokeStyle = col; ctx.lineWidth = p.size * k + 0.5; ctx.lineCap = 'round';
          ctx.beginPath(); ctx.moveTo(Math.cos(p.a) * r, Math.sin(p.a) * r); ctx.lineTo(Math.cos(p.a) * (r + p.len * k), Math.sin(p.a) * (r + p.len * k)); ctx.stroke(); break;
        }
        case 'zap': {
          ctx.globalAlpha = k; ctx.strokeStyle = col; ctx.lineWidth = 3; ctx.beginPath(); ctx.moveTo(0, 0);
          const dx = p.tx - p.x, dy = p.ty - p.y;
          for (let i = 1; i <= 6; i++) { const t = i / 6; ctx.lineTo(dx * t + (i < 6 ? R.range(-12, 12) : 0), dy * t + (i < 6 ? R.range(-12, 12) : 0)); }
          ctx.stroke(); break;
        }
        case 'glyph': ctx.globalAlpha = Math.min(1, k * 2); text(ctx, p.txt, 0, 0, p.size, { font: FONT_T, color: col, rot: p.rot }); break;
      }
      ctx.restore();
    }
  }
  drawPops(ctx) {
    for (const p of this.pops) {
      const k = p.life / p.max;
      const s = p.size * (k > 0.85 ? lerp(1, 1.5, (k - 0.85) / 0.15) : 1);
      text(ctx, p.txt, p.x, p.y, s, { font: p.font, color: p.color, outline: 5, alpha: Math.min(1, k * 3), rot: p.rot });
    }
  }
}
