// ---------- menus & meta scenes: title hub, arsenal, upgrades, collection, settings, map, reward, shop, rest, results ----------
import { input } from './input.js';
import { sfx, music, muteSfx, setVolumes } from './audio.js';
import { save, writeSave, resetSave } from './save.js';
import { clamp, lerp, damp, R, RNG, TAU, Ease, fmtTime } from './util.js';
import { INK, PAPER, PAPER2, ACCENT, GOLD, GREEN, BLUE, GREY, text, inkRect, inkCircle, inkLine, star, drawBlob, drawHand, paper, FONT_T, FONT_H, jit, hatch, Boil } from './draw.js';
import { Camera, FX } from './fx.js';
import { Character, usedHands } from './character.js';
import { MOVES, WEAPONS, WEAPON_SLOTS, TECHNIQUES } from './weapons.js';
import { ENEMY_TYPES } from './enemies.js';
import './bosses.js';
import { STICKERS, STICKER_MAP, drawSticker, rollStickers, RARITY, CAT_COLOR } from './stickers.js';
import { UPGRADES, STAGES, MUTATORS } from './run.js';
import { Menu, drawButton, keycap, slider } from './ui.js';

// ---------- a tiny sandbox so characters can perform moves in menus ----------
class Showcase {
  constructor(ctx) {
    this.ctx = ctx; this.fx = new FX(); this.cam = new Camera(); this.settings = save.settings;
    this.room = { x1: -5000, x2: 5000, floor: 0, platforms: [], groundBelow: () => 0, onPlatform: () => false };
    this.chars = []; this.hs = 0;
  }
  checkHit(c, hit, set, m) {
    for (const t of this.chars) {
      if (t === c || set.has(t.id) || t.team === c.team) continue;
      const pts = hit.hand === 'both' ? [c.hands[0], c.hands[1]] : [c.hands[hit.hand === 'area' ? 0 : hit.hand]];
      for (const h of pts) {
        if (Math.abs(h.x - t.x) < t.w * 0.5 + 20 && h.y > t.y - t.h && h.y < t.y + 10) {
          set.add(t.id);
          const d = Math.sign(t.x - c.x) || 1;
          t.vx = d * hit.kb[0] * 0.8; t.flash = 0.07; t.hurtFace = 0.4; t.shake = hit.hs; t.sqv -= 4;
          for (const hd of t.hands) { hd.vx += d * 500; hd.vy -= 300; }
          this.hs = hit.hs * 1.2;
          this.fx.hitSpark(h.x, h.y, d, hit.type === 'heavy' ? 1.4 : 0.8);
          this.fx.inkBurst(h.x, h.y, d, 4, 0.8);
          this.cam.shake(hit.type === 'heavy' ? 0.25 : 0.08);
          muteSfx(false); sfx(hit.type === 'heavy' ? 'hitHeavy' : 'hit'); muteSfx(true);
          break;
        }
      }
    }
  }
  onWallSplat() {} onGroundBounce() {}
  update(dt) {
    this.cam.updateShake(dt);
    if (this.hs > 0) { this.hs -= dt; return; }
    muteSfx(true);
    for (const c of this.chars) { if (c.brain) c.brain(dt); if (c.move) c.updateMove(dt); c.physics(dt); if (c.onGround) c.vx = c.vx * Math.pow(0.002, dt); if (c.home !== undefined) c.x = damp(c.x, c.home, c.move ? 1.6 : 3.5, dt); if (c.autoHide) { const u = c.move ? usedHands(c.move.def) : []; c.hands.forEach((h, i) => (h.want = u.includes(i))); } c.animate(dt); }
    muteSfx(false);
    this.fx.update(dt);
  }
  draw(ctx, ox, oy, s = 1) {
    ctx.save(); ctx.translate(ox + this.cam.sx, oy + this.cam.sy); ctx.scale(s, s);
    for (const c of this.chars) c.drawShadow(ctx, 1);
    this.fx.drawDecals(ctx);
    this.fx.drawGhosts(ctx);
    for (const c of this.chars) c.draw(ctx, 1);
    this.fx.drawTrails(ctx); this.fx.drawParts(ctx);
    ctx.restore();
  }
}
function heroIn(sc, x, wid = 'fists') {
  const h = new Character(sc, { x, y: 0, w: 76, h: 74, team: 'player', handR: WEAPONS[wid].handR, keyScale: 1, lw: 3.5 });
  h.eyeX = 0.08; h.onGround = true; h.home = x; h.autoHide = true; for (const k of h.hands) { k.vis = 0; k.want = false; } sc.chars.push(h); return h;
}
function comboBrain(h, list, gap = 2.6) {
  let t = 1.2, i = -1;
  h.brain = (dt) => {
    if (h.move) return;
    t -= dt;
    if (t <= 0) {
      i++;
      if (i >= list.length) { i = -1; t = gap; return; }
      h.startMove(MOVES[list[i]]); t = 0.02;
    }
  };
}

function inkDrop(ctx, x, y, s) {
  ctx.save(); ctx.translate(x, y); ctx.scale(s, s);
  ctx.beginPath(); ctx.moveTo(0, -12); ctx.bezierCurveTo(8, -2, 10, 4, 10, 7); ctx.arc(0, 7, 10, 0, Math.PI); ctx.bezierCurveTo(-10, 4, -8, -2, 0, -12);
  ctx.fillStyle = INK; ctx.fill(); ctx.fillStyle = PAPER; ctx.beginPath(); ctx.arc(-3.5, 6, 2.5, 0, TAU); ctx.fill(); ctx.restore();
}
function inkCounter(ctx, x, y) {
  inkDrop(ctx, x - 10, y, 1.3);
  text(ctx, String(save.ink), x + 8, y + 2, 32, { align: 'left', font: FONT_T });
}
function backButton(onBack) {
  return { label: '←', x: 28, y: 24, w: 64, h: 50, onClick: onBack, size: 32 };
}
function header(ctx, title, sub) {
  text(ctx, title, 640, 62, 58, { font: FONT_T, wobble: 1.3 });
  if (sub) text(ctx, sub, 640, 108, 22, { color: '#6d6c66' });
}

// =====================================================================
export class TitleScene {
  constructor(app) {
    this.app = app; this.t = 0;
    this.sc = new Showcase(app.ctx);
    this.hero = heroIn(this.sc, 0);
    this.dummy = new Character(this.sc, { x: 170, y: 0, w: 60, h: 66, pattern: null, team: 'enemy', handR: 14 });
    this.dummy.facing = -1; this.dummy.eyes.brow = 1; this.dummy.onGround = true; this.dummy.home = 170; this.sc.chars.push(this.dummy);
    this.dummy.brain = (dt) => { this.dummy.facing = -1; };
    this.hero.brain = (() => {
      let t = 1.5, i = -1; const list = ['jab1', 'jab2', 'hook', 'push', null, 'upper', null, 'smash'];
      return (dt) => {
        const h = this.hero;
        if (h.move && h.moveK() < (h.move.def.cancel || 1)) return;
        t -= dt;
        if (t <= 0) { i = (i + 1) % list.length; const n = list[i]; if (!n) { t = 1.6; return; } if (h.move) h.endMove(); h.startMove(MOVES[n], { level: 1 }); if (n === 'smash') { h.hands[0].glow = GOLD; h.hands[1].glow = GOLD; } t = n === 'push' || n === 'smash' ? 1.4 : 0.02; }
      };
    })();
    const B = (label, y, fn, o = {}) => ({ label, x: 820, y, w: 360, h: o.big ? 72 : 54, onClick: fn, ...o });
    const daily = save.daily.seed === dailyKey() ? `best ${save.daily.best}` : 'new!';
    this.menu = new Menu([
      B('PLAY', 190, () => app.startRun('story'), { big: true, color: ACCENT }),
      B('DAILY', 278, () => app.startRun('daily'), { sub: daily }),
      B('ENDLESS', 344, () => app.startRun('endless'), { sub: save.stats.bestEndless ? `best ${save.stats.bestEndless}` : '' }),
      B('ARSENAL', 410, () => app.go(() => new ArsenalScene(app))),
      B('UPGRADES', 476, () => app.go(() => new UpgradeScene(app))),
      B('COLLECTION', 542, () => app.go(() => new CollectionScene(app))),
      B('SETTINGS', 608, () => app.openSettings(this)),
    ]);
  }
  enter() { music('menu'); }
  update(dt) { this.t += dt; this.sc.update(dt); this.menu.update(dt); }
  render(ctx) {
    paper(ctx, 1280, 720, { offY: this.t * 8 });
    // title
    ctx.save(); ctx.translate(380, 150); ctx.rotate(-0.04);
    text(ctx, 'LOOSE', -6, -40, 110, { font: FONT_T, wobble: 1.6, shadow: ACCENT, shadowOff: 6, seed: 1 });
    text(ctx, 'HANDS', 30, 62, 110, { font: FONT_T, wobble: 1.6, shadow: ACCENT, shadowOff: 6, seed: 9 });
    ctx.restore();
    // stage ground
    inkLine(ctx, 120, 560, 660, 560, { lw: 4, seed: 4 });
    ctx.save(); ctx.fillStyle = hatch(ctx, 'diag'); ctx.globalAlpha = 0.5; ctx.fillRect(130, 562, 520, 30); ctx.restore();
    this.sc.draw(ctx, 330, 560, 1.7);
    inkCounter(ctx, 1110, 110 - 60);
    this.menu.draw(ctx);
    text(ctx, 'v1.0', 1250, 705, 16, { align: 'right', color: '#9b9a94' });
  }
}
function dailyKey() { const d = new Date(); return d.getUTCFullYear() * 10000 + (d.getUTCMonth() + 1) * 100 + d.getUTCDate(); }

// =====================================================================
export class ArsenalScene {
  constructor(app) {
    this.app = app; this.t = 0; this.sel = save.selectedWeapon;
    this.sc = new Showcase(app.ctx);
    this.hero = heroIn(this.sc, 0);
    this.target = new Character(this.sc, { x: 140, y: 0, w: 60, h: 66, team: 'enemy', handR: 14, pattern: 'diag' }); this.target.facing = -1; this.target.eyes.brow = 1; this.target.home = 140; this.target.onGround = true; this.sc.chars.push(this.target);
    this.target.brain = (dt) => { this.target.facing = -1; };
    this.hero.brain = (dt) => { this.demo && this.demo(dt); };
    this.setDemo(['jab1', 'jab2', 'hook', 'push']);
    this.build();
  }
  setDemo(list) {
    let t = 0.6, i = -1;
    this.demo = (dt) => {
      const h = this.hero;
      if (h.move && h.moveK() < (h.move.def.cancel || 1)) return;
      t -= dt;
      if (t <= 0) { i++; if (i >= list.length) { i = -1; t = 1.2; return; } if (h.move) h.endMove(); h.startMove(MOVES[list[i]], { level: 2 }); t = 0.02; }
    };
  }
  build() {
    const items = [backButton(() => this.app.go(() => new TitleScene(this.app)))];
    // weapon slots
    WEAPON_SLOTS.forEach((id, i) => {
      const x = 60 + (i % 4) * 100, y = 160 + Math.floor(i / 4) * 100;
      const w = WEAPONS[id];
      items.push({ x, y, w: 86, h: 86, weapon: id, onClick: () => { if (w) { this.sel = id; save.selectedWeapon = id; writeSave(); } }, disabled: !w,
        draw: (ctx, it, hv, f, idx) => {
          const lift = hv * 4;
          inkRect(ctx, it.x, it.y - lift, it.w, it.h, { fill: w ? (this.sel === id ? '#fff4d6' : PAPER) : PAPER2, lw: f ? 4 : 3, seed: idx, shadow: 4 + lift, r: 10, dash: w ? null : [6, 6] });
          if (w) w.drawIcon(ctx, it.x + it.w / 2, it.y + it.h / 2 - lift, 70);
          else text(ctx, '?', it.x + it.w / 2, it.y + it.h / 2 - lift, 44, { font: FONT_T, color: '#b5b4ad' });
          if (this.sel === id) { star(ctx, it.x + it.w - 8, it.y + 8 - lift, 12, 5, 5, 0.3); ctx.fillStyle = GOLD; ctx.fill(); ctx.lineWidth = 2; ctx.strokeStyle = INK; ctx.stroke(); }
        } });
    });
    // techniques
    const techs = TECHNIQUES[this.sel] || [];
    const owned = save.techniques[this.sel] || (save.techniques[this.sel] = {});
    techs.forEach((tq, i) => {
      const x = 520, y = 440 + Math.floor(i / 2) * 82 - 0, xx = x + (i % 2) * 370;
      const has = owned[tq.id];
      items.push({ x: xx, y, w: 350, h: 68, onClick: () => {
        if (has) { this.setDemo(demoFor(tq.id)); return; }
        if (save.ink >= tq.cost) { save.ink -= tq.cost; owned[tq.id] = true; writeSave(); sfx('buy'); this.setDemo(demoFor(tq.id)); this.rebuild(); }
        else sfx('deny');
      }, draw: (ctx, it, hv, f, idx) => {
        const lift = hv * 3;
        inkRect(ctx, it.x, it.y - lift, it.w, it.h, { fill: has ? PAPER : PAPER2, lw: f ? 4 : 3, seed: idx * 3, shadow: 3 + lift, r: 10 });
        inkCircle(ctx, it.x + 34, it.y + 34 - lift, 22, { fill: has ? INK : PAPER, lw: 3, seed: idx });
        text(ctx, tq.icon, it.x + 34, it.y + 36 - lift, 26, { font: FONT_T, color: has ? PAPER : INK });
        text(ctx, tq.name, it.x + 68, it.y + 24 - lift, 25, { align: 'left', font: FONT_T });
        text(ctx, tq.hint, it.x + 68, it.y + 50 - lift, 18, { align: 'left', color: '#6d6c66' });
        if (!has) { inkDrop(ctx, it.x + it.w - 62, it.y + 34 - lift, 0.9); text(ctx, String(tq.cost), it.x + it.w - 48, it.y + 36 - lift, 24, { align: 'left', font: FONT_T, color: save.ink >= tq.cost ? INK : ACCENT }); }
        else text(ctx, '✓', it.x + it.w - 30, it.y + 36 - lift, 30, { font: FONT_T, color: GREEN });
      } });
    });
    const f = this.menu ? this.menu.focus : 1;
    this.menu = new Menu(items, { cols: 1, focus: f, onBack: () => this.app.go(() => new TitleScene(this.app)) });
  }
  rebuild() { this.build(); }
  update(dt) { this.t += dt; this.sc.update(dt); this.menu.update(dt); }
  render(ctx) {
    paper(ctx, 1280, 720, { offY: this.t * 6 });
    header(ctx, 'ARSENAL');
    inkCounter(ctx, 1110, 56);
    const w = WEAPONS[this.sel];
    // preview panel
    inkRect(ctx, 520, 140, 720, 270, { fill: PAPER, lw: 3, seed: 77, r: 14 });
    text(ctx, w.name, 560, 175, 40, { align: 'left', font: FONT_T, wobble: 1 });
    inkLine(ctx, 560, 370, 1200, 370, { lw: 3, seed: 2 });
    ctx.save(); ctx.beginPath(); ctx.rect(522, 142, 716, 266); ctx.clip();
    this.sc.draw(ctx, 720, 370, 1.5);
    ctx.restore();
    text(ctx, 'TECHNIQUES', 520, 420, 22, { align: 'left', color: '#6d6c66' });
    text(ctx, 'more everyday weapons coming soon', 250, 390, 18, { color: '#9b9a94' });
    this.menu.draw(ctx);
  }
}
function demoFor(id) {
  return { rocket: ['rocket'], dive: ['air1', 'dive'], charge2: ['smash'], air4: ['air1', 'air2', 'hammer', 'spin'], counter: ['parry', 'counter'], flurry: ['jab1', 'jab2', 'flurry'] }[id] || ['jab1'];
}

// =====================================================================
export class UpgradeScene {
  constructor(app) { this.app = app; this.t = 0; this.build(); }
  build() {
    const items = [backButton(() => this.app.go(() => new TitleScene(this.app)))];
    UPGRADES.forEach((u, i) => {
      const x = 100 + (i % 2) * 550, y = 150 + Math.floor(i / 2) * 120;
      items.push({ x, y, w: 520, h: 100, onClick: () => {
        const l = save.upgrades[u.id] || 0;
        if (l >= u.max) return sfx('deny');
        const c = u.cost(l);
        if (save.ink < c) return sfx('deny');
        save.ink -= c; save.upgrades[u.id] = l + 1; writeSave(); sfx('buy'); this.flash = { i: i + 1, t: 1 };
      }, draw: (ctx, it, hv, f, idx) => {
        const l = save.upgrades[u.id] || 0, max = l >= u.max, c = u.cost(l);
        const lift = hv * 3 + (this.flash && this.flash.i === idx ? this.flash.t * 6 : 0);
        inkRect(ctx, it.x, it.y - lift, it.w, it.h, { fill: PAPER, lw: f ? 4 : 3, seed: idx * 7, shadow: 4 + lift, r: 12 });
        text(ctx, u.name, it.x + 24, it.y + 32 - lift, 30, { align: 'left', font: FONT_T });
        for (let k = 0; k < u.max; k++) inkCircle(ctx, it.x + 34 + k * 30, it.y + 70 - lift, 10, { fill: k < l ? INK : PAPER, lw: 2.5, seed: k + idx });
        if (l) text(ctx, u.fmt(l), it.x + 34 + u.max * 30 + 10, it.y + 71 - lift, 20, { align: 'left', color: '#6d6c66' });
        if (!max) { inkDrop(ctx, it.x + it.w - 90, it.y + it.h / 2 - lift, 1); text(ctx, String(c), it.x + it.w - 74, it.y + it.h / 2 + 2 - lift, 30, { align: 'left', font: FONT_T, color: save.ink >= c ? INK : ACCENT }); }
        else text(ctx, 'MAX', it.x + it.w - 60, it.y + it.h / 2 - lift, 28, { font: FONT_T, color: GREEN });
      } });
    });
    this.menu = new Menu(items, { cols: 2, focus: 1, onBack: () => this.app.go(() => new TitleScene(this.app)) });
  }
  update(dt) { this.t += dt; this.menu.update(dt); if (this.flash) { this.flash.t -= dt * 4; if (this.flash.t <= 0) this.flash = null; } }
  render(ctx) { paper(ctx, 1280, 720, { offY: this.t * 6 }); header(ctx, 'UPGRADES'); inkCounter(ctx, 1110, 56); this.menu.draw(ctx); }
}

// =====================================================================
export class CollectionScene {
  constructor(app) {
    this.app = app; this.t = 0; this.tab = 0;
    this.ctxRef = app.ctx;
    this.build();
  }
  build() {
    const items = [backButton(() => this.app.go(() => new TitleScene(this.app)))];
    items.push({ label: 'CREATURES', x: 380, y: 130, w: 240, h: 50, onClick: () => { this.tab = 0; this.build(); }, color: this.tab === 0 ? GOLD : null });
    items.push({ label: 'STICKERS', x: 660, y: 130, w: 240, h: 50, onClick: () => { this.tab = 1; this.build(); }, color: this.tab === 1 ? GOLD : null });
    if (this.tab === 0) {
      const keys = Object.keys(ENEMY_TYPES);
      keys.forEach((k, i) => {
        const T = ENEMY_TYPES[k], seen = save.seen.enemies[k];
        const x = 90 + (i % 6) * 185, y = 210 + Math.floor(i / 6) * 165;
        items.push({ x, y, w: 165, h: 150, info: seen ? T.name : '???', draw: (ctx, it, hv, f, idx) => {
          inkRect(ctx, it.x, it.y - hv * 3, it.w, it.h, { fill: PAPER, lw: f ? 4 : 3, seed: idx, shadow: 3 + hv * 3, r: 10 });
          const s = Math.min(1, 80 / T.h);
          ctx.save(); ctx.translate(it.x + it.w / 2, it.y + 110 - hv * 3); ctx.scale(s, s);
          drawBlob(ctx, { w: T.w, h: T.h, shape: T.shape, facing: 1, seed: idx * 9, eyes: seen ? { brow: T.brow, mouth: T.mouth } : false, fill: seen ? PAPER : INK, pattern: seen && T.pattern ? hatch(ctx, T.pattern) : null, noLegs: T.fly, lw: 4 });
          ctx.restore();
          text(ctx, seen ? T.name : '???', it.x + it.w / 2, it.y + 132 - hv * 3, 20, { font: T.boss ? FONT_T : FONT_H, color: T.boss ? ACCENT : INK });
        } });
      });
    } else {
      STICKERS.forEach((s, i) => {
        const x = 70 + (i % 15) * 77, y = 210 + Math.floor(i / 15) * 90;
        const seen = save.seen.stickers[s.id];
        items.push({ x, y, w: 68, h: 74, info: seen ? `${s.name} — ${s.desc}` : '???', draw: (ctx, it, hv, f) => {
          if (seen) drawSticker(ctx, s, it.x + 34, it.y + 36 - hv * 4, 46 + (f ? 6 : 0), { rot: jit(i, 0.08) });
          else { inkCircle(ctx, it.x + 34, it.y + 36, 24, { fill: PAPER2, lw: 2.5, seed: i, dash: [5, 5] }); text(ctx, '?', it.x + 34, it.y + 38, 24, { font: FONT_T, color: '#b5b4ad' }); }
        } });
      });
    }
    this.menu = new Menu(items, { cols: this.tab === 0 ? 6 : 15, focus: this.menu ? Math.min(this.menu.focus, items.length - 1) : 3, onBack: () => this.app.go(() => new TitleScene(this.app)) });
  }
  update(dt) { this.t += dt; this.menu.update(dt); }
  render(ctx) {
    paper(ctx, 1280, 720, { offY: this.t * 6 });
    header(ctx, 'COLLECTION');
    this.menu.draw(ctx);
    const it = this.menu.items[this.menu.focus];
    if (it && it.info) text(ctx, it.info, 640, 690, 26, { font: FONT_H });
    const nE = Object.keys(save.seen.enemies).length, nS = Object.keys(save.seen.stickers).length;
    text(ctx, `${nE}/${Object.keys(ENEMY_TYPES).length}   ·   ${nS}/${STICKERS.length}`, 1180, 60, 22, { align: 'right', color: '#6d6c66' });
  }
}

// =====================================================================
export class SettingsScene {
  constructor(app, back) {
    this.app = app; this.back = back; this.t = 0; this.confirmReset = false;
    const S = save.settings;
    const rows = [
      ['MASTER', 'master', 'slider'], ['SFX', 'sfx', 'slider'], ['MUSIC', 'music', 'slider'],
      ['SCREEN SHAKE', 'shake', 'slider'], ['HIT STOP', 'hitstop', 'slider'], ['MOTION BLUR', 'blur', 'slider'],
      ['DAMAGE NUMBERS', 'numbers', 'bool'], ['LINE BOIL', 'boil', 'bool'], ['TOUCH CONTROLS', 'touch', 'cycle'], ['FULLSCREEN', 'fs', 'action'], ['RESET SAVE', 'reset', 'action'],
    ];
    const items = [backButton(() => this.leave())];
    rows.forEach(([label, key, type], i) => {
      items.push({ x: 300, y: 130 + i * 50, w: 680, h: 44, key, type, label, onClick: () => {
        if (type === 'bool') { S[key] = !S[key]; }
        else if (type === 'cycle') { const o = ['auto', 'on', 'off']; S[key] = o[(o.indexOf(S[key]) + 1) % 3]; }
        else if (key === 'fs') { try { if (!document.fullscreenElement) document.documentElement.requestFullscreen(); else document.exitFullscreen(); } catch (e) { /* noop */ } }
        else if (key === 'reset') { if (this.confirmReset) { resetSave(); this.confirmReset = false; sfx('explode'); this.app.go(() => new TitleScene(this.app)); return; } this.confirmReset = true; }
        this.apply();
      }, draw: (ctx, it, hv, f, idx) => {
        if (f) inkRect(ctx, it.x - 10, it.y, it.w + 20, it.h, { fill: '#f3efe0', lw: 0, seed: idx, r: 8 });
        text(ctx, key === 'reset' && this.confirmReset ? 'PRESS AGAIN TO ERASE' : label, it.x + 10, it.y + it.h / 2 + 1, 26, { align: 'left', font: FONT_T, color: key === 'reset' ? ACCENT : INK });
        const vx = it.x + 400;
        if (type === 'slider') slider(ctx, vx, it.y + it.h / 2, 260, S[key], f, idx);
        else if (type === 'bool') { inkRect(ctx, vx, it.y + 8, 60, 28, { fill: S[key] ? INK : PAPER, lw: 2.5, seed: idx, r: 14 }); inkCircle(ctx, vx + (S[key] ? 46 : 14), it.y + 22, 11, { fill: PAPER, lw: 2.5, seed: idx + 3 }); }
        else if (type === 'cycle') text(ctx, S[key].toUpperCase(), vx + 130, it.y + it.h / 2 + 1, 26, { font: FONT_T });
      } });
    });
    this.menu = new Menu(items, { focus: 1, onBack: () => this.leave() });
  }
  apply() { setVolumes(save.settings); Boil.enabled = save.settings.boil; writeSave(); }
  leave() { writeSave(); this.app.go(() => this.back || new TitleScene(this.app), { keep: !!this.back }); }
  update(dt) {
    this.t += dt;
    const it = this.menu.items[this.menu.focus];
    if (it && it.type === 'slider') {
      const S = save.settings;
      const d = (input.pressed('right') ? 0.1 : 0) - (input.pressed('left') ? 0.1 : 0);
      if (d) { S[it.key] = clamp(Math.round((S[it.key] + d) * 10) / 10, 0, 1); sfx('uiMove'); this.apply(); input.consume('right'); input.consume('left'); }
      if (input.mouse.down && input.mouse.y > it.y && input.mouse.y < it.y + it.h && input.mouse.x > it.x + 380) { S[it.key] = clamp((input.mouse.x - (it.x + 400)) / 260, 0, 1); this.apply(); }
    }
    this.menu.update(dt);
  }
  render(ctx) { paper(ctx, 1280, 720, { offY: this.t * 6 }); header(ctx, 'SETTINGS'); this.menu.draw(ctx); }
}

// =====================================================================
const NODE_ICON = {
  fight(ctx, s) { drawHand(ctx, 0, 0, s * 0.36, { facing: 1, lw: 3, ang: -0.3 }); },
  elite(ctx, s) { drawHand(ctx, 0, 4, s * 0.32, { facing: 1, lw: 3, fill: ACCENT, ang: -0.3 }); ctx.beginPath(); ctx.moveTo(-12, -14); ctx.lineTo(-14, -28); ctx.lineTo(-5, -20); ctx.lineTo(0, -32); ctx.lineTo(5, -20); ctx.lineTo(14, -28); ctx.lineTo(12, -14); ctx.closePath(); ctx.fillStyle = GOLD; ctx.fill(); ctx.lineWidth = 2.5; ctx.strokeStyle = INK; ctx.stroke(); },
  shop(ctx, s) { ctx.beginPath(); ctx.ellipse(0, 0, s * 0.38, s * 0.38, 0, 0, TAU); ctx.fillStyle = GOLD; ctx.fill(); ctx.lineWidth = 3; ctx.strokeStyle = INK; ctx.stroke(); text(ctx, '$', 0, 2, s * 0.5, { font: FONT_T }); },
  rest(ctx, s) { ctx.beginPath(); ctx.moveTo(0, s * 0.3); ctx.bezierCurveTo(-s * 0.6, -s * 0.1, -s * 0.25, -s * 0.5, 0, -s * 0.2); ctx.bezierCurveTo(s * 0.25, -s * 0.5, s * 0.6, -s * 0.1, 0, s * 0.3); ctx.fillStyle = GREEN; ctx.fill(); ctx.lineWidth = 3; ctx.strokeStyle = INK; ctx.stroke(); },
  treasure(ctx, s) { star(ctx, 0, 0, s * 0.42, s * 0.2, 5, -Math.PI / 2); ctx.fillStyle = BLUE; ctx.fill(); ctx.lineWidth = 3; ctx.strokeStyle = INK; ctx.stroke(); },
  boss(ctx, s) { drawBlob(ctx, { w: s * 0.9, h: s * 0.9, shape: 'crown', facing: 1, eyes: { brow: 1.5, mouth: 'teeth' }, lw: 3, seed: 3, sq: 0 }); },
};
NODE_ICON.boss.big = true;

export class MapScene {
  constructor(app, run) {
    this.app = app; this.run = run; this.t = 0;
    const map = run.map;
    this.avail = run.node ? run.node.next.map((id) => map.nodes[id]) : map.rows[0];
    this.focus = 0;
    this.marker = run.node ? { x: run.node.x, y: run.node.y } : { x: 90, y: 360 };
    this.intro = run.node ? 0 : 1.6;
  }
  enter() { music('calm'); }
  update(dt) {
    this.t += dt;
    if (this.intro > 0) { this.intro -= dt; if (input.anyPressed) this.intro = Math.min(this.intro, 0.2); return; }
    const n = this.avail.length;
    if (input.pressed('down') || input.pressed('right')) { this.focus = (this.focus + 1) % n; sfx('uiMove'); }
    if (input.pressed('up') || input.pressed('left')) { this.focus = (this.focus - 1 + n) % n; sfx('uiMove'); }
    const m = input.mouse;
    this.avail.forEach((nd, i) => { if (Math.hypot(m.x - nd.x, m.y - nd.y) < 40 && (m.moved || m.pressed)) { if (this.focus !== i) sfx('uiMove'); this.focus = i; } });
    const chosen = this.avail[this.focus];
    this.marker.x = damp(this.marker.x, chosen.x - 50, 6, dt); this.marker.y = damp(this.marker.y, chosen.y, 6, dt);
    if (input.pressed('confirm') || (m.pressed && Math.hypot(m.x - chosen.x, m.y - chosen.y) < 40)) { sfx('ui'); this.app.enterNode(this.run, chosen); }
    if (input.pressed('pause')) this.app.openSettings(this);
  }
  render(ctx) {
    paper(ctx, 1280, 720, { offY: this.t * 4 });
    const map = this.run.map;
    const st = STAGES[this.run.stage % STAGES.length];
    text(ctx, st.name, 640, 60, 52, { font: FONT_T, wobble: 1.2 });
    text(ctx, `${this.run.mode === 'daily' ? 'DAILY · ' : ''}STAGE ${this.run.stage + 1}/${STAGES.length}`, 640, 104, 22, { color: '#6d6c66' });
    if (this.run.mutator) text(ctx, `${this.run.mutator.name}: ${this.run.mutator.desc}`, 640, 130, 20, { color: ACCENT });
    // paths
    for (const row of map.rows) for (const nd of row) for (const id of nd.next) {
      const b = map.nodes[id];
      const done = this.run.visited.includes(nd.id) && this.run.visited.includes(b.id);
      const next = this.run.node === nd || (!this.run.node && nd.row === 0 && false);
      inkLine(ctx, nd.x, nd.y, b.x, b.y, { lw: done ? 4 : 2.5, color: done ? INK : '#a9a8a1', dash: done ? null : [8, 9], seed: nd.x + b.y });
    }
    for (const row of map.rows) for (const nd of row) {
      const isAvail = this.avail.includes(nd), visited = this.run.visited.includes(nd.id), cur = this.run.node === nd;
      const foc = isAvail && this.avail[this.focus] === nd;
      const s = (nd.type === 'boss' ? 74 : 54) * (foc ? 1.18 + Math.sin(this.t * 6) * 0.05 : 1);
      ctx.save(); ctx.translate(nd.x, nd.y + (isAvail && !foc ? Math.sin(this.t * 3 + nd.x) * 3 : 0));
      ctx.globalAlpha = visited || isAvail || cur ? 1 : 0.45;
      inkCircle(ctx, 0, 0, s * 0.62, { fill: visited ? PAPER2 : PAPER, lw: foc ? 4.5 : 3, seed: nd.x, shadow: isAvail ? 4 : 0 });
      NODE_ICON[nd.type](ctx, s);
      if (visited) { ctx.strokeStyle = ACCENT; ctx.lineWidth = 4; ctx.beginPath(); ctx.moveTo(-18, -18); ctx.lineTo(18, 18); ctx.moveTo(18, -18); ctx.lineTo(-18, 18); ctx.globalAlpha = 0.7; ctx.stroke(); }
      ctx.restore();
    }
    // hero marker
    ctx.save(); ctx.translate(this.marker.x, this.marker.y + 22 + Math.abs(Math.sin(this.t * 5)) * -6);
    drawBlob(ctx, { w: 40, h: 39, facing: 1, eyes: {}, lw: 3, seed: 1, eyeR: 2 });
    ctx.restore();
    // HUD
    const p = this.run, stt = p.stats();
    inkRect(ctx, 40, 640, 220, 22, { fill: PAPER, lw: 3, seed: 3, r: 7 });
    inkRect(ctx, 43, 643, 214 * clamp(p.hp / stt.maxHp, 0, 1), 16, { fill: ACCENT, lw: 0, seed: 4, r: 5 });
    text(ctx, `${p.hp}/${stt.maxHp}`, 272, 652, 22, { align: 'left', font: FONT_T });
    ctx.fillStyle = GOLD; ctx.strokeStyle = INK; ctx.lineWidth = 2.5; ctx.beginPath(); ctx.arc(52, 690, 10, 0, TAU); ctx.fill(); ctx.stroke();
    text(ctx, String(p.coins), 70, 691, 24, { align: 'left', font: FONT_T });
    p.stickers.forEach((id, i) => drawSticker(ctx, STICKER_MAP[id], 420 + i * 36, 668, 28, { rot: jit(i, 0.1) }));
    // stage intro card
    if (this.intro > 0) {
      const k = Math.min(1, this.intro / 0.3);
      ctx.fillStyle = `rgba(28,28,30,${0.85 * k})`; ctx.fillRect(0, 0, 1280, 720);
      ctx.save(); ctx.translate(640, 340); ctx.rotate(-0.05); const sc = lerp(1, 1.4, 1 - Math.min(1, (1.6 - this.intro) / 0.3));
      ctx.scale(sc, sc);
      text(ctx, `STAGE ${this.run.stage + 1}`, 0, -60, 34, { font: FONT_T, color: GOLD, alpha: k });
      text(ctx, st.name, 0, 10, 96, { font: FONT_T, color: PAPER, wobble: 2, alpha: k });
      ctx.restore();
    }
  }
}

// =====================================================================
function stickerCard(ctx, s, x, y, w, h, f, hv, idx, price, canAfford) {
  const lift = hv * 10;
  ctx.save(); ctx.translate(x + w / 2, y + h / 2 - lift); ctx.rotate(jit(idx * 4, 0.01) + (f ? Math.sin(Date.now() / 300) * 0.015 : 0));
  inkRect(ctx, -w / 2, -h / 2, w, h, { fill: PAPER, lw: f ? 5 : 3.5, seed: idx * 11, shadow: 6 + lift, r: 16 });
  const col = CAT_COLOR[s.cat];
  inkRect(ctx, -w / 2 + 10, -h / 2 + 10, w - 20, 34, { fill: s.r === 2 ? INK : s.r === 1 ? col : PAPER2, lw: 0, seed: idx, r: 10 });
  text(ctx, RARITY[s.r], 0, -h / 2 + 28, 18, { font: FONT_T, color: s.r === 2 ? GOLD : s.r === 1 ? PAPER : '#6d6c66' });
  drawSticker(ctx, s, 0, -h / 2 + 130, 100 + (f ? 10 : 0), { rot: Math.sin(Date.now() / 500 + idx) * 0.08 });
  text(ctx, s.name, 0, h / 2 - 108, 30, { font: FONT_T, wobble: f ? 1 : 0 });
  text(ctx, s.desc, 0, h / 2 - 70, 23, { color: '#4a4a46' });
  if (price !== undefined) {
    ctx.fillStyle = GOLD; ctx.strokeStyle = INK; ctx.lineWidth = 2.5; ctx.beginPath(); ctx.arc(-24, h / 2 - 30, 10, 0, TAU); ctx.fill(); ctx.stroke();
    text(ctx, String(price), -8, h / 2 - 29, 28, { align: 'left', font: FONT_T, color: canAfford ? INK : ACCENT });
  }
  ctx.restore();
}

export class RewardScene {
  constructor(app, run, o = {}) {
    this.app = app; this.run = run; this.t = 0; this.o = o;
    const st = run.stats();
    this.choices = rollStickers(run.rng, run.stickers, 3, st.luck + (o.luck || 0));
    this.title = o.title || 'PICK ONE';
    this.picked = -1; this.pickT = 0;
    this.build();
    if (o.heal) { const mx = st.maxHp; run.hp = Math.min(mx, run.hp + Math.round(mx * o.heal)); }
  }
  build() {
    const items = this.choices.map((s, i) => ({ x: 170 + i * 330, y: 150, w: 280, h: 400, onClick: () => this.pick(i), draw: (ctx, it, hv, f, idx) => {
      if (this.picked >= 0 && this.picked !== i) { ctx.globalAlpha = Math.max(0, 1 - this.pickT * 4); }
      if (this.picked === i) { ctx.save(); ctx.translate(it.x + it.w / 2, it.y + it.h / 2); const k = Ease.outBack(Math.min(1, this.pickT * 3)); ctx.scale(1 + k * 0.1, 1 + k * 0.1); ctx.translate(-(it.x + it.w / 2), -(it.y + it.h / 2)); }
      stickerCard(ctx, s, it.x, it.y, it.w, it.h, f, hv, idx);
      if (this.picked === i) ctx.restore();
      ctx.globalAlpha = 1;
    } }));
    if (this.run.rerolls > 0) items.push({ label: `REROLL ×${this.run.rerolls}`, x: 380, y: 600, w: 240, h: 54, onClick: () => { this.run.rerolls--; this.choices = rollStickers(this.run.rng, this.run.stickers, 3, this.run.stats().luck); this.build(); sfx('sticker'); } });
    items.push({ label: 'SKIP  +15', x: this.run.rerolls > 0 ? 660 : 520, y: 600, w: 240, h: 54, onClick: () => { this.run.coins += 15; sfx('coin'); this.done(); } });
    this.menu = new Menu(items, { cols: 3, focus: this.menu ? Math.min(this.menu.focus, 2) : 1 });
  }
  pick(i) {
    if (this.picked >= 0) return;
    this.picked = i; this.pickT = 0;
    this.run.addSticker(this.choices[i].id);
    sfx('sticker'); sfx('buy');
  }
  done() { this.app.afterReward(this.run); }
  update(dt) {
    this.t += dt;
    if (this.picked >= 0) { this.pickT += dt; if (this.pickT > 0.8) { this.picked = -2; this.done(); } return; }
    this.menu.update(dt);
  }
  render(ctx) {
    paper(ctx, 1280, 720, { offY: this.t * 6 });
    text(ctx, this.title, 640, 80, 56, { font: FONT_T, wobble: 1.3 });
    this.menu.draw(ctx);
    ctx.fillStyle = GOLD; ctx.strokeStyle = INK; ctx.lineWidth = 2.5; ctx.beginPath(); ctx.arc(1130, 60, 12, 0, TAU); ctx.fill(); ctx.stroke();
    text(ctx, String(this.run.coins), 1150, 61, 28, { align: 'left', font: FONT_T });
  }
}

export class ShopScene {
  constructor(app, run) {
    this.app = app; this.run = run; this.t = 0;
    const st = run.stats();
    this.stock = rollStickers(run.rng, run.stickers, 4, st.luck).map((s) => ({ s, price: Math.round([45, 75, 120][s.r] * (1 + run.stage * 0.2)), sold: false }));
    this.healPrice = 30 + run.stage * 10; this.healSold = false;
    this.build();
  }
  enter() { music('calm'); }
  build() {
    const items = this.stock.map((it0, i) => ({ x: 70 + i * 290, y: 150, w: 260, h: 380, onClick: () => {
      if (it0.sold) return sfx('deny');
      if (this.run.coins < it0.price) return sfx('deny');
      this.run.coins -= it0.price; it0.sold = true; this.run.addSticker(it0.s.id); sfx('buy');
    }, draw: (ctx, it, hv, f, idx) => {
      if (it0.sold) { inkRect(ctx, it.x, it.y, it.w, it.h, { fill: PAPER2, lw: 3, seed: idx, r: 16, dash: [8, 8] }); text(ctx, 'SOLD', it.x + it.w / 2, it.y + it.h / 2, 44, { font: FONT_T, color: '#b5b4ad', rot: -0.2 }); return; }
      stickerCard(ctx, it0.s, it.x, it.y, it.w, it.h, f, hv, idx, it0.price, this.run.coins >= it0.price);
    } }));
    items.push({ label: `HEAL +30`, sub: `${this.healPrice}`, x: 380, y: 580, w: 250, h: 56, disabled: this.healSold, onClick: () => {
      if (this.healSold || this.run.coins < this.healPrice) return sfx('deny');
      this.run.coins -= this.healPrice; this.healSold = true; this.run.hp = Math.min(this.run.stats().maxHp, this.run.hp + 30); sfx('heal'); this.build();
    } });
    items.push({ label: 'LEAVE  →', x: 660, y: 580, w: 250, h: 56, onClick: () => this.app.afterReward(this.run), color: ACCENT });
    this.menu = new Menu(items, { cols: 4, focus: this.menu ? this.menu.focus : 0, onBack: () => this.app.afterReward(this.run) });
  }
  update(dt) { this.t += dt; this.menu.update(dt); }
  render(ctx) {
    paper(ctx, 1280, 720, { offY: this.t * 6 });
    text(ctx, 'SHOP', 640, 80, 60, { font: FONT_T, wobble: 1.3 });
    // shopkeeper blob
    ctx.save(); ctx.translate(150, 115); drawBlob(ctx, { w: 70, h: 64, facing: 1, shape: 'round', eyes: { type: Math.sin(this.t * 2) > 0.95 ? 'blink' : 'happy', mouth: 'grin' }, lw: 3, seed: 4, sq: Math.sin(this.t * 3) * 0.05 }); ctx.restore();
    this.menu.draw(ctx);
    ctx.fillStyle = GOLD; ctx.strokeStyle = INK; ctx.lineWidth = 2.5; ctx.beginPath(); ctx.arc(1130, 60, 12, 0, TAU); ctx.fill(); ctx.stroke();
    text(ctx, String(this.run.coins), 1150, 61, 28, { align: 'left', font: FONT_T });
    const st = this.run.stats();
    text(ctx, `HP ${this.run.hp}/${st.maxHp}`, 1150, 100, 22, { align: 'center', color: '#6d6c66' });
  }
}

export class RestScene {
  constructor(app, run) {
    this.app = app; this.run = run; this.t = 0;
    const st = run.stats();
    const heal = Math.round(st.maxHp * st.restHeal);
    const card = (label, sub, icon, x, fn) => ({ x, y: 220, w: 300, h: 300, onClick: fn, draw: (ctx, it, hv, f, idx) => {
      inkRect(ctx, it.x, it.y - hv * 8, it.w, it.h, { fill: PAPER, lw: f ? 5 : 3.5, seed: idx * 7, shadow: 6 + hv * 8, r: 16 });
      ctx.save(); ctx.translate(it.x + it.w / 2, it.y + 110 - hv * 8); icon(ctx); ctx.restore();
      text(ctx, label, it.x + it.w / 2, it.y + 210 - hv * 8, 40, { font: FONT_T, wobble: f ? 1 : 0 });
      text(ctx, sub, it.x + it.w / 2, it.y + 255 - hv * 8, 24, { color: '#4a4a46' });
    } });
    const noRest = run.mods.noRest;
    this.menu = new Menu([
      card('REST', noRest ? 'no healing today' : `+${heal} HP`, (ctx) => NODE_ICON.rest(ctx, 140), 300, () => { if (!noRest) { this.run.hp = Math.min(st.maxHp, this.run.hp + heal); sfx('heal'); } this.app.afterReward(this.run); }),
      card('TRAIN', '+8% damage', (ctx) => { drawHand(ctx, -24, 4, 30, { facing: 1, lw: 4, ang: -0.2 }); drawHand(ctx, 30, -10, 30, { facing: 1, lw: 4, vx: 1600, vy: -200, ang: -0.1 }); }, 680, () => { this.run.bonus.dmg += 0.08; sfx('buy'); this.app.afterReward(this.run); }),
    ], { cols: 2 });
  }
  enter() { music('calm'); }
  update(dt) { this.t += dt; this.menu.update(dt); }
  render(ctx) {
    paper(ctx, 1280, 720, { offY: this.t * 6 });
    text(ctx, 'BREATHER', 640, 100, 60, { font: FONT_T, wobble: 1.3 });
    const st = this.run.stats();
    text(ctx, `HP ${this.run.hp}/${st.maxHp}`, 640, 160, 26, { color: '#6d6c66' });
    this.menu.draw(ctx);
  }
}

// =====================================================================
export class ResultScene {
  constructor(app, run, won) {
    this.app = app; this.run = run; this.won = won; this.t = 0;
    this.ink = run.inkReward(); this.shown = 0;
    save.ink += this.ink; save.totalInk += this.ink;
    save.stats.runs++; if (won) save.stats.wins++;
    save.stats.bestCombo = Math.max(save.stats.bestCombo, run.maxCombo);
    save.stats.bestStage = Math.max(save.stats.bestStage, run.stage + 1);
    save.stats.playTime += run.time;
    if (run.mode === 'endless') save.stats.bestEndless = Math.max(save.stats.bestEndless, run.wave);
    if (run.mode === 'daily') { const k = dailyKey(); if (save.daily.seed !== k) { save.daily.seed = k; save.daily.best = 0; } save.daily.best = Math.max(save.daily.best, run.rooms); }
    writeSave();
    this.sc = new Showcase(app.ctx);
    this.hero = heroIn(this.sc, 0);
    if (won) comboBrain(this.hero, ['upper', 'hammer'], 1.2);
    else { this.hero.eyes.type = 'blink'; }
    this.menu = new Menu([{ label: 'CONTINUE', x: 490, y: 610, w: 300, h: 60, big: true, onClick: () => app.go(() => new TitleScene(app)), color: GOLD }]);
  }
  enter() { music(this.won ? 'menu' : 'calm'); }
  update(dt) {
    this.t += dt; this.sc.update(dt);
    if (this.t > 0.8) { const prev = Math.floor(this.shown); this.shown = Math.min(this.ink, this.shown + dt * Math.max(40, this.ink * 0.8)); if (Math.floor(this.shown) !== prev && Math.floor(this.shown) % 3 === 0) sfx('coin', 0, 0.05); }
    this.menu.update(dt);
  }
  render(ctx) {
    paper(ctx, 1280, 720, { offY: this.t * 6 });
    const r = this.run;
    text(ctx, this.won ? 'YOU WIN!' : r.mode === 'endless' ? `WAVE ${r.wave}` : 'RUN OVER', 640, 90, 80, { font: FONT_T, wobble: 1.6, shadow: this.won ? GOLD : ACCENT, shadowOff: 5 });
    if (!this.won && !r.mode !== 'endless') {}
    const rows = [
      ['STAGE', `${r.stage + 1}`], ['ROOMS', `${r.rooms}`], ['KOs', `${r.kills}`], ['BEST COMBO', `×${r.maxCombo}`], ['BEST RANK', 'DCBAS'[r.bestRank]], ['TIME', fmtTime(r.time)],
    ];
    rows.forEach(([a, b], i) => {
      const y = 190 + i * 52, k = clamp((this.t - 0.1 * i) * 4, 0, 1);
      ctx.globalAlpha = k;
      text(ctx, a, 520, y, 28, { align: 'right', color: '#6d6c66' });
      text(ctx, b, 560, y, 36, { align: 'left', font: FONT_T });
      ctx.globalAlpha = 1;
    });
    this.sc.draw(ctx, 940, 420, 1.6);
    inkLine(ctx, 820, 420, 1060, 420, { lw: 3, seed: 1 });
    inkDrop(ctx, 600, 540, 1.5);
    text(ctx, `+${Math.floor(this.shown)}`, 630, 542, 48, { align: 'left', font: FONT_T, wobble: 1 });
    this.menu.draw(ctx);
  }
}
