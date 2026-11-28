// ---------- the player blob ----------
import { Character, usedHands } from './character.js';
import { input } from './input.js';
import { sfx } from './audio.js';
import { MOVES, WEAPONS } from './weapons.js';
import { clamp, approach, R, sign } from './util.js';
import { GOLD, ACCENT, INK } from './draw.js';

export class Player extends Character {
  constructor(game, x, y, st, weaponId, tech) {
    super(game, { x, y, w: 76, h: 74, hp: st.maxHp, team: 'player', handR: WEAPONS[weaponId].handR, shape: 'blob', keyScale: 1, lw: 3.5 });
    this.st = st;
    this.weapon = WEAPONS[weaponId];
    this.tech = tech || {};
    this.hp = st.hp ?? st.maxHp;
    this.state = 'free';
    this.buf = { light: 0, heavy: 0, jump: 0, dash: 0, parry: 0, grab: 0 };
    this.coyote = 0; this.jumpsLeft = st.airJumps;
    this.dashCharges = st.dashes; this.dashCD = 0; this.dashT = 0; this.dashDir = 1; this.airDashed = false; this.sinceDash = 9;
    this.chain = null; this.chainT = 0; this.airIdx = 0;
    this.chargeT = 0; this.chargeLvl = 0;
    this.parryT = 0; this.held = null; this.holdT = 0;
    this.hurtT = 0; this.counterReady = 0;
    this.lightHeld = 0;
    this.eyeX = 0.08;
    this.stepDust = 0;
    this.hitCounter = 0;
    this.lungeMul = 1;
    this.autoHide = true;
    for (const h of this.hands) { h.vis = 0; h.want = false; }
  }
  currentHands() {
    if (this.state === 'dead' || this.state === 'hurt' || this.state === 'dash') return [];
    if (this.state === 'charge' || this.held) return [0, 1];
    if (this.move) return usedHands(this.move.def);
    return this.weapon.idleHands || [];
  }
  mv(name) { return MOVES[this.weapon.moves[name] || name]; }
  startAttack(name, opts = {}) {
    const def = MOVES[name];
    // touch aim-assist: with no direction held, turn toward the nearest enemy
    if (input.lastDevice === 'touch' && !input.axisX() && this.game.enemies) {
      let best = null, bd = 340;
      for (const e of this.game.enemies) { if (!e.targetable) continue; const d = Math.abs(e.x - this.x); if (d < bd && Math.abs(e.y - this.y) < 200) { bd = d; best = e; } }
      if (best) this.facing = best.x < this.x ? -1 : 1;
    }
    opts.speed = (opts.speed || 1) * this.st.atkSpeed;
    opts.reach = this.st.reach;
    const m = this.startMove(def, opts);
    m.name = name;
    if (def.next) { this.chain = def.next; this.chainT = 0; }
    return m;
  }
  update(dt) {
    const g = this.game;
    // buffers
    for (const a in this.buf) { if (input.pressed(a)) this.buf[a] = 0.16; else this.buf[a] = Math.max(0, this.buf[a] - dt); }
    this.lightHeld = input.down('light') ? this.lightHeld + dt : 0;
    if (this.inv > 0) this.inv -= dt;
    if (this.hurtInv > 0) this.hurtInv -= dt;
    if (this.parryT > 0) this.parryT -= dt;
    if (this.counterReady > 0) this.counterReady -= dt;
    this.sinceDash += dt;
    if (this.chainT > 0) { this.chainT -= dt; if (this.chainT <= 0) this.chain = null; }
    // dash recharge
    if (this.dashCharges < this.st.dashes) { this.dashCD -= dt; if (this.dashCD <= 0) { this.dashCharges++; this.dashCD = 0.6; } }
    if (this.onGround) { this.coyote = 0.1; this.jumpsLeft = this.st.airJumps; this.airDashed = false; this.airIdx = 0; } else this.coyote -= dt;

    const ax = input.axisX();
    this.gravScale = 1;
    switch (this.state) {
      case 'dead': this.vx = approach(this.vx, 0, 1500 * dt); break;
      case 'hurt':
        this.hurtT -= dt;
        this.vx = approach(this.vx, 0, (this.onGround ? 2200 : 600) * dt);
        if (this.hurtT <= 0) this.state = 'free';
        break;
      case 'dash': this.updateDash(dt, ax); break;
      case 'charge': this.updateCharge(dt, ax); break;
      default: this.updateFree(dt, ax);
    }
    if (this.held) this.updateHold(dt);
    if (this.move) this.updateMove(dt);
    if (this.move && this.move.def.air && !this.onGround && this.state === 'free') {
      this.gravScale = this.vy < 0 ? 0.6 : 0.25 * this.st.hover;
      this.vx = approach(this.vx, 0, 900 * dt);
    }
    this.physics(dt);
    if (this.move && this.move.def.air && this.onGround && !this.move.def.hold) this.endMove();
    const used = this.currentHands();
    this.hands.forEach((h, i) => { h.want = used.includes(i); h.pose = this.held ? 'open' : 'fist'; if (this.state === 'hurt' || this.state === 'dash') h.linger = 0; });
    this.animate(dt);
    this.eyes.type = this.state === 'charge' || (this.move && this.moveK() < 0.5 && this.move.def.hits) ? 'focus' : 'dot';
    if (this.state === 'charge' && this.chargeLvl >= 2) this.eyes.type = 'big';
  }

  canAct() { return this.state === 'free' && (!this.move || this.moveK() >= (this.move.def.cancel ?? 1)); }

  updateFree(dt, ax) {
    const st = this.st;
    const m = this.move;
    const inCancel = !m || this.moveK() >= (m.def.cancel ?? 2);
    // movement
    if (!m || inCancel) {
      const speed = 390 * st.speed * (this.held ? 0.75 : 1);
      const acc = this.onGround ? 4600 : 2900;
      if (ax) { this.vx = approach(this.vx, ax * speed, acc * dt); if (!m || inCancel) this.facing = ax; }
      else this.vx = approach(this.vx, 0, (this.onGround ? 3800 : 1200) * dt);
      if (this.onGround && Math.abs(this.vx) > 200) { this.stepDust -= dt; if (this.stepDust <= 0) { this.stepDust = 0.22; this.game.fx.dust(this.x - this.facing * 20, this.y, 1, -this.facing, 0.5); } }
    } else if (this.onGround) {
      this.vx = approach(this.vx, 0, 2400 * dt);
    }
    if (!this.onGround && input.down('down') && this.vy > -100 && !m) this.vy += 2600 * dt; // fast fall
    // variable jump
    if (input.released('jump') && this.vy < -300 && !m) this.vy *= 0.5;
    if (!inCancel) return;
    // --- actions (priority order) ---
    if (this.buf.dash && (this.dashCharges > 0) && (this.onGround || !this.airDashed)) { this.startDash(ax); return; }
    if (this.buf.jump) {
      if (this.onGround && input.down('down') && this.game.room.onPlatform(this)) { this.dropThrough = 0.25; this.onGround = false; this.buf.jump = 0; return; }
      if (this.onGround || this.coyote > 0) { this.jump(940); return; }
      if (this.jumpsLeft > 0 && (!m || inCancel)) { this.jumpsLeft--; this.jump(860, true); return; }
    }
    if (this.held) {
      if (this.buf.light || this.buf.heavy || this.buf.grab) { this.throwHeld(); this.buf.light = this.buf.heavy = this.buf.grab = 0; }
      return;
    }
    if (this.buf.parry) { this.buf.parry = 0; this.endMove(); this.startAttack('parry'); this.parryT = 0.17 * this.st.parryWin; this.game.fx.ring(this.cx + this.facing * 30, this.cy, 20, 120, 0.15, 3); sfx('whoosh', 1.6); return; }
    if (this.buf.grab) { this.buf.grab = 0; this.endMove(); this.startAttack('grab'); return; }
    if (this.buf.heavy) {
      this.buf.heavy = 0; this.endMove();
      if (this.onGround) { this.state = 'charge'; this.chargeT = 0; this.chargeLvl = 0; this.vx *= 0.3; }
      else this.startAttack(this.weapon.moves.airHeavy);
      return;
    }
    // flurry: keep holding light through the 3rd hit
    if (m && m.name === 'hook' && this.tech.flurry && input.down('light') && this.lightHeld > 0.18) { this.endMove(); this.startAttack('flurry'); this.chain = null; return; }
    if (this.buf.light) {
      this.buf.light = 0;
      const prev = m ? m.def : null; const prevName = m ? m.name : null;
      this.endMove();
      if (!this.onGround) {
        if (input.down('down') && this.tech.dive) { this.startAttack('dive'); return; }
        let name;
        if (prev && prev.air && prevName === 'hammer' && this.tech.air4) name = 'spin';
        else if (prev && prev.air && prev.next) name = prev.next;
        else name = this.weapon.moves.air[Math.min(this.airIdx, 2)];
        this.airIdx++;
        this.startAttack(name);
        if (this.vy > 0) this.vy *= 0.2;
        return;
      }
      if (input.down('up')) { this.startAttack(this.weapon.moves.launcher); this.chain = null; return; }
      if (this.sinceDash < 0.2 && this.tech.rocket) { this.startAttack('rocket'); this.chain = null; return; }
      const name = (prev && prev.next && !prev.air) ? prev.next : (this.chain && this.chainT > 0 ? this.chain : this.weapon.moves.light[0]);
      this.startAttack(name);
      this.chainT = 0.5;
    }
  }
  jump(v, air) {
    this.endMove();
    this.vy = -v * this.st.jump; this.onGround = false; this.coyote = 0; this.buf.jump = 0;
    this.sqv = -2.4;
    sfx('jump');
    if (air) { this.game.fx.ring(this.x, this.y, 10, 200, 0.2, 3); this.game.fx.dust(this.x, this.y, 3, 0, 0.7); }
    else this.game.fx.dust(this.x, this.y, 4, 0, 0.8);
  }
  startDash(ax) {
    this.buf.dash = 0;
    this.endMove();
    if (this.state === 'charge') this.state = 'free';
    this.dashCharges--; if (this.dashCD <= 0) this.dashCD = 0.6;
    this.state = 'dash'; this.dashT = 0.17;
    this.dashDir = ax || this.facing; this.facing = this.dashDir;
    if (!this.onGround) this.airDashed = true;
    this.inv = Math.max(this.inv, 0.2); this.dodgeWindow = 0.2;
    this.vx = this.dashDir * 1000 * this.st.speed; this.vy = 0;
    this.sq = -0.08; this.sqv = -1;
    sfx('dash');
    this.game.fx.dust(this.x, this.y, 5, -this.dashDir, 1.1);
    this.game.fx.ring(this.x - this.dashDir * 20, this.cy, 12, 220, 0.18, 3);
    this.game.onPlayerDash(this);
  }
  updateDash(dt, ax) {
    this.dashT -= dt;
    this.gravScale = 0; this.vy = 0;
    this.vx = this.dashDir * 1000 * this.st.speed;
    this.moveLean = 0.25; this.moveSq = 0.04;
    if (this.dodgeWindow > 0) this.dodgeWindow -= dt;
    this.ghostT -= dt;
    if (this.ghostT <= 0) { this.ghostT = 0.022; const s = this.silhouette(); this.game.fx.ghost((ctx, k) => Character.drawSilhouette(ctx, s, k), 0.2); }
    this.game.onDashTick(this);
    if (this.dashT <= 0) {
      this.state = 'free'; this.vx *= 0.42; this.sinceDash = 0; this.moveLean = 0; this.moveSq = 0;
      this.sqv = 1.5;
    }
  }
  updateCharge(dt, ax) {
    if (ax) this.facing = ax;
    this.vx = approach(this.vx, 0, 3000 * dt);
    const prevLvl = this.chargeLvl;
    this.chargeT += dt * this.st.chargeSpeed;
    if (this.chargeT > 0.3) this.chargeLvl = 1;
    if (this.chargeT > 0.85 && this.tech.charge2) this.chargeLvl = 2;
    if (this.chargeLvl > prevLvl) {
      sfx('charge', this.chargeLvl); this.flash = 0.05;
      this.game.fx.ring(this.cx, this.cy, 20, 400, 0.25, 4, this.chargeLvl === 2 ? ACCENT : INK);
      this.game.cam.shake(0.12);
    }
    // charge pose: hands pulled back, vibrating
    const v = Math.min(1, this.chargeT / 0.85);
    const F = this.hands[0], B = this.hands[1];
    F.anim = B.anim = true;
    const shake = (this.chargeLvl + 1) * 1.2;
    F.lx = -20 - v * 8 + R.range(-shake, shake); F.ly = -6 + R.range(-shake, shake);
    B.lx = -36 - v * 8 + R.range(-shake, shake); B.ly = -2 + R.range(-shake, shake);
    F.glow = this.chargeLvl === 2 ? ACCENT : this.chargeLvl === 1 ? GOLD : null; B.glow = F.glow;
    this.moveSq = 0.1 + v * 0.12; this.moveLean = -0.2 - v * 0.06;
    this.shake = this.chargeLvl >= 1 ? 0.02 : 0;
    if (this.chargeT > 0.15 && Math.random() < 0.3 + this.chargeLvl * 0.3) this.game.fx.add({ type: 'streak', x: this.cx + R.range(-60, 60), y: this.y - R.range(0, 10), vx: 0, vy: -R.range(200, 500), life: 0.2, size: 2.5 });
    if (this.buf.dash && this.dashCharges > 0) { this.state = 'free'; F.anim = B.anim = false; F.glow = B.glow = null; this.startDash(ax); return; }
    if (!input.down('heavy') || this.chargeT > 1.8) {
      this.state = 'free';
      const lvl = this.chargeLvl;
      const mul = [1, 1.7, 2.8][lvl];
      const m = this.startAttack(this.weapon.moves.heavy, { level: lvl, dmgMul: mul, kbMul: [1, 1.25, 1.6][lvl], hsMul: [1, 1.2, 1.6][lvl], impact: lvl >= 2 || (lvl >= 1 && this.st.overcharge) });
      F.glow = B.glow = lvl ? (lvl === 2 ? ACCENT : GOLD) : null;
      m.def = Object.assign({}, m.def, { onEnd: (c) => { c.hands[0].glow = c.hands[1].glow = null; } });
      if (lvl >= 1 && this.st.overcharge) this.game.spawnWave(this, lvl);
    }
  }
  grabbed(enemy) {
    this.held = enemy; this.holdT = 0; enemy.grabbed = true; enemy.endMove(); enemy.hitstun = 9;
    this.endMove();
    sfx('grab'); this.game.hitstop(0.06);
    this.game.fx.ring(enemy.cx, enemy.cy, 10, 200, 0.2, 3);
  }
  updateHold(dt) {
    const e = this.held;
    if (!e || e.dead || e.remove) { this.held = null; return; }
    this.holdT += dt;
    const F = this.hands[0], B = this.hands[1];
    if (!this.move) {
      F.anim = B.anim = true;
      F.lx = 18 + Math.sin(this.anim * 9) * 2; F.ly = -70; B.lx = -18; B.ly = -70;
    }
    e.x = this.x + this.facing * 4; e.y = this.y - this.h - 6 + Math.sin(this.anim * 9) * 2; e.vx = e.vy = 0; e.facing = -this.facing;
    e.px = e.x; e.py = e.y; e.onGround = false; e.hitstun = 1;
    if (this.holdT > 2.2) this.throwHeld();
  }
  throwHeld() {
    const e = this.held; if (!e) return;
    this.startAttack('throw');
    this.move.def = Object.assign({}, this.move.def, { events: [[0.36, (c) => {
      if (!c.held) return;
      const en = c.held; c.held = null; en.grabbed = false;
      en.vx = c.facing * 1250 * this.st.throwPow; en.vy = -220; en.thrown = 1; en.hitstun = 1.0; en.wallBounce = 1;
      en.x = c.x + c.facing * 50; en.y = c.y - 30;
      sfx('throw'); this.game.cam.kick(c.facing * 8, 0);
    }]] });
  }
  hurt(dmg, kbx, kby, src) {
    this.endMove();
    if (this.held) { const e = this.held; this.held = null; e.grabbed = false; e.hitstun = 0.3; }
    this.hands[0].glow = this.hands[1].glow = null;
    this.state = 'hurt'; this.hurtT = 0.34; this.inv = 1.0; this.hurtInv = 1.0;
    this.vx = kbx; this.vy = kby; this.onGround = kby >= 0 && this.onGround;
    this.flash = 0.08; this.hurtFace = 0.5;
    this.sqv = 3;
    for (const h of this.hands) { h.vx += R.range(-500, 500); h.vy -= R.range(200, 500); }
  }
  draw(ctx, alpha) {
    const blink = this.hurtInv > 0 && this.state !== 'dead' && Math.floor(this.hurtInv * 18) % 2 === 0;
    if (blink) ctx.globalAlpha = 0.4;
    super.draw(ctx, alpha);
    ctx.globalAlpha = 1;
  }
}
