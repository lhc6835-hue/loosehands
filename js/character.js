// ---------- shared blob-creature base: physics, floating hands, move playback, rendering ----------
import { clamp, lerp, damp, approach, Ease, TAU, R, angLerp } from './util.js';
import { drawBlob, drawHand, INK, PAPER, GREY, ACCENT, jit, hatch } from './draw.js';

export const GRAV = 2700;

export class Hand {
  constructor(r) {
    this.x = 0; this.y = 0; this.px = 0; this.py = 0; this.vx = 0; this.vy = 0; this.r = r;
    this.lx = 0; this.ly = 0; // local target
    this.anim = false; this.trail = null; this.glow = null; this.open = false;
    this.ang = 0; this.vis = 1; this.want = true; this.linger = 0; this.pose = 'fist';
    this.k = 420; this.c = 26;
  }
}

function catmull(p0, p1, p2, p3, t) {
  const t2 = t * t, t3 = t2 * t;
  return 0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
}
// sample a move's keyframes at normalized time k -> {f:[x,y], b:[x,y], lean, sq}
export function sampleKeys(keys, k) {
  let i = 0;
  while (i < keys.length - 2 && k >= keys[i + 1][0]) i++;
  const a = keys[i], b = keys[i + 1] || a;
  const span = b[0] - a[0] || 1;
  let u = clamp((k - a[0]) / span, 0, 1);
  const ez = Ease[b[7] || 'inOutQuad'] || Ease.inOutQuad;
  u = ez(u);
  const p0 = keys[Math.max(0, i - 1)], p3 = keys[Math.min(keys.length - 1, i + 2)];
  const smooth = b[8] !== 'lin';
  const c = (j) => (smooth ? catmull(p0[j], a[j], b[j], p3[j], u) : lerp(a[j], b[j], u));
  return { fx: c(1), fy: c(2), bx: c(3), by: c(4), lean: lerp(a[5], b[5], u), sq: lerp(a[6], b[6], u) };
}

// which hands a move actually uses (others stay hidden for auto-hide characters)
export function usedHands(def) {
  if (def._used) return def._used;
  let u = def.hands;
  if (!u) {
    const set = new Set();
    for (const h of def.hits || []) { if (h.hand === 'both') { set.add(0); set.add(1); } else if (h.hand === 0 || h.hand === 1) set.add(h.hand); }
    for (const t of def.trail || []) set.add(t[0]);
    u = set.size ? [...set] : [0, 1];
  }
  def._used = u;
  return u;
}

let UID = 1;
export class Character {
  constructor(game, o = {}) {
    this.id = UID++;
    this.game = game;
    this.x = o.x || 0; this.y = o.y || 0; this.px = this.x; this.py = this.y;
    this.vx = 0; this.vy = 0;
    this.w = o.w || 70; this.h = o.h || 80;
    this.facing = 1; this.onGround = false; this.wasGround = false;
    this.maxHp = o.hp || 100; this.hp = this.maxHp;
    this.team = o.team || 'enemy';
    this.handR = o.handR || 15;
    this.hands = [new Hand(this.handR), new Hand(this.handR)];
    this.rest = o.rest || [[0.6, 0.1], [-0.52, 0.05]]; // in units of w, h
    this.sq = 0; this.sqv = 0; this.lean = 0; this.moveSq = 0; this.moveLean = 0;
    this.legPhase = 0; this.legL = [0, 0]; this.legR = [0, 0];
    this.move = null; this.moveQueue = null;
    this.hitstun = 0; this.inv = 0; this.flash = 0; this.hurtFace = 0;
    this.dead = false; this.remove = false;
    this.juggle = 0; this.airHit = false; this.down = 0;
    this.gravScale = 1; this.speedMul = 1; this.mass = o.mass || 1;
    this.armor = 0; this.superArmor = false;
    this.shake = 0; this.blink = R.range(1, 4); this.blinkT = 0;
    this.seed = R.range(0, 1000);
    this.shape = o.shape || 'blob';
    this.fill = o.fill || PAPER; this.patternType = o.pattern || null;
    this.lw = o.lw || 4;
    this.eyes = { type: 'dot', brow: 0, mouth: null, lookX: 0, lookY: 0 };
    this.dropThrough = 0;
    this.status = { slow: 0, burn: 0, burnT: 0, stun: 0 };
    this.lastHitBy = null; this.wallBounce = 0; this.groundBounce = 0;
    this.thrown = 0; this.grabbed = false;
    this.anim = 0; // generic animation clock
    this.ghostT = 0; this.ghosting = 0;
    this.scale = 1; this.spawnT = 0;
    this.keyScale = o.keyScale || this.w / 70;
    if (this.w > 80) { this.eyeR = 2.9 * Math.pow(this.w / 70, 0.75); this.lw = Math.max(this.lw, 4 * Math.pow(this.w / 70, 0.45)); }
    else if (this.w < 56) this.eyeR = 2.5;
    this.snapHands();
  }
  get cx() { return this.x; }
  get cy() { return this.y - this.h * 0.5; }
  hurtbox() { return { x: this.x - this.w * 0.42, y: this.y - this.h * 0.95, w: this.w * 0.84, h: this.h * 0.95 }; }
  snapHands() {
    for (let i = 0; i < 2; i++) {
      const h = this.hands[i];
      const [rx, ry] = this.rest[i];
      h.x = h.px = this.x + rx * this.w * this.facing; h.y = h.py = this.cy + ry * this.h;
    }
  }
  handWorld(lx, ly) { return [this.x + lx * this.facing, this.cy + ly]; }

  startMove(def, opts = {}) {
    if (this.move && this.move.def.onEnd) this.move.def.onEnd(this, this.move);
    const spd = (opts.speed || 1) * (def.air ? 1 : 1);
    this.move = { def, t: 0, dur: def.dur / spd, hitSets: def.hits ? def.hits.map(() => new Set()) : [], fired: new Set(), opts, landed: false, hitCount: 0, level: opts.level || 0 };
    for (const h of this.hands) { if (h.trail) { h.trail.open = false; h.trail = null; } }
    if (def.onStart) def.onStart(this, this.move);
    return this.move;
  }
  endMove() {
    const m = this.move;
    if (!m) return;
    if (m.def.onEnd) m.def.onEnd(this, m);
    for (const h of this.hands) { h.anim = false; h.glow = null; if (h.trail) { h.trail.open = false; h.trail = null; } }
    this.move = null; this.moveSq = 0; this.moveLean = 0;
  }
  moveK() { return this.move ? clamp(this.move.t / this.move.dur, 0, 1) : 1; }

  updateMove(dt) {
    const m = this.move; if (!m) return;
    const def = m.def;
    const prevK = m.t / m.dur;
    m.t += dt;
    if (def.hold && def.hold(this, m)) m.t = Math.min(m.t, def.holdAt * m.dur);
    const k = clamp(m.t / m.dur, 0, 1);
    // timed events
    if (def.events) for (let i = 0; i < def.events.length; i++) {
      const ev = def.events[i];
      if (!m.fired.has(i) && k >= ev[0]) { m.fired.add(i); ev[1](this, m); }
    }
    if (def.keys) {
      const s = sampleKeys(def.keys, k);
      const reach = (m.opts.reach || 1), ks = this.keyScale;
      const F = this.hands[0], B = this.hands[1];
      F.anim = B.anim = true;
      F.lx = s.fx * ks * (s.fx > 0 ? reach : 1); F.ly = s.fy * ks; B.lx = s.bx * ks * (s.bx > 0 ? reach : 1); B.ly = s.by * ks;
      this.moveLean = s.lean; this.moveSq = s.sq;
    }
    if (def.update) def.update(this, m, dt, k);
    // trails
    if (def.trail) {
      for (const [hi, t0, t1] of def.trail) {
        const h = this.hands[hi];
        if (k >= t0 && k <= t1) {
          if (!h.trail) h.trail = this.game.fx.trail({ w: (def.trailW || 26) * (h.r / 15), owner: this });
        } else if (h.trail && k > t1) { h.trail.open = false; h.trail = null; }
      }
    }
    // hit windows
    if (def.hits) {
      def.hits.forEach((hit, idx) => {
        if (k >= hit.t0 && k <= hit.t1) this.game.checkHit(this, hit, m.hitSets[idx], m);
      });
    }
    if (k >= 1) { this.endMove(); }
  }

  // physics + collisions with the room
  physics(dt) {
    const room = this.game.room;
    this.px = this.x; this.py = this.y;
    this.wasGround = this.onGround;
    if (!this.onGround || this.vy < 0) this.vy += GRAV * this.gravScale * dt;
    this.vy = Math.min(this.vy, 2200);
    const prevY = this.y;
    this.x += this.vx * dt; this.y += this.vy * dt;
    // walls
    const hw = this.w * 0.42;
    let hitWall = 0;
    if (this.x < room.x1 + hw) { this.x = room.x1 + hw; hitWall = -1; }
    if (this.x > room.x2 - hw) { this.x = room.x2 - hw; hitWall = 1; }
    if (hitWall) this.onWall(hitWall);
    // ground / platforms
    this.onGround = false;
    if (this.y >= room.floor) { this.landOn(room.floor); }
    else if (this.vy >= 0 && this.dropThrough <= 0) {
      for (const p of room.platforms) {
        if (this.x > p.x1 - 6 && this.x < p.x2 + 6 && prevY <= p.y + 1 && this.y >= p.y) { this.landOn(p.y); break; }
      }
    }
    if (this.dropThrough > 0) this.dropThrough -= dt;
    if (this.y < -1400) this.y = -1400;
  }
  landOn(y) {
    const impact = this.vy;
    this.y = y;
    if (this.groundBounce > 0 && impact > 500) {
      this.vy = -impact * 0.45; this.groundBounce--; this.onBounce(impact);
      return;
    }
    this.vy = 0; this.onGround = true;
    if (!this.wasGround && impact > 200) this.onLand(impact);
  }
  onWall(dir) {
    if (this.wallBounce > 0 && Math.abs(this.vx) > 420) {
      this.wallBounce--;
      this.game.onWallSplat(this, dir, this.vx);
      this.vx = -this.vx * 0.5; this.vy = Math.min(this.vy, -380);
    } else this.vx = 0;
  }
  onBounce(impact) { this.game.onGroundBounce(this, impact); }
  onLand(impact) {
    this.sqv += Math.min(impact, 1400) * 0.0032;
    if (impact > 500) this.game.fx.dust(this.x, this.y, 5, 0, 0.9);
  }

  // visuals update (squash springs, legs, hands)
  animate(dt) {
    this.anim += dt;
    // squash spring
    const k = 300, c = 19;
    this.sqv += (-(this.sq) * k - this.sqv * c) * dt;
    this.sq += this.sqv * dt;
    this.sq = clamp(this.sq, -0.22, 0.4);
    // lean
    const targetLean = this.moveLean + (this.move ? 0 : clamp(this.vx / 2400, -0.12, 0.12) * this.facing);
    this.lean = damp(this.lean, targetLean, 22, dt);
    // ---- walk cycle: step / plant / push-off, body hop, waddle ----
    const sp = Math.abs(this.vx);
    const walking = this.onGround && sp > 30 && !this.move;
    this.walkAmt = damp(this.walkAmt || 0, walking ? Math.min(1, sp / 360) : 0, walking ? 14 : 10, dt);
    const prevPhase = this.legPhase;
    if (walking) this.legPhase += dt * (8.5 + sp * 0.016);
    else if (this.walkAmt > 0.02) { // finish the current step instead of freezing mid-stride
      const target = Math.ceil(this.legPhase / Math.PI) * Math.PI;
      this.legPhase = Math.min(target, this.legPhase + dt * 9);
    }
    if (walking && Math.floor(prevPhase / Math.PI) !== Math.floor(this.legPhase / Math.PI)) this.onStep();
    const ph = this.legPhase, sn = Math.sin(ph), w = this.walkAmt;
    const stride = 7.5 * w * (this.w / 76), liftH = 7 * w * (this.h / 74);
    this.bob = Math.abs(sn) * 4.2 * w * (this.h / 74);        // hop up mid-stride
    this.walkSq = Math.pow(1 - Math.abs(sn), 4) * 0.075 * w;  // squash on each foot plant
    this.waddle = damp(this.waddle || 0, sn * 0.075 * w, 30, dt);
    if (this.onGround) {
      // lifted foot swings forward in an arc; planted foot slides back and stays on the floor
      this.legL = [-Math.cos(ph) * stride, Math.max(0, sn) * liftH - this.bob];
      this.legR = [Math.cos(ph) * stride, Math.max(0, -sn) * liftH - this.bob];
      if (w < 0.02) { this.legL = damp2(this.legL, [0, 0], dt); this.legR = damp2(this.legR, [0, 0], dt); }
    } else {
      const t = clamp(this.vy / 900, -1, 1);
      this.legL = damp2(this.legL, [-2.5, 4 + t * 2], dt); this.legR = damp2(this.legR, [2.5, 4 - t * 2], dt);
    }
    // idle breathing
    this.breath = (this.onGround && !this.move && w < 0.2) ? Math.sin(this.anim * 2.6 + this.seed) * 0.022 : 0;
    // smooth turn-around
    this.faceS = damp(this.faceS ?? this.facing, this.facing, 26, dt);
    // blinking
    this.blink -= dt; if (this.blink < 0) { this.blinkT = 0.11; this.blink = R.range(1.8, 4.5); }
    if (this.blinkT > 0) this.blinkT -= dt;
    if (this.flash > 0) this.flash -= dt;
    if (this.hurtFace > 0) this.hurtFace -= dt;
    if (this.shake > 0) this.shake -= dt;
    this.updateHands(dt);
  }
  onStep() {}
  updateHands(dt) {
    const bob = Math.sin(this.anim * 3.2 + this.seed) * 3;
    for (let i = 0; i < 2; i++) {
      const h = this.hands[i];
      h.px = h.x; h.py = h.y;
      let tx, ty;
      if (h.anim) {
        [tx, ty] = this.handWorld(h.lx, h.ly);
        const ox = h.x, oy = h.y;
        h.x = tx; h.y = ty;
        h.vx = (h.x - ox) / dt; h.vy = (h.y - oy) / dt;
      } else {
        const [rx, ry] = this.restPose(i);
        [tx, ty] = this.handWorld(rx * this.w, ry * this.h + (i === 0 ? bob : -bob * 0.8) - (this.bob || 0) * 0.7);
        const ax = (tx - h.x) * h.k - h.vx * h.c;
        const ay = (ty - h.y) * h.k - h.vy * h.c;
        h.vx += ax * dt; h.vy += ay * dt;
        h.x += h.vx * dt; h.y += h.vy * dt;
      }
      if (h.trail) h.trail.pts.push({ x: h.x, y: h.y, age: 0 });
      // pointing angle: forward with vertical tilt, swinging toward velocity on fast strikes
      const tilt = clamp((h.y - this.cy) / 70, -1, 1) * 0.55;
      let ta = this.facing > 0 ? tilt : Math.PI - tilt;
      const sp = Math.hypot(h.vx, h.vy);
      if (sp > 650) ta = angLerp(ta, Math.atan2(h.vy, h.vx), clamp((sp - 650) / 900, 0, 0.85));
      h.ang = angLerp(h.ang, ta, 1 - Math.exp(-28 * dt));
      // visibility (pop in when used, linger, then shrink away)
      if (this.autoHide) {
        if (h.want) { h.linger = 0.22; h.vis = Math.min(1, h.vis + dt / 0.06); }
        else if (h.linger > 0) h.linger -= dt;
        else h.vis = Math.max(0, h.vis - dt / 0.12);
      }
    }
  }
  restPose(i) {
    const r = this.rest[i];
    if (!this.onGround) return [r[0] * 0.9, r[1] - 0.25 - clamp(this.vy / 3000, -0.2, 0.2)];
    return r;
  }

  // ---------- rendering ----------
  pose(alpha) {
    return {
      x: lerp(this.px, this.x, alpha) + (this.shake > 0 ? jit(this.id * 3 + this.shake * 100, 4) : 0),
      y: lerp(this.py, this.y, alpha),
    };
  }
  faceState() {
    const e = this.eyes;
    let type = e.type;
    if (this.dead) type = 'dead';
    else if (this.hurtFace > 0) type = 'hurt';
    else if (this.blinkT > 0) type = 'blink';
    return { ...e, type };
  }
  blobOpts(px, py) {
    const scale = this.scale;
    return {
      w: this.w * scale, h: this.h * scale, sq: this.sq + (this.moveSq < 0 ? this.moveSq * 0.35 : this.moveSq) + (this.walkSq || 0) + (this.breath || 0),
      turn: 0.8 + 0.2 * Math.abs(this.faceS ?? this.facing), eyeFacing: this.faceS ?? this.facing, tick: (this.walkAmt || 0) < 0.08 && this.onGround, lean: this.lean, facing: this.facing,
      legL: this.legL, legR: this.legR, fill: this.fill, lw: this.lw, seed: this.seed, shape: this.shape,
      eyes: this.faceState(), flash: this.flash > 0, noLegs: this.noLegs, pattern: this.patternType ? hatch(this.game.ctx, this.patternType) : null,
      faceInk: (this.patternType === 'dark' || this.fill === INK) ? PAPER : null,
      eyeY: this.eyeY, eyeR: this.eyeR, eyeSpread: this.eyeSpread, eyeX: this.eyeX,
    };
  }
  handOpts(i, alpha) {
    const h = this.hands[i];
    const pose = (this.move && this.move.def.pose) ? (typeof this.move.def.pose === 'string' ? this.move.def.pose : this.move.def.pose[i]) : h.pose;
    return { vx: h.vx, vy: h.vy, lw: this.lw, facing: this.facing, ang: h.ang, pose, seed: this.seed + i * 40, flash: this.flash > 0, blur: this.game.settings.blur, glow: h.glow, fill: this.handFill || PAPER };
  }
  drawShadow(ctx, alpha) {
    const { x, y } = this.pose(alpha);
    const g = this.game.room.groundBelow(x, y);
    const hgt = g - y;
    const s = clamp(1 - hgt / 500, 0.25, 1);
    ctx.fillStyle = 'rgba(28,28,30,0.13)';
    ctx.beginPath(); ctx.ellipse(x, g + 2, this.w * 0.5 * s * this.scale, 6 * s, 0, 0, TAU); ctx.fill();
  }
  draw(ctx, alpha) {
    const { x, y } = this.pose(alpha);
    const dx = x - this.x;
    const hx = (h) => lerp(h.px, h.x, alpha) + dx, hy = (h) => lerp(h.py, h.y, alpha);
    const F = this.hands[0], B = this.hands[1];
    const bFront = (B.x - this.x) * this.facing > this.w * 0.15 && this.move;
    const vs = (h) => (h.vis >= 1 ? 1 : Ease.outBack(h.vis));
    const dh = (h, i) => { if (h.vis > 0.02) drawHand(ctx, hx(h), hy(h), h.r * this.scale * vs(h), this.handOpts(i, alpha)); };
    if (!bFront) dh(B, 1);
    ctx.save(); ctx.translate(x, y); ctx.rotate(this.waddle || 0); ctx.translate(0, -(this.bob || 0));
    drawBlob(ctx, this.blobOpts());
    this.drawExtras && this.drawExtras(ctx);
    ctx.restore();
    if (bFront) dh(B, 1);
    dh(F, 0);
  }
  // flat silhouette for afterimages
  silhouette() {
    const o = this.blobOpts(); o.eyes = false; o.pattern = null;
    return { x: this.x, y: this.y, o, hands: this.hands.filter((h) => h.vis > 0.3).map((h) => [h.x, h.y, h.r * h.vis]) };
  }
  static drawSilhouette(ctx, s, k, color = INK) {
    ctx.globalAlpha = k * 0.32;
    ctx.save(); ctx.translate(s.x, s.y);
    drawBlob(ctx, { ...s.o, fill: color, ink: color, lw: 2, eyes: false });
    ctx.restore();
    ctx.fillStyle = color;
    for (const [x, y, r] of s.hands) { ctx.beginPath(); ctx.arc(x, y, r + 2, 0, TAU); ctx.fill(); }
    ctx.globalAlpha = 1;
  }
}
function damp2(a, b, dt) { return [damp(a[0], b[0], 14, dt), damp(a[1], b[1], 14, dt)]; }
