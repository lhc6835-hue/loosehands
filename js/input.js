// ---------- input: keyboard, mouse, gamepad, touch ----------
const KEYMAP = {
  left: ['KeyA', 'ArrowLeft'],
  right: ['KeyD', 'ArrowRight'],
  up: ['KeyW', 'ArrowUp'],
  down: ['KeyS', 'ArrowDown'],
  jump: ['Space', 'KeyZ'],
  light: ['KeyJ', 'KeyX'],
  heavy: ['KeyK', 'KeyC'],
  dash: ['KeyL', 'ShiftLeft', 'ShiftRight'],
  parry: ['KeyI', 'KeyV'],
  grab: ['KeyU', 'KeyF'],
  pause: ['Escape', 'KeyP'],
  confirm: ['Enter', 'Space', 'KeyJ'],
  back: ['Escape', 'Backspace', 'KeyK'],
};
// gamepad standard mapping
const PADMAP = {
  jump: [0], dash: [1], light: [2], heavy: [3], grab: [4], parry: [5],
  pause: [9], confirm: [0], back: [1],
  up: [12], down: [13], left: [14], right: [15],
};

export const ACTIONS = Object.keys(KEYMAP);

class Input {
  constructor() {
    this.keys = new Set();
    this.state = {}; this.pressedF = {}; this.releasedF = {};
    for (const a of ACTIONS) { this.state[a] = false; this.pressedF[a] = false; this.releasedF[a] = false; }
    this.touchState = {}; // action -> bool
    this.padPrev = {};
    this.mouse = { x: 0, y: 0, down: false, pressed: false, released: false, rpressed: false, moved: false, wheel: 0 };
    this.lastDevice = 'kb';
    this.anyPressed = false;
    this.view = { scale: 1, ox: 0, oy: 0 };
    this.touchButtons = []; // filled by HUD: {action,x,y,r}
    this.touchEnabled = false;
    this.activeTouches = new Map(); this.stick = null;
    this.onFirstGesture = null;
  }
  attach(canvas) {
    const gesture = () => { if (this.onFirstGesture) { this.onFirstGesture(); } };
    window.addEventListener('keydown', (e) => {
      if (['Space', 'ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', 'Tab'].includes(e.code)) e.preventDefault();
      if (e.repeat) return;
      this.keys.add(e.code); this.lastDevice = 'kb'; this.anyPressed = true;
      for (const a of ACTIONS) if (KEYMAP[a].includes(e.code)) this.pressedF[a] = true; // latch quick taps
      gesture(); this.recompute();
    });
    window.addEventListener('keyup', (e) => { this.keys.delete(e.code); for (const a of ACTIONS) if (KEYMAP[a].includes(e.code)) this.releasedF[a] = true; this.recompute(); });
    window.addEventListener('blur', () => { this.keys.clear(); this.recompute(); this.mouse.down = false; });
    const toLocal = (cx, cy) => ({ x: (cx - this.view.ox) / this.view.scale, y: (cy - this.view.oy) / this.view.scale });
    canvas.addEventListener('mousemove', (e) => { const p = toLocal(e.clientX, e.clientY); this.mouse.x = p.x; this.mouse.y = p.y; this.mouse.moved = true; });
    canvas.addEventListener('mousedown', (e) => {
      const p = toLocal(e.clientX, e.clientY); this.mouse.x = p.x; this.mouse.y = p.y;
      this.lastDevice = 'kb'; gesture();
      if (e.button === 0) { this.mouse.down = true; this.mouse.pressed = true; }
      if (e.button === 2) { this.mouse.rpressed = true; this.mouse.rdown = true; }
      this.anyPressed = true;
    });
    window.addEventListener('mouseup', (e) => { if (e.button === 0) { this.mouse.down = false; this.mouse.released = true; } if (e.button === 2) this.mouse.rdown = false; });
    canvas.addEventListener('contextmenu', (e) => e.preventDefault());
    canvas.addEventListener('wheel', (e) => { this.mouse.wheel += Math.sign(e.deltaY); }, { passive: true });

    const onTouch = (e) => {
      e.preventDefault(); gesture();
      this.lastDevice = 'touch'; this.touchEnabled = true;
      const game = this.touchButtons.length > 0;
      for (const t of e.changedTouches) {
        const p = toLocal(t.clientX, t.clientY);
        if (e.type === 'touchstart') {
          // UI taps behave like mouse clicks
          this.mouse.x = p.x; this.mouse.y = p.y; this.mouse.pressed = true; this.mouse.down = true; this.anyPressed = true;
          let role = 'ui', btn = null;
          if (game) {
            btn = this.buttonAt(p.x, p.y);
            if (btn) role = 'btn';
            else if (p.x < (window.innerWidth / 2 - this.view.ox) / this.view.scale && !this.stick) { role = 'stick'; this.stick = { id: t.identifier, ox: p.x, oy: p.y, x: p.x, y: p.y }; }
            else role = 'tap'; // empty right side: tap = attack
          }
          this.activeTouches.set(t.identifier, { x: p.x, y: p.y, sx: p.x, sy: p.y, role });
        } else if (e.type === 'touchmove') {
          const a = this.activeTouches.get(t.identifier); if (!a) continue;
          a.x = p.x; a.y = p.y;
          if (this.stick && this.stick.id === t.identifier) {
            const st = this.stick; st.x = p.x; st.y = p.y;
            const dx = p.x - st.ox, dy = p.y - st.oy, d = Math.hypot(dx, dy), R = 80;
            if (d > R) { st.ox = p.x - dx / d * R; st.oy = p.y - dy / d * R; } // origin follows the thumb
          }
        } else {
          this.activeTouches.delete(t.identifier);
          if (this.stick && this.stick.id === t.identifier) this.stick = null;
        }
      }
      if (e.touches.length === 0) { this.mouse.down = false; this.mouse.released = true; this.activeTouches.clear(); this.stick = null; }
      this.recompute();
    };
    canvas.addEventListener('touchstart', onTouch, { passive: false });
    canvas.addEventListener('touchmove', onTouch, { passive: false });
    canvas.addEventListener('touchend', onTouch, { passive: false });
    canvas.addEventListener('touchcancel', onTouch, { passive: false });
  }
  buttonAt(x, y) {
    let best = null, bd = 1e9;
    for (const b of this.touchButtons) { const d = Math.hypot(x - b.x, y - b.y); if (d < b.r * 1.3 && d < bd) { bd = d; best = b; } }
    return best;
  }
  recompute() {
    const ts = {};
    if (this.touchEnabled && this.touchButtons.length) {
      for (const t of this.activeTouches.values()) {
        if (t.role === 'stick' && this.stick) {
          const dx = this.stick.x - this.stick.ox, dy = this.stick.y - this.stick.oy;
          if (dx < -16) ts.left = true; if (dx > 16) ts.right = true;
          if (dy < -42) ts.up = true; if (dy > 42) ts.down = true;
        } else if (t.role === 'btn') { const b = this.buttonAt(t.x, t.y); if (b) ts[b.action] = true; }
        else if (t.role === 'tap') ts.light = true;
      }
    }
    this.touchState = ts;
  }
  pollPad() {
    const pads = navigator.getGamepads ? navigator.getGamepads() : [];
    const pad = pads && [...pads].find((p) => p && p.connected);
    const res = {};
    if (!pad) return res;
    for (const a in PADMAP) for (const b of PADMAP[a]) if (pad.buttons[b] && pad.buttons[b].pressed) res[a] = true;
    const ax = pad.axes[0] || 0, ay = pad.axes[1] || 0;
    if (ax < -0.4) res.left = true; if (ax > 0.4) res.right = true;
    if (ay < -0.55) res.up = true; if (ay > 0.55) res.down = true;
    if (Object.keys(res).length) this.lastDevice = 'pad';
    return res;
  }
  // called once per simulation step BEFORE logic
  update() {
    const pad = this.pollPad();
    for (const a of ACTIONS) {
      let d = false;
      for (const k of KEYMAP[a]) if (this.keys.has(k)) { d = true; break; }
      if (pad[a] || this.touchState[a]) d = true;
      if (a === 'light' && this.mouse.down && this.mouseCombat) d = true;
      if (a === 'heavy' && this.mouse.rdown && this.mouseCombat) d = true;
      if (d && !this.state[a]) { this.pressedF[a] = true; if (pad[a]) this.anyPressed = true; }
      if (!d && this.state[a]) this.releasedF[a] = true;
      this.state[a] = d;
    }
  }
  // called once per simulation step AFTER logic
  endStep() {
    for (const a of ACTIONS) { this.pressedF[a] = false; this.releasedF[a] = false; }
    this.mouse.pressed = false; this.mouse.released = false; this.mouse.rpressed = false; this.mouse.wheel = 0; this.mouse.moved = false;
    this.anyPressed = false;
  }
  down(a) { return this.state[a]; }
  pressed(a) { return this.pressedF[a]; }
  released(a) { return this.releasedF[a]; }
  axisX() { return (this.down('right') ? 1 : 0) - (this.down('left') ? 1 : 0); }
  consume(a) { this.pressedF[a] = false; }
}
export const input = new Input();
