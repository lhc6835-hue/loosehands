// ---------- doodle-creature enemies (concept B: blobs like the hero) ----------
import { Character } from './character.js';
import { sfx } from './audio.js';
import { clamp, approach, R, sign, TAU, Ease, lerp } from './util.js';
import { ACCENT, INK, PAPER, text, FONT_T, jit, star, inkCircle, GOLD } from './draw.js';

const K = (t, f, b, lean = 0, sq = 0, ease = 'inOutQuad') => [t, f[0], f[1], b[0], b[1], lean, sq, ease];
const ER = [40, 8, -34, 4];
const erest = (t, e = 'inOutCubic') => [t, ER[0], ER[1], ER[2], ER[3], 0, 0, e];

export const EMOVES = {
  swipe: {
    dur: 0.95, tele: [0.05, 0.56],
    keys: [erest(0), K(0.5, [-14, -34], [-36, 6], -0.18, 0.12, 'outCubic'), K(0.56, [-18, -36], [-36, 6], -0.2, 0.13, 'linear'), K(0.64, [86, 2], [-30, 6], 0.2, -0.1, 'outExpo'), K(0.8, [80, 4], [-30, 6], 0.12, -0.04, 'linear'), erest(1)],
    hits: [{ t0: 0.58, t1: 0.72, hand: 0, r: 24, dmg: 10, kb: [420, -220] }],
    trail: [[0, 0.56, 0.74]],
    events: [[0.56, (c) => { sfx('whoosh', 0.8); if (c.onGround) c.vx = c.facing * 260; }]],
  },
  pounce: {
    dur: 1.05, tele: [0.05, 0.45], pose: 'open',
    keys: [erest(0), K(0.4, [20, 24], [-20, 24], -0.1, 0.32, 'outCubic'), K(0.48, [60, -20], [40, -26], 0.2, -0.25, 'outExpo'), K(0.85, [60, -10], [40, -14], 0.1, -0.1, 'linear'), erest(1)],
    hits: [{ t0: 0.46, t1: 0.86, hand: 'area', area: [10, 0], r: 30, dmg: 8, kb: [360, -260] }],
    events: [[0.45, (c) => { const p = c.game.player; const d = clamp(Math.abs(p.x - c.x), 120, 420); c.vx = c.facing * d * 1.6; c.vy = -640; c.onGround = false; sfx('jump'); }]],
    update(c, m, dt, k) { if (k > 0.5 && c.onGround && k < 0.85) m.t = 0.85 * m.dur; },
  },
  slam: {
    dur: 1.45, tele: [0.05, 0.62], armor: true,
    keys: [erest(0), K(0.55, [16, -78], [-12, -82], -0.2, -0.16, 'outCubic'), K(0.62, [18, -84], [-10, -88], -0.22, -0.18, 'linear'), K(0.69, [70, 44], [40, 46], 0.26, 0.22, 'outExpo'), K(0.88, [66, 42], [38, 44], 0.2, 0.12, 'linear'), erest(1)],
    hits: [{ t0: 0.66, t1: 0.74, hand: 'both', r: 40, dmg: 17, kb: [480, -520] }],
    trail: [[0, 0.62, 0.74], [1, 0.62, 0.74]],
    events: [[0.6, (c) => sfx('whooshBig')], [0.69, (c) => {
      const g = c.game; const x = c.x + c.facing * c.w * 0.85;
      g.cam.shake(0.35); g.fx.dust(x, c.y, 10, 0, 1.6); g.fx.ring(x, c.y, 20, 500, 0.3, 5); sfx('slam');
      g.spawnShock(x, c.y, 1, c.elite ? 12 : 9); g.spawnShock(x, c.y, -1, c.elite ? 12 : 9);
    }]],
  },
  sweep: {
    dur: 1.2, tele: [0.05, 0.55], armor: true,
    keys: [erest(0), K(0.5, [-60, -10], [-40, 0], -0.22, 0.12, 'outCubic'), K(0.56, [-64, -12], [-44, 0], -0.24, 0.13, 'linear'), K(0.66, [40, -30], [-30, 0], 0.0, 0, 'linear'), K(0.74, [110, 6], [-30, 4], 0.24, -0.1, 'outQuad'), K(0.88, [100, 8], [-30, 4], 0.14, -0.04, 'linear'), erest(1)],
    hits: [{ t0: 0.6, t1: 0.78, hand: 0, r: 40, dmg: 14, kb: [640, -300] }],
    trail: [[0, 0.56, 0.8]], trailW: 40,
    events: [[0.56, (c) => { sfx('whooshBig'); c.vx = c.facing * 200; }]],
  },
  inkball: {
    dur: 1.0, tele: [0.05, 0.5],
    keys: [erest(0), K(0.48, [-40, -40], [-30, 6], -0.2, 0.1, 'outCubic'), K(0.58, [70, -30], [-30, 6], 0.18, -0.1, 'outExpo'), K(0.75, [64, -26], [-30, 6], 0.1, -0.04, 'linear'), erest(1)],
    trail: [[0, 0.5, 0.62]],
    events: [[0.56, (c) => {
      const g = c.game, p = g.player;
      const [hx, hy] = c.handWorld(70 * c.keyScale, -30 * c.keyScale);
      const dx = p.x - hx, t = clamp(Math.abs(dx) / 620, 0.45, 1.1);
      const vx = dx / t, vy = ((p.cy - hy) - 0.5 * 1400 * t * t) / t;
      g.addProjectile({ x: hx, y: hy, vx, vy, g: 1400, r: 13, dmg: c.dmg(9), team: 'enemy', type: 'ink', reflect: true, life: 3 });
      if (c.elite) { g.addProjectile({ x: hx, y: hy, vx: vx * 0.75, vy: vy * 1.05, g: 1400, r: 11, dmg: c.dmg(7), team: 'enemy', type: 'ink', reflect: true, life: 3 }); }
      sfx('shoot');
    }]],
  },
  bash: {
    dur: 1.0, tele: [0.05, 0.5], pose: 'open',
    keys: [K(0, [46, -4], [40, 10]), K(0.48, [20, -4], [14, 10], -0.2, 0.14, 'outCubic'), K(0.58, [100, -6], [94, 10], 0.26, -0.14, 'outExpo'), K(0.76, [94, -6], [88, 10], 0.16, -0.06, 'linear'), K(1, [46, -4], [40, 10], 0, 0)],
    hits: [{ t0: 0.54, t1: 0.7, hand: 'both', r: 32, dmg: 12, kb: [600, -260] }],
    trail: [[0, 0.5, 0.72], [1, 0.5, 0.72]],
    events: [[0.52, (c) => { sfx('whooshBig'); c.vx = c.facing * 380; }]],
  },
  charge: {
    dur: 1.6, tele: [0.03, 0.42],
    keys: [erest(0), K(0.4, [-10, 10], [-40, 10], -0.25, 0.25, 'outCubic'), K(0.46, [70, -4], [56, 8], 0.35, -0.2, 'outExpo'), K(0.75, [70, -4], [56, 8], 0.35, -0.2, 'linear'), K(0.85, [30, 20], [-20, 20], -0.2, 0.2, 'outQuad'), erest(1)],
    hits: [{ t0: 0.44, t1: 0.76, hand: 'area', area: [20, 0], r: 38, dmg: 14, kb: [700, -300] }],
    update(c, m, dt, k) {
      if (k < 0.42) { c.shake = 0.02; if (Math.random() < 0.3) c.game.fx.dust(c.x - c.facing * 20, c.y, 1, -c.facing, 0.6); }
      else if (k < 0.76) { c.vx = c.facing * 980 * c.spd; c.ghosting = 0.03; if (Math.random() < 0.5) c.game.fx.dust(c.x, c.y, 1, -c.facing, 0.8); }
      else c.vx = approach(c.vx, 0, 3500 * dt);
    },
    events: [[0.43, (c) => { sfx('dash'); }]],
  },
  dive: {
    dur: 1.5, tele: [0.03, 0.4],
    keys: [erest(0), K(0.36, [-20, -40], [-40, -30], -0.25, -0.1, 'outCubic'), K(0.44, [60, 20], [40, 30], 0.3, -0.25, 'outExpo'), K(0.8, [60, 20], [40, 30], 0.3, -0.2, 'linear'), erest(1)],
    hits: [{ t0: 0.42, t1: 0.82, hand: 'area', area: [10, -10], r: 32, dmg: 11, kb: [420, -300] }],
    update(c, m, dt, k) {
      if (k < 0.4) { c.vx *= 0.9; c.vy = -40; c.shake = 0.02; const p = c.game.player; m.ax = p.x - c.x; m.ay = (p.cy) - c.cy; }
      else if (k < 0.8) { const d = Math.hypot(m.ax, m.ay) || 1; c.vx = (m.ax / d) * 760; c.vy = (m.ay / d) * 760; c.ghosting = 0.03; }
      else { c.vx *= 0.92; c.vy = -160; }
    },
    events: [[0.42, (c) => sfx('dash')]],
  },
  fuse: {
    dur: 1.05, tele: [0, 1],
    keys: [erest(0), K(0.9, [30, -50], [-30, -50], 0, 0.3, 'outQuad'), K(1, [30, -50], [-30, -50], 0, 0.35)],
    update(c, m, dt, k) { c.vx = approach(c.vx, 0, 1000 * dt); c.shake = 0.02; c.flash = (Math.floor(k * k * 14) % 2) ? 0.02 : 0; c.sqv += (k > 0.7 ? 6 : 2) * dt * (Math.random() - 0.3); },
    events: [[0.99, (c) => { c.game.explode(c.x, c.cy, 140, c.dmg(22), c); c.die(true); }]],
  },
};

export const ENEMY_TYPES = {
  scribble: { name: 'Scribble', hp: 34, w: 60, h: 66, speed: 150, range: 90, moves: ['swipe'], cd: [1.0, 2.0], coins: 3, shape: 'blob', pattern: null, brow: 1 },
  hopper: { name: 'Hopper', hp: 22, w: 46, h: 46, speed: 200, range: 260, moves: ['pounce'], cd: [1.2, 2.2], coins: 2, shape: 'round', pattern: 'dots', brow: 1.2, handR: 10 },
  brute: { name: 'Brute', hp: 150, w: 108, h: 110, speed: 95, range: 130, moves: ['slam', 'sweep'], cd: [1.4, 2.4], coins: 8, shape: 'wide', pattern: 'diag', mass: 2.4, poise: 26, handR: 25, brow: 1.4, mouth: 'teeth' },
  flinger: { name: 'Flinger', hp: 30, w: 58, h: 76, speed: 140, range: 520, keep: 330, moves: ['inkball'], cd: [1.6, 2.6], coins: 4, shape: 'tall', pattern: 'lines', brow: 0.8, mouth: 'o' },
  guard: { name: 'Guard', hp: 64, w: 72, h: 78, speed: 120, range: 110, moves: ['bash'], cd: [1.2, 2.2], coins: 5, shape: 'round', pattern: 'cross', guard: true, handR: 22, brow: 1, rest: [[0.62, -0.05], [0.55, 0.14]] },
  dasher: { name: 'Dasher', hp: 40, w: 64, h: 62, speed: 160, range: 480, moves: ['charge'], cd: [1.8, 2.8], coins: 4, shape: 'spiky', pattern: null, brow: 1.6, mouth: 'teeth' },
  floaty: { name: 'Floaty', hp: 28, w: 60, h: 64, speed: 170, range: 360, moves: ['dive'], cd: [1.6, 2.6], coins: 4, shape: 'ghost', pattern: 'grey', fly: true, brow: 0, mouth: 'o' },
  fuse: { name: 'Fuse', hp: 24, w: 54, h: 56, speed: 185, range: 80, moves: ['fuse'], cd: [0.2, 0.4], coins: 3, shape: 'round', pattern: 'dark', brow: 1.2, fuse: true },
};

export class Enemy extends Character {
  constructor(game, type, x, y, o = {}) {
    const T = ENEMY_TYPES[type];
    const lvl = o.lvl || 0;
    const hpMul = (1 + lvl * 0.22) * (o.elite ? 2.3 : 1) * (o.hpMul || 1);
    super(game, { x, y, w: T.w * (o.elite ? 1.15 : 1), h: T.h * (o.elite ? 1.15 : 1), hp: Math.round(T.hp * hpMul), team: 'enemy', handR: (T.handR || 14) * 0.8 * (o.elite ? 1.15 : 1), shape: T.shape, pattern: T.pattern, mass: T.mass || 1, lw: o.elite ? 5.5 : 4, rest: T.rest });
    this.type = type; this.T = T; this.elite = !!o.elite; this.lvl = lvl;
    this.dmgMul = (1 + lvl * 0.14) * (o.elite ? 1.3 : 1) * (o.dmgMul || 1);
    this.spd = (1 + lvl * 0.05) * (o.elite ? 1.12 : 1) * (o.spdMul || 1);
    this.ai = 'spawn'; this.spawnT = 0.7; this.scale = 0;
    this.cool = R.range(0.6, 1.4);
    this.token = false; this.poise = T.poise || 0; this.poiseDmg = 0;
    this.eyes.brow = T.brow; this.eyes.mouth = T.mouth || null;
    this.facing = game.player && game.player.x < x ? -1 : 1;
    this.noLegs = !!T.fly;
    if (T.fly) { this.gravScale = 0; this.hoverY = y; }
    this.coins = Math.round(T.coins * (o.elite ? 3 : 1));
    if (T.guard) for (const h of this.hands) h.pose = 'open';
    this.strafe = R.range(-1, 1); this.thinkT = 0;
    this.deadT = 0;
  }
  dmg(v) { return Math.round(v * this.dmgMul); }
  get targetable() { return !this.dead && this.ai !== 'spawn' && !this.grabbed; }
  releaseToken() { if (this.token) { this.token = false; this.game.tokens++; } }

  update(dt) {
    const g = this.game, p = g.player;
    if (this.ai === 'spawn') {
      this.spawnT -= dt;
      const k = clamp(1 - this.spawnT / 0.45, 0, 1);
      this.scale = Ease.outBack(k);
      if (this.spawnT <= 0) { this.ai = 'idle'; this.scale = 1; }
      this.animate(dt); if (!this.T.fly) this.physics(dt);
      return;
    }
    // status
    const st = this.status;
    if (st.burn > 0) { st.burn -= dt; st.burnT -= dt; if (st.burnT <= 0) { st.burnT = 0.5; g.damageEnemy(this, 3, { silent: true }); g.fx.add({ type: 'streak', x: this.x + R.range(-20, 20), y: this.cy, vy: -300, life: 0.3, size: 3, color: ACCENT }); } }
    if (st.slow > 0) st.slow -= dt;
    const slow = st.slow > 0 ? 0.6 : 1;
    if (this.dead) { this.updateDead(dt); return; }
    if (this.grabbed) { this.animate(dt); return; }
    if (this.thrown) {
      this.gravScale = 0.6;
      g.thrownTick(this);
      if (this.onGround || Math.abs(this.vx) < 100) { this.thrown = 0; this.gravScale = this.T.fly ? 0 : 1; }
    }
    if (this.ghosting > 0) {
      this.ghosting -= dt; this.ghostT -= dt;
      if (this.ghostT <= 0) { this.ghostT = 0.03; const s = this.silhouette(); g.fx.ghost((ctx, k) => Character.drawSilhouette(ctx, s, k), 0.18); }
    }
    if (this.hitstun > 0) {
      this.hitstun -= dt * (this.onGround ? 1 : 0.6);
      if (this.T.fly && !this.thrown) { this.gravScale = this.airHit ? 0.6 : 0; this.vx *= Math.pow(0.02, dt); if (!this.airHit) this.vy *= Math.pow(0.02, dt); }
      else this.gravScale = this.airHit ? 0.72 + this.juggle * 0.05 : 1;
      if (this.onGround) this.vx = approach(this.vx, 0, 2000 * dt);
      if (this.airHit && this.onGround && this.vy === 0 && !this.T.fly) { this.airHit = false; this.down = 0.5; this.hitstun = 0; this.juggle = 0; this.sqv = 4; g.fx.dust(this.x, this.y, 6, 0, 1.2); sfx('land'); }
      if (this.hitstun <= 0) { this.airHit = false; this.juggle = 0; if (this.T.fly) { this.gravScale = 0; } }
    } else if (this.down > 0) {
      this.down -= dt; this.vx = approach(this.vx, 0, 2400 * dt); this.moveSq = 0.35 * Math.min(1, this.down * 3);
      if (this.down <= 0) { this.moveSq = 0; this.sqv = -3; this.cool = Math.max(this.cool, 0.4); }
    } else {
      this.think(dt * slow, p);
    }
    if (this.move) this.updateMove(dt * slow);
    if (this.T.fly && !this.dead && this.hitstun <= 0 && !this.move) {
      const ty = (this.hoverY ?? -200) + Math.sin(this.anim * 2 + this.seed) * 14;
      this.vy = (ty - this.y) * 3;
    }
    this.physics(dt);
    this.animate(dt);
    // telegraph eyes
    const m = this.move;
    this.tele = m && m.def.tele && this.moveK() >= m.def.tele[0] && this.moveK() <= m.def.tele[1];
    for (const h of this.hands) h.glow = this.tele ? ACCENT : null;
    this.eyes.type = this.tele ? 'big' : 'dot';
    if (p) { this.eyes.lookX = clamp((p.x - this.x) / 300, -1, 1) * this.facing * 0.5 + (this.facing > 0 ? 0.3 : -0.3); }
  }
  think(dt, p) {
    const g = this.game, T = this.T;
    if (!p || p.state === 'dead') { this.vx = approach(this.vx, 0, 1000 * dt); return; }
    if (this.move) { if (this.onGround && !this.move.def.update) this.vx = approach(this.vx, 0, 1800 * dt); return; }
    this.cool -= dt;
    if (this.hopping) { if (this.onGround) this.hopping = false; else return; }
    const dx = p.x - this.x, adx = Math.abs(dx);
    this.facing = dx < 0 ? -1 : 1;
    let want = 0;
    const range = T.range;
    if (T.keep) { // ranged: keep distance
      if (adx < T.keep - 60) want = -this.facing; else if (adx > T.keep + 120) want = this.facing;
    } else if (adx > range * 0.85) want = this.facing;
    // separation
    for (const o of g.enemies) {
      if (o === this || o.dead) continue;
      const d = this.x - o.x;
      if (Math.abs(d) < (this.w + o.w) * 0.45 && Math.abs(this.y - o.y) < 60) want += sign(d) * 0.8;
    }
    // waiting enemies hover at a distance (beat-'em-up crowd rule)
    if (!this.token && adx < range * 1.6 && this.cool > 0 && !T.keep) { this.thinkT -= dt; if (this.thinkT <= 0) { this.thinkT = R.range(0.5, 1.2); this.strafe = R.range(-1, 1); } want = this.strafe * 0.6 - (adx < range * 0.9 ? this.facing * 0.7 : 0); }
    const sp = T.speed * this.spd;
    if (!T.fly && this.onGround && Math.abs(want) > 0.2) {
      const hz = g.room.hazardAhead(this.x, sign(want), this.w * 0.5 + 24);
      if (hz) {
        const across = (p.x - this.x) * sign(want) > 0 && Math.abs(p.x - this.x) > 60;
        if (across) { this.vy = -820; this.onGround = false; this.hopping = true; this.vx = sign(want) * Math.max(260, (hz.x2 - hz.x1 + this.w) * 1.4); return; }
        else want = 0;
      }
    }
    if (T.fly) {
      this.vx = approach(this.vx, clamp(want, -1, 1) * sp, 900 * dt);
      this.hoverY = g.room.floor - 220 + Math.sin(this.seed) * 40;
    } else this.vx = approach(this.vx, clamp(want, -1, 1) * sp, 1400 * dt);
    if (this.onGround && T.speed && Math.random() < 0.002 && g.room.platforms.length) this.tryJump(p);
    // attack decision
    const inRange = adx < range && (T.fly || Math.abs(p.y - this.y) < 140);
    if (this.cool <= 0 && inRange) {
      const needToken = !T.keep && !T.fuse;
      if (!needToken || g.tokens > 0 || this.elite) {
        if (needToken && !this.elite) { g.tokens--; this.token = true; }
        const mv = R.pick(T.moves);
        this.startMove(EMOVES[mv]);
        this.superArmor = !!EMOVES[mv].armor;
        if (EMOVES[mv].tele) { sfx('telegraph'); this.excl = 0.5; }
        this.cool = R.range(T.cd[0], T.cd[1]) / (this.elite ? 1.3 : 1);
      }
    }
  }
  tryJump(p) { if (p.y < this.y - 60) { this.vy = -900; this.onGround = false; } }
  endMove() { super.endMove(); this.releaseToken(); this.superArmor = false; }
  updateMove(dt) { super.updateMove(dt); }
  die(silent) {
    if (this.dead) return;
    this.dead = true; this.deadT = 0; this.releaseToken(); this.endMove();
    this.game.onEnemyDeath(this, silent);
  }
  updateDead(dt) {
    this.deadT += dt;
    this.gravScale = 1;
    this.vx = approach(this.vx, 0, (this.onGround ? 2400 : 200) * dt);
    this.physics(dt); this.animate(dt);
    this.moveSq = this.onGround ? Math.min(0.4, this.moveSq + dt * 2) : 0;
    if (this.deadT > 0.55 && !this.remove) this.game.popEnemy(this);
  }
  drawExtras(ctx) {
    // elite crown scribble
    if (this.elite && !this.dead) {
      const y = -this.h * (1.08 - this.sq * 0.6) * this.scale - 6;
      ctx.save(); ctx.translate(this.lean * 30 * this.facing, y);
      ctx.beginPath();
      ctx.moveTo(-16, 6); ctx.lineTo(-18, -12); ctx.lineTo(-8, -2); ctx.lineTo(0, -16); ctx.lineTo(8, -2); ctx.lineTo(18, -12); ctx.lineTo(16, 6); ctx.closePath();
      ctx.fillStyle = GOLD; ctx.fill(); ctx.strokeStyle = INK; ctx.lineWidth = 3; ctx.lineJoin = 'round'; ctx.stroke();
      ctx.restore();
    }
    if (this.T.fuse && !this.dead) {
      // fuse wick
      const top = -this.h * (1 - this.sq) * this.scale;
      ctx.strokeStyle = INK; ctx.lineWidth = 3; ctx.beginPath(); ctx.moveTo(0, top); ctx.quadraticCurveTo(8, top - 14, 4, top - 22); ctx.stroke();
      if (Math.floor(this.anim * 20) % 2 || this.move) { star(ctx, 4, top - 24, 7, 3, 5, this.anim * 9); ctx.fillStyle = this.move ? ACCENT : GOLD; ctx.fill(); }
    }
    if (this.T.guard && !this.dead && this.hitstun <= 0) {
      // shield mark on front hand
    }
    if (this.excl > 0 || this.tele) {
      this.excl = Math.max(0, (this.excl || 0) - 1 / 120);
      const y = -this.h * this.scale - 34;
      const s = 1 + (this.excl > 0.35 ? (this.excl - 0.35) * 4 : 0);
      ctx.save(); ctx.translate(0, y); ctx.scale(s, s);
      text(ctx, '!', 0, 0, 34, { font: FONT_T, color: ACCENT, outline: 6, wobble: 1 });
      ctx.restore();
    }
  }
  draw(ctx, alpha) {
    if (this.ai === 'spawn') {
      // scribble-in circle
      const k = clamp(1 - this.spawnT / 0.7, 0, 1);
      ctx.save(); ctx.strokeStyle = INK; ctx.lineWidth = 3; ctx.globalAlpha = 1 - k * 0.6;
      ctx.beginPath(); ctx.arc(this.x, this.y - this.h / 2, this.w * 0.7, -Math.PI / 2, -Math.PI / 2 + TAU * Math.min(1, k * 1.6)); ctx.stroke();
      ctx.restore();
      if (this.scale < 0.05) return;
    }
    super.draw(ctx, alpha);
  }
}
