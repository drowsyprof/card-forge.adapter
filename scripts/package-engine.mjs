// Packages the adapter with Forge as one archive an app can download and run: an "engine".
//
//   node scripts/package-engine.mjs [--out dist/engines] [--forge-repo owner/name --forge-ref ref]
//
// It builds Forge at the pin (forge-version.json), with Adventure's modules, then the adapter against
// it, and packs:
//
//   engine.json    what the engine is (below)
//   host/          forge-adapter.jar (the adapter, with Adventure's patched Forge classes) and lib/,
//                  every jar it needs, Forge's included
//   res/           Forge's res folder
//
// into <out>/<name>.tar.gz, with <name>.tar.gz.sha256 and <name>.json (engine.json with the archive's
// size and SHA-256) beside it. An app unpacks it, makes its own Forge install from res/ if it adds
// content (FORGE_ADAPTER_FORGE_INSTALL), and starts `java <jvmArgs> -cp host/forge-adapter.jar:host/lib/*
// <mainClass>` with a Java 17 or newer runtime of its own. Unpacked, the engine is about a gigabyte.
//
// --forge-repo and --forge-ref build another Forge instead: a fork's branch, tag or commit. The pin is
// changed for the build (forge-version.json and pom.xml are written), so run it on a throwaway checkout,
// as the Engine workflow does. The adapter must compile against that Forge (docs/forge-forks.md).
//
// Needs git, Maven 3.9 or newer, Node and a Java 17 or newer JDK (FORGE_JAVA_HOME or JAVA_HOME).
import { createHash } from 'node:crypto';
import { cpSync, createReadStream, existsSync, mkdirSync, readdirSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { execSync } from './commands.mjs';
import { writePatchedSources } from './adventure.mjs';
import { checkFork, isCommit } from './forks.mjs';

const here = fileURLToPath(new URL('.', import.meta.url));
const root = resolve(here, '..');
const arg = name => { const i = process.argv.indexOf(name); return i >= 0 ? process.argv[i + 1] : null; };
const out = resolve(arg('--out') ?? join(root, 'dist/engines'));
const run = (cmd, args, opts = {}) => { console.log(`$ ${cmd} ${args.join(' ')}`); execSync(cmd, args, { stdio: 'inherit', cwd: root, ...opts }); };
const output = (cmd, args, opts = {}) => execSync(cmd, args, { encoding: 'utf8', cwd: root, stdio: ['ignore', 'pipe', 'pipe'], ...opts }).trim();
const step = s => console.log(`\n== ${s}`);

/** The JVM flags Forge needs, as the repository's own runs use them (.mvn/jvm.config). */
export function jvmArgs(config) {
  return ['--enable-native-access=ALL-UNNAMED', ...config.trim().split(/\s+/).filter(Boolean)];
}

/** The adapter's protocol version, from WebHost.java. */
export function protocolOf(source) {
  const m = /static final int PROTOCOL = (\d+);/.exec(source);
  if (!m) throw new Error('WebHost.java has no PROTOCOL.');
  return Number(m[1]);
}

/** The archive's name: the adapter's version and Forge's, so engines of one adapter sort together. */
export const engineName = (adapterVersion, forgeVersion) => `card-forge-adapter-${adapterVersion}-forge-${forgeVersion}`;

/** forge-version.json for another Forge: its repository, the commit a ref names, and a version of its own. */
function pinFork(pin, repo, ref) {
  const f = checkFork(repo, ref);
  const url = `https://github.com/${f.repo}.git`;
  let commit = f.ref;
  if (!isCommit(commit)) {
    const lines = output('git', ['ls-remote', url, f.ref, `refs/heads/${f.ref}`, `refs/tags/${f.ref}`, `refs/tags/${f.ref}^{}`]).split('\n').filter(Boolean);
    // A tag's peeled commit (^{}) wins over the tag object.
    const peeled = lines.find(l => l.endsWith('^{}')) ?? lines[0];
    if (!peeled) throw new Error(`${f.repo} has no branch or tag ${f.ref}.`);
    commit = peeled.split(/\s+/)[0];
  }
  const code = pin.version.split('-')[0];
  return { ...pin, repository: url, branch: isCommit(f.ref) ? undefined : f.ref, commit, version: `${code}-${commit.slice(0, 12)}` };
}

async function main() {
  const versionFile = join(root, 'forge-version.json');
  let pin = JSON.parse(readFileSync(versionFile, 'utf8'));
  const forkRepo = arg('--forge-repo');
  if (forkRepo) {
    pin = pinFork(pin, forkRepo, arg('--forge-ref') ?? 'master');
    writeFileSync(versionFile, JSON.stringify(pin, null, 2) + '\n');
    const pom = join(root, 'pom.xml');
    writeFileSync(pom, readFileSync(pom, 'utf8').replace(/<forge\.version>[^<]*<\/forge\.version>/, `<forge.version>${pin.version}</forge.version>`));
    console.log(`Building Forge from ${pin.repository} at ${pin.commit} as ${pin.version}.`);
  }

  step(`Building Forge ${pin.version}`);
  run(process.execPath, [join(here, 'build-forge.mjs')]);
  run(process.execPath, [join(here, 'build-forge.mjs'), '--adventure']);

  step('Building the adapter');
  const build = join(root, 'target/engine');
  const stage = join(root, 'target/engine-stage');
  rmSync(build, { recursive: true, force: true });
  rmSync(stage, { recursive: true, force: true });
  writePatchedSources(join(build, 'patched-src'));
  run('mvn', ['-q', '-B', '-P', 'adventure', `-Dadventure.build.dir=${build}`, `-Dforge.version=${pin.version}`, '-DskipTests',
    'package', 'org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies',
    '-DincludeScope=runtime', `-DoutputDirectory=${join(stage, 'host', 'lib')}`]);
  const jar = readdirSync(build).find(f => /^forge-host-.*\.jar$/.test(f));
  if (!jar) throw new Error(`Maven built no adapter jar in ${build}.`);
  cpSync(join(build, jar), join(stage, 'host', 'forge-adapter.jar'));
  console.log(`${readdirSync(join(stage, 'host', 'lib')).length} jars in host/lib`);

  step("Copying Forge's res");
  cpSync(join(root, 'vendor/forge/forge-gui/res'), join(stage, 'res'), { recursive: true, dereference: true });
  cpSync(join(root, 'LICENSE'), join(stage, 'LICENSE'));
  cpSync(join(root, 'vendor/forge/LICENSE'), join(stage, 'FORGE-LICENSE'));

  const adapterVersion = /<artifactId>forge-host<\/artifactId>\s*<version>([^<]+)<\/version>/.exec(readFileSync(join(root, 'pom.xml'), 'utf8'))?.[1] ?? '0.0.0';
  let adapterCommit = null;
  try { adapterCommit = output('git', ['rev-parse', 'HEAD']); } catch { /* not a checkout */ }
  const name = engineName(adapterVersion.replace(/-SNAPSHOT$/, ''), pin.version);
  const engine = {
    name,
    adapter: { version: adapterVersion, commit: adapterCommit, protocol: protocolOf(readFileSync(join(root, 'src/main/java/forgeadapter/web/WebHost.java'), 'utf8')) },
    forge: { repository: pin.repository, ...(pin.branch ? { branch: pin.branch } : {}), commit: pin.commit, version: pin.version },
    java: 17,
    classpath: ['host/forge-adapter.jar', 'host/lib/*'],
    mainClass: 'forgeadapter.web.WebHost',
    adventureMainClass: 'forgeadapter.adventure.AdventureMain',
    jvmArgs: jvmArgs(readFileSync(join(root, '.mvn/jvm.config'), 'utf8')),
    res: 'res',
    builtAt: new Date().toISOString(),
  };
  writeFileSync(join(stage, 'engine.json'), JSON.stringify(engine, null, 2) + '\n');

  step('Packing');
  mkdirSync(out, { recursive: true });
  const archive = join(out, `${name}.tar.gz`);
  rmSync(archive, { force: true });
  run('tar', ['-czf', archive, '-C', stage, '.']);
  const hash = createHash('sha256');
  for await (const chunk of createReadStream(archive)) hash.update(chunk);
  const sha256 = hash.digest('hex');
  const size = statSync(archive).size;
  writeFileSync(`${archive}.sha256`, `${sha256}  ${name}.tar.gz\n`);
  writeFileSync(join(out, `${name}.json`), JSON.stringify({ ...engine, file: `${name}.tar.gz`, size, sha256 }, null, 2) + '\n');
  console.log(`\n${archive}\n${(size / 1048576).toFixed(0)} MB, SHA-256 ${sha256}`);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch(e => { console.error(`\n${e.stack ?? e}\n`); process.exit(1); });
}
