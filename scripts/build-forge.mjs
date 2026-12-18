// Fetches Forge at the pinned commit into vendor/forge and installs the modules
// we use into the local Maven repository (~/.m2).
// Usage: node scripts/build-forge.mjs [--skip-fetch] [--adventure]
// Needs git, Maven and a Java 17 JDK. Set FORGE_JAVA_HOME to pick the JDK.
//
// The modules are installed as forge-version.json's `version`. Forge's main branch versions its
// poms with ${revision} (2.0.17-SNAPSHOT, which Maven installs unresolved and other Forge checkouts
// on this computer install too), so the script writes the pin's version into the checkout's poms
// first, as build-fork.mjs does for a fork (forks.mjs withVersion). A release tag already says it.
//
// --adventure adds Forge's libGDX modules (adventureModules in forge-version.json), which run
// Adventure mode (scripts/adventure.mjs). It installs only those, so the modules a running host
// has loaded are left alone; the base modules must already be installed.
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { join, resolve } from 'node:path';
import { execSync } from './commands.mjs';
import { projectVersion, withVersion } from './forks.mjs';

const here = fileURLToPath(new URL('.', import.meta.url));
const root = resolve(here, '..');
const pin = JSON.parse(readFileSync(join(here, '../forge-version.json'), 'utf8'));
const dir = join(root, 'vendor/forge');

const run = (cmd, args, opts = {}) => {
  console.log(`$ ${cmd} ${args.join(' ')}`);
  execSync(cmd, args, { stdio: 'inherit', ...opts });
};
const out = (cmd, args, opts = {}) => execSync(cmd, args, { encoding: 'utf8', ...opts }).trim();

/** FORGE_JAVA_HOME, else a Java 17 found on macOS, else JAVA_HOME. */
function javaHome() {
  if (process.env.FORGE_JAVA_HOME) return process.env.FORGE_JAVA_HOME;
  if (process.platform === 'darwin') {
    try { return out('/usr/libexec/java_home', ['-v', '17']); } catch {}
    const brew = '/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home';
    if (existsSync(brew)) return brew;
  }
  if (process.env.JAVA_HOME) return process.env.JAVA_HOME;
  throw new Error('No Java 17 (or newer) JDK found. Install one, or set FORGE_JAVA_HOME or JAVA_HOME.');
}

const env = { ...process.env, JAVA_HOME: javaHome() };

/** Writes the pin's version into the root pom and the modules' poms (their parent's version). */
function setVersion(modules) {
  const current = projectVersion(readFileSync(join(dir, 'pom.xml'), 'utf8'));
  for (const pom of ['pom.xml', ...modules.map(m => join(m, 'pom.xml'))]) {
    const p = join(dir, pom);
    writeFileSync(p, withVersion(readFileSync(p, 'utf8'), pin.version, current));
  }
}
const mvn = ['-q', '-B', '-DskipTests', '-Dmaven.javadoc.skip=true'];

if (process.argv.includes('--adventure')) {
  const head = out('git', ['rev-parse', 'HEAD'], { cwd: dir });
  if (head !== pin.commit) throw new Error(`vendor/forge is at ${head}, expected ${pin.commit}. Run this script without --adventure first.`);
  // Adds the folders to the checkout without touching the ones already there.
  run('git', ['-c', 'gc.auto=0', 'sparse-checkout', 'add', ...pin.adventureModules], { cwd: dir });
  setVersion(pin.adventureModules);
  // forge-gui-mobile-dev's package phase builds Forge's installers (launch4j, replacer, assembly),
  // and launch4j runs a bundled x86 windres that fails on ARM Linux; no property turns it off. We
  // only need the jar, so this compiles, makes the jar and installs it without the package phase.
  // Clean first: forge-gui-mobile-dev takes resources from its own folder by pattern, so a second
  // build without it copies target/classes into the jar again.
  for (const m of pin.adventureModules) run('mvn', [...mvn, 'clean', 'compile', 'jar:jar', 'install:install'], { cwd: join(dir, m), env });
  console.log(`Forge ${pin.version} Adventure modules installed to the local Maven repository.`);
  process.exit(0);
}

if (!process.argv.includes('--skip-fetch')) {
  if (!existsSync(join(dir, '.git'))) {
    mkdirSync(dir, { recursive: true });
    run('git', ['init', '-q'], { cwd: dir });
    run('git', ['remote', 'add', 'origin', pin.repository], { cwd: dir });
  } else if (out('git', ['remote', 'get-url', 'origin'], { cwd: dir }) !== pin.repository) {
    // The pin can move between repositories (Forge's own and a fork), so follow it.
    run('git', ['remote', 'set-url', 'origin', pin.repository], { cwd: dir });
  }
  // Only the root files and the modules we build. Blobs download on checkout.
  run('git', ['sparse-checkout', 'set', '--cone', ...pin.modules], { cwd: dir });
  run('git', ['fetch', '--depth', '1', '--filter=blob:none', 'origin', pin.commit], { cwd: dir });
  run('git', ['-c', 'advice.detachedHead=false', 'checkout', '-q', '--force', pin.commit], { cwd: dir });
}
const head = out('git', ['rev-parse', 'HEAD'], { cwd: dir });
if (head !== pin.commit) throw new Error(`vendor/forge is at ${head}, expected ${pin.commit}`);

setVersion(pin.modules);
// The root pom lists modules we don't check out, so install it alone, then each module in order.
run('mvn', [...mvn, '-N', 'install'], { cwd: dir, env });
for (const m of pin.modules) run('mvn', [...mvn, 'install'], { cwd: join(dir, m), env });
console.log(`Forge ${pin.version} (${pin.commit.slice(0, 10)}) installed to the local Maven repository.`);
