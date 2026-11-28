// ---------- procedural audio (WebAudio, no files) ----------
let ac = null, master, sfxBus, musicBus, noiseBuf, comp;
const vol = { master: 0.8, sfx: 0.9, music: 0.45 };
let lastPlay = {};

export function initAudio() {
  if (ac) { if (ac.state === 'suspended') ac.resume(); return; }
  try {
    ac = new (window.AudioContext || window.webkitAudioContext)();
  } catch (e) { return; }
  comp = ac.createDynamicsCompressor();
  comp.threshold.value = -14; comp.ratio.value = 4; comp.attack.value = 0.003; comp.release.value = 0.15;
  master = ac.createGain(); master.gain.value = vol.master;
  sfxBus = ac.createGain(); sfxBus.gain.value = vol.sfx;
  musicBus = ac.createGain(); musicBus.gain.value = vol.music;
  sfxBus.connect(comp); musicBus.connect(comp); comp.connect(master); master.connect(ac.destination);
  noiseBuf = ac.createBuffer(1, ac.sampleRate * 1.5, ac.sampleRate);
  const d = noiseBuf.getChannelData(0);
  for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
  setTimeout(() => music(mood), 0);
}
export function setVolumes(s) {
  vol.master = s.master; vol.sfx = s.sfx; vol.music = s.music;
  if (!ac) return;
  master.gain.value = s.master; sfxBus.gain.value = s.sfx; musicBus.gain.value = s.music;
}

function env(g, t, a, peak, d, end = 0.0001) {
  g.gain.cancelScheduledValues(t);
  g.gain.setValueAtTime(0.0001, t);
  g.gain.exponentialRampToValueAtTime(peak, t + a);
  g.gain.exponentialRampToValueAtTime(end, t + a + d);
}
function osc(type, f0, f1, t, dur, peak, dest = sfxBus, attack = 0.004) {
  const o = ac.createOscillator(), g = ac.createGain();
  o.type = type; o.frequency.setValueAtTime(f0, t);
  if (f1 !== f0) o.frequency.exponentialRampToValueAtTime(Math.max(1, f1), t + dur);
  env(g, t, attack, peak, dur);
  o.connect(g); g.connect(dest); o.start(t); o.stop(t + attack + dur + 0.05);
  return o;
}
function noise(t, dur, peak, type, f0, f1, q = 1, dest = sfxBus, attack = 0.003) {
  const s = ac.createBufferSource(); s.buffer = noiseBuf;
  const f = ac.createBiquadFilter(); f.type = type; f.Q.value = q;
  f.frequency.setValueAtTime(f0, t); if (f1 !== f0) f.frequency.exponentialRampToValueAtTime(f1, t + dur);
  const g = ac.createGain(); env(g, t, attack, peak, dur);
  s.connect(f); f.connect(g); g.connect(dest);
  s.start(t, Math.random() * 0.5); s.stop(t + attack + dur + 0.05);
}

const SFX = {
  whoosh(t, p = 1) { noise(t, 0.11, 0.22, 'bandpass', 700 * p, 2600 * p, 1.4); },
  whooshBig(t) { noise(t, 0.2, 0.32, 'bandpass', 400, 2200, 1.1); },
  hit(t, p = 1) {
    osc('sine', 190 * p, 48, t, 0.13, 0.75);
    noise(t, 0.04, 0.5, 'highpass', 1800, 1200, 0.7);
    osc('square', 90 * p, 40, t, 0.06, 0.12);
  },
  hitHeavy(t) {
    osc('sine', 140, 32, t, 0.28, 0.95);
    osc('triangle', 70, 30, t, 0.25, 0.4);
    noise(t, 0.12, 0.55, 'lowpass', 3000, 300, 0.8);
    noise(t, 0.03, 0.5, 'highpass', 2500, 2000, 0.7);
  },
  slam(t) {
    osc('sine', 110, 25, t, 0.4, 1.0);
    noise(t, 0.35, 0.6, 'lowpass', 1800, 120, 0.7);
  },
  parry(t) {
    osc('triangle', 1760, 1700, t, 0.45, 0.35);
    osc('sine', 2640, 2600, t, 0.35, 0.22);
    osc('sine', 3520, 3500, t + 0.01, 0.25, 0.12);
    noise(t, 0.03, 0.4, 'highpass', 4000, 4000, 0.5);
  },
  block(t) { osc('square', 300, 220, t, 0.06, 0.15); noise(t, 0.05, 0.3, 'bandpass', 1500, 900, 2); },
  dash(t) { noise(t, 0.16, 0.28, 'bandpass', 3000, 500, 1.2); },
  jump(t) { osc('triangle', 280, 520, t, 0.1, 0.2); },
  land(t) { osc('sine', 130, 55, t, 0.08, 0.35); noise(t, 0.05, 0.12, 'lowpass', 800, 200, 0.5); },
  step(t) { noise(t, 0.03, 0.05, 'lowpass', 600, 300, 0.5); },
  hurt(t) { osc('sawtooth', 240, 70, t, 0.22, 0.28); noise(t, 0.1, 0.35, 'bandpass', 900, 300, 1); },
  coin(t) { osc('square', 988, 988, t, 0.06, 0.09); osc('square', 1319, 1319, t + 0.06, 0.16, 0.09); },
  pop(t) { osc('sine', 600, 90, t, 0.14, 0.4); noise(t, 0.08, 0.3, 'bandpass', 1200, 400, 1); },
  die(t) { osc('sine', 500, 60, t, 0.3, 0.45); noise(t, 0.3, 0.35, 'lowpass', 2500, 200, 0.7); osc('triangle', 900, 120, t + 0.03, 0.25, 0.18); },
  explode(t) { osc('sine', 90, 20, t, 0.6, 1); noise(t, 0.6, 0.8, 'lowpass', 2500, 80, 0.6); },
  ui(t) { osc('triangle', 660, 660, t, 0.05, 0.18); },
  uiMove(t) { osc('triangle', 440, 470, t, 0.035, 0.1); },
  uiBack(t) { osc('triangle', 520, 330, t, 0.07, 0.16); },
  buy(t) { osc('square', 660, 660, t, 0.05, 0.1); osc('square', 990, 990, t + 0.05, 0.05, 0.1); osc('square', 1320, 1320, t + 0.1, 0.12, 0.1); },
  deny(t) { osc('square', 160, 140, t, 0.15, 0.12); },
  charge(t, lvl = 1) { osc('triangle', 600 + lvl * 300, 900 + lvl * 300, t, 0.12, 0.2); osc('sine', 1800 + lvl * 400, 1800 + lvl * 400, t + 0.05, 0.2, 0.12); },
  telegraph(t) { osc('square', 880, 880, t, 0.04, 0.06); osc('square', 1175, 1175, t + 0.05, 0.05, 0.06); },
  shoot(t) { osc('square', 500, 200, t, 0.08, 0.1); noise(t, 0.05, 0.15, 'bandpass', 2000, 800, 2); },
  splat(t) { noise(t, 0.12, 0.35, 'lowpass', 1400, 200, 1.5); osc('sine', 300, 80, t, 0.1, 0.25); },
  slowmo(t) { osc('sine', 300, 80, t, 0.6, 0.25); noise(t, 0.6, 0.15, 'lowpass', 1200, 150, 1); },
  clear(t) { [523, 659, 784, 1047].forEach((f, i) => osc('triangle', f, f, t + i * 0.07, 0.25, 0.18)); },
  sticker(t) { [784, 988, 1175].forEach((f, i) => osc('triangle', f, f, t + i * 0.05, 0.2, 0.16)); },
  heal(t) { [523, 784].forEach((f, i) => osc('sine', f, f * 1.01, t + i * 0.08, 0.3, 0.2)); },
  bossRoar(t) { osc('sawtooth', 110, 55, t, 0.9, 0.35); osc('sawtooth', 113, 57, t, 0.9, 0.3); noise(t, 0.8, 0.3, 'lowpass', 900, 200, 1); },
  grab(t) { osc('triangle', 320, 200, t, 0.08, 0.2); },
  throw(t) { noise(t, 0.2, 0.3, 'bandpass', 500, 2500, 1); },
  spawn(t) { noise(t, 0.25, 0.18, 'bandpass', 2500, 600, 3); osc('sine', 200, 500, t, 0.2, 0.12); },
  zap(t) { osc('sawtooth', 1200, 300, t, 0.12, 0.15); noise(t, 0.1, 0.2, 'highpass', 3000, 3000, 1); },
};

let muted = false;
export function muteSfx(m) { muted = m; }
export function sfx(name, arg, gap = 0.025) {
  if (!ac || !SFX[name] || muted) return;
  const now = ac.currentTime;
  if (lastPlay[name] && now - lastPlay[name] < gap) return;
  lastPlay[name] = now;
  try { SFX[name](now, arg); } catch (e) { /* ignore */ }
}

// ---------- tiny music sequencer ----------
let musicOn = false, nextNote = 0, step = 0, mood = 'menu', timer = null;
const SCALES = {
  menu: [0, 3, 5, 7, 10], run: [0, 3, 5, 7, 10], boss: [0, 1, 5, 7, 8], calm: [0, 2, 4, 7, 9],
};
const BASS = {
  menu: [0, -1, -1, 0, -1, -1, 3, -1, 0, -1, -1, 0, -1, 5, -1, 4],
  run: [0, -1, 0, -1, 0, -1, 3, -1, 0, -1, 0, -1, 4, -1, 3, 1],
  boss: [0, 0, -1, 0, 1, -1, 0, -1, 0, 0, -1, 0, 4, -1, 3, -1],
  calm: [0, -1, -1, -1, 2, -1, -1, -1, 3, -1, -1, -1, 1, -1, -1, -1],
};
function note(semi, base = 55) { return base * Math.pow(2, semi / 12); }
function schedule() {
  if (!ac || !musicOn) return;
  const bpm = mood === 'boss' ? 132 : mood === 'run' ? 112 : mood === 'calm' ? 80 : 92;
  const spb = 60 / bpm / 4;
  while (nextNote < ac.currentTime + 0.15) {
    const t = nextNote, s = step % 16, sc = SCALES[mood];
    const bar = Math.floor(step / 16) % 4;
    if (mood !== 'calm') {
      if (s % 4 === 0) { osc('sine', 120, 40, t, 0.16, 0.5, musicBus); }
      if (s === 4 || s === 12) noise(t, 0.12, 0.22, 'bandpass', 1800, 1200, 0.8, musicBus);
      if (s % 2 === 1) noise(t, 0.025, mood === 'boss' ? 0.08 : 0.05, 'highpass', 7000, 7000, 0.5, musicBus);
    }
    const b = BASS[mood][s];
    if (b >= 0) {
      const deg = (b + [0, 0, 3, 1][bar]) % sc.length;
      osc('triangle', note(sc[deg] + (bar === 2 ? 5 : 0)), note(sc[deg] + (bar === 2 ? 5 : 0)), t, spb * 1.7, 0.22, musicBus);
    }
    if (s % 4 === 2 && ((step * 7) % 5) < 2) {
      const deg = (step * 3 + bar) % sc.length;
      osc('sine', note(sc[deg] + 24, 110), note(sc[deg] + 24, 110), t, spb * 2.5, 0.05, musicBus, 0.01);
    }
    nextNote += spb; step++;
  }
}
export function music(m) {
  if (!ac) { mood = m; return; }
  if (m === mood && musicOn) return;
  mood = m;
  if (!musicOn) { musicOn = true; nextNote = ac.currentTime + 0.1; step = 0; timer = setInterval(schedule, 40); }
}
export function stopMusic() { musicOn = false; if (timer) clearInterval(timer); timer = null; }
export function audioReady() { return !!ac; }
