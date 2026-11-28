// ---------- STICKERS: in-run perks (pick 1 of 3) ----------
import { R, TAU } from './util.js';
import { INK, PAPER, ACCENT, GOLD, BLUE, GREEN, star, text, FONT_T, jit } from './draw.js';

// rarity: 0 common, 1 rare, 2 epic
export const STICKERS = [
  { id: 'sharp', name: 'Sharp Corner', r: 0, cat: 'atk', g: '+', desc: '+15% damage', apply: (s) => { s.dmg *= 1.15; } },
  { id: 'thick', name: 'Thick Skin', r: 0, cat: 'def', g: '♥', desc: '+25 max HP', apply: (s) => { s.maxHp += 25; }, onPick: (run) => { run.hp += 25; } },
  { id: 'feet', name: 'Quick Feet', r: 0, cat: 'mob', g: '»', desc: '+12% speed', apply: (s) => { s.speed *= 1.12; } },
  { id: 'dash', name: 'Extra Dash', r: 1, cat: 'mob', g: '⇉', desc: '+1 dash', apply: (s) => { s.dashes += 1; } },
  { id: 'heavyh', name: 'Heavy Hands', r: 0, cat: 'atk', g: '●', desc: '+30% knockback', apply: (s) => { s.kb *= 1.3; } },
  { id: 'glass', name: 'Glass Fist', r: 1, cat: 'atk', g: '◇', desc: '+40% dmg, -20 HP', apply: (s) => { s.dmg *= 1.4; s.maxHp -= 20; } },
  { id: 'reach', name: 'Long Reach', r: 0, cat: 'atk', g: '↔', desc: '+18% reach', apply: (s) => { s.reach *= 1.18; } },
  { id: 'fastc', name: 'Quick Charge', r: 0, cat: 'atk', g: '⚡', desc: 'Charge 40% faster', apply: (s) => { s.chargeSpeed *= 1.4; } },
  { id: 'fresh', name: 'Fresh Page', r: 0, cat: 'def', g: '✚', desc: 'Heal 8 per room', hooks: { roomClear: (g) => g.healPlayer(8) } },
  { id: 'vamp', name: 'Ink Vampire', r: 1, cat: 'def', g: '♦', desc: 'Heal 1 per 4 hits', hooks: { hit: (g, t, info) => { g.vampN = (g.vampN || 0) + 1; if (g.vampN % 4 === 0) g.healPlayer(1, true); } } },
  { id: 'juice', name: 'Combo Juice', r: 1, cat: 'atk', g: '×', desc: '+2% dmg per combo hit', apply: (s) => { s.comboDmg += 0.02; } },
  { id: 'last', name: 'Last Stand', r: 0, cat: 'atk', g: '!', desc: '+35% dmg under 30% HP', apply: (s) => { s.lastStand += 0.35; } },
  { id: 'bouncy', name: 'Bouncy Walls', r: 0, cat: 'atk', g: '⌒', desc: 'Wall splats +15 dmg', apply: (s) => { s.wallDmg += 15; } },
  { id: 'shock', name: 'Shockwave', r: 1, cat: 'atk', g: '◎', desc: 'Every 5th hit: shockwave', hooks: { hit: (g, t, info) => { g.shockN = (g.shockN || 0) + 1; if (g.shockN % 5 === 0) g.playerShock(t.cx, t.cy, 110, 8); } } },
  { id: 'spark', name: 'Spark Plug', r: 0, cat: 'atk', g: '✦', desc: '12% hits stun', hooks: { hit: (g, t) => { if (R.chance(0.12) && !t.boss) { t.hitstun = Math.max(t.hitstun, 1.2); g.fx.sparkle(t.cx, t.y - t.h, GOLD); } } } },
  { id: 'tack', name: 'Thumbtacks', r: 0, cat: 'mob', g: '▲', desc: 'Dash drops tacks', hooks: { dash: (g, p) => g.dropTacks(p.x, p.y) } },
  { id: 'parryp', name: 'Parry Pro', r: 0, cat: 'def', g: '◐', desc: 'Parry window +60%', apply: (s) => { s.parryWin *= 1.6; } },
  { id: 'counterp', name: 'Payback', r: 1, cat: 'atk', g: '↺', desc: 'After parry: 3× dmg hit', hooks: { parry: (g) => { g.paybackReady = true; } } },
  { id: 'inkbomb', name: 'Ink Bomb', r: 1, cat: 'atk', g: '✸', desc: 'Kills explode', hooks: { kill: (g, e) => g.explode(e.x, e.cy, 110, 12, null, true) } },
  { id: 'magnet', name: 'Magnet', r: 0, cat: 'eco', g: 'U', desc: 'Coin pull ×3', apply: (s) => { s.magnet *= 3; } },
  { id: 'greedy', name: 'Greedy', r: 0, cat: 'eco', g: '$', desc: '+35% coins', apply: (s) => { s.coinMul *= 1.35; } },
  { id: 'clover', name: 'Lucky Clover', r: 1, cat: 'eco', g: '♣', desc: 'Better stickers', apply: (s) => { s.luck += 1; } },
  { id: 'djump', name: 'Spring Shoes', r: 1, cat: 'mob', g: '⇡', desc: '+1 air jump', apply: (s) => { s.airJumps += 1; } },
  { id: 'feather', name: 'Feather', r: 0, cat: 'mob', g: '~', desc: 'Float during air attacks', apply: (s) => { s.hover *= 0.5; } },
  { id: 'glue', name: 'Glue Stick', r: 0, cat: 'atk', g: '≈', desc: 'Hits slow enemies', hooks: { hit: (g, t) => { t.status.slow = 2; } } },
  { id: 'eraser', name: 'Eraser', r: 2, cat: 'atk', g: '▭', desc: 'Erase foes under 12% HP', hooks: { hit: (g, t) => { if (!t.boss && !t.dead && t.hp > 0 && t.hp < t.maxHp * 0.12) { g.damageEnemy(t, t.hp + 1, { erase: true }); } } } },
  { id: 'hotsauce', name: 'Hot Sauce', r: 1, cat: 'atk', g: '≋', desc: 'Hits burn', hooks: { hit: (g, t) => { t.status.burn = 3; } } },
  { id: 'paper', name: 'Paper Shield', r: 1, cat: 'def', g: '▢', desc: 'Block 1st hit per room', apply: (s) => { s.paperShield = true; } },
  { id: 'rubber', name: 'Rubber Band', r: 0, cat: 'atk', g: '∪', desc: 'Throws 2× dmg', apply: (s) => { s.throwDmg *= 2; s.throwPow *= 1.15; } },
  { id: 'style', name: 'Style Points', r: 0, cat: 'eco', g: 'S', desc: 'Style lasts longer', apply: (s) => { s.styleDecay *= 0.5; } },
  { id: 'adren', name: 'Adrenaline', r: 1, cat: 'def', g: '♥', desc: 'Perfect dodge heals 6', hooks: { dodge: (g) => g.healPlayer(6) } },
  { id: 'phantom', name: 'Phantom Dash', r: 1, cat: 'mob', g: '⇶', desc: 'Dash through = damage', apply: (s) => { s.phantom = true; } },
  { id: 'bighands', name: 'Big Hands', r: 1, cat: 'atk', g: '✋', desc: 'Bigger hands', apply: (s) => { s.handScale *= 1.25; s.reach *= 1.1; s.dmg *= 1.05; } },
  { id: 'turbo', name: 'Turbo', r: 1, cat: 'atk', g: '⟳', desc: '+12% attack speed', apply: (s) => { s.atkSpeed *= 1.12; } },
  { id: 'over', name: 'Overcharge', r: 1, cat: 'atk', g: '≫', desc: 'Charged hits fire waves', apply: (s) => { s.overcharge = true; } },
  { id: 'revenge', name: 'Revenge', r: 0, cat: 'def', g: '✺', desc: 'Getting hit: shockwave', hooks: { hurt: (g, p) => g.playerShock(p.cx, p.cy, 160, 12) } },
  { id: 'tooth', name: 'Gold Tooth', r: 0, cat: 'atk', g: '◆', desc: '+10% crit', apply: (s) => { s.crit += 0.1; } },
  { id: 'critink', name: 'Crit Ink', r: 1, cat: 'def', g: '❖', desc: 'Crits heal 2', hooks: { crit: (g) => g.healPlayer(2, true) } },
  { id: 'zap', name: 'Doodle Bolt', r: 2, cat: 'atk', g: 'ϟ', desc: 'Every 6th hit chains', hooks: { hit: (g, t) => { g.zapN = (g.zapN || 0) + 1; if (g.zapN % 6 === 0) g.chainZap(t, 3, 10); } } },
  { id: 'piggy', name: 'Piggy Bank', r: 0, cat: 'eco', g: '¢', desc: '10% interest per room', hooks: { roomClear: (g) => { const b = Math.min(20, Math.floor(g.run.coins * 0.1)); if (b > 0) g.addCoins(b); } } },
  { id: 'oneup', name: 'One More Page', r: 2, cat: 'def', g: '↻', desc: 'Revive once', apply: (s) => { s.revives += 1; } },
  { id: 'sticky', name: 'Sticky Fingers', r: 0, cat: 'atk', g: '✊', desc: 'Throws +50% dmg', apply: (s) => { s.throwDmg *= 1.5; } },
  { id: 'juggler', name: 'Juggler', r: 1, cat: 'atk', g: '∘', desc: '+30% dmg to airborne', apply: (s) => { s.airDmg += 0.3; } },
  { id: 'heavyw', name: 'Heavyweight', r: 0, cat: 'def', g: '■', desc: '+15 HP, +10% dmg, -5% speed', apply: (s) => { s.maxHp += 15; s.dmg *= 1.1; s.speed *= 0.95; } },
  { id: 'finisher', name: 'Finisher', r: 0, cat: 'atk', g: '★', desc: 'Combo enders +40%', apply: (s) => { s.finisherDmg += 0.4; } },
];
export const STICKER_MAP = Object.fromEntries(STICKERS.map((s) => [s.id, s]));

export const CAT_COLOR = { atk: ACCENT, def: GREEN, mob: BLUE, eco: GOLD, odd: '#b07cff' };
export const RARITY = ['COMMON', 'RARE', 'EPIC'];

export function rollStickers(rng, owned, n = 3, luck = 0) {
  const pool = STICKERS.filter((s) => !(owned.includes(s.id) && ['oneup', 'eraser', 'paper', 'phantom', 'over', 'djump'].includes(s.id)));
  const out = [];
  let guard = 0;
  while (out.length < n && guard++ < 200) {
    const roll = rng.next() - luck * 0.08;
    const r = roll < 0.08 ? 2 : roll < 0.36 ? 1 : 0;
    const cands = pool.filter((s) => s.r === r && !out.includes(s));
    if (!cands.length) continue;
    out.push(rng.pick(cands));
  }
  return out;
}

// sticker badge art: die-cut sticker with category shape + glyph
export function drawSticker(ctx, s, x, y, size, o = {}) {
  const col = CAT_COLOR[s.cat];
  ctx.save(); ctx.translate(x, y);
  if (o.rot) ctx.rotate(o.rot);
  const r = size / 2;
  // white die-cut border
  ctx.beginPath();
  shapePath(ctx, s.cat, r + 6);
  ctx.fillStyle = PAPER; ctx.fill(); ctx.lineWidth = 3; ctx.strokeStyle = INK; ctx.stroke();
  ctx.beginPath(); shapePath(ctx, s.cat, r - 1);
  ctx.fillStyle = col; ctx.fill(); ctx.lineWidth = 2.5; ctx.stroke();
  if (s.r >= 1) { ctx.beginPath(); shapePath(ctx, s.cat, r - 7); ctx.strokeStyle = s.r === 2 ? INK : PAPER; ctx.lineWidth = 2; ctx.setLineDash([4, 4]); ctx.stroke(); ctx.setLineDash([]); }
  text(ctx, s.g, 0, 2, size * 0.5, { font: FONT_T, color: PAPER, outline: 5, outlineColor: INK });
  // shine
  ctx.globalAlpha = 0.5; ctx.strokeStyle = PAPER; ctx.lineWidth = 3; ctx.beginPath(); ctx.arc(0, 0, r * 0.7, -2.6, -1.9); ctx.stroke();
  ctx.restore();
}
function shapePath(ctx, cat, r) {
  if (cat === 'atk') { star(ctx, 0, 0, r * 1.08, r * 0.78, 8, 0.2); return; }
  if (cat === 'def') { ctx.moveTo(0, -r); ctx.quadraticCurveTo(r, -r, r * 0.95, -r * 0.2); ctx.quadraticCurveTo(r * 0.8, r * 0.7, 0, r); ctx.quadraticCurveTo(-r * 0.8, r * 0.7, -r * 0.95, -r * 0.2); ctx.quadraticCurveTo(-r, -r, 0, -r); ctx.closePath(); return; }
  if (cat === 'mob') { for (let i = 0; i < 6; i++) { const a = i / 6 * TAU + 0.5; ctx[i ? 'lineTo' : 'moveTo'](Math.cos(a) * r, Math.sin(a) * r); } ctx.closePath(); return; }
  ctx.arc(0, 0, r, 0, TAU);
}
