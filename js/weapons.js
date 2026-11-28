// ---------- weapons & movesets (data-driven so new everyday-object weapons plug in) ----------
// Key format: [t, frontX, frontY, backX, backY, lean, squash, easeIntoThisKey, 'lin'?]
// Coordinates are local: +x = facing direction, y down, relative to body center.
import { sfx } from './audio.js';
import { drawHand, INK, PAPER } from './draw.js';

const REST = [42, 8, -36, 4];
const K = (t, f, b, lean = 0, sq = 0, ease = 'inOutQuad', lin) => [t, f[0], f[1], b[0], b[1], lean, sq, ease, lin];
const rest = (t, ease = 'inOutCubic') => [t, REST[0], REST[1], REST[2], REST[3], 0, 0, ease];
const whoosh = (p = 1) => (c) => sfx('whoosh', p);
const lunge = (v, vy) => (c) => { if (c.onGround || vy !== undefined) { c.vx = c.facing * v * (c.lungeMul || 1); if (vy !== undefined) c.vy = vy; } };

export const MOVES = {
  // ---------------- ground string ----------------
  jab1: {
    dur: 0.29, cancel: 0.44, next: 'jab2',
    keys: [rest(0), K(0.15, [26, 6], [-30, 2], -0.06, 0.07, 'outQuad'), K(0.33, [94, -4], [-40, 6], 0.15, -0.09, 'outExpo'), K(0.55, [89, -3], [-37, 6], 0.1, -0.04, 'linear'), rest(1)],
    hits: [{ t0: 0.2, t1: 0.42, hand: 0, r: 22, dmg: 7, kb: [230, -40], stun: 0.34, hs: 0.055, type: 'light' }],
    trail: [[0, 0.16, 0.44]],
    events: [[0.15, whoosh(1.1)], [0.15, lunge(170)]],
  },
  jab2: {
    dur: 0.29, cancel: 0.44, next: 'hook',
    keys: [rest(0), K(0.15, [46, 10], [-46, 0], -0.07, 0.07, 'outQuad'), K(0.33, [30, 12], [98, -6], 0.19, -0.09, 'outExpo'), K(0.55, [30, 12], [93, -5], 0.12, -0.04, 'linear'), rest(1)],
    hits: [{ t0: 0.2, t1: 0.42, hand: 1, r: 22, dmg: 8, kb: [250, -40], stun: 0.34, hs: 0.058, type: 'light' }],
    trail: [[1, 0.16, 0.44]],
    events: [[0.15, whoosh(1.2)], [0.15, lunge(170)]],
  },
  hook: {
    dur: 0.37, cancel: 0.5, next: 'push',
    keys: [rest(0), K(0.2, [-8, -28], [-30, 10], -0.14, 0.09, 'outCubic'), K(0.31, [62, -44], [-30, 10], 0.06, -0.02, 'linear'), K(0.41, [98, -6], [-34, 10], 0.22, -0.1, 'outQuad'), K(0.62, [86, 8], [-34, 8], 0.12, -0.03, 'linear'), rest(1)],
    hits: [{ t0: 0.26, t1: 0.47, hand: 0, r: 27, dmg: 10, kb: [330, -170], stun: 0.42, hs: 0.07, type: 'light' }],
    trail: [[0, 0.2, 0.5]], trailW: 30,
    events: [[0.2, whoosh(0.9)], [0.2, lunge(230)]],
  },
  push: {
    dur: 0.5, cancel: 0.72,
    keys: [rest(0), K(0.28, [-16, -4], [-32, -2], -0.2, 0.17, 'outCubic'), K(0.39, [106, -15], [100, 14], 0.28, -0.17, 'outExpo'), K(0.62, [101, -12], [95, 12], 0.2, -0.1, 'linear'), rest(1)],
    hits: [{ t0: 0.3, t1: 0.5, hand: 'both', r: 30, dmg: 15, kb: [860, -260], stun: 0.65, hs: 0.11, type: 'heavy', wallBounce: 1, shake: 0.35, finisher: true }],
    trail: [[0, 0.28, 0.52], [1, 0.28, 0.52]], trailW: 34,
    events: [[0.27, (c) => sfx('whooshBig')], [0.28, lunge(340)]],
  },
  upper: {
    dur: 0.46, cancel: 0.56,
    keys: [rest(0), K(0.2, [30, 32], [-34, 8], -0.04, 0.21, 'outCubic'), K(0.36, [62, -84], [-30, -6], 0.12, -0.24, 'outExpo'), K(0.6, [54, -78], [-30, -4], 0.06, -0.1, 'linear'), rest(1)],
    hits: [{ t0: 0.22, t1: 0.44, hand: 0, r: 27, dmg: 10, kb: [90, -1020], stun: 0.95, hs: 0.09, type: 'light', launch: true, shake: 0.2 }],
    trail: [[0, 0.2, 0.47]], trailW: 30,
    events: [[0.2, whoosh(0.85)], [0.27, (c) => { if (c.onGround) { c.vy = -420; c.onGround = false; } }]],
  },
  // ---------------- air string ----------------
  air1: {
    dur: 0.27, cancel: 0.42, next: 'air2', air: true,
    keys: [K(0, [40, -10], [-30, -14]), K(0.16, [20, -24], [-30, -14], -0.06, 0.05, 'outQuad'), K(0.34, [92, 8], [-36, -10], 0.16, -0.08, 'outExpo'), K(0.56, [86, 8], [-34, -10], 0.1, 0, 'linear'), rest(1)],
    hits: [{ t0: 0.2, t1: 0.42, hand: 0, r: 24, dmg: 7, kb: [200, -330], stun: 0.5, hs: 0.055, type: 'light', air: true }],
    trail: [[0, 0.16, 0.44]],
    events: [[0.15, whoosh(1.1)]],
  },
  air2: {
    dur: 0.27, cancel: 0.42, next: 'hammer', air: true,
    keys: [K(0, [40, -10], [-30, -14]), K(0.16, [40, 0], [-40, -26], -0.06, 0.05, 'outQuad'), K(0.34, [30, 10], [94, -10], 0.18, -0.08, 'outExpo'), K(0.56, [30, 10], [88, -8], 0.1, 0, 'linear'), rest(1)],
    hits: [{ t0: 0.2, t1: 0.42, hand: 1, r: 24, dmg: 8, kb: [210, -330], stun: 0.5, hs: 0.058, type: 'light', air: true }],
    trail: [[1, 0.16, 0.44]],
    events: [[0.15, whoosh(1.2)]],
  },
  hammer: {
    dur: 0.42, cancel: 0.62, air: true, nextTech: ['air4', 'spin'],
    keys: [K(0, [40, -10], [-30, -14]), K(0.26, [14, -70], [-6, -66], -0.16, -0.12, 'outCubic'), K(0.4, [84, 34], [72, 40], 0.24, 0.12, 'outExpo'), K(0.62, [80, 30], [70, 36], 0.16, 0.05, 'linear'), rest(1)],
    hits: [{ t0: 0.3, t1: 0.5, hand: 'both', r: 30, dmg: 13, kb: [380, 380], stun: 0.6, hs: 0.1, type: 'heavy', spike: true, shake: 0.3, air: true, finisher: true }],
    trail: [[0, 0.26, 0.52], [1, 0.26, 0.52]], trailW: 32,
    events: [[0.25, (c) => sfx('whooshBig')]],
  },
  spin: { // technique: Sky Combo extension
    dur: 0.44, cancel: 0.66, air: true,
    keys: [K(0, [40, -10], [-30, -14]), K(0.18, [-40, -30], [40, 30], -0.1, 0.1, 'outQuad'), K(0.32, [70, -40], [-70, 40], 0.1, -0.1, 'linear'), K(0.46, [40, 70], [-40, -70], 0.2, 0, 'linear'), K(0.6, [-70, 30], [70, -30], 0.1, -0.1, 'linear'), K(0.74, [90, -10], [-60, 10], 0.15, 0, 'outQuad'), rest(1)],
    hits: [{ t0: 0.2, t1: 0.42, hand: 'both', r: 28, dmg: 6, kb: [120, -380], stun: 0.6, hs: 0.04, type: 'light', air: true }, { t0: 0.44, t1: 0.75, hand: 'both', r: 30, dmg: 9, kb: [520, -240], stun: 0.6, hs: 0.08, type: 'heavy', air: true, wallBounce: 1, finisher: true }],
    trail: [[0, 0.16, 0.76], [1, 0.16, 0.76]], trailW: 26,
    events: [[0.16, whoosh(0.8)], [0.44, whoosh(1.1)]],
  },
  // ---------------- heavy ----------------
  smash: {
    dur: 0.46, cancel: 0.7,
    keys: [K(0, [-20, -6], [-36, -2], -0.22, 0.18), K(0.12, [-24, -6], [-40, -2], -0.24, 0.2, 'outQuad'), K(0.26, [112, -12], [104, 12], 0.3, -0.18, 'outExpo'), K(0.55, [106, -10], [98, 10], 0.22, -0.1, 'linear'), rest(1)],
    hits: [{ t0: 0.14, t1: 0.42, hand: 'both', r: 32, dmg: 13, kb: [620, -220], stun: 0.7, hs: 0.1, type: 'heavy', wallBounce: 1, shake: 0.35, charged: true }],
    trail: [[0, 0.12, 0.45], [1, 0.12, 0.45]], trailW: 40,
    events: [[0.1, (c, m) => { sfx('whooshBig'); c.vx = c.facing * (300 + m.level * 160); }]],
  },
  airSmash: {
    dur: 0.46, cancel: 0.66, air: true,
    keys: [K(0, [40, -10], [-30, -14]), K(0.28, [0, -78], [-18, -72], -0.2, -0.14, 'outCubic'), K(0.42, [70, 46], [52, 52], 0.26, 0.14, 'outExpo'), K(0.64, [66, 42], [50, 48], 0.18, 0.06, 'linear'), rest(1)],
    hits: [{ t0: 0.32, t1: 0.52, hand: 'both', r: 32, dmg: 14, kb: [180, 1000], stun: 0.8, hs: 0.11, type: 'heavy', spike: true, shake: 0.35, air: true, finisher: true }],
    trail: [[0, 0.28, 0.54], [1, 0.28, 0.54]], trailW: 36,
    events: [[0.27, (c) => sfx('whooshBig')]],
  },
  // ---------------- techniques ----------------
  rocket: {
    dur: 0.5, cancel: 0.62,
    keys: [rest(0), K(0.12, [10, -4], [-40, 4], -0.12, 0.08, 'outQuad'), K(0.34, [270, -6], [-40, 4], 0.22, -0.1, 'outExpo'), K(0.52, [262, -4], [-38, 4], 0.16, -0.04, 'linear'), K(0.8, [60, 4], [-36, 4], 0.04, 0, 'inCubic'), rest(1)],
    hits: [{ t0: 0.14, t1: 0.6, hand: 0, r: 30, dmg: 12, kb: [560, -220], stun: 0.6, hs: 0.09, type: 'heavy', wallBounce: 1, shake: 0.3 }],
    trail: [[0, 0.12, 0.6]], trailW: 34,
    events: [[0.12, (c) => { sfx('whooshBig'); c.vx = c.facing * 520; }]],
  },
  dive: {
    dur: 0.6, air: true, holdAt: 0.4,
    hold: (c, m) => !c.onGround && m.t < 1.6,
    keys: [K(0, [40, -10], [-30, -14]), K(0.18, [10, -60], [-20, -56], -0.15, -0.2, 'outQuad'), K(0.3, [24, 44], [-4, 48], 0.1, -0.25, 'outExpo'), K(0.4, [24, 46], [-4, 50], 0.1, -0.25, 'linear'), K(0.55, [60, 30], [-40, 34], 0, 0.3, 'outExpo'), rest(1)],
    hits: [{ t0: 0.25, t1: 0.4, hand: 'both', r: 30, dmg: 9, kb: [100, 900], stun: 0.7, hs: 0.06, type: 'heavy', spike: true, air: true }],
    update(c, m, dt, k) {
      if (k > 0.18 && k < 0.41 && !c.onGround) { c.vy = 1500; c.vx = c.facing * 160; c.ghosting = 0.05; }
      if (!m.landed && c.onGround && k > 0.2) {
        m.landed = true; m.t = Math.max(m.t, 0.41 * m.dur);
        c.game.slamShock(c, 140, 14);
      }
    },
    events: [[0.16, (c) => sfx('whooshBig')]],
  },
  flurry: {
    dur: 0.95, cancel: 0.86,
    keys: (() => {
      const k = [rest(0)];
      for (let i = 0; i < 9; i++) {
        const t = 0.06 + i * 0.09, fr = i % 2 === 0;
        const y = [-14, 4, -24, 10, -6, -20, 6, -12, 0][i];
        k.push(K(t, fr ? [30, 8] : [96, y], fr ? [100, y] : [-10, 6], 0.12, -0.04, 'outQuad'));
        k.push(K(t + 0.045, fr ? [98, y] : [30, 8], fr ? [-10, 6] : [100, y], 0.14, -0.06, 'outExpo'));
      }
      k.push(rest(1));
      return k;
    })(),
    hits: Array.from({ length: 9 }, (_, i) => ({ t0: 0.08 + i * 0.09, t1: 0.08 + i * 0.09 + 0.06, hand: i % 2 ? 1 : 0, r: 24, dmg: 3.5, kb: [i === 8 ? 600 : 70, i === 8 ? -280 : -30], stun: 0.35, hs: i === 8 ? 0.1 : 0.025, type: i === 8 ? 'heavy' : 'light', finisher: i === 8, wallBounce: i === 8 ? 1 : 0 })),
    events: Array.from({ length: 9 }, (_, i) => [0.06 + i * 0.09, (c) => { sfx('whoosh', 1.3); if (c.onGround) c.vx = c.facing * 60; }]),
  },
  // ---------------- utility ----------------
  parry: {
    dur: 0.36, parry: [0, 0.16], hands: [0, 1], pose: 'open',
    keys: [rest(0), K(0.12, [40, -8], [38, 8], -0.1, 0.08, 'outExpo'), K(0.5, [42, -8], [40, 8], -0.08, 0.06, 'linear'), rest(1)],
  },
  counter: {
    dur: 0.34, cancel: 0.5,
    keys: [K(0, [42, -8], [40, 8]), K(0.1, [10, -4], [-40, 4], -0.12, 0.1, 'outQuad'), K(0.28, [100, -8], [-36, 4], 0.26, -0.14, 'outExpo'), K(0.55, [96, -6], [-36, 4], 0.18, -0.05, 'linear'), rest(1)],
    hits: [{ t0: 0.12, t1: 0.42, hand: 0, r: 30, dmg: 16, kb: [780, -300], stun: 0.8, hs: 0.13, type: 'heavy', wallBounce: 1, shake: 0.4, impact: true }],
    trail: [[0, 0.1, 0.45]], trailW: 38,
    events: [[0.08, (c) => sfx('whooshBig')], [0.08, lunge(380)]],
  },
  grab: {
    dur: 0.38, grab: [0.14, 0.5], hands: [0], pose: 'open',
    keys: [rest(0), K(0.12, [24, 0], [-36, 4], -0.08, 0.06, 'outQuad'), K(0.32, [118, -4], [-30, 4], 0.2, -0.06, 'outExpo'), K(0.5, [114, -4], [-30, 4], 0.16, -0.03, 'linear'), rest(1)],
    events: [[0.1, (c) => sfx('grab')], [0.12, lunge(140)]],
    trail: [[0, 0.12, 0.45]], trailW: 18,
  },
  throw: {
    dur: 0.36, hands: [0, 1], pose: 'open',
    keys: [K(0, [10, -64], [-14, -64]), K(0.22, [-30, -70], [-50, -60], -0.24, 0.12, 'outQuad'), K(0.4, [100, -20], [90, -4], 0.3, -0.14, 'outExpo'), K(0.6, [92, -14], [84, 0], 0.2, -0.06, 'linear'), rest(1)],
    trail: [[0, 0.22, 0.5], [1, 0.22, 0.5]], trailW: 30,
  },
};

export const TECHNIQUES = {
  fists: [
    { id: 'rocket', name: 'Rocket Fist', cost: 40, icon: '»', hint: 'DASH + LIGHT' },
    { id: 'dive', name: 'Meteor Dive', cost: 55, icon: '↓', hint: 'AIR + DOWN + LIGHT' },
    { id: 'charge2', name: 'Charge II', cost: 70, icon: '⚡', hint: 'HOLD HEAVY' },
    { id: 'air4', name: 'Sky Spin', cost: 70, icon: '∞', hint: 'AIR LIGHT ×4' },
    { id: 'counter', name: 'Counter', cost: 85, icon: '!', hint: 'PARRY → AUTO' },
    { id: 'flurry', name: 'Rapid Fists', cost: 110, icon: '≡', hint: 'LIGHT ×3 → HOLD' },
  ],
};

export const WEAPONS = {
  fists: {
    id: 'fists', name: 'FISTS', cost: 0, handR: 11, idleHands: [],
    stats: { dmg: 1, speed: 1, reach: 1 },
    moves: { light: ['jab1', 'jab2', 'hook', 'push'], air: ['air1', 'air2', 'hammer'], launcher: 'upper', heavy: 'smash', airHeavy: 'airSmash', dashAtk: 'rocket', slam: 'dive', parry: 'parry', grab: 'grab', counter: 'counter', flurry: 'flurry' },
    drawIcon(ctx, x, y, s) {
      drawHand(ctx, x - s * 0.18, y + s * 0.1, s * 0.26, { facing: 1, lw: 3, ang: -0.2 });
      drawHand(ctx, x + s * 0.2, y - s * 0.1, s * 0.26, { facing: 1, lw: 3, ang: -0.4 });
    },
  },
};
// future weapon slots shown as locked silhouettes in the Arsenal
export const WEAPON_SLOTS = ['fists', '?', '?', '?', '?', '?', '?', '?'];
