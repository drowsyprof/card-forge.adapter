// Builds of other forks of Forge, which the adapter can run on (docs/forge-forks.md).
//
// The adapter runs on the pinned Forge (forge-version.json, built into vendor/forge) unless its
// launcher names a fork's build (launch.mjs adapterCommand). Fork builds live in their own folder,
// never in vendor/forge:
//
//   vendor/forge-forks/            (FORGE_ADAPTER_FORGE_FORKS)
//     <owner>__<name>__<commit12>/ one build, by commit, so a new build never touches one in use
//       forge/                     the fork's checkout (sparse: the modules we use)
//       m2/                        its own Maven repository, chained in front of ~/.m2 (read-only)
//       host/                      the host compiled against it
//       build.json                 written last: { repo, ref, commit, version, builtAt }
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';

const REPO = /^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})\/[A-Za-z0-9._-]{1,100}$/;
const REF = /^[A-Za-z0-9._][A-Za-z0-9._\/-]{0,199}$/;

/** A fork as typed: owner/name and a branch, tag or full commit. Throws on anything else. */
export function checkFork(repo, ref) {
  repo = String(repo ?? '').trim().replace(/\.git$/, '');
  ref = String(ref ?? '').trim() || 'master';
  if (!REPO.test(repo) || repo.endsWith('/.') || repo.endsWith('/..')) throw new Error(`Not a GitHub repository: "${repo}". Give it as owner/name.`);
  if (!REF.test(ref) || ref.includes('..') || ref.endsWith('/') || ref.endsWith('.lock')) throw new Error(`Not a branch, tag or commit: "${ref}".`);
  return { repo, ref };
}

/** True for a full 40-character commit hash. */
export const isCommit = ref => /^[0-9a-f]{40}$/i.test(ref);

/** A build's folder name: the fork and the commit it was built from. */
export function buildId(repo, commit) {
  const [owner, name] = repo.split('/');
  return `${owner}__${name}__${commit.slice(0, 12).toLowerCase()}`;
}

/**
 * The Maven version a fork's build is installed as: its own version code with the commit after it,
 * so no two builds, and no build and the pinned release, share a version.
 */
export const forkVersion = (versionCode, commit) => `${versionCode}-${commit.slice(0, 12).toLowerCase()}`;

/**
 * Forge's poms take their version from the ${revision} property (versionCode plus -SNAPSHOT),
 * and the poms Maven installs keep it unresolved, which a project depending on them can't read.
 * A release tag's poms have the version written out instead (`current`). The build writes its own
 * version in place of either in the fork's checkout.
 */
export function withVersion(pom, version, current = null) {
  const out = pom.replaceAll('${revision}', version);
  if (!current || current.includes('$')) return out;
  // Only Forge's own version: in <parent> and as the root project's version. A dependency may
  // have the same number (slf4j 2.0.16 beside Forge 2.0.16).
  const from = `<version>${current}</version>`, to = `<version>${version}</version>`;
  const esc = current.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return out.replace(/<parent>[\s\S]*?<\/parent>/g, b => b.replace(from, to))
    .replace(new RegExp(`(<artifactId>forge</artifactId>(?:(?!<version>)[\\s\\S])*?)<version>${esc}</version>`), `$1${to}`);
}

/** The root pom's own version as written (`${revision}` on Forge's main branch, `2.0.16` on a release tag). */
export function projectVersion(rootPom) {
  return /<artifactId>forge<\/artifactId>[\s\S]*?<version>([^<]+)<\/version>/.exec(rootPom)?.[1]?.trim() ?? null;
}

/** Forge's version code from its root pom (<versionCode>, else the project's own <version>). */
export function versionCode(rootPom) {
  const code = /<versionCode>([^<$]+)<\/versionCode>/.exec(rootPom)?.[1];
  if (code) return code.trim();
  const own = /<artifactId>forge<\/artifactId>[\s\S]*?<version>([^<$]+)<\/version>/.exec(rootPom)?.[1];
  if (own) return own.trim().replace(/-SNAPSHOT$/, '');
  throw new Error("Couldn't find Forge's version in the fork's pom.xml.");
}

/** Where fork builds live. */
export function forksDir(root, env = process.env) {
  return env.FORGE_ADAPTER_FORGE_FORKS || join(root, 'vendor/forge-forks');
}

/** A finished build's build.json, or null. */
export function readBuild(dir, id) {
  if (!id || id.includes('/') || id.includes('\\') || id.startsWith('.')) return null;
  try {
    const b = JSON.parse(readFileSync(join(dir, id, 'build.json'), 'utf8'));
    return b && b.version && b.commit ? { id, ...b } : null;
  } catch {
    return null;
  }
}

/** Every finished build. */
export function listBuilds(dir) {
  if (!existsSync(dir)) return [];
  return readdirSync(dir, { withFileTypes: true }).filter(d => d.isDirectory()).map(d => readBuild(dir, d.name)).filter(Boolean);
}

/**
 * How launch.mjs runs the adapter on a build: Maven's arguments and the environment to add.
 * The host compiles into the build's own folder against the build's own Maven repository, with
 * ~/.m2 behind it for everything else (Maven 3.9's maven.repo.local.tail, read-only).
 */
export function hostLaunch(dir, build, home = homedir()) {
  const at = join(dir, build.id);
  return {
    mvnArgs: [
      `-Dforge.version=${build.version}`,
      `-Dhost.build.dir=${join(at, 'host')}`,
      `-Dmaven.repo.local=${join(at, 'm2')}`,
      `-Dmaven.repo.local.tail=${join(home, '.m2', 'repository')}`,
    ],
    env: { FORGE_RES: join(at, 'forge', 'forge-gui', 'res') },
  };
}
