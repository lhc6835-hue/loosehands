// ---------- bosses: giant doodles with detached hands that fly ----------
import { Enemy, EMOVES, ENEMY_TYPES } from './enemies.js';
import { sfx } from './audio.js';
import { clamp, lerp, R, Ease, approach } from './util.js';
import { ACCENT, INK, PAPER } from './draw.js';

const K = (t, lean = 0, sq = 0, ease = 'inOutQuad') => [t, 40, 8, -34, 4, lean, sq, ease];
const ease = Ease;

// helpers to fly hands in world space during a move
function flyHand(c, i, wx, wy) { const h = c.hands[i]; h.anim = true; h.lx = (wx - c.x) * c.facing; h.ly = wy - c.cy; }
function restWorld(c, i) { const r = c.rest[i]; return [c.x + r[0] * c.w * c.facing, c.cy + r[1] * c.h]; }
function mixTo(c, i, wx, wy, u) { const [rx, ry] = m0(c, i); flyHand(c, i, lerp(rx, wx, u), lerp(ry, wy, u)); }
function m0(c, i) { const m = c.move; if (!m.start) m.start = [restWorld(c, 0), restWorld(c, 1)]; return m.start[i]; }

export const BMOVES = {
  bigSlam: {
    dur: 1.75, tele: [0, 0.56],
    keys: [K(0), K(0.5, -0.18, -0.12, 'outCubic'), K(0.66, 0.2, 0.22, 'outExpo'), K(0.86, 0.12, 0.12), K(1)],
    hits: [{ t0: 0.6, t1: 0.7, hand: 'both', r: 52, dmg: 20, kb: [500, -600] }],
    update(c, m, dt, k) {
      const g = c.game, p = g.player, fl = g.room.floor;
      if (k < 0.56) m.tx = lerp(m.tx ?? p.x, p.x, Math.min(1, dt * (c.phase > 1 ? 7 : 4)));
      const hy = fl - 300, gy = fl - c.handR;
      const X0 = m.tx - 48, X1 = m.tx + 48;
      if (k < 0.45) { const u = ease.outCubic(k / 0.45); mixTo(c, 0, X1, hy, u); mixTo(c, 1, X0, hy, u); }
      else if (k < 0.6) { const s = Math.sin(k * 140) * 4; flyHand(c, 0, X1 + s, hy - 20 * (k - 0.45) / 0.15); flyHand(c, 1, X0 - s, hy - 20 * (k - 0.45) / 0.15); }
      else if (k < 0.66) { const u = ease.inExpo((k - 0.6) / 0.06); flyHand(c, 0, X1, lerp(hy - 20, gy, u)); flyHand(c, 1, X0, lerp(hy - 20, gy, u)); }
      else if (k < 0.85) { flyHand(c, 0, X1, gy); flyHand(c, 1, X0, gy); }
      else { const u = ease.inOutCubic((k - 0.85) / 0.15); const [a, b] = restWorld(c, 0), [d, e] = restWorld(c, 1); flyHand(c, 0, lerp(X1, a, u), lerp(gy, b, u)); flyHand(c, 1, lerp(X0, d, u), lerp(gy, e, u)); }
    },
    events: [[0.6, (c) => sfx('whooshBig')], [0.66, (c, m) => {
      const g = c.game, fl = g.room.floor;
      g.cam.shake(0.5); g.fx.dust(m.tx, fl, 14, 0, 2); g.fx.ring(m.tx, fl, 30, 700, 0.35, 6); sfx('slam'); g.fx.debris(m.tx, fl - 10, 8);
      if (c.phase >= 2) { g.spawnShock(m.tx + 60, fl, 1, c.dmg(12)); g.spawnShock(m.tx - 60, fl, -1, c.dmg(12)); }
    }]],
  },
  clap: {
    dur: 1.5, tele: [0, 0.55], pose: 'open',
    keys: [K(0), K(0.5, -0.1, -0.08, 'outCubic'), K(0.62, 0.1, 0.1, 'outExpo'), K(1)],
    hits: [{ t0: 0.57, t1: 0.66, hand: 'both', r: 48, dmg: 18, kb: [0, -700] }],
    update(c, m, dt, k) {
      const g = c.game, p = g.player, fl = g.room.floor;
      if (k < 0.5) { m.tx = lerp(m.tx ?? p.x, p.x, Math.min(1, dt * 5)); m.ty = Math.min(fl - 50, lerp(m.ty ?? p.cy, p.cy, Math.min(1, dt * 5))); }
      const sp = 280;
      if (k < 0.45) { const u = ease.outCubic(k / 0.45); mixTo(c, 0, m.tx + sp * c.facing, m.ty, u); mixTo(c, 1, m.tx - sp * c.facing, m.ty, u); }
      else if (k < 0.56) { const s = (k - 0.45) / 0.11; flyHand(c, 0, m.tx + (sp + 30 * s) * c.facing, m.ty); flyHand(c, 1, m.tx - (sp + 30 * s) * c.facing, m.ty); }
      else if (k < 0.62) { const u = ease.inExpo((k - 0.56) / 0.06); flyHand(c, 0, m.tx + lerp(sp + 30, c.handR * 0.9, u) * c.facing, m.ty); flyHand(c, 1, m.tx - lerp(sp + 30, c.handR * 0.9, u) * c.facing, m.ty); }
      else if (k < 0.78) { flyHand(c, 0, m.tx + c.handR * 0.9 * c.facing, m.ty); flyHand(c, 1, m.tx - c.handR * 0.9 * c.facing, m.ty); }
      else { const u = ease.inOutCubic((k - 0.78) / 0.22); const [a, b] = restWorld(c, 0), [d, e] = restWorld(c, 1); flyHand(c, 0, lerp(m.tx + c.handR * c.facing, a, u), lerp(m.ty, b, u)); flyHand(c, 1, lerp(m.tx - c.handR * c.facing, d, u), lerp(m.ty, e, u)); }
    },
    events: [[0.56, () => sfx('whooshBig')], [0.62, (c, m) => { const g = c.game; g.cam.shake(0.4); g.fx.hitSpark(m.tx, m.ty, 1, 1.5); g.fx.speedLines(m.tx, m.ty, 12, 50); sfx('hitHeavy'); }]],
  },
  rocketHand: {
    dur: 1.3, tele: [0, 0.45],
    keys: [K(0), K(0.4, -0.2, 0.1, 'outCubic'), K(0.5, 0.25, -0.15, 'outExpo'), K(0.8, 0.15, -0.05), K(1)],
    hits: [{ t0: 0.47, t1: 0.78, hand: 0, r: 46, dmg: 16, kb: [600, -300] }],
    update(c, m, dt, k) {
      const g = c.game, p = g.player;
      const [rx, ry] = restWorld(c, 0);
      if (k < 0.45) { m.tx = p.x; m.ty = p.cy; const u = ease.outCubic(k / 0.45); flyHand(c, 0, rx - c.facing * 60 * u, ry - 30 * u + Math.sin(k * 120) * 3 * u); }
      else if (k < 0.62) { const u = ease.outExpo((k - 0.45) / 0.17); const dx = m.tx - rx, dy = m.ty - ry; const L = Math.hypot(dx, dy) || 1; const far = Math.min(900, L + 160); flyHand(c, 0, rx + dx / L * far * u, ry + dy / L * far * u); m.ex = rx + dx / L * far; m.ey = ry + dy / L * far; }
      else if (k < 0.75) flyHand(c, 0, m.ex, m.ey);
      else { const u = ease.inOutCubic((k - 0.75) / 0.25); flyHand(c, 0, lerp(m.ex, rx, u), lerp(m.ey, ry, u)); }
    },
    trail: [[0, 0.45, 0.66]], trailW: 60,
    events: [[0.45, () => sfx('whooshBig')]],
  },
  summon: {
    dur: 1.2, tele: [0, 0.5], pose: 'open',
    keys: [K(0), K(0.5, -0.1, -0.2, 'outCubic'), K(0.6, 0, 0.2, 'outExpo'), K(1)],
    update(c, m, dt, k) { const [a, b] = restWorld(c, 0), [d, e] = restWorld(c, 1); const u = Math.sin(Math.min(1, k / 0.6) * Math.PI); flyHand(c, 0, a, b - 120 * u); flyHand(c, 1, d, e - 120 * u); },
    events: [[0.6, (c) => { const g = c.game; const n = c.phase >= 2 ? 3 : 2; for (let i = 0; i < n; i++) g.spawnEnemy(R.pick(c.T.minions), g.room.x1 + 120 + R.next() * (g.room.x2 - g.room.x1 - 240)); sfx('spawn'); g.cam.shake(0.2); }]],
  },
  hop: {
    dur: 1.4, tele: [0, 0.3],
    keys: [K(0), K(0.28, 0, 0.3, 'outCubic'), K(0.34, 0, -0.3, 'outExpo'), K(0.7, 0, -0.1), K(0.8, 0, 0.35, 'outExpo'), K(1)],
    hits: [{ t0: 0.34, t1: 0.82, hand: 'area', area: [0, 10], r: 70, dmg: 16, kb: [500, -500] }],
    update(c, m, dt, k) {
      const g = c.game;
      if (k < 0.3) { m.tx = g.player.x; c.vx = 0; }
      if (k >= 0.3 && !m.jumped) { m.jumped = true; const T = 0.75; c.vx = (m.tx - c.x) / T; c.vy = -1050; c.onGround = false; sfx('jump'); }
      if (m.jumped && !m.land && c.onGround && k > 0.4) { m.land = true; m.t = Math.max(m.t, 0.78 * m.dur); c.vx = 0; g.cam.shake(0.5); g.fx.dust(c.x, c.y, 14, 0, 2); sfx('slam'); g.spawnShock(c.x + 80, c.y, 1, c.dmg(12)); g.spawnShock(c.x - 80, c.y, -1, c.dmg(12)); }
      if (m.jumped && !m.land && k > 0.7) m.t = Math.min(m.t, 0.7 * m.dur);
    },
  },
  inkFan: {
    dur: 1.2, tele: [0, 0.5],
    keys: [K(0), K(0.45, -0.2, 0.15, 'outCubic'), K(0.55, 0.2, -0.15, 'outExpo'), K(1)],
    update(c, m, dt, k) { const [a, b] = restWorld(c, 0); const u = k < 0.5 ? ease.outCubic(k / 0.5) : 1 - ease.outExpo((k - 0.5) / 0.5); flyHand(c, 0, a - c.facing * 60 * u, b - 80 * u); },
    events: [[0.52, (c) => {
      const g = c.game, n = c.phase >= 2 ? 7 : 5;
      const [hx, hy] = restWorld(c, 0);
      for (let i = 0; i < n; i++) { const a = -0.95 + (i / (n - 1)) * 0.9; const sp = 650; g.addProjectile({ x: hx, y: hy - 40, vx: Math.cos(a) * sp * c.facing, vy: Math.sin(a) * sp, g: 900, r: 15, dmg: c.dmg(10), team: 'enemy', type: 'ink', reflect: true, life: 3 }); }
      sfx('shoot'); g.cam.shake(0.2);
    }]],
  },
  inkRain: {
    dur: 1.6, tele: [0, 0.45], pose: 'open',
    keys: [K(0), K(0.4, -0.25, -0.2, 'outCubic'), K(0.5, 0, 0.2, 'outExpo'), K(1)],
    update(c, m, dt, k) { const [a, b] = restWorld(c, 0), [d, e] = restWorld(c, 1); const u = k < 0.45 ? ease.outCubic(k / 0.45) : 1 - ease.inOutCubic((k - 0.45) / 0.55); flyHand(c, 0, a, b - 160 * u); flyHand(c, 1, d, e - 160 * u); },
    events: [[0.48, (c) => {
      const g = c.game; const n = c.phase >= 2 ? 14 : 10;
      const px = g.player.x;
      for (let i = 0; i < n; i++) {
        const x = i === 0 ? px : g.room.x1 + 60 + R.next() * (g.room.x2 - g.room.x1 - 120);
        g.addProjectile({ x, y: g.room.floor - 900 - R.next() * 500, vx: 0, vy: 300, g: 1500, r: 16, dmg: c.dmg(10), team: 'enemy', type: 'ink', warn: true, life: 4, reflect: false });
      }
      sfx('shoot');
    }]],
  },
};

const BOSS_TYPES = {
  lump: { name: 'LUMP', hp: 900, w: 190, h: 190, speed: 70, range: 260, handR: 44, shape: 'blob', pattern: null, mass: 9, poise: 110, coins: 60, brow: 1.4, mouth: 'teeth', boss: true,
    patterns: [['bigSlam', 3], ['clap', 2], ['sweep', 2], ['hop', 1]], p2: [['summon', 1.2], ['bigSlam', 3], ['clap', 2.5], ['hop', 1.5]], minions: ['scribble', 'hopper'], cd: [0.9, 1.6] },
  twin: { name: 'TWINS', hp: 520, w: 120, h: 122, speed: 120, range: 150, handR: 28, shape: 'wide', pattern: 'diag', mass: 5, poise: 70, coins: 30, brow: 1.6, mouth: 'grin', boss: true,
    patterns: [['slam', 2], ['sweep', 2], ['charge', 2], ['hop', 1]], p2: [['charge', 2], ['slam', 2], ['hop', 2], ['rocketHand', 2]], cd: [1.2, 2.0] },
  inkmaw: { name: 'INKMAW', hp: 1150, w: 170, h: 196, speed: 90, range: 700, keep: 380, handR: 38, shape: 'tall', pattern: 'lines', mass: 8, poise: 120, coins: 80, brow: 1, mouth: 'o', boss: true,
    patterns: [['inkFan', 3], ['inkRain', 2], ['hop', 1.5], ['rocketHand', 1.5]], p2: [['inkFan', 2], ['inkRain', 2.5], ['hop', 2], ['summon', 1], ['rocketHand', 2]], minions: ['flinger', 'floaty'], cd: [0.7, 1.4] },
  king: { name: 'DOODLE KING', hp: 1600, w: 196, h: 206, speed: 95, range: 320, handR: 46, shape: 'crown', pattern: null, mass: 10, poise: 150, coins: 150, brow: 1.8, mouth: 'teeth', boss: true,
    patterns: [['rocketHand', 2], ['bigSlam', 2], ['clap', 2], ['inkFan', 1.5], ['hop', 1]], p2: [['rocketHand', 2.5], ['bigSlam', 2], ['clap', 2], ['inkRain', 2], ['summon', 1], ['hop', 1.5]], minions: ['scribble', 'dasher', 'fuse', 'hopper'], cd: [0.5, 1.1] },
};
for (const k in BOSS_TYPES) ENEMY_TYPES[k] = { ...BOSS_TYPES[k], moves: [] };

export class Boss extends Enemy {
  constructor(game, type, x, y, o = {}) {
    super(game, type, x, y, { ...o, hpMul: o.hpMul || 1 });
    this.boss = true; this.phase = 1;
    this.cool = 1.4;
    this.spawnT = 1.1;
    this.name = this.T.name;
  }
  think(dt, p) {
    const g = this.game, T = this.T;
    if (this.hp < this.maxHp * 0.5 && this.phase === 1) {
      this.phase = 2; this.cool = 0.2; sfx('bossRoar'); g.cam.shake(0.6); g.fx.ring(this.cx, this.cy, 40, 900, 0.5, 8, ACCENT); this.spd *= 1.15;
      g.slowmo(0.5, 0.4);
    }
    if (this.type === 'king' && this.hp < this.maxHp * 0.25 && this.phase === 2) {
      this.phase = 3; this.fill = INK; this.handFill = INK; this.patternType = null; this.spd *= 1.15; sfx('bossRoar'); g.cam.shake(0.8); g.impact(this.cx, this.cy, 0.12);
    }
    if (!p || p.state === 'dead') { this.vx = approach(this.vx, 0, 900 * dt); return; }
    if (this.move) { if (this.onGround && !this.move.def.update) this.vx = approach(this.vx, 0, 1500 * dt); return; }
    this.cool -= dt;
    const dx = p.x - this.x, adx = Math.abs(dx);
    this.facing = dx < 0 ? -1 : 1;
    let want = 0;
    if (T.keep) { if (adx < T.keep - 80) want = -this.facing; else if (adx > T.keep + 200) want = this.facing; }
    else if (adx > T.range * 0.8) want = this.facing;
    this.vx = approach(this.vx, want * T.speed * this.spd, 900 * dt);
    if (this.cool <= 0) {
      const list = (this.phase >= 2 ? T.p2 : T.patterns).filter(([n]) => n !== this.lastMove || R.chance(0.25));
      let name = R.weighted(list.map(([v, w]) => ({ v, w })));
      if ((name === 'slam' || name === 'sweep') && adx > T.range * 1.4) name = this.T.patterns[0][0];
      if (name === 'summon' && g.enemies.filter((e) => !e.dead && !e.boss).length >= 3) name = list[0][0];
      const def = BMOVES[name] || EMOVES[name];
      this.startMove(def, { speed: this.phase >= 3 ? 1.25 : this.phase >= 2 ? 1.1 : 1 });
      this.lastMove = name;
      this.superArmor = true;
      sfx('telegraph'); this.excl = 0.5;
      this.cool = R.range(T.cd[0], T.cd[1]) / (this.phase >= 2 ? 1.25 : 1);
    }
  }
  endMove() { super.endMove(); this.superArmor = false; }
}
