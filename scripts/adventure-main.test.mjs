// node --test scripts/adventure-main.test.mjs
// AdventureMain.main runs before Forge's GUI is set. Forge's ForgeConstants reads the GUI as it
// loads, so touching it there fails its class for good and Adventure never starts (0.1.6 and
// 0.1.7 did this). Anything that needs Forge's folders goes after the GUI is up.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { readFileSync } from 'node:fs';

const src = readFileSync(new URL('../src/adventure/java/forgeadapter/adventure/AdventureMain.java', import.meta.url), 'utf8');

test("AdventureMain.main reads nothing of Forge's folders before Forge starts", () => {
  const start = src.indexOf('public static void main(');
  const launch = src.indexOf('forge.app.Main.main(', start);
  assert.ok(start >= 0 && launch > start, 'main starts Forge with forge.app.Main.main');
  const before = src.slice(start, launch);
  assert.ok(!/ForgeConstants|markOpen\(/.test(before), 'ForgeConstants is read in main before Forge starts');
});

// Forge's Exit ends libGDX's loop and leaves the process to stop by itself, which it doesn't while
// the web host's threads run. An app that shows Adventure's screen gets its window back only when the process stops.
test("AdventureMain.main ends the process when Forge's window closes", () => {
  const start = src.indexOf('public static void main(');
  const launch = src.indexOf('forge.app.Main.main(', start);
  const end = src.indexOf('\n    }\n', launch);
  assert.match(src.slice(launch, end), /System\.exit\(0\)/, 'main calls System.exit after forge.app.Main.main returns');
});
