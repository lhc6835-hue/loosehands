// ---------- persistent save (localStorage) ----------
const KEY = 'loosehands_save_v1';

function defaults() {
  return {
    ink: 0,
    totalInk: 0,
    weapons: { fists: true },
    selectedWeapon: 'fists',
    techniques: { fists: {} },
    upgrades: {},
    seen: { enemies: {}, stickers: {} },
    stats: { runs: 0, wins: 0, kills: 0, bestEndless: 0, bestCombo: 0, bestStage: 0, playTime: 0 },
    daily: { seed: 0, best: 0, done: false },
    settings: {
      master: 0.8, sfx: 0.9, music: 0.45,
      shake: 1, hitstop: 1, blur: 1, numbers: true, touch: 'auto', boil: true, hitboxes: false,
    },
    tutorialDone: false,
  };
}
function merge(base, over) {
  if (typeof over !== 'object' || over === null) return base;
  for (const k in over) {
    if (typeof base[k] === 'object' && base[k] !== null && !Array.isArray(base[k])) base[k] = merge(base[k], over[k]);
    else base[k] = over[k];
  }
  return base;
}
export let save = defaults();
export function loadSave() {
  try {
    const raw = localStorage.getItem(KEY);
    if (raw) save = merge(defaults(), JSON.parse(raw));
  } catch (e) { save = defaults(); }
  return save;
}
export function writeSave() {
  try { localStorage.setItem(KEY, JSON.stringify(save)); } catch (e) { /* storage blocked */ }
}
export function resetSave() { save = defaults(); writeSave(); }
