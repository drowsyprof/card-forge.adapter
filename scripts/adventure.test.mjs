// node --test scripts/adventure.test.mjs
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { PATCHES, patchDuelScene } from './adventure.mjs';

const source = 'class DuelScene {\n' + PATCHES.map(p => p.find).join('    // ...\n') + '}\n';

test('each patch replaces its passage once', () => {
  const out = patchDuelScene(source);
  for (const p of PATCHES) {
    assert.ok(out.includes(p.replace), p.why);
  }
  assert.ok(out.includes('DuelBridge.seat(MatchController.instance)'));
});

test('a passage Forge has changed stops the build and names the patch', () => {
  const changed = source.replace(PATCHES[0].find, '        guiMap.put(humanPlayer, somethingElse);\n');
  assert.throws(() => patchDuelScene(changed), /Give the human seat to the browser/);
});

test('a Windows checkout with CRLF line endings is patched too', () => {
  const out = patchDuelScene(source.replace(/\n/g, '\r\n'));
  for (const p of PATCHES) assert.ok(out.includes(p.replace), p.why);
});

test('a passage found twice stops the build', () => {
  assert.throws(() => patchDuelScene(source + PATCHES[1].find), /found it 2 times/);
});

test("the launcher patch lets ScreenStream configure Forge's window first", async () => {
  const { LAUNCHER_PATCHES, PATCHED, applyPatches } = await import('./adventure.mjs');
  const launcher = 'class GameLauncher {\n' + LAUNCHER_PATCHES.map(p => p.find).join('') + '}\n';
  const out = applyPatches('GameLauncher', launcher, LAUNCHER_PATCHES, 'LAUNCHER_PATCHES');
  assert.ok(out.indexOf('ScreenStream.configure(config)') < out.indexOf('new Lwjgl3Application(start, config)'));
  assert.throws(() => applyPatches('GameLauncher', 'class GameLauncher {}', LAUNCHER_PATCHES, 'LAUNCHER_PATCHES'), /GameLauncher has changed; update LAUNCHER_PATCHES/);
  assert.deepEqual(PATCHED.map(f => f.name), ['DuelScene', 'GameLauncher']);
});
