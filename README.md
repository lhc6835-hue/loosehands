# LOOSE HANDS

A hand-drawn brawler where the hero's hands float free of its body, and anything around you can be a weapon.

**Play:** https://lhc6835-hue.github.io/loosehands/

## Controls
| | Keyboard | Gamepad |
|---|---|---|
| Move | A / D | Stick / D-pad |
| Jump | Space | A |
| Light | J (or LMB) | X |
| Heavy (hold to charge) | K (or RMB) | Y |
| Dash | L / Shift | B |
| Parry | I | RB |
| Grab / Throw | U | LB |
| Launcher | W + J | Up + X |

Touch controls appear automatically on phones and tablets.

## Structure
- `js/weapons.js`: data-driven movesets (keyframes, hitboxes, trails). New weapons plug in here.
- `js/character.js`: shared blob body, floating hands, move playback
- `js/game.js`: combat, hit-stop, impact frames, style rank, HUD
- `js/enemies.js` / `js/bosses.js`: doodle creatures and bosses
- `js/stickers.js`: in-run perks
- `js/run.js`: run flow, map, stages, meta upgrades
- `js/scenes.js`: menus, arsenal, map, shop, rewards

No build step. It's plain ES modules, so you can serve the folder with any static host.
