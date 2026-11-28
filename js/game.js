// ---------- combat scene: hit resolution, juice, waves, HUD ----------
import { input } from './input.js';
import { sfx, music } from './audio.js';
import { save, writeSave } from './save.js';
import { clamp, lerp, damp, approach, R, RNG, TAU, circleRect, sign, Ease } from './util.js';
import { INK, PAPER, PAPER2, ACCENT, GOLD, GREEN, BLUE, GREY, text, inkRect, inkCircle, inkLine, star, drawHand, paper, FONT_T, FONT_H, jit, hatch, drawBlob } from './draw.js';
import { Camera, FX } from './fx.js';
import { Character } from './character.js';
import { Player } from './player.js';
import { Enemy, ENEMY_TYPES } from './enemies.js';
import { Boss } from './bosses.js';
import { Room } from './room.js';
import { STAGES } from './run.js';
import { STICKER_MAP, drawSticker } from './stickers.js';
import { Menu, keycap } from './ui.js';

const RANKS = ['D', 'C', 'B', 'A', 'S'];
const RANK_AT = [0, 18, 38, 60, 82];

export class GameScene {
  constructor(app, run, o = {}) {
    this.app = app; this.run = run; this.o = o;
    this.ctx = app.ctx; this.settings = save.settings;
    this.kind = o.kind || 'fight';
    this.cam = new Camera(); this.fx = new FX();
    const stage = STAGES[run.stage % STAGES.length];
    this.stageDef = stage;
    this.rng = new RNG(run.rng.next() * 1e9);
    this.room = new Room(run.stage, this.kind, this.rng, { hazards: stage.hazards, width: o.width });
    const st = run.stats();
    this.player = new Player(this, 150, 0, { ...st, hp: run.hp }, run.weapon, run.tech);
    this.player.hp = run.hp;
    for (const h of this.player.hands) h.r *= st.handScale;
    this.enemies = []; this.projectiles = []; this.pickups = [];
    this.tokens = 2 + Math.floor(run.depth() / 8);
    this.hitstopT = 0; this.timeScale = 1; this.slowT = 0; this.slowScale = 1;
    this.impactT = 0; this.impactX = 0; this.impactY = 0; this.flashT = 0; this.hurtFlash = 0;
    this.style = { meter: 0, rank: 0, combo: 0, comboT: 0, recent: [], pop: 0 };
    this.state = 'intro'; this.stateT = 0;
    this.waves = this.buildWaves(); this.waveIdx = -1; this.spawnQueue = [];
    this.paperShield = st.paperShield;
    this.hpShown = this.player.hp; this.hpChip = this.player.hp;
    this.cam.bounds = { x1: this.room.x1 - 40, x2: this.room.x2 + 40, y1: -1100, y2: 170 };
    this.cam.snap(this.player.x + 200, -215);
    this.cam.shakeMul = this.settings.shake;
    this.pause = null; this.clearStamp = 0; this.bossRef = [];
    this.tutorial = !save.tutorialDone && run.rooms === 0 && run.mode === 'story';
    this.introT = 0;
    this.dbg = [];
    this.deathT = 0;
  }
  enter() { music(this.kind === 'boss' ? 'boss' : 'run'); }

  // ------------------------------------------------ waves
  buildWaves() {
    const run = this.run, st = this.stageDef, d = run.depth(), rng = this.rng;
    const count = (n) => Math.round(n * run.mods.count);
    const pick = () => rng.pick(st.pool);
    if (this.kind === 'boss') return [st.boss.map((b) => ({ type: b, boss: true }))];
    if (this.kind === 'endless') { const s0 = this.o.startWave || 0; return [1, 2, 3].map((i) => this.endlessWave(s0 + i)); }
    if (this.kind === 'tutorial') return [[{ type: 'scribble' }], [{ type: 'scribble' }, { type: 'hopper' }]];
    const waves = [];
    const nW = this.kind === 'elite' ? 2 : rng.chance(0.4) ? 3 : 2;
    for (let w = 0; w < nW; w++) {
      const n = count(Math.min(8, 2 + Math.floor(d / 3) + w + rng.int(0, 1)));
      const wave = [];
      for (let i = 0; i < n; i++) wave.push({ type: run.rooms === 0 && w === 0 ? 'scribble' : pick() });
      if (this.kind === 'elite' && w === nW - 1) wave.push({ type: rng.pick(st.elite), elite: true });
      else if (d > 8 && rng.chance(0.15 + d * 0.01)) wave.push({ type: rng.pick(st.elite), elite: true });
      waves.push(wave);
    }
    return waves;
  }
  endlessWave(n) {
    const pool = Object.keys(ENEMY_TYPES).filter((k) => !ENEMY_TYPES[k].boss);
    if (n % 10 === 0) return [{ type: this.rng.pick(['lump', 'inkmaw', 'twin', 'king']), boss: true }];
    const wave = [];
    const c = Math.min(10, 2 + Math.floor(n * 0.6));
    for (let i = 0; i < c; i++) wave.push({ type: this.rng.pick(n < 3 ? ['scribble', 'hopper'] : pool) });
    if (n % 5 === 0 || (n > 6 && this.rng.chance(0.3))) wave.push({ type: this.rng.pick(['brute', 'guard', 'dasher']), elite: true });
    return wave;
  }
  nextWave() {
    this.waveIdx++;
    const wave = this.waves[this.waveIdx];
    if (this.kind === 'endless' && wave) this.run.wave = (this.o.startWave || 0) + this.waveIdx + 1;
    if (!wave) return false;
    let delay = 0.2;
    for (const e of wave) { this.spawnQueue.push({ ...e, t: delay }); delay += e.boss ? 0.5 : 0.28; }
    return true;
  }
  spawnEnemy(type, x, o = {}) {
    const T = ENEMY_TYPES[type];
    const lvl = this.kind === 'endless' ? this.run.wave * 0.4 : this.run.depth() * 0.5 + this.run.stage;
    const opts = { lvl, elite: o.elite, hpMul: this.run.mods.hp, spdMul: this.run.mods.spd };
    if (x === undefined) {
      const p = this.player; let tries = 0;
      do { x = this.rng.range(this.room.x1 + 100, this.room.x2 - 100); } while (Math.abs(x - p.x) < 300 && tries++ < 20);
    }
    const y = T.fly ? this.room.floor - 220 : this.room.floor;
    let e;
    if (T.boss) {
      e = new Boss(this, type, x, y, { ...opts, lvl: this.kind === 'endless' ? this.run.wave * 0.1 : 0, hpMul: (this.kind === 'endless' ? 0.6 + this.run.wave * 0.03 : 1) * this.run.mods.hp });
      this.bossRef.push(e);
      sfx('bossRoar'); this.cam.shake(0.4);
    } else e = new Enemy(this, type, x, y, opts);
    if (T.fly) e.hoverY = y;
    this.enemies.push(e);
    save.seen.enemies[type] = true;
    sfx('spawn');
    this.fx.dust(x, this.room.floor, 4, 0, 1);
    return e;
  }

  // ------------------------------------------------ main update
  update(dt) {
    input.mouseCombat = input.lastDevice !== 'touch';
    if (this.pause) { this.updatePause(dt); return; }
    if (input.pressed('pause') && this.state !== 'dead') { this.openPause(); return; }
    this.cam.updateShake(dt);
    if (this.flashT > 0) this.flashT -= dt;
    if (this.hurtFlash > 0) this.hurtFlash -= dt;
    if (this.impactT > 0) { this.impactT -= dt; }
    if (this.hitstopT > 0) { this.hitstopT -= dt; this.fx.update(0); return; }
    // slow motion
    if (this.slowT > 0) { this.slowT -= dt; this.timeScale = damp(this.timeScale, this.slowScale, 20, dt); }
    else this.timeScale = damp(this.timeScale, 1, 8, dt);
    const sdt = dt * this.timeScale;
    this.run.time += dt;
    this.stateT += dt;
    this.updateState(dt);

    const p = this.player;
    this.dbg.length = 0;
    p.update(sdt);
    for (const e of this.enemies) e.update(sdt);
    this.enemies = this.enemies.filter((e) => !e.remove);
    this.updateProjectiles(sdt);
    this.updatePickups(sdt);
    this.room.update(sdt, this);
    this.collisions(sdt);
    this.fx.update(sdt);
    // style
    const s = this.style;
    if (s.comboT > 0) { s.comboT -= sdt; if (s.comboT <= 0) s.combo = 0; }
    s.meter = Math.max(0, s.meter - sdt * (3 + s.rank * 2.2) * p.st.styleDecay);
    let r = 0; for (let i = 0; i < RANK_AT.length; i++) if (s.meter >= RANK_AT[i]) r = i;
    if (r > s.rank) { s.pop = 1; sfx('sticker'); this.run.bestRank = Math.max(this.run.bestRank, r); }
    s.rank = r; s.pop = Math.max(0, s.pop - dt * 3);
    // camera
    let tx = p.x + p.facing * 60 + p.vx * 0.12, ty = -215 + Math.min(0, p.y) * 0.35;
    const alive = this.enemies.filter((e) => !e.dead);
    if (alive.length) { let mx = 0; for (const e of alive) mx += e.x; mx /= alive.length; tx = lerp(tx, mx, 0.18); }
    this.cam.tz = this.kind === 'boss' ? 0.84 : 0.94;
    this.cam.update(dt, dt, tx, ty);
    this.hpShown = damp(this.hpShown, p.hp, 20, dt);
    this.hpChip = this.hpChip > p.hp ? Math.max(p.hp, this.hpChip - dt * 40 * (this.hpChipDelay > 0 ? 0 : 1)) : p.hp;
    if (this.hpChipDelay > 0) this.hpChipDelay -= dt;
  }
  updateState(dt) {
    const alive = this.enemies.filter((e) => !e.dead).length;
    if (this.state === 'intro') {
      if (this.stateT > 0.5) { this.state = 'fight'; this.stateT = 0; this.nextWave(); }
    } else if (this.state === 'fight') {
      for (const q of this.spawnQueue) q.t -= dt;
      while (this.spawnQueue.length && this.spawnQueue[0].t <= 0) {
        const q = this.spawnQueue.shift();
        this.spawnEnemy(q.type, undefined, q);
      }
      if (alive === 0 && this.spawnQueue.length === 0 && this.stateT > 0.6) {
        if (!this.nextWave()) { this.state = 'clear'; this.stateT = 0; this.onClear(); }
        else this.stateT = 0;
      }
    } else if (this.state === 'clear') {
      if (this.stateT > 2.1 && this.pickups.length === 0 || this.stateT > 3.5) { this.state = 'done'; this.finish(); }
    } else if (this.state === 'dead') {
      this.deathT += dt;
      if (this.deathT > 2.2) { this.state = 'done'; this.app.endRun(this.run, false); }
    }
  }
  onClear() {
    sfx('clear');
    this.clearStamp = 1;
    this.run.rooms++;
    for (const f of this.run.hooks('roomClear')) f(this);
    for (const pk of this.pickups) pk.vac = true;
    if (this.kind === 'boss') this.run.bossKills++;
    if (this.tutorial) { save.tutorialDone = true; writeSave(); }
  }
  finish() {
    this.run.hp = Math.max(1, Math.round(this.player.hp));
    this.app.roomDone(this);
  }

  // ------------------------------------------------ hit resolution
  // hit circles follow the hands you can actually see
  hitPoints(c, hit) {
    const ks = c.team === 'enemy' ? c.keyScale : 1;
    if (hit.hand === 'area') return [[c.x + hit.area[0] * c.facing * ks, c.cy + hit.area[1] * ks, hit.r * ks]];
    const extra = c.team === 'player' ? Math.sqrt(c.st.reach) : 1;
    const hr = (h) => (h.r * 1.35 + (hit.type === 'heavy' ? 6 : 3)) * extra;
    if (hit.hand === 'both') return [[c.hands[0].x, c.hands[0].y, hr(c.hands[0])], [c.hands[1].x, c.hands[1].y, hr(c.hands[1])]];
    const h = c.hands[hit.hand]; return [[h.x, h.y, hr(h)]];
  }
  checkHit(c, hit, set, m) {
    const pts = this.hitPoints(c, hit);
    if (this.settings.hitboxes) for (const q of pts) this.dbg.push([...q, c.team]);
    if (c.team === 'player') {
      for (const e of this.enemies) {
        if (!e.targetable || set.has(e.id)) continue;
        const hb = e.hurtbox();
        for (const [x, y, r] of pts) if (circleRect(x, y, r, hb.x, hb.y, hb.w, hb.h)) { set.add(e.id); this.playerHitsEnemy(c, e, hit, m, x, y); break; }
      }
      for (const pr of this.room.props) {
        if (pr.dead || set.has('p' + pr.seed)) continue;
        for (const [x, y, r] of pts) if (circleRect(x, y, r, pr.x - pr.w / 2, pr.y - pr.h, pr.w, pr.h)) { set.add('p' + pr.seed); this.hitProp(pr, hit.dmg * 1.5, c.facing); break; }
      }
      // grab
      if (m.def.grab && !c.held) {
        const k = c.moveK();
        if (k >= m.def.grab[0] && k <= m.def.grab[1]) {
          const h = c.hands[0];
          for (const e of this.enemies) {
            if (!e.targetable || e.boss || e.T.mass > 2 || e.thrown) continue;
            const hb = e.hurtbox();
            if (circleRect(h.x, h.y, 24 * (c.st.throwPow > 1 ? 1.3 : 1), hb.x, hb.y, hb.w, hb.h)) { c.grabbed(e); break; }
          }
        }
      }
    } else {
      const p = this.player;
      if (set.has(p.id) || p.state === 'dead') return;
      const hb = p.hurtbox();
      for (const [x, y, r] of pts) if (circleRect(x, y, r, hb.x, hb.y, hb.w, hb.h)) { set.add(p.id); this.enemyHitsPlayer(c, hit, x, y); break; }
    }
  }
  playerHitsEnemy(p, e, hit, m, hx, hy) {
    const st = p.st;
    const dir = sign(e.x - p.x) || p.facing;
    let dmg = hit.dmg * st.dmg * (m.opts.dmgMul || 1);
    dmg *= 1 + Math.min(0.4, this.style.combo * st.comboDmg);
    if (p.hp < p.st.maxHp * 0.3) dmg *= 1 + st.lastStand;
    if (!e.onGround) dmg *= 1 + st.airDmg;
    if (hit.finisher) dmg *= 1 + st.finisherDmg;
    let crit = false;
    if (R.chance(st.crit)) { crit = true; dmg *= st.critMul; }
    if (this.paybackReady) { dmg *= 3; this.paybackReady = false; crit = true; }
    const heavy = hit.type === 'heavy' || m.level > 0;
    // guard: blocks light hits from the front
    if (e.T.guard && e.hitstun <= 0 && e.down <= 0 && e.facing === -dir && !heavy) {
      this.hitstop(0.04);
      sfx('block'); this.fx.ring(hx, hy, 8, 180, 0.15, 3); this.fx.add({ type: 'star', x: hx, y: hy, life: 0.2, size: 12, rot: R.range(0, 3) });
      e.vx = dir * 160; e.flash = 0.04; p.vx = -dir * 200;
      e.cool = Math.min(e.cool, 0.25);
      return;
    }
    dmg = Math.max(1, Math.round(dmg));
    const kbMul = st.kb * (m.opts.kbMul || 1);
    this.applyHitTo(e, { dmg, dir, kb: hit.kb, kbMul, stun: hit.stun, hs: hit.hs * (m.opts.hsMul || 1), launch: hit.launch, spike: hit.spike, wallBounce: hit.wallBounce, heavy, crit, hx, hy, shake: hit.shake, impact: hit.impact || m.opts.impact, src: p });
    // attacker feedback
    if (!p.onGround && m.def.air) { p.vy = Math.min(p.vy, -140); }
    if (p.onGround && heavy) p.vx -= dir * 80;
    m.hitCount++;
    // style
    const s = this.style;
    const name = m.name || 'x';
    const fresh = !s.recent.includes(name);
    s.meter = Math.min(110, s.meter + (fresh ? 1 : 0.4) * (3 + dmg * 0.4));
    s.recent.push(name); if (s.recent.length > 4) s.recent.shift();
    s.combo++; s.comboT = 1.8; this.run.maxCombo = Math.max(this.run.maxCombo, s.combo);
    for (const f of this.run.hooks('hit')) f(this, e, { dmg, crit });
    if (crit) for (const f of this.run.hooks('crit')) f(this, e);
  }
  // generic hit application to an enemy (also used by throws/projectiles)
  applyHitTo(e, h) {
    if (e.dead) return;
    const armored = e.superArmor || (e.poise && (e.poiseDmg += h.dmg) < e.poise);
    if (e.poise && !armored) e.poiseDmg = 0;
    e.hp -= h.dmg;
    e.flash = 0.07; e.hurtFace = 0.35; e.shake = h.hs + 0.02;
    e.lastHitBy = h.src;
    const kill = e.hp <= 0;
    const power = h.heavy ? 1.4 : 0.8;
    if (!armored || kill) {
      if (e.move) e.endMove();
      const mass = e.mass || 1;
      e.vx = h.dir * h.kb[0] * h.kbMul / Math.sqrt(mass);
      let vy = h.kb[1] * (h.kb[1] < 0 ? Math.min(1.2, h.kbMul) : h.kbMul) / Math.sqrt(mass);
      if (!e.onGround || h.launch || vy < -500) {
        e.airHit = true; e.juggle++;
        vy *= Math.max(0.45, 1 - e.juggle * 0.06);
      }
      if (e.onGround && vy > -260 && !h.launch && !h.spike) vy = Math.min(vy, -120);
      e.vy = vy;
      if (vy < 0) e.onGround = false;
      if (h.spike) { e.groundBounce = 1; e.airHit = true; }
      if (h.wallBounce) e.wallBounce = 1;
      e.hitstun = Math.max(e.hitstun, h.stun * (e.boss ? 0.5 : 1));
      if (e.boss) { e.hitstun = 0.9; e.vx *= 0.5; e.vy = Math.min(0, e.vy * 0.2); this.fx.ring(e.cx, e.cy, 30, 600, 0.35, 6, GOLD); sfx('parry'); }
      e.sqv += h.heavy ? -6 : -3.5;
      for (const hd of e.hands) { hd.vx += h.dir * R.range(300, 700); hd.vy += R.range(-500, 100); }
    } else {
      e.vx += h.dir * 60;
      e.sqv -= 1.5;
    }
    // juice
    const hsMul = this.settings.hitstop;
    const hs = (kill ? h.hs * 1.5 + 0.03 : h.hs);
    this.hitstop(hs);
    this.fx.hitSpark(h.hx, h.hy, h.dir, power + (h.crit ? 0.6 : 0));
    this.fx.inkBurst(h.hx, h.hy, h.dir, h.heavy ? 7 : 3, h.heavy ? 1.2 : 0.8);
    this.cam.shake((h.shake || (h.heavy ? 0.22 : 0.09)) + (kill ? 0.12 : 0));
    this.cam.kick(h.dir * (h.heavy ? 10 : 5), h.launch ? -6 : 2);
    if (h.heavy) this.cam.punchZoom(0.035);
    sfx(h.heavy || kill ? 'hitHeavy' : 'hit', 1 + R.range(-0.1, 0.1));
    if (h.impact || (kill && e.boss) || (h.heavy && h.crit)) this.impact(h.hx, h.hy, h.impact ? 0.07 : 0.05);
    if (this.settings.numbers) this.fx.pop(h.hx, h.hy - 20, String(h.dmg), { color: h.crit ? ACCENT : INK, size: h.crit ? 34 : h.heavy ? 30 : 24 });
    if (kill) e.die();
  }
  damageEnemy(e, dmg, o = {}) {
    if (e.dead) return;
    e.hp -= dmg; e.flash = 0.05;
    if (this.settings.numbers && !o.silent) this.fx.pop(e.cx, e.y - e.h, String(Math.round(dmg)), { color: o.erase ? ACCENT : INK, size: 22 });
    if (o.erase) { this.fx.pop(e.cx, e.y - e.h - 30, '✕', { color: ACCENT, size: 44 }); this.hitstop(0.08); this.cam.shake(0.25); }
    if (e.hp <= 0) e.die();
  }
  enemyHitsPlayer(c, hit, hx, hy) {
    const p = this.player;
    const dir = sign(p.x - c.x) || c.facing;
    if (p.parryT > 0) { this.parrySuccess(c, hx, hy); return; }
    if (p.inv > 0) {
      if (p.state === 'dash' && p.dodgeWindow > 0 && !this.dodgedRecently) this.perfectDodge(p);
      return;
    }
    const dmg = Math.round(hit.dmg * (c.dmgMul || 1) * this.run.mods.dmgIn);
    this.hurtPlayer(dmg, dir * hit.kb[0], hit.kb[1], hx, hy);
  }
  hurtPlayer(dmg, kbx, kby, hx, hy) {
    const p = this.player;
    if (p.inv > 0 || p.state === 'dead') return;
    if (this.paperShield) {
      this.paperShield = false; p.inv = 0.6; sfx('block'); this.fx.ring(p.cx, p.cy, 30, 400, 0.3, 5, GREEN); this.fx.debris(p.cx, p.cy, 8); this.hitstop(0.08);
      return;
    }
    p.hp -= dmg;
    this.hpChipDelay = 0.5;
    p.hurt(dmg, kbx, kby);
    this.hitstop(0.09);
    this.cam.shake(0.45); this.cam.kick(sign(kbx) * 12, 0);
    this.hurtFlash = 0.35;
    this.fx.hitSpark(hx ?? p.cx, hy ?? p.cy, sign(kbx), 1.2);
    this.fx.inkBurst(p.cx, p.cy, sign(kbx), 6);
    sfx('hurt');
    this.style.meter *= 0.4; this.style.combo = 0;
    if (this.settings.numbers) this.fx.pop(p.cx, p.y - p.h - 10, String(dmg), { color: ACCENT, size: 30 });
    for (const f of this.run.hooks('hurt')) f(this, p);
    if (p.hp <= 0) {
      if (p.st.revives > this.run.revivesUsed) {
        this.run.revivesUsed++; p.hp = Math.round(p.st.maxHp * 0.4); p.inv = 2; p.hurtInv = 2;
        this.slowmo(0.8, 0.25); this.impact(p.cx, p.cy, 0.1); this.fx.ring(p.cx, p.cy, 40, 900, 0.6, 8, GREEN); sfx('heal');
        for (const e of this.enemies) if (!e.dead && Math.abs(e.x - p.x) < 300) this.applyHitTo(e, { dmg: 5, dir: sign(e.x - p.x), kb: [700, -400], kbMul: 1, stun: 0.6, hs: 0.05, heavy: true, hx: e.cx, hy: e.cy, src: p });
      } else this.playerDie();
    }
  }
  playerDie() {
    const p = this.player;
    p.hp = 0; p.state = 'dead'; p.dead = true; p.endMove();
    this.state = 'dead'; this.deathT = 0;
    this.slowmo(1.4, 0.25); this.impact(p.cx, p.cy, 0.12);
    this.cam.focus = { x: p.x, y: p.y - 120 }; this.cam.focusT = 2; this.cam.punchZoom(0.25);
    sfx('die');
    this.fx.inkBurst(p.cx, p.cy, 1, 14, 1.4);
  }
  parrySuccess(c, hx, hy) {
    const p = this.player;
    p.parryT = 0; p.inv = Math.max(p.inv, 0.35);
    sfx('parry');
    this.hitstop(0.13);
    this.slowmo(0.45, 0.3);
    this.flashT = 0.08;
    this.fx.ring(hx, hy, 10, 600, 0.3, 6, GOLD); this.fx.ring(hx, hy, 10, 300, 0.2, 4);
    this.fx.speedLines(hx, hy, 16, 60);
    this.fx.sparkle(hx, hy);
    this.cam.shake(0.25); this.cam.punchZoom(0.06);
    const d = sign(c.x - p.x) || p.facing;
    if (!c.boss) { c.endMove(); c.hitstun = 1.2; c.vx = d * 380; c.vy = -150; c.onGround = false; c.airHit = false; c.flash = 0.1; c.hurtFace = 1; }
    else { c.poiseDmg += c.poise * 0.5; c.endMove(); c.hitstun = 0.7; }
    this.style.meter = Math.min(110, this.style.meter + 18);
    for (const f of this.run.hooks('parry')) f(this, c);
    if (p.tech.counter) { p.endMove(); p.facing = d; p.startAttack('counter'); }
  }
  perfectDodge(p) {
    this.dodgedRecently = true; setTimeout(() => (this.dodgedRecently = false), 400);
    this.slowmo(0.55, 0.3);
    sfx('slowmo');
    this.fx.ring(p.cx, p.cy, 20, 500, 0.4, 4, BLUE);
    this.style.meter = Math.min(110, this.style.meter + 12);
    p.dashCharges = Math.min(p.st.dashes, p.dashCharges + 1);
    for (const f of this.run.hooks('dodge')) f(this, p);
  }
  hitProp(pr, dmg, dir) {
    pr.hp -= dmg; pr.shake = 0.15;
    this.fx.debris(pr.x, pr.y - pr.h / 2, 3, dir); sfx('block');
    if (pr.hp <= 0) {
      pr.dead = true; this.fx.debris(pr.x, pr.y - pr.h / 2, 12, dir); this.fx.dust(pr.x, pr.y, 6, 0, 1.3); sfx('pop'); this.cam.shake(0.15);
      this.dropCoins(pr.x, pr.y - pr.h / 2, this.rng.int(3, 7));
      if (this.rng.chance(0.25)) this.pickups.push({ type: 'heart', x: pr.x, y: pr.y - pr.h, vx: dir * 100, vy: -400, t: 0, v: 12 });
    }
  }

  // ------------------------------------------------ physics interactions
  collisions(dt) {
    const p = this.player;
    // soft body separation (player vs enemies)
    if (p.state !== 'dash' && p.state !== 'dead') for (const e of this.enemies) {
      if (!e.targetable || e.T.fly || e.thrown) continue;
      const dx = p.x - e.x, min = (p.w + e.w) * 0.32;
      if (Math.abs(dx) < min && Math.abs(p.y - e.y) < 40) { const push = (min - Math.abs(dx)) * 8 * dt * (sign(dx) || 1); p.x += push * 0.6; e.x -= push * 0.4 / (e.mass || 1); }
    }
    // hazards
    const hz = this.room.hazardAt(p);
    if (hz && p.inv <= 0 && !hz.hitCD.has(p.id) && p.state !== 'dead') {
      hz.hitCD.set(p.id, 0.8);
      const mid = (hz.x1 + hz.x2) / 2, away = p.x < mid ? -1 : 1;
      const dist = away < 0 ? p.x - hz.x1 + p.w * 0.3 : hz.x2 - p.x + p.w * 0.3;
      this.hurtPlayer(hz.type === 'tacks' ? 8 : 10, away * Math.max(300, dist * 3.2), -520);
    }
    for (const e of this.enemies) {
      if (e.dead || !e.targetable) continue;
      const h = this.room.hazardAt(e);
      if (h && !h.hitCD.has(e.id)) { h.hitCD.set(e.id, 0.8); this.applyHitTo(e, { dmg: h.type === 'tacks' ? 12 : 10, dir: e.x < (h.x1 + h.x2) / 2 ? -1 : 1, kb: [100, -650], kbMul: 1, stun: 0.6, hs: 0.04, launch: true, hx: e.x, hy: e.y - 10, src: null }); }
      // thrown / launched enemies smash props
      if (Math.abs(e.vx) > 500) for (const pr of this.room.props) if (!pr.dead && Math.abs(pr.x - e.x) < pr.w / 2 + 20 && e.y > pr.y - pr.h - 10) this.hitProp(pr, 30, sign(e.vx));
      // fall-through safety
      if (e.y > this.room.floor + 10) e.y = this.room.floor;
    }
  }
  thrownTick(e) {
    for (const o of this.enemies) {
      if (o === e || !o.targetable || o.thrown) continue;
      const a = e.hurtbox(), b = o.hurtbox();
      if (a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y) {
        const dmg = Math.round(14 * this.player.st.throwDmg * this.player.st.dmg);
        const dir = sign(e.vx) || 1;
        this.applyHitTo(o, { dmg, dir, kb: [600, -420], kbMul: 1, stun: 0.8, hs: 0.1, heavy: true, launch: true, hx: (e.x + o.x) / 2, hy: o.cy, src: this.player, impact: false });
        this.damageEnemy(e, Math.round(dmg * 0.6));
        e.vx *= 0.4; e.thrown = 0;
        this.style.meter = Math.min(110, this.style.meter + 10); this.style.combo++; this.style.comboT = 1.8;
        break;
      }
    }
  }
  onWallSplat(c, dir, vx) {
    if (c.team !== 'enemy') return;
    const dmg = Math.round(6 + this.player.st.wallDmg + (c.thrown ? 10 * this.player.st.throwDmg : 0));
    this.fx.splat(dir > 0 ? this.room.x2 : this.room.x1, c.cy, 2.2, 1);
    this.fx.inkBurst(c.x + dir * c.w * 0.4, c.cy, -dir, 6);
    this.fx.ring(c.x + dir * c.w * 0.4, c.cy, 10, 300, 0.2, 5);
    this.cam.shake(0.3); this.cam.kick(dir * 10, 0);
    this.hitstop(0.08);
    sfx('splat'); sfx('hitHeavy');
    c.sqv += 6; c.flash = 0.06;
    c.hitstun = Math.max(c.hitstun, 0.7); c.airHit = true;
    this.style.meter = Math.min(110, this.style.meter + 8); this.style.combo++; this.style.comboT = 1.8;
    if (this.settings.numbers) this.fx.pop(c.cx, c.cy - 40, String(dmg), { size: 28 });
    c.hp -= dmg; if (c.hp <= 0) c.die();
  }
  onGroundBounce(c, impact) {
    this.fx.dust(c.x, c.y, 8, 0, 1.4); this.fx.ring(c.x, c.y, 10, 260, 0.2, 4);
    this.cam.shake(0.2); sfx('land');
    c.sqv += 5;
    if (c.team === 'enemy') { c.hp -= 4; c.flash = 0.04; if (c.hp <= 0) c.die(); }
  }
  slamShock(c, r, dmg) {
    this.cam.shake(0.45); this.fx.ring(c.x, c.y, 20, 700, 0.3, 6); this.fx.dust(c.x, c.y, 12, 0, 1.8); this.fx.shockLine(c.x, c.y, 1); this.fx.shockLine(c.x, c.y, -1);
    sfx('slam'); this.impact(c.x, c.y - 30, 0.05);
    for (const e of this.enemies) {
      if (!e.targetable) continue;
      if (Math.abs(e.x - c.x) < r + e.w / 2 && Math.abs(e.y - c.y) < 90) this.applyHitTo(e, { dmg: Math.round(dmg * c.st.dmg), dir: sign(e.x - c.x) || 1, kb: [260, -720], kbMul: c.st.kb, stun: 0.9, hs: 0.08, launch: true, heavy: true, hx: e.x, hy: e.y - 20, src: c });
    }
  }
  playerShock(x, y, r, dmg) {
    this.fx.ring(x, y, 10, r * 4, 0.25, 5, BLUE);
    for (const e of this.enemies) if (e.targetable && Math.hypot(e.x - x, e.cy - y) < r + e.w / 2) this.applyHitTo(e, { dmg: Math.round(dmg * this.player.st.dmg), dir: sign(e.x - x) || 1, kb: [380, -300], kbMul: 1, stun: 0.5, hs: 0.03, hx: e.cx, hy: e.cy, src: this.player });
  }
  chainZap(from, n, dmg) {
    const targets = this.enemies.filter((e) => e !== from && e.targetable && Math.hypot(e.x - from.x, e.y - from.y) < 380).slice(0, n);
    let src = from;
    for (const t of targets) {
      this.fx.add({ type: 'zap', x: src.cx, y: src.cy, tx: t.cx, ty: t.cy, life: 0.2, color: BLUE });
      this.damageEnemy(t, Math.round(dmg * this.player.st.dmg)); t.hitstun = Math.max(t.hitstun, 0.4);
      src = t;
    }
    if (targets.length) sfx('zap');
  }
  explode(x, y, r, dmg, src, friendly) {
    this.fx.ring(x, y, 20, r * 5, 0.35, 8); this.fx.ring(x, y, 10, r * 3, 0.25, 4, ACCENT);
    this.fx.inkBurst(x, y, 1, 10, 1.4); this.fx.inkBurst(x, y, -1, 10, 1.4);
    this.fx.add({ type: 'burst', x, y, size: r * 0.7, life: 0.2, rot: 0 });
    this.cam.shake(0.5); sfx('explode'); this.hitstop(0.07); this.impact(x, y, 0.05);
    for (const e of this.enemies) {
      if (e === src || !e.targetable) continue;
      if (Math.hypot(e.x - x, e.cy - y) < r + e.w / 2) this.applyHitTo(e, { dmg: Math.round(dmg * (friendly ? this.player.st.dmg : 1)), dir: sign(e.x - x) || 1, kb: [500, -500], kbMul: 1, stun: 0.7, hs: 0.02, heavy: true, launch: true, hx: e.cx, hy: e.cy, src: this.player });
    }
    const p = this.player;
    if (!friendly && Math.hypot(p.x - x, p.cy - y) < r + 30) this.hurtPlayer(dmg, sign(p.x - x) * 500, -450, p.cx, p.cy);
  }
  onPlayerDash(p) { p.phantomHit = new Set(); for (const f of this.run.hooks('dash')) f(this, p); }
  onDashTick(p) {
    if (!p.st.phantom) return;
    for (const e of this.enemies) {
      if (!e.targetable || p.phantomHit.has(e.id)) continue;
      if (Math.abs(e.x - p.x) < e.w * 0.5 + 20 && Math.abs(e.cy - p.cy) < e.h * 0.6) { p.phantomHit.add(e.id); this.applyHitTo(e, { dmg: Math.round(8 * p.st.dmg), dir: p.dashDir, kb: [150, -200], kbMul: 1, stun: 0.4, hs: 0.03, hx: e.cx, hy: e.cy, src: p }); }
    }
  }
  dropTacks(x, y) { if (!this.player.onGround) return; this.projectiles.push({ type: 'tack', x, y: y - 6, vx: 0, vy: 0, g: 0, r: 26, dmg: 6, team: 'player', life: 3, hit: new Set() }); }
  spawnWave(p, lvl) { this.projectiles.push({ type: 'wave', x: p.x + p.facing * 60, y: p.cy, vx: p.facing * 1100, vy: 0, g: 0, r: 34 + lvl * 8, dmg: Math.round((10 + lvl * 8) * p.st.dmg), team: 'player', life: 0.6, hit: new Set() }); }
  spawnShock(x, y, dir, dmg) { this.projectiles.push({ type: 'shock', x, y: y - 16, vx: dir * 560, vy: 0, g: 0, r: 22, dmg, team: 'enemy', life: 1.3, hit: new Set() }); }
  addProjectile(p) { p.hit = new Set(); this.projectiles.push(p); }

  updateProjectiles(dt) {
    const pl = this.player;
    for (const pr of this.projectiles) {
      pr.life -= dt;
      pr.vy += (pr.g || 0) * dt; pr.x += pr.vx * dt; pr.y += pr.vy * dt;
      if (pr.type === 'ink') {
        if (Math.random() < 0.3) this.fx.add({ type: 'drop', x: pr.x, y: pr.y, vx: -pr.vx * 0.1, vy: 0, g: 1200, life: 0.3, size: 3 });
        if (pr.y > this.room.floor - 4 || pr.x < this.room.x1 || pr.x > this.room.x2) { pr.life = 0; this.fx.splat(pr.x, Math.min(pr.y, 0), 1.4); this.fx.inkBurst(pr.x, Math.min(pr.y, -4), 1, 4, 0.6); sfx('splat'); }
      }
      if (pr.type === 'shock' && Math.random() < 0.6) this.fx.dust(pr.x, this.room.floor, 1, -sign(pr.vx), 0.6);
      if (pr.life <= 0) continue;
      if (pr.team === 'enemy') {
        if (pl.state === 'dead' || pr.hit.has(pl.id)) continue;
        const hb = pl.hurtbox();
        if (circleRect(pr.x, pr.y, pr.r, hb.x, hb.y, hb.w, hb.h)) {
          if (pl.parryT > 0) {
            this.parrySuccessProj(pr);
            continue;
          }
          if (pl.inv > 0) { if (pl.state === 'dash' && pl.dodgeWindow > 0 && !this.dodgedRecently) this.perfectDodge(pl); continue; }
          pr.hit.add(pl.id);
          this.hurtPlayer(Math.round(pr.dmg * this.run.mods.dmgIn), sign(pr.vx) * 300, -300, pr.x, pr.y);
          if (pr.type === 'ink') { pr.life = 0; this.fx.splat(pr.x, 0, 1); }
        }
      } else {
        for (const e of this.enemies) {
          if (!e.targetable || pr.hit.has(e.id)) continue;
          const hb = e.hurtbox();
          if (circleRect(pr.x, pr.y, pr.r, hb.x, hb.y, hb.w, hb.h)) {
            pr.hit.add(e.id);
            this.applyHitTo(e, { dmg: pr.dmg, dir: sign(pr.vx) || sign(e.x - pr.x) || 1, kb: pr.type === 'tack' ? [80, -500] : [450, -300], kbMul: 1, stun: 0.6, hs: 0.05, heavy: pr.type === 'wave', launch: pr.type === 'tack', hx: pr.x, hy: pr.y, src: pl });
            this.style.combo++; this.style.comboT = 1.8;
            if (pr.type === 'ink') { pr.life = 0; this.fx.splat(pr.x, 0, 1.2); break; }
          }
        }
      }
    }
    this.projectiles = this.projectiles.filter((p) => p.life > 0);
  }
  parrySuccessProj(pr) {
    const pl = this.player;
    pl.parryT = 0; pl.inv = Math.max(pl.inv, 0.3);
    sfx('parry'); this.hitstop(0.1); this.flashT = 0.06;
    this.fx.ring(pr.x, pr.y, 10, 400, 0.25, 5, GOLD); this.fx.sparkle(pr.x, pr.y);
    if (pr.reflect) { pr.team = 'player'; pr.vx = -pr.vx * 1.4; pr.vy = Math.min(pr.vy, 0) * 0.5 - 200; pr.g = 600; pr.dmg = Math.round(pr.dmg * 2 * pl.st.dmg); pr.hit = new Set(); pr.life = 2; }
    else pr.life = 0;
    this.style.meter = Math.min(110, this.style.meter + 12);
    for (const f of this.run.hooks('parry')) f(this, null);
  }

  // ------------------------------------------------ loot
  dropCoins(x, y, n) {
    n = Math.round(n);
    const pieces = Math.min(12, n);
    const per = n / pieces;
    let acc = 0;
    for (let i = 0; i < pieces; i++) {
      acc += per; const v = Math.floor(acc); acc -= v;
      if (v <= 0) continue;
      this.pickups.push({ type: 'coin', x, y, vx: R.range(-260, 260), vy: -R.range(350, 750), t: 0, v, rot: R.range(0, 6) });
    }
  }
  updatePickups(dt) {
    const p = this.player;
    const mag = 110 * p.st.magnet;
    for (const c of this.pickups) {
      c.t += dt;
      const dx = p.x - c.x, dy = p.cy - c.y, d = Math.hypot(dx, dy);
      if ((c.vac || d < mag) && c.t > 0.35 && p.state !== 'dead') {
        const sp = c.vac ? 1400 : 900;
        c.vx = damp(c.vx, dx / d * sp, 10, dt); c.vy = damp(c.vy, dy / d * sp, 10, dt);
        c.x += c.vx * dt; c.y += c.vy * dt;
      } else {
        c.vy += 1800 * dt; c.x += c.vx * dt; c.y += c.vy * dt; c.vx *= Math.pow(0.3, dt);
        const g = this.room.groundBelow(c.x, c.y - 10);
        if (c.y > g - 8) { c.y = g - 8; c.vy = -Math.abs(c.vy) * 0.45; if (Math.abs(c.vy) < 60) c.vy = 0; c.vx *= 0.7; }
        c.x = clamp(c.x, this.room.x1 + 10, this.room.x2 - 10);
      }
      if (d < 40 && c.t > 0.3) {
        c.dead = true;
        if (c.type === 'coin') { this.addCoins(c.v); }
        else if (c.type === 'heart') this.healPlayer(c.v);
      }
    }
    this.pickups = this.pickups.filter((c) => !c.dead);
  }
  addCoins(v) { this.run.coins += v; sfx('coin'); this.coinPop = 1; }
  healPlayer(n, silent) {
    const p = this.player;
    const before = p.hp;
    p.hp = Math.min(p.st.maxHp, p.hp + n);
    if (!silent) { sfx('heal'); this.fx.ring(p.cx, p.cy, 20, 200, 0.3, 4, GREEN); if (p.hp > before) this.fx.pop(p.cx, p.y - p.h - 10, '+' + Math.round(p.hp - before), { color: GREEN, size: 26 }); }
  }
  onEnemyDeath(e, silent) {
    this.run.kills++; save.stats.kills++;
    const rankBonus = 1 + this.style.rank * 0.15;
    const coins = e.coins * this.player.st.coinMul * rankBonus * this.run.mods.coins;
    this.dropCoins(e.x, e.cy, coins);
    if (this.rng.chance(e.elite ? 0.6 : e.boss ? 1 : 0.06)) this.pickups.push({ type: 'heart', x: e.x, y: e.cy, vx: R.range(-100, 100), vy: -500, t: 0, v: e.boss ? 30 : 12 });
    for (const f of this.run.hooks('kill')) f(this, e);
    const alive = this.enemies.filter((o) => !o.dead).length;
    const last = alive === 0 && this.spawnQueue.length === 0 && (this.kind === 'endless' || this.waveIdx >= this.waves.length - 1);
    const bossesLeft = this.bossRef.filter((b) => !b.dead).length;
    if (e.boss && bossesLeft === 1) { const other = this.bossRef.find((b) => !b.dead); if (other) { other.spd *= 1.3; other.phase = Math.max(other.phase, 2); sfx('bossRoar'); } }
    if (last || e.boss) {
      // finishing blow: dramatic slow-mo & zoom
      this.slowmo(e.boss ? 1.4 : 0.8, e.boss ? 0.12 : 0.22);
      this.impact(e.cx, e.cy, e.boss ? 0.14 : 0.08);
      this.cam.focus = { x: e.x, y: e.cy - 60 }; this.cam.focusT = e.boss ? 1.2 : 0.6; this.cam.punchZoom(e.boss ? 0.3 : 0.18);
      this.fx.speedLines(e.cx, e.cy, 22, 80);
      sfx('slowmo');
    }
    if (e.boss && bossesLeft === 0) { for (const o of this.enemies) if (!o.dead && o !== e) o.die(true); }
  }
  popEnemy(e) {
    e.remove = true;
    const s = e.w / 60;
    this.fx.inkBurst(e.cx, e.cy, 1, 8 * s, 1.1); this.fx.inkBurst(e.cx, e.cy, -1, 8 * s, 1.1);
    this.fx.ring(e.cx, e.cy, 10, 400 * s, 0.3, 5);
    this.fx.add({ type: 'burst', x: e.cx, y: e.cy, size: 40 * s, life: 0.16 });
    this.fx.splat(e.x, this.room.floor, 2.5 * s);
    this.cam.shake(0.15 * s);
    sfx('pop');
  }
  hitstop(t) {
    this.hitstopT = Math.max(this.hitstopT, t * this.settings.hitstop);
    if (input.lastDevice === 'touch' && navigator.vibrate && t >= 0.05) { const now = performance.now(); if (!this.lastBuzz || now - this.lastBuzz > 60) { this.lastBuzz = now; try { navigator.vibrate(Math.min(45, Math.round(t * 260))); } catch (e) { /* unsupported */ } } }
  }
  slowmo(dur, scale) { this.slowT = Math.max(this.slowT, dur); this.slowScale = Math.min(scale, this.slowT > 0 ? this.slowScale : 1); this.slowScale = scale; }
  impact(x, y, dur) { if (this.settings.shake <= 0.05) return; this.impactT = dur; this.impactX = x; this.impactY = y; }

  // ------------------------------------------------ pause
  openPause() {
    sfx('ui');
    const mk = (label, y, fn, color) => ({ label, x: 490, y, w: 300, h: 58, onClick: fn, color });
    this.pause = new Menu([
      mk('RESUME', 300, () => { this.pause = null; }),
      mk('SETTINGS', 375, () => { this.app.openSettings(this); }),
      mk(this.run.mode === 'endless' ? 'END RUN' : 'ABANDON', 450, () => { this.pause = null; this.app.endRun(this.run, false); }, ACCENT),
    ], { onBack: () => { this.pause = null; } });
  }
  updatePause(dt) {
    if (input.pressed('pause') && !input.pressed('back')) { this.pause = null; return; }
    this.pause.update(dt);
  }

  // ------------------------------------------------ rendering
  render(ctx, alpha) {
    if (this.hitstopT > 0 || this.pause) alpha = 1;
    paper(ctx, 1280, 720, { offY: this.cam.y * 0.3, offX: this.cam.x * 0.3, marginX: 90 });
    ctx.save();
    this.cam.apply(ctx, alpha);
    this.room.drawBack(ctx, this.cam);
    this.room.drawStage(ctx);
    this.fx.drawDecals(ctx);
    this.room.drawProps(ctx);
    // warnings for falling ink
    for (const pr of this.projectiles) if (pr.warn && pr.team === 'enemy') {
      const k = clamp(1 - (this.room.floor - pr.y) / 1200, 0, 1);
      ctx.strokeStyle = ACCENT; ctx.lineWidth = 3; ctx.globalAlpha = 0.4 + k * 0.6;
      ctx.beginPath(); ctx.ellipse(pr.x, this.room.floor - 2, 16 + k * 10, 5, 0, 0, TAU); ctx.stroke();
      ctx.globalAlpha = 1;
    }
    for (const e of this.enemies) if (!e.dead || e.deadT < 0.5) e.drawShadow(ctx, alpha);
    this.player.drawShadow(ctx, alpha);
    this.fx.drawGhosts(ctx);
    for (const e of this.enemies) if (e.boss) e.draw(ctx, alpha);
    for (const e of this.enemies) if (!e.boss && !e.grabbed) e.draw(ctx, alpha);
    this.player.draw(ctx, alpha);
    for (const e of this.enemies) if (e.grabbed) e.draw(ctx, alpha);
    this.drawPickups(ctx);
    this.drawProjectiles(ctx);
    this.fx.drawTrails(ctx);
    this.fx.drawParts(ctx);
    this.fx.drawPops(ctx);
    if (this.settings.hitboxes) this.drawDebug(ctx);
    ctx.restore();
    // impact frame: invert + focus lines
    if (this.impactT > 0) {
      ctx.save();
      const s = this.cam.toScreen(this.impactX, this.impactY);
      ctx.strokeStyle = INK; ctx.lineCap = 'round';
      for (let i = 0; i < 28; i++) {
        const a = (i / 28) * TAU + jit(i, 0.08) + this.impactT * 9;
        const r0 = 90 + Math.abs(jit(i + 30, 60));
        ctx.lineWidth = 3 + Math.abs(jit(i + 9, 5));
        ctx.beginPath(); ctx.moveTo(s.x + Math.cos(a) * r0, s.y + Math.sin(a) * r0); ctx.lineTo(s.x + Math.cos(a) * 1500, s.y + Math.sin(a) * 1500); ctx.stroke();
      }
      ctx.globalCompositeOperation = 'difference'; ctx.fillStyle = '#ffffff'; ctx.fillRect(0, 0, 1280, 720);
      ctx.restore();
    }
    if (this.flashT > 0) { ctx.fillStyle = `rgba(255,255,255,${this.flashT * 8})`; ctx.fillRect(0, 0, 1280, 720); }
    if (this.hurtFlash > 0) {
      const g = ctx.createRadialGradient(640, 360, 250, 640, 360, 760);
      g.addColorStop(0, 'rgba(255,74,61,0)'); g.addColorStop(1, `rgba(255,74,61,${this.hurtFlash * 0.9})`);
      ctx.fillStyle = g; ctx.fillRect(0, 0, 1280, 720);
    }
    if (this.player.hp < this.player.st.maxHp * 0.25 && this.state !== 'dead') {
      const a = 0.12 + Math.sin(this.run.time * 6) * 0.06;
      const g = ctx.createRadialGradient(640, 360, 320, 640, 360, 760);
      g.addColorStop(0, 'rgba(255,74,61,0)'); g.addColorStop(1, `rgba(255,74,61,${a})`);
      ctx.fillStyle = g; ctx.fillRect(0, 0, 1280, 720);
    }
    this.drawHUD(ctx);
    if (this.pause) {
      ctx.fillStyle = 'rgba(251,250,246,0.82)'; ctx.fillRect(0, 0, 1280, 720);
      text(ctx, 'PAUSED', 640, 200, 70, { font: FONT_T, wobble: 1.5 });
      this.pause.draw(ctx);
      this.drawStickerList(ctx, 640, 600, true);
    }
  }
  drawDebug(ctx) {
    ctx.save(); ctx.lineWidth = 2;
    const box = (c, col) => { const b = c.hurtbox(); ctx.strokeStyle = col; ctx.strokeRect(b.x, b.y, b.w, b.h); };
    box(this.player, BLUE);
    for (const e of this.enemies) if (e.targetable) box(e, GREEN);
    for (const [x, y, r, team] of this.dbg) { ctx.fillStyle = team === 'player' ? 'rgba(61,139,255,0.35)' : 'rgba(255,74,61,0.35)'; ctx.beginPath(); ctx.arc(x, y, r, 0, TAU); ctx.fill(); }
    ctx.strokeStyle = ACCENT;
    for (const h of this.room.hazards) ctx.strokeRect(h.x1, this.room.floor - 22, h.x2 - h.x1, 22);
    ctx.restore();
  }
  drawPickups(ctx) {
    for (const c of this.pickups) {
      if (c.type === 'coin') {
        const w = Math.abs(Math.cos(c.t * 8 + c.rot)) * 10 + 2;
        ctx.fillStyle = GOLD; ctx.strokeStyle = INK; ctx.lineWidth = 2.5;
        ctx.beginPath(); ctx.ellipse(c.x, c.y, w, 11, 0, 0, TAU); ctx.fill(); ctx.stroke();
      } else {
        ctx.save(); ctx.translate(c.x, c.y + Math.sin(c.t * 5) * 3); ctx.scale(1 + Math.sin(c.t * 8) * 0.06, 1);
        ctx.beginPath(); ctx.moveTo(0, 10); ctx.bezierCurveTo(-22, -6, -10, -22, 0, -10); ctx.bezierCurveTo(10, -22, 22, -6, 0, 10);
        ctx.fillStyle = ACCENT; ctx.fill(); ctx.strokeStyle = INK; ctx.lineWidth = 3; ctx.stroke(); ctx.restore();
      }
    }
  }
  drawProjectiles(ctx) {
    for (const p of this.projectiles) {
      ctx.save(); ctx.translate(p.x, p.y);
      if (p.type === 'ink') {
        const sp = Math.hypot(p.vx, p.vy); ctx.rotate(Math.atan2(p.vy, p.vx));
        const st = 1 + sp / 1500;
        ctx.fillStyle = p.team === 'player' ? GOLD : INK; ctx.strokeStyle = INK; ctx.lineWidth = 3;
        ctx.beginPath(); ctx.ellipse(-p.r * (st - 1) * 0.5, 0, p.r * st, p.r / Math.sqrt(st), 0, 0, TAU); ctx.fill(); ctx.stroke();
        ctx.fillStyle = PAPER; ctx.beginPath(); ctx.arc(p.r * 0.3, -p.r * 0.3, p.r * 0.25, 0, TAU); ctx.fill();
      } else if (p.type === 'shock') {
        const d = sign(p.vx);
        ctx.fillStyle = INK;
        ctx.beginPath(); ctx.moveTo(-d * 40, 16); ctx.quadraticCurveTo(-d * 10, -30 - Math.sin(p.life * 30) * 6, d * 20, 16); ctx.closePath(); ctx.fill();
        ctx.strokeStyle = ACCENT; ctx.lineWidth = 3; ctx.stroke();
      } else if (p.type === 'wave') {
        const d = sign(p.vx);
        ctx.strokeStyle = INK; ctx.lineWidth = 6; ctx.globalAlpha = Math.min(1, p.life * 3);
        for (let i = 0; i < 3; i++) { ctx.beginPath(); ctx.arc(-d * i * 18, 0, p.r - i * 6, -1.1, 1.1); if (d < 0) { ctx.beginPath(); ctx.arc(-d * i * 18, 0, p.r - i * 6, Math.PI - 1.1, Math.PI + 1.1); } ctx.stroke(); }
      } else if (p.type === 'tack') {
        ctx.globalAlpha = Math.min(1, p.life);
        for (let i = -1; i <= 1; i++) { ctx.fillStyle = PAPER; ctx.strokeStyle = INK; ctx.lineWidth = 2; ctx.beginPath(); ctx.moveTo(i * 16 - 6, 6); ctx.lineTo(i * 16, -10); ctx.lineTo(i * 16 + 6, 6); ctx.closePath(); ctx.fill(); ctx.stroke(); }
      }
      ctx.restore();
    }
  }
  drawStickerList(ctx, cx, y, center) {
    const ids = this.run.stickers;
    if (!ids.length) return;
    const size = 30, gap = 38;
    const x0 = center ? cx - ((ids.length - 1) * gap) / 2 : cx;
    ids.forEach((id, i) => drawSticker(ctx, STICKER_MAP[id], x0 + i * gap, y, size, { rot: jit(i * 3, 0.1) }));
  }
  drawHUD(ctx) {
    const p = this.player, st = p.st;
    // HP bar
    const bx = 28, by = 26, bw = 280, bh = 26;
    inkRect(ctx, bx, by, bw, bh, { fill: PAPER, lw: 3.5, seed: 1, shadow: 4, r: 8 });
    const f = clamp(this.hpChip / st.maxHp, 0, 1), g = clamp(this.hpShown / st.maxHp, 0, 1);
    if (f > 0.01) inkRect(ctx, bx + 4, by + 4, (bw - 8) * f, bh - 8, { fill: INK, lw: 0, seed: 2, r: 5 });
    if (g > 0.01) inkRect(ctx, bx + 4, by + 4, (bw - 8) * g, bh - 8, { fill: ACCENT, lw: 0, seed: 3, r: 5 });
    text(ctx, `${Math.max(0, Math.ceil(p.hp))}`, bx + bw + 14, by + bh / 2 + 1, 24, { align: 'left', font: FONT_T });
    if (this.paperShield) { ctx.save(); ctx.translate(bx + bw + 70, by + bh / 2); inkRect(ctx, -11, -13, 22, 26, { fill: GREEN, lw: 2.5, seed: 9, r: 4 }); ctx.restore(); }
    // dash pips
    for (let i = 0; i < st.dashes; i++) {
      const on = i < p.dashCharges;
      const cx = bx + 12 + i * 26, cy = by + bh + 22;
      ctx.beginPath(); ctx.moveTo(cx - 9, cy - 7); ctx.lineTo(cx + 3, cy - 7); ctx.lineTo(cx + 10, cy); ctx.lineTo(cx + 3, cy + 7); ctx.lineTo(cx - 9, cy + 7); ctx.lineTo(cx - 3, cy); ctx.closePath();
      ctx.fillStyle = on ? BLUE : PAPER; ctx.fill(); ctx.lineWidth = 2.5; ctx.strokeStyle = INK; ctx.stroke();
    }
    // coins
    const cy = by + bh + 22, cx = bx + 26 * st.dashes + 30;
    ctx.fillStyle = GOLD; ctx.strokeStyle = INK; ctx.lineWidth = 2.5; ctx.beginPath(); ctx.ellipse(cx, cy, 10, 10, 0, 0, TAU); ctx.fill(); ctx.stroke();
    this.coinPop = Math.max(0, (this.coinPop || 0) - 0.05);
    text(ctx, String(this.run.coins), cx + 18, cy + 1, 24 + (this.coinPop || 0) * 8, { align: 'left', font: FONT_T });
    // stickers
    this.drawStickerList(ctx, bx + 16, by + bh + 60, false);
    // style rank
    const s = this.style;
    const rx = 1180, ry = 86;
    if (s.meter > 2 || s.combo > 1) {
      const sc = 1 + s.pop * 0.6;
      ctx.save(); ctx.translate(rx, ry); ctx.scale(sc, sc); ctx.rotate(-0.08 + s.pop * 0.2);
      const col = [INK, INK, BLUE, GOLD, ACCENT][s.rank];
      text(ctx, RANKS[s.rank], 0, 0, 92, { font: FONT_T, color: col, outline: 10, outlineColor: INK, wobble: 1.5, seed: s.rank });
      text(ctx, RANKS[s.rank], 0, 0, 92, { font: FONT_T, color: s.rank >= 2 ? col : PAPER, wobble: 1.5, seed: s.rank });
      ctx.restore();
      // meter
      const next = RANK_AT[s.rank + 1] ?? 110, prev = RANK_AT[s.rank];
      const k = clamp((s.meter - prev) / (next - prev), 0, 1);
      inkRect(ctx, rx - 60, ry + 56, 120, 10, { fill: PAPER, lw: 2.5, seed: 5, r: 5 });
      if (k > 0.02) inkRect(ctx, rx - 58, ry + 58, 116 * k, 6, { fill: INK, lw: 0, seed: 6, r: 3 });
    }
    if (s.combo > 1) text(ctx, `×${s.combo}`, 1180, 175, 40 + Math.min(20, s.combo * 0.5), { font: FONT_T, outline: 6, wobble: 1, rot: -0.06 });
    // wave pips
    if (this.waves.length > 1) {
      const n = this.waves.length;
      for (let i = 0; i < n; i++) inkCircle(ctx, 640 + (i - (n - 1) / 2) * 30, 30, 8, { fill: i <= this.waveIdx ? INK : PAPER, lw: 2.5, seed: i });
    }
    if (this.kind === 'endless') text(ctx, `WAVE ${this.run.wave}`, 640, 64, 30, { font: FONT_T, wobble: 1 });
    // boss bar
    const bosses = this.bossRef;
    if (bosses.length) {
      let hp = 0, mx = 0; for (const b of bosses) { hp += Math.max(0, b.hp); mx += b.maxHp; }
      const w = 700, x = 640 - w / 2, y = 660;
      text(ctx, bosses[0].name, 640, y - 24, 30, { font: FONT_T, wobble: 1, outline: 6 });
      inkRect(ctx, x, y, w, 22, { fill: PAPER, lw: 3.5, seed: 11, shadow: 4, r: 8 });
      if (hp > 0) inkRect(ctx, x + 4, y + 4, (w - 8) * hp / mx, 14, { fill: INK, lw: 0, seed: 12, r: 5 });
      ctx.strokeStyle = PAPER; ctx.lineWidth = 2; ctx.beginPath(); ctx.moveTo(640, y + 4); ctx.lineTo(640, y + 18); ctx.stroke();
    }
    // stage clear stamp
    if (this.state === 'clear' || this.state === 'done') {
      const k = clamp(this.stateT / 0.25, 0, 1);
      const sc = lerp(2.6, 1, Ease.outBack(k));
      ctx.save(); ctx.translate(640, 300); ctx.scale(sc, sc); ctx.rotate(-0.1); ctx.globalAlpha = k;
      inkRect(ctx, -190, -60, 380, 120, { fill: PAPER, lw: 6, seed: 20, r: 14, color: ACCENT });
      text(ctx, 'CLEAR!', 0, 4, 84, { font: FONT_T, color: ACCENT, wobble: 1.4 });
      ctx.restore();
    }
    if (this.state === 'dead' && this.deathT > 0.6) {
      const k = clamp((this.deathT - 0.6) / 0.3, 0, 1);
      ctx.fillStyle = `rgba(28,28,30,${k * 0.5})`; ctx.fillRect(0, 0, 1280, 720);
      ctx.save(); ctx.translate(640, 330); ctx.scale(lerp(2, 1, Ease.outBack(k)), lerp(2, 1, Ease.outBack(k))); ctx.rotate(0.06);
      text(ctx, 'SCRIBBLED OUT', 0, 0, 80, { font: FONT_T, color: PAPER, wobble: 2, alpha: k });
      ctx.restore();
    }
    // tutorial key hints
    if (this.tutorial && this.state !== 'clear' && !input.touchEnabled) {
      const items = [['A D', ''], ['SPACE', ''], ['J', ''], ['K', ''], ['L', ''], ['I', ''], ['U', '']];
      const labels = ['move', 'jump', 'punch', 'heavy', 'dash', 'parry', 'grab'];
      let x = 640 - 330;
      ctx.save(); ctx.globalAlpha = 0.85;
      items.forEach(([k], i) => { const w = keycap(ctx, k, x, 92); text(ctx, labels[i], x, 122, 18, { color: '#6d6c66' }); x += Math.max(w, 60) + 34; });
      ctx.restore();
    }
  }
  drawTouch(ctx) {
    const on = (this.settings.touch === 'on') || (this.settings.touch === 'auto' && input.touchEnabled);
    if (!on) { input.touchButtons = []; return; }
    // anchor to the real screen edges (uses the letterbox area on wide phones)
    const v = input.view, L = -v.ox / v.scale, Rr = (window.innerWidth - v.ox) / v.scale, Bt = (window.innerHeight - v.oy) / v.scale;
    const A = (x, y) => ({ x: Rr - (1280 - x), y: Bt - (720 - y) });
    const B = [
      { action: 'light', x: 1140, y: 598, r: 70, icon: 'fist' },
      { action: 'jump', x: 992, y: 642, r: 54, icon: 'jump' },
      { action: 'dash', x: 1210, y: 452, r: 50, icon: 'dash' },
      { action: 'heavy', x: 1036, y: 500, r: 50, icon: 'heavy' },
      { action: 'parry', x: 1106, y: 398, r: 42, icon: 'parry' },
      { action: 'grab', x: 958, y: 392, r: 40, icon: 'grab' },
      { action: 'pause', x: 1236, y: 44, r: 30, icon: 'pause' },
    ];
    for (const b of B) { const q = b.action === 'pause' ? { x: Rr - 44, y: 44 - v.oy / v.scale } : A(b.x, b.y); b.x = q.x; b.y = q.y; }
    const hintX = L + 190, hintY = Bt - 160;
    input.touchButtons = B;
    ctx.save();
    // floating stick
    const st = input.stick;
    if (st) {
      ctx.globalAlpha = 0.55; inkCircle(ctx, st.ox, st.oy, 80, { fill: PAPER, lw: 3, seed: 1 });
      const dx = st.x - st.ox, dy = st.y - st.oy, d = Math.hypot(dx, dy) || 1, k = Math.min(1, 80 / d);
      ctx.globalAlpha = 0.85; inkCircle(ctx, st.ox + dx * k, st.oy + dy * k, 34, { fill: INK, lw: 3, seed: 2 });
    } else {
      ctx.globalAlpha = 0.22; inkCircle(ctx, hintX, hintY, 80, { fill: PAPER, lw: 3, seed: 1, dash: [10, 10] }); inkCircle(ctx, hintX, hintY, 30, { fill: PAPER, lw: 3, seed: 2 });
    }
    for (const b of B) {
      const dn = input.down(b.action);
      const sc = dn ? 0.9 : 1;
      ctx.globalAlpha = dn ? 0.9 : 0.6;
      ctx.save(); ctx.translate(b.x, b.y); ctx.scale(sc, sc);
      inkCircle(ctx, 0, 0, b.r, { fill: dn ? INK : PAPER, lw: 3.5, seed: b.x, shadow: dn ? 0 : 4 });
      const col = dn ? PAPER : INK, r = b.r;
      ctx.strokeStyle = col; ctx.fillStyle = col; ctx.lineWidth = 5; ctx.lineCap = 'round'; ctx.lineJoin = 'round';
      if (b.icon === 'fist') drawHand(ctx, 0, 0, r * 0.38, { facing: 1, lw: 3.5, ang: -0.25, fill: dn ? INK : PAPER, ink: col });
      else if (b.icon === 'heavy') { star(ctx, 0, 0, r * 0.62, r * 0.36, 8, 0.2); ctx.lineWidth = 3; ctx.stroke(); drawHand(ctx, 0, 0, r * 0.3, { facing: 1, lw: 3, ang: -0.25, fill: dn ? INK : PAPER, ink: col }); }
      else if (b.icon === 'grab') drawHand(ctx, 0, 0, r * 0.34, { facing: 1, lw: 3, pose: 'open', ang: -0.3, fill: dn ? INK : PAPER, ink: col });
      else if (b.icon === 'jump') { ctx.beginPath(); ctx.moveTo(-r * 0.38, r * 0.05); ctx.lineTo(0, -r * 0.35); ctx.lineTo(r * 0.38, r * 0.05); ctx.moveTo(0, -r * 0.3); ctx.lineTo(0, r * 0.38); ctx.stroke(); }
      else if (b.icon === 'dash') { ctx.beginPath(); for (const o of [-0.22, 0.18]) { ctx.moveTo(r * (o - 0.15), -r * 0.32); ctx.lineTo(r * (o + 0.15), 0); ctx.lineTo(r * (o - 0.15), r * 0.32); } ctx.stroke(); }
      else if (b.icon === 'parry') { ctx.lineWidth = 4; ctx.beginPath(); ctx.moveTo(0, -r * 0.45); ctx.quadraticCurveTo(r * 0.45, -r * 0.45, r * 0.42, -r * 0.05); ctx.quadraticCurveTo(r * 0.35, r * 0.32, 0, r * 0.48); ctx.quadraticCurveTo(-r * 0.35, r * 0.32, -r * 0.42, -r * 0.05); ctx.quadraticCurveTo(-r * 0.45, -r * 0.45, 0, -r * 0.45); ctx.stroke(); }
      else if (b.icon === 'pause') { ctx.lineWidth = 5; ctx.beginPath(); ctx.moveTo(-6, -9); ctx.lineTo(-6, 9); ctx.moveTo(6, -9); ctx.lineTo(6, 9); ctx.stroke(); }
      ctx.restore();
    }
    // dash charges shown on the dash button
    const db = B[2], p = this.player;
    for (let i = 0; i < p.st.dashes; i++) { ctx.globalAlpha = 0.8; inkCircle(ctx, db.x - 12 * (p.st.dashes - 1) + i * 24, db.y + db.r + 14, 6, { fill: i < p.dashCharges ? BLUE : PAPER, lw: 2, seed: i }); }
    ctx.restore();
  }
}
