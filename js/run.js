// ---------- run state, stats, stages, map generation, meta upgrades ----------
import { RNG, dateSeed } from './util.js';
import { save } from './save.js';
import { STICKER_MAP } from './stickers.js';

export const STAGES = [
  { id: 'desk', name: 'THE DESK', pool: ['scribble', 'scribble', 'hopper', 'flinger', 'fuse'], elite: ['scribble', 'brute', 'flinger'], boss: ['lump'], hazards: ['tacks'] },
  { id: 'kitchen', name: 'THE KITCHEN', pool: ['scribble', 'hopper', 'dasher', 'fuse', 'guard'], elite: ['brute', 'dasher', 'guard'], boss: ['twin', 'twin'], hazards: ['stove'] },
  { id: 'class', name: 'THE CLASSROOM', pool: ['flinger', 'guard', 'floaty', 'dasher', 'scribble', 'hopper'], elite: ['guard', 'floaty', 'brute'], boss: ['inkmaw'], hazards: ['tacks'] },
  { id: 'garage', name: 'THE GARAGE', pool: ['scribble', 'hopper', 'brute', 'flinger', 'guard', 'dasher', 'floaty', 'fuse'], elite: ['brute', 'dasher', 'guard', 'floaty'], boss: ['king'], hazards: ['tacks', 'stove'] },
];

export const UPGRADES = [
  { id: 'hp', name: 'Max HP', max: 5, cost: (l) => 30 + l * 30, apply: (s, l) => { s.maxHp += 10 * l; }, fmt: (l) => `+${10 * l} HP` },
  { id: 'power', name: 'Power', max: 5, cost: (l) => 40 + l * 35, apply: (s, l) => { s.dmg *= 1 + 0.06 * l; }, fmt: (l) => `+${6 * l}% DMG` },
  { id: 'speed', name: 'Sneakers', max: 3, cost: (l) => 35 + l * 35, apply: (s, l) => { s.speed *= 1 + 0.04 * l; }, fmt: (l) => `+${4 * l}% SPD` },
  { id: 'dashc', name: 'Dash Charge', max: 1, cost: () => 160, apply: (s, l) => { s.dashes += l; }, fmt: (l) => `+${l} DASH` },
  { id: 'coins', name: 'Pocket Money', max: 3, cost: (l) => 40 + l * 40, apply: (s, l) => { s.startCoins += 25 * l; }, fmt: (l) => `+${25 * l} START` },
  { id: 'luck', name: 'Lucky Pencil', max: 3, cost: (l) => 60 + l * 50, apply: (s, l) => { s.luck += l * 0.5; s.rerolls += l; }, fmt: (l) => `${l} REROLL` },
  { id: 'heal', name: 'Band-Aids', max: 3, cost: (l) => 50 + l * 40, apply: (s, l) => { s.restHeal += 0.1 * l; }, fmt: (l) => `+${10 * l}% REST` },
  { id: 'revive', name: 'Spare Page', max: 1, cost: () => 320, apply: (s, l) => { s.revives += l; }, fmt: (l) => `${l} REVIVE` },
];

export function baseStats() {
  return {
    maxHp: 100, dmg: 1, speed: 1, dashes: 2, kb: 1, reach: 1, chargeSpeed: 1, parryWin: 1, atkSpeed: 1,
    airJumps: 0, crit: 0.05, critMul: 2, hover: 1, coinMul: 1, magnet: 1, throwPow: 1, throwDmg: 1, styleDecay: 1,
    comboDmg: 0, lastStand: 0, wallDmg: 0, luck: 0, paperShield: false, phantom: false, handScale: 1, overcharge: false,
    revives: 0, airDmg: 0, finisherDmg: 0, startCoins: 0, rerolls: 0, restHeal: 0.3, jump: 1,
  };
}

export const MUTATORS = [
  { id: 'fast', name: 'Hyper Ink', desc: 'Enemies 25% faster', apply: (r) => { r.mods.spd = 1.25; } },
  { id: 'tank', name: 'Thick Paper', desc: 'Enemies +40% HP', apply: (r) => { r.mods.hp = 1.4; } },
  { id: 'glass', name: 'Glass Cannon', desc: '2× dmg dealt & taken', apply: (r) => { r.mods.dmgOut = 2; r.mods.dmgIn = 2; } },
  { id: 'rich', name: 'Gold Rush', desc: '2× coins, no healing at rest', apply: (r) => { r.mods.coins = 2; r.mods.noRest = true; } },
  { id: 'swarm', name: 'Swarm', desc: '+50% enemies', apply: (r) => { r.mods.count = 1.5; } },
];

export class Run {
  constructor(mode = 'story', seed) {
    this.mode = mode;
    this.seed = seed ?? (mode === 'daily' ? dateSeed() * 7 + 13 : Math.floor(Math.random() * 1e9));
    this.rng = new RNG(this.seed);
    this.weapon = save.selectedWeapon;
    this.tech = { ...(save.techniques[this.weapon] || {}) };
    this.stickers = [];
    this.bonus = { dmg: 0, hp: 0 };
    this.stage = 0; this.map = null; this.node = null; this.visited = [];
    this.mods = { spd: 1, hp: 1, dmgOut: 1, dmgIn: 1, coins: 1, noRest: false, count: 1 };
    this.mutator = null;
    if (mode === 'daily') { this.mutator = MUTATORS[this.seed % MUTATORS.length]; this.mutator.apply(this); }
    const st = this.stats();
    this.hp = st.maxHp; this.coins = st.startCoins; this.rerolls = st.rerolls;
    this.kills = 0; this.rooms = 0; this.time = 0; this.maxCombo = 0; this.bossKills = 0; this.bestRank = 0;
    this.wave = 0; this.won = false; this.revivesUsed = 0; this.inkEarned = 0;
    if (mode !== 'endless') this.map = genMap(this.rng, 0);
  }
  stats() {
    const s = baseStats();
    for (const u of UPGRADES) { const l = save.upgrades[u.id] || 0; if (l) u.apply(s, l); }
    for (const id of this.stickers) { const st = STICKER_MAP[id]; if (st && st.apply) st.apply(s); }
    s.dmg *= this.mods.dmgOut * (1 + this.bonus.dmg);
    s.maxHp += this.bonus.hp;
    s.maxHp = Math.max(20, Math.round(s.maxHp));
    return s;
  }
  addSticker(id) {
    this.stickers.push(id);
    save.seen.stickers[id] = true;
    const st = STICKER_MAP[id];
    if (st.onPick) st.onPick(this);
    this.hp = Math.min(this.hp, this.stats().maxHp);
  }
  hooks(name) {
    const out = [];
    for (const id of this.stickers) { const s = STICKER_MAP[id]; if (s.hooks && s.hooks[name]) out.push(s.hooks[name]); }
    return out;
  }
  depth() { return this.stage * 6 + (this.node ? this.node.row : 0); }
  nextStage() { this.stage++; this.map = genMap(this.rng, this.stage); this.node = null; }
  inkReward() {
    let ink = this.rooms * 4 + this.kills + this.stage * 25 + this.bossKills * 35 + (this.won ? 120 : 0) + Math.floor(this.maxCombo / 5);
    if (this.mode === 'endless') ink = this.wave * 6 + this.kills;
    if (this.mode === 'daily') ink = Math.floor(ink * 1.5);
    return ink;
  }
}

export const NODE_TYPES = {
  fight: { w: 46 }, elite: { w: 16 }, shop: { w: 12 }, rest: { w: 10 }, treasure: { w: 14 }, boss: { w: 0 }, start: { w: 0 },
};

export function genMap(rng, stage) {
  const rows = [];
  const R = 6;
  for (let r = 0; r < R; r++) {
    let types;
    if (r === 0) types = ['fight', 'fight'];
    else if (r === R - 1) types = ['boss'];
    else if (r === R - 2) types = ['rest', 'shop'];
    else {
      const n = rng.int(2, 3);
      types = [];
      for (let i = 0; i < n; i++) {
        const w = [{ v: 'fight', w: 46 }, { v: 'elite', w: r >= 2 ? 18 : 4 }, { v: 'shop', w: r >= 2 ? 10 : 3 }, { v: 'rest', w: 6 }, { v: 'treasure', w: 14 }];
        types.push(rng.weighted(w));
      }
      if (!types.includes('fight') && !types.includes('elite')) types[0] = 'fight';
    }
    rows.push(types.map((t, i) => ({ id: `${r}_${i}`, row: r, col: i, n: types.length, type: t, next: [], x: 0, y: 0 })));
  }
  // positions
  for (const row of rows) for (const nd of row) {
    nd.x = 230 + nd.row * 165 + rng.range(-10, 10);
    nd.y = 360 + (nd.col - (nd.n - 1) / 2) * 150 + rng.range(-14, 14);
  }
  // connections
  for (let r = 0; r < R - 1; r++) {
    const a = rows[r], b = rows[r + 1];
    for (const nd of a) {
      const f = a.length === 1 ? 0.5 : nd.col / (a.length - 1);
      const idx = Math.round(f * (b.length - 1));
      nd.next.push(b[idx].id);
      if (b.length > 1 && rng.chance(0.45)) { const j = Math.min(b.length - 1, Math.max(0, idx + (rng.chance(0.5) ? 1 : -1))); if (!nd.next.includes(b[j].id)) nd.next.push(b[j].id); }
    }
    for (const nb of b) if (!a.some((nd) => nd.next.includes(nb.id))) { const f = b.length === 1 ? 0.5 : nb.col / (b.length - 1); a[Math.round(f * (a.length - 1))].next.push(nb.id); }
  }
  const nodes = {};
  for (const row of rows) for (const nd of row) nodes[nd.id] = nd;
  return { rows, nodes, stage };
}
