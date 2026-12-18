// node --test scripts/forks.test.mjs
import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { buildId, checkFork, forksDir, forkVersion, hostLaunch, isCommit, listBuilds, projectVersion, readBuild, versionCode, withVersion } from './forks.mjs';

const commit = '3325dfa1c3b8db5ee67cc253ee393841d87c4b2c';

test('a fork is owner/name and a branch, tag or commit; master when none is given', () => {
  assert.deepEqual(checkFork('drowsyprof/forge', ''), { repo: 'drowsyprof/forge', ref: 'master' });
  assert.deepEqual(checkFork(' Rensen3/forge.git ', 'augment'), { repo: 'Rensen3/forge', ref: 'augment' });
  assert.deepEqual(checkFork('a/b', 'feature/x-1'), { repo: 'a/b', ref: 'feature/x-1' });
  for (const [repo, ref] of [['forge', 'master'], ['a/b/c', 'master'], ['a/..', 'master'], ['a/b', '-x'], ['a/b', 'x..y'], ['a/b', 'x;rm'], ['a/b', 'x/'], ['-a/b', 'master']]) {
    assert.throws(() => checkFork(repo, ref), undefined, `${repo} ${ref}`);
  }
});

test('builds are named by fork and commit, and installed as their own version', () => {
  assert.equal(buildId('drowsyprof/forge', commit), 'drowsyprof__forge__3325dfa1c3b8');
  assert.equal(forkVersion('2.0.17', commit), '2.0.17-3325dfa1c3b8');
  assert.ok(isCommit(commit));
  assert.ok(!isCommit('master'));
  assert.ok(!isCommit(commit.slice(0, 12)));
});

test("the fork's version replaces ${revision} on Forge's main branch", () => {
  const pom = '<artifactId>forge</artifactId>\n<packaging>pom</packaging>\n<version>${revision}</version>\n<properties><versionCode>2.0.17</versionCode><revision>${versionCode}${snapshotName}</revision></properties>';
  assert.equal(versionCode(pom), '2.0.17');
  assert.equal(projectVersion(pom), '${revision}');
  const out = withVersion(pom, '2.0.17-x', projectVersion(pom));
  assert.ok(out.includes('<version>2.0.17-x</version>'));
  assert.ok(!out.includes('<version>${revision}</version>'));
});

test("the fork's version replaces a release tag's written-out version, and not other versions", () => {
  const root = '<artifactId>forge</artifactId>\n<name>Forge Parent</name>\n<version>2.0.16</version>\n<versionCode>2.0.16</versionCode>';
  const module = '<parent><artifactId>forge</artifactId><groupId>forge</groupId><version>2.0.16</version></parent>\n<dependency><artifactId>gson</artifactId><version>2.11.0</version></dependency>';
  assert.equal(projectVersion(root), '2.0.16');
  const out = withVersion(module, '2.0.16-x', '2.0.16');
  assert.ok(out.includes('<parent><artifactId>forge</artifactId><groupId>forge</groupId><version>2.0.16-x</version></parent>'));
  assert.ok(out.includes('<version>2.11.0</version>'));
  const rooted = withVersion(root + '\n<dependency><artifactId>slf4j-api</artifactId><version>2.0.16</version></dependency>', '2.0.16-x', '2.0.16');
  assert.ok(rooted.includes('<name>Forge Parent</name>\n<version>2.0.16-x</version>'));
  assert.ok(rooted.includes('<artifactId>slf4j-api</artifactId><version>2.0.16</version>'), 'a dependency with the same number keeps it');
});

test('a finished build has its build.json; anything else is not a build', () => {
  const dir = mkdtempSync(join(tmpdir(), 'adapter-forks-'));
  const id = buildId('drowsyprof/forge', commit);
  mkdirSync(join(dir, id));
  assert.equal(readBuild(dir, id), null, 'a build without build.json is unfinished');
  writeFileSync(join(dir, id, 'build.json'), JSON.stringify({ repo: 'drowsyprof/forge', ref: 'master', commit, version: '2.0.17-3325dfa1c3b8' }));
  assert.equal(readBuild(dir, id).version, '2.0.17-3325dfa1c3b8');
  assert.equal(listBuilds(dir).length, 1);
  assert.equal(readBuild(dir, '../elsewhere'), null);
});

test("the host runs on a build from the build's own folders", () => {
  const dir = '/forks';
  const l = hostLaunch(dir, { id: 'a__b__123456789abc', version: '2.0.17-123456789abc' }, '/home/me');
  assert.deepEqual(l.mvnArgs, [
    '-Dforge.version=2.0.17-123456789abc',
    `-Dhost.build.dir=${join(dir, 'a__b__123456789abc', 'host')}`,
    `-Dmaven.repo.local=${join(dir, 'a__b__123456789abc', 'm2')}`,
    `-Dmaven.repo.local.tail=${join('/home/me', '.m2', 'repository')}`,
  ]);
  assert.equal(l.env.FORGE_RES, join(dir, 'a__b__123456789abc', 'forge', 'forge-gui', 'res'));
  assert.equal(forksDir('/repo', {}), join('/repo', 'vendor/forge-forks'));
  assert.equal(forksDir('/repo', { FORGE_ADAPTER_FORGE_FORKS: '/x' }), '/x');
});
