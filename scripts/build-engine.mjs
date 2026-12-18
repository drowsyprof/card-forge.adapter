// Builds an engine: the adapter compiled against one Forge, laid out so an app can run it with a Java
// runtime of its own, with nothing else installed (docs/engines.md).
//
//   node scripts/build-engine.mjs --repo Card-Forge/forge --ref master [--commit <sha>] [--out <dir>]
//   node scripts/build-engine.mjs --forge-src vendor/forge --version <v> --out <dir>
//
// With --repo it downloads the commit a branch, tag or commit names from GitHub (no git needed),
// installs Forge's modules into the Maven repository and builds the adapter against them. With
// --forge-src it uses a Forge checkout whose modules are installed already, at --version (the pinned
// Forge, which build-forge.mjs installs). The engine folder gets:
//
//   engine.json   what the engine is
//   build.json    written last: { repo, ref, commit, version, builtAt }
//   host/         forge-adapter.jar and lib/, every jar it needs, Forge's included
//   res/          Forge's res folder
//
// Without --out, a downloaded Forge's engine goes into the builds folder (FORGE_ADAPTER_FORGE_FORKS,
// forks.mjs) as <owner>__<name>__<commit12>, and a commit already built there is left as it is: the
// layout and progress lines of build-fork.mjs, so an app can drive either. Forge's downloaded source
// is deleted once it is built; its modules stay in the Maven repository.
//
// Adventure needs two of Forge's files patched (adventure.mjs). When a Forge's files differ from
// what the patch expects, or its Adventure modules don't build, the engine is built without Adventure.
//
// --m2 names the Maven repository (default Maven's own), --mvn the Maven command (default mvn).
// JAVA_HOME names the JDK. Lines starting "@@ " say how far it is, as JSON ({ step, steps, label },
// then { done, id } or { error }); build-fork.mjs's format, for an app that shows the build.
import { createWriteStream, cpSync, existsSync, mkdirSync, readdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { fileURLToPath } from 'node:url';
import { execSync } from './commands.mjs';
import { writePatchedSources } from './adventure.mjs';
import { buildId, checkFork, forkVersion, isCommit, projectVersion, versionCode, withVersion } from './forks.mjs';

const here = fileURLToPath(new URL('.', import.meta.url));
const root = resolve(here, '..');

/** The JVM flags Forge needs on Java 17 and newer (.mvn/jvm.config, and native access for LWJGL). */
export function jvmArgs(config) {
  return ['--enable-native-access=ALL-UNNAMED', ...config.trim().split(/\s+/).filter(Boolean)];
}

/** The adapter's protocol version, from WebHost.java. */
export function protocolOf(source) {
  const m = /static final int PROTOCOL = (\d+);/.exec(source);
  if (!m) throw new Error('WebHost.java has no PROTOCOL.');
  return Number(m[1]);
}

/** The commit a GitHub branch, tag or commit names, from GitHub's API. */
export async function resolveCommit(repo, ref, fetchFn = fetch) {
  if (isCommit(ref)) return ref.toLowerCase();
  const r = await fetchFn(`https://api.github.com/repos/${repo}/commits/${encodeURIComponent(ref)}`, { headers: { accept: 'application/vnd.github.sha' } });
  if (r.status === 404 || r.status === 422) throw new Error(`${repo} has no branch, tag or commit "${ref}", or isn't a public GitHub repository.`);
  if (!r.ok) throw new Error(`GitHub answered ${r.status} for ${repo} ${ref}.`);
  const sha = (await r.text()).trim();
  if (!isCommit(sha)) throw new Error(`GitHub didn't name a commit for ${repo} ${ref}.`);
  return sha.toLowerCase();
}

async function main() {
  const arg = name => { const i = process.argv.indexOf(`--${name}`); return i > 0 ? process.argv[i + 1] : undefined; };
  const pin = JSON.parse(readFileSync(join(root, 'forge-version.json'), 'utf8'));
  const outArg = arg('out');
  let out = outArg ? resolve(outArg) : null;
  const m2 = arg('m2');
  const mvnCmd = arg('mvn') ?? 'mvn';
  const src0 = arg('forge-src');
  const download = !src0;
  const steps = (download ? 4 + pin.modules.length + pin.adventureModules.length : 0) + 3;
  let step = 0;
  const progress = label => { step++; console.log(`@@ ${JSON.stringify({ step, steps, label })}`); };
  const run = (cmd, args, opts = {}) => { console.log(`$ ${cmd} ${args.join(' ')}`); execSync(cmd, args, { stdio: ['ignore', 'inherit', 'inherit'], ...opts }); };
  const env = { ...process.env };
  const repoArgs = m2 ? [`-Dmaven.repo.local=${m2}`] : [];
  const mvnBase = ['-q', '-B', '-DskipTests', '-Dmaven.javadoc.skip=true', '-Dcheckstyle.skip=true', ...repoArgs];

  let fork, commit, version, src, adventure;
  if (download) {
    try { fork = checkFork(arg('repo'), arg('ref')); } catch (e) { fail(e.message); }
    progress(`Finding ${fork.repo} ${fork.ref}`);
    // --commit pins the commit while --ref names the branch it was taken from.
    try { commit = arg('commit') ? await resolveCommit(fork.repo, arg('commit')) : await resolveCommit(fork.repo, fork.ref); } catch (e) { fail(e.message); }

    if (!out) {
      const dir = process.env.FORGE_ADAPTER_FORGE_FORKS || join(root, 'vendor/forge-forks');
      const id = buildId(fork.repo, commit);
      out = join(dir, id);
      if (existsSync(join(out, 'build.json')) && existsSync(join(out, 'engine.json'))) {
        console.log(`@@ ${JSON.stringify({ done: true, id, commit, already: true })}`);
        console.log(`${fork.repo} at ${commit.slice(0, 10)} is already built: ${out}`);
        return;
      }
    }
    progress(`Downloading ${fork.repo} at ${commit.slice(0, 10)}`);
    rmSync(out, { recursive: true, force: true });
    mkdirSync(out, { recursive: true });
    const archive = join(out, 'forge.tar.gz');
    try {
      const r = await fetch(`https://codeload.github.com/${fork.repo}/tar.gz/${commit}`);
      if (!r.ok || !r.body) throw new Error(`HTTP ${r.status}`);
      await pipeline(Readable.fromWeb(r.body), createWriteStream(archive));
    } catch (e) { fail(`Downloading ${fork.repo} at ${commit.slice(0, 10)} failed: ${e.message}`); }

    progress('Unpacking the modules the adapter uses');
    // GitHub's archive has one folder, <name>-<commit>; only the root pom and the modules are kept.
    const top = `${fork.repo.split('/')[1]}-${commit}`;
    const want = ['pom.xml', 'LICENSE', ...pin.modules, ...pin.adventureModules].map(m => `${top}/${m}`);
    const unpacked = join(out, 'unpacked');
    mkdirSync(unpacked, { recursive: true });
    try { run('tar', ['-xzf', archive, '-C', unpacked, ...want]); }
    catch {
      // An older Forge may lack a module the adapter wants; try the base modules alone.
      try { run('tar', ['-xzf', archive, '-C', unpacked, `${top}/pom.xml`, ...pin.modules.map(m => `${top}/${m}`)]); try { run('tar', ['-xzf', archive, '-C', unpacked, `${top}/LICENSE`]); } catch { /* no licence file */ } }
      catch { fail(`${fork.repo} at ${commit.slice(0, 10)} lacks a module the adapter needs (${pin.modules.join(', ')}).`); }
    }
    rmSync(archive, { force: true });
    src = join(out, 'forge');
    renameSync(join(unpacked, top), src);
    rmSync(unpacked, { recursive: true, force: true });

    const rootPom = readFileSync(join(src, 'pom.xml'), 'utf8');
    try { version = forkVersion(versionCode(rootPom), commit); } catch (e) { fail(e.message); }
    const current = projectVersion(rootPom);
    const modules = [...pin.modules, ...pin.adventureModules].filter(m => existsSync(join(src, m, 'pom.xml')));
    for (const pom of ['pom.xml', ...modules.map(m => join(m, 'pom.xml'))]) {
      const p = join(src, pom);
      writeFileSync(p, withVersion(readFileSync(p, 'utf8'), version, current));
    }
    try {
      progress('Building Forge: the root project');
      run(mvnCmd, [...mvnBase, '-N', 'install'], { cwd: src, env });
      for (const m of pin.modules) {
        progress(`Building Forge: ${m}`);
        run(mvnCmd, [...mvnBase, 'install'], { cwd: join(src, m), env });
      }
    } catch { fail(`Forge from ${fork.repo} at ${commit.slice(0, 10)} didn't build. The lines above say why.`); }
    adventure = modules.length === pin.modules.length + pin.adventureModules.length;
    for (const m of pin.adventureModules) {
      progress(`Building Forge: ${m}`);
      if (!adventure) continue;
      // As build-forge.mjs: forge-gui-mobile-dev's package phase builds Forge's installers, which we don't need.
      try { run(mvnCmd, [...mvnBase, 'clean', 'compile', 'jar:jar', 'install:install'], { cwd: join(src, m), env }); }
      catch { adventure = false; console.log(`Forge's ${m} didn't build, so this engine has no Adventure.`); }
    }
  } else {
    if (!out) fail('Give the engine folder: --out <dir>.');
    src = resolve(src0);
    version = arg('version') ?? pin.version;
    fork = { repo: pin.repository.replace(/^https:\/\/github\.com\//, '').replace(/\.git$/, ''), ref: pin.branch ?? pin.commit };
    commit = pin.commit;
    rmSync(out, { recursive: true, force: true });
    mkdirSync(out, { recursive: true });
    adventure = pin.adventureModules.every(m => existsSync(join(src, m, 'pom.xml')));
  }

  progress('Building the adapter against it');
  const build = join(out, 'build');
  if (adventure) {
    try { writePatchedSources(join(build, 'patched-src'), src); }
    catch (e) { adventure = false; console.log(`Adventure's patch doesn't fit this Forge (${e.message}), so this engine has no Adventure.`); }
  }
  const lib = join(out, 'host', 'lib');
  const args = [...mvnBase, ...(adventure ? ['-P', 'adventure', `-Dadventure.build.dir=${build}`] : [`-Dhost.build.dir=${build}`]), `-Dforge.version=${version}`,
    'package', 'org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies', '-DincludeScope=runtime', `-DoutputDirectory=${lib}`];
  try { run(mvnCmd, ['-f', join(root, 'pom.xml'), ...args], { env }); }
  catch { fail(`The adapter doesn't compile against ${fork.repo} at ${commit.slice(0, 10)}: Forge's code it uses has changed there. The lines above say where.`); }
  const jar = readdirSync(build).find(f => /^forge-host-.*\.jar$/.test(f));
  if (!jar) fail(`Maven built no adapter jar in ${build}.`);
  cpSync(join(build, jar), join(out, 'host', 'forge-adapter.jar'));
  rmSync(build, { recursive: true, force: true });

  progress("Laying out Forge's files");
  const res = 'res';
  if (existsSync(join(src, 'LICENSE'))) cpSync(join(src, 'LICENSE'), join(out, 'FORGE-LICENSE'));
  if (download) {
    renameSync(join(src, 'forge-gui', 'res'), join(out, 'res'));
    rmSync(src, { recursive: true, force: true });
  } else cpSync(join(src, 'forge-gui', 'res'), join(out, 'res'), { recursive: true, dereference: true });
  cpSync(join(root, 'LICENSE'), join(out, 'LICENSE'));

  const adapterVersion = /<artifactId>forge-host<\/artifactId>\s*<version>([^<]+)<\/version>/.exec(readFileSync(join(root, 'pom.xml'), 'utf8'))?.[1] ?? '0.0.0';
  const id = buildId(fork.repo, commit);
  const engine = {
    name: `card-forge-adapter-${adapterVersion.replace(/-SNAPSHOT$/, '')}-forge-${version}`,
    adapter: { version: adapterVersion, protocol: protocolOf(readFileSync(join(root, 'src/main/java/forgeadapter/web/WebHost.java'), 'utf8')) },
    forge: { repository: `https://github.com/${fork.repo}.git`, ref: fork.ref, commit, version },
    java: 17,
    classpath: ['host/forge-adapter.jar', 'host/lib/*'],
    mainClass: 'forgeadapter.web.WebHost',
    ...(adventure ? { adventureMainClass: 'forgeadapter.adventure.AdventureMain' } : {}),
    jvmArgs: jvmArgs(readFileSync(join(root, '.mvn/jvm.config'), 'utf8')),
    res,
  };
  writeFileSync(join(out, 'engine.json'), JSON.stringify(engine, null, 2) + '\n');
  writeFileSync(join(out, 'build.json'), JSON.stringify({ repo: fork.repo, ref: fork.ref, commit, version, builtAt: new Date().toISOString() }, null, 2) + '\n');
  console.log(`@@ ${JSON.stringify({ done: true, id, commit })}`);
  console.log(`Built the adapter with Forge ${version} from ${fork.repo} ${fork.ref}${adventure ? '' : ', without Adventure'}: ${out}`);
}

function fail(message) {
  console.error(message);
  console.log(`@@ ${JSON.stringify({ error: message })}`);
  process.exit(1);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch(e => fail(e.stack ?? String(e)));
}
