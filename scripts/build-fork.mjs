// Downloads and builds a fork of Forge for the adapter to run on (forks.mjs, docs/forge-forks.md),
// apart from vendor/forge and from every other build.
//
//   node scripts/build-fork.mjs --repo drowsyprof/forge --ref master
//
// --ref is a branch, a tag or a full commit (default master). Lines starting "@@ " say how far it
// is, as JSON ({ step, steps, label }, then { done, id } or { error }), for an app that shows the
// build; the last line before a failure says why. A commit that is already built is left as it is.
// Needs git, Maven 3.9 or newer and a Java 17 (or newer) JDK, as build-forge.mjs does.
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { execSync } from './commands.mjs';
import { buildId, checkFork, forksDir, forkVersion, hostLaunch, isCommit, projectVersion, readBuild, versionCode, withVersion } from './forks.mjs';

const here = fileURLToPath(new URL('.', import.meta.url));
const root = resolve(here, '..');
const pin = JSON.parse(readFileSync(join(here, '../forge-version.json'), 'utf8'));

const arg = name => { const i = process.argv.indexOf(`--${name}`); return i > 0 ? process.argv[i + 1] : undefined; };
const steps = 4 + pin.modules.length + 1;
let step = 0;
const progress = label => { step++; console.log(`@@ ${JSON.stringify({ step, steps, label })}`); };
const fail = message => { console.error(message); console.log(`@@ ${JSON.stringify({ error: message })}`); process.exit(1); };

const out = (cmd, args, opts = {}) => execSync(cmd, args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], ...opts }).trim();
const run = (cmd, args, opts = {}) => {
  console.log(`$ ${cmd} ${args.join(' ')}`);
  execSync(cmd, args, { stdio: ['ignore', 'inherit', 'inherit'], ...opts });
};

let fork;
try { fork = checkFork(arg('repo'), arg('ref')); } catch (e) { fail(e.message); }
const url = `https://github.com/${fork.repo}.git`;
const dir = forksDir(root);

// ---------- Which commit ----------

progress(`Finding ${fork.repo} ${fork.ref}`);
let commit = isCommit(fork.ref) ? fork.ref.toLowerCase() : null;
if (!commit) {
  let lines;
  try { lines = out('git', ['ls-remote', url, fork.ref, `${fork.ref}^{}`]); }
  catch { fail(`Couldn't reach ${url}. Is the repository's name right, and is it public?`); }
  const refs = new Map(lines.split('\n').filter(Boolean).map(l => l.split('\t').reverse()));
  commit = refs.get(`refs/heads/${fork.ref}`) ?? refs.get(`refs/tags/${fork.ref}^{}`) ?? refs.get(`refs/tags/${fork.ref}`);
  if (!commit) fail(`${fork.repo} has no branch or tag named "${fork.ref}". For a commit, give its full 40-character hash.`);
}
const id = buildId(fork.repo, commit);
const at = join(dir, id);
if (readBuild(dir, id)) {
  console.log(`@@ ${JSON.stringify({ done: true, id, commit, already: true })}`);
  console.log(`${fork.repo} at ${commit.slice(0, 10)} is already built: ${at}`);
  process.exit(0);
}

// ---------- The tools ----------

/** FORGE_JAVA_HOME, else a Java 17 found on macOS, else JAVA_HOME, else whatever Maven finds. */
function javaHome() {
  if (process.env.FORGE_JAVA_HOME) return process.env.FORGE_JAVA_HOME;
  if (process.platform === 'darwin') {
    try { return out('/usr/libexec/java_home', ['-v', '17']); } catch {}
    const brew = '/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home';
    if (existsSync(brew)) return brew;
  }
  return process.env.JAVA_HOME;
}
const env = { ...process.env };
const jh = javaHome();
if (jh) env.JAVA_HOME = jh;
let maven;
try { maven = out('mvn', ['-v'], { env }); } catch { fail('Maven was not found. Building a fork needs Maven 3.9 or newer and a Java 17 JDK.'); }
const [maj, min] = (/Apache Maven (\d+)\.(\d+)/.exec(maven) ?? []).slice(1).map(Number);
if (!(maj > 3 || (maj === 3 && min >= 9))) fail('Building a fork needs Maven 3.9 or newer, for its chained local repository.');

// ---------- Fetch ----------

progress(`Downloading ${fork.repo} at ${commit.slice(0, 10)}`);
const src = join(at, 'forge');
try {
  if (!existsSync(join(src, '.git'))) {
    rmSync(src, { recursive: true, force: true });
    mkdirSync(src, { recursive: true });
    run('git', ['init', '-q'], { cwd: src });
    run('git', ['remote', 'add', 'origin', url], { cwd: src });
  }
  run('git', ['sparse-checkout', 'set', '--cone', ...pin.modules], { cwd: src });
  run('git', ['fetch', '--depth', '1', '--filter=blob:none', 'origin', commit], { cwd: src });
  progress('Checking out the files (Forge has many; this is the slow part of the download)');
  run('git', ['-c', 'advice.detachedHead=false', 'checkout', '-q', '--force', commit], { cwd: src });
} catch { fail(`Downloading ${fork.repo} at ${commit.slice(0, 10)} failed.`); }
for (const m of pin.modules) if (!existsSync(join(src, m, 'pom.xml'))) fail(`${fork.repo} has no ${m} module, which the host needs.`);

// ---------- Build ----------

const rootPom = readFileSync(join(src, 'pom.xml'), 'utf8');
const version = forkVersion(versionCode(rootPom), commit);
const current = projectVersion(rootPom);
for (const pom of ['pom.xml', ...pin.modules.map(m => join(m, 'pom.xml'))]) {
  const p = join(src, pom);
  writeFileSync(p, withVersion(readFileSync(p, 'utf8'), version, current));
}
const launch = hostLaunch(dir, { id, version }, homedir());
const repoArgs = launch.mvnArgs.filter(a => a.startsWith('-Dmaven.repo.local'));
const mvn = ['-q', '-B', '-DskipTests', '-Dmaven.javadoc.skip=true', ...repoArgs];
try {
  progress('Building Forge: the root project');
  run('mvn', [...mvn, '-N', 'install'], { cwd: src, env });
  for (const m of pin.modules) {
    progress(`Building Forge: ${m}`);
    run('mvn', [...mvn, 'install'], { cwd: join(src, m), env });
  }
} catch { fail(`Forge from ${fork.repo} at ${commit.slice(0, 10)} didn't build. The lines above say why.`); }

progress('Compiling the host against it');
try { run('mvn', ['-q', '-B', '-f', join(root, 'pom.xml'), ...launch.mvnArgs, 'compile'], { env }); }
catch { fail(`The host doesn't compile against ${fork.repo} at ${commit.slice(0, 10)}: Forge's code it uses has changed there. The lines above say where.`); }

const build = { repo: fork.repo, ref: fork.ref, commit, version, builtAt: new Date().toISOString() };
writeFileSync(join(at, 'build.json'), JSON.stringify(build, null, 2) + '\n');
console.log(`@@ ${JSON.stringify({ done: true, id, commit })}`);
console.log(`Built ${fork.repo} ${fork.ref} (${commit.slice(0, 10)}) as Forge ${version}: ${at}`);
