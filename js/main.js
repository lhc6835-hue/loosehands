// ---------- boot, main loop, scene flow ----------
import { input } from './input.js';
import { initAudio, setVolumes, sfx } from './audio.js';
import { loadSave, save, writeSave } from './save.js';
import { updateBoil, Boil, INK, PAPER, smoothClosed, jit } from './draw.js';
import { TAU, clamp, Ease } from './util.js';
import { Run } from './run.js';
import { GameScene } from './game.js';
import { TitleScene, MapScene, RewardScene, ShopScene, RestScene, ResultScene, SettingsScene } from './scenes.js';

const canvas = document.getElementById('c');
const ctx = canvas.getContext('2d');
const W = 1280, H = 720, STEP = 1 / 120;

class App {
  constructor() {
    this.ctx = ctx; this.scene = null; this.trans = null; this.time = 0;
  }
  go(factory, o = {}) {
    if (this.trans) return;
    this.trans = { k: 0, dir: 1, factory, seed: Math.random() * 100, cx: 640, cy: 360 };
  }
  setScene(s) { this.scene = s; if (s.enter) s.enter(); }
  // ---- run flow ----
  startRun(mode) {
    const run = new Run(mode);
    if (mode === 'endless') this.go(() => new GameScene(this, run, { kind: 'endless', startWave: 0 }));
    else this.go(() => new MapScene(this, run));
  }
  enterNode(run, node) {
    run.node = node; run.visited.push(node.id);
    const t = node.type;
    if (t === 'fight' || t === 'elite' || t === 'boss') this.go(() => new GameScene(this, run, { kind: t }));
    else if (t === 'shop') this.go(() => new ShopScene(this, run));
    else if (t === 'rest') this.go(() => new RestScene(this, run));
    else if (t === 'treasure') this.go(() => new RewardScene(this, run, { luck: 1.5, title: 'TREASURE!' }));
  }
  roomDone(game) {
    const run = game.run;
    if (game.kind === 'boss') {
      if (run.stage >= 3) { run.won = true; this.endRun(run, true); return; }
      run.pendingStage = true;
      this.go(() => new RewardScene(this, run, { luck: 3, heal: 0.35, title: 'STAGE CLEAR!' }));
    } else if (game.kind === 'elite') this.go(() => new RewardScene(this, run, { luck: 2, title: 'ELITE LOOT' }));
    else this.go(() => new RewardScene(this, run, {}));
  }
  afterReward(run) {
    if (run.mode === 'endless') { this.go(() => new GameScene(this, run, { kind: 'endless', startWave: run.wave })); return; }
    if (run.pendingStage) { run.pendingStage = false; run.nextStage(); }
    this.go(() => new MapScene(this, run));
  }
  endRun(run, won) { this.go(() => new ResultScene(this, run, won)); }
  openSettings(back) { this.go(() => new SettingsScene(this, back)); }
  // ---- loop ----
  update(dt) {
    this.time += dt;
    const tr = this.trans;
    if (tr) {
      tr.k += (dt / 0.3) * tr.dir;
      if (tr.dir > 0 && tr.k >= 1) { tr.k = 1; tr.dir = -1; this.setScene(tr.factory()); input.endStep(); return; }
      if (tr.dir < 0 && tr.k <= 0) { this.trans = null; }
      if (tr.dir > 0) return; // freeze old scene while covering
    }
    if (this.scene) this.scene.update(dt);
  }
  render(alpha) {
    if (this.scene) this.scene.render(ctx, alpha);
    const tr = this.trans;
    if (tr) {
      // ink-blot wipe
      const k = tr.dir > 0 ? Ease.inCubic(clamp(tr.k, 0, 1)) : Ease.outCubic(clamp(tr.k, 0, 1));
      const r = k * 900;
      const pts = [];
      for (let i = 0; i < 18; i++) { const a = (i / 18) * TAU; const rr = r * (1 + (i % 2 ? 0.12 : -0.06) + jit(tr.seed + i, 0.05)); pts.push(tr.cx + Math.cos(a) * rr, tr.cy + Math.sin(a) * rr); }
      const p = new Path2D(); smoothClosed(p, pts);
      ctx.fillStyle = INK; ctx.fill(p);
      // satellite drops
      for (let i = 0; i < 7; i++) {
        const a = tr.seed + i * 0.9, d = r * 1.15 + 20;
        ctx.beginPath(); ctx.arc(tr.cx + Math.cos(a) * d, tr.cy + Math.sin(a) * d * 0.7, Math.max(0, k * 40 - i * 3), 0, TAU); ctx.fill();
      }
    }
  }
}

// ---------- canvas sizing (letterboxed 16:9 logical space) ----------
function resize() {
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const cw = window.innerWidth, ch = window.innerHeight;
  canvas.width = Math.round(cw * dpr); canvas.height = Math.round(ch * dpr);
  canvas.style.width = cw + 'px'; canvas.style.height = ch + 'px';
  const scale = Math.min(cw / W, ch / H);
  const ox = (cw - W * scale) / 2, oy = (ch - H * scale) / 2;
  input.view = { scale, ox, oy };
  view = { dpr, scale, ox, oy };
}
let view = { dpr: 1, scale: 1, ox: 0, oy: 0 };
window.addEventListener('resize', resize);

const app = new App();
let last = performance.now(), acc = 0;
function frame(now) {
  let dt = (now - last) / 1000; last = now;
  if (dt > 0.1) dt = 0.1;
  acc += dt;
  let steps = 0;
  while (acc >= STEP && steps < 14) { input.update(); app.update(STEP); input.endStep(); acc -= STEP; steps++; }
  if (steps >= 14) acc = 0;
  updateBoil(app.time);
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.fillStyle = '#e8e6de'; ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.setTransform(view.dpr * view.scale, 0, 0, view.dpr * view.scale, view.dpr * view.ox, view.dpr * view.oy);
  ctx.save();
  ctx.beginPath(); ctx.rect(0, 0, W, H); ctx.clip();
  app.render(clamp(acc / STEP, 0, 1));
  ctx.restore();
  if (app.scene && app.scene.drawTouch && !app.trans && !app.scene.pause) app.scene.drawTouch(ctx);
  else if (!(app.scene && app.scene.drawTouch)) input.touchButtons = [];
  if (input.touchEnabled && window.innerHeight > window.innerWidth) drawRotateHint();
  requestAnimationFrame(frame);
}

function drawRotateHint() {
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.fillStyle = 'rgba(28,28,30,0.92)'; ctx.fillRect(0, 0, canvas.width, canvas.height);
  const cx = canvas.width / 2, cy = canvas.height / 2, s = Math.min(canvas.width, canvas.height) / 6;
  ctx.save(); ctx.translate(cx, cy); ctx.rotate(-Math.PI / 2 * (0.5 + 0.5 * Math.sin(performance.now() / 400)));
  ctx.strokeStyle = PAPER; ctx.lineWidth = s * 0.08; ctx.lineJoin = 'round';
  ctx.strokeRect(-s * 0.5, -s * 0.9, s, s * 1.8);
  ctx.restore();
  ctx.fillStyle = PAPER; ctx.font = `${s * 0.35}px "Permanent Marker", cursive`; ctx.textAlign = 'center';
  ctx.fillText('↻', cx, cy + s * 1.5);
}

async function boot() {
  loadSave();
  Boil.enabled = save.settings.boil;
  resize();
  input.attach(canvas);
  let fsTried = false;
  input.onFirstGesture = () => {
    initAudio(); setVolumes(save.settings);
    if (!fsTried && input.lastDevice === 'touch' && save.settings.touch !== 'off') {
      fsTried = true;
      try { const el = document.documentElement; const r = el.requestFullscreen ? el.requestFullscreen() : null; if (r && r.then) r.then(() => { try { screen.orientation.lock('landscape').catch(() => {}); } catch (e) { /* ignore */ } }).catch(() => {}); } catch (e) { /* ignore */ }
    }
  };
  try { await Promise.race([Promise.all([document.fonts.load('40px "Permanent Marker"'), document.fonts.load('20px "Patrick Hand"')]), new Promise((r) => setTimeout(r, 2500))]); } catch (e) { /* fonts optional */ }
  app.setScene(new TitleScene(app));
  canvas.focus();
  requestAnimationFrame((t) => { last = t; frame(t); });
}
window.addEventListener('beforeunload', () => writeSave());
window.__app = app;
boot();
