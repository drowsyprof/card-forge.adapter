# Running the adapter on a fork of Forge

The adapter runs on the pinned release of Forge (`forge-version.json`). It can also run on a build of any GitHub fork of Forge, at a branch, tag or commit: to play a fork's engine change, such as an open pull request, before Forge takes it in. To ship a change with the adapter, pin it to the fork instead (`forge-version.json`, and the README's "Build Forge").

It needs git, Maven 3.9 or newer and a Java 17 (or newer) JDK.

```bash
node scripts/build-fork.mjs --repo Card-Forge/forge --ref master
node scripts/start.mjs --build Card-Forge__forge__3325dfa1c3b8
```

An app's own launcher does the same with `launch.mjs`: `adapterCommand({ port, build })` gives the command that starts the adapter on a build, `FORKS_DIR` is where builds go, and `BUILD_FORK` is the build script. Forge runs in the adapter's own process, so moving to another build means stopping the adapter and starting it again on that build.

## How it works

- **Building.** `scripts/build-fork.mjs` finds the commit (`git ls-remote` for a branch or tag), fetches it shallow and sparse (the four modules the adapter uses), and installs those modules with Maven. Then it compiles the adapter against them. It prints `@@ {json}` lines for each step (`{ step, steps, label }`, then `{ done, id }` or `{ error }`), for an app that shows a progress bar. It takes a few minutes and about a gigabyte per build. Most of that is Forge's card scripts and `res/`. A commit already built finishes at once.
- **Kept apart.** Each build is one commit of one fork, in `vendor/forge-forks/<owner>__<name>__<commit12>/` (`FORGE_ADAPTER_FORGE_FORKS` to move it). It holds the checkout (`forge/`), its own Maven repository (`m2/`), and the adapter compiled against it (`host/`). `vendor/forge` and `~/.m2` are never written. The build's Maven repository is chained in front of `~/.m2`, which Maven 3.9's `maven.repo.local.tail` reads but never writes, so Forge's dependencies aren't downloaded again. Forge's modules are installed under a version of their own (`2.0.17-<commit12>`): the build writes it into the checkout's poms in place of `${revision}`, or in place of a release tag's written-out version. That matters for a second reason: Forge's main branch installs poms with `${revision}` unresolved, which a project depending on them can't read. `build.json` is written last. A folder without it is an unfinished build, which the next attempt reuses.
- **Starting.** `adapterCommand` runs the adapter on the build with `-Dforge.version`, `-Dhost.build.dir` (a `pom.xml` property, default `target/`) and the build's Maven repository, with `FORGE_RES` pointing at the build's `res/`. It takes as long as any start, with no rebuild. Overlays are laid over the fork's `res/` as over the pinned one's. A build id that isn't a finished build starts the pinned release.

The scripts' shared code is `scripts/forks.mjs`.

## What a fork needs

The host is written against the pinned Forge: it implements Forge's GUI interfaces and calls Forge's classes directly. A fork's build is only usable when the host compiles against it. The build's last step checks this and fails with the compiler's errors when it doesn't.

- A fork near the pinned commit works. The pin follows Forge's main branch (`forge-version.json`), so forks based on a recent main branch, such as pull requests to Forge, build.
- A fork much older or newer than the pin may not. When Forge changes what the host uses, move the pin to a commit near the fork's base (`forge-version.json` and `pom.xml`) and port the host to it. Forks of that base then build. Building against two Forge versions at once would mean reflection shims for every change in Forge's API, which doesn't scale.
- The pin moved from 2.0.16 to the main branch at `ef8103c8f1` for this reason: Forge had reworked Commander Draft's free commanders and partners, Planar Conquest's starting planeswalkers, and `IGuiGame.manipulateCardList`.
