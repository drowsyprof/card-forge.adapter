// Runs the Forge adapter on its own: builds Forge if it isn't built, then serves Forge on PORT
// (default 7171). An app connects to ws://localhost:PORT/ws.
//
//   node scripts/start.mjs [--build <id>]     (or: npm start)
//
// --build runs it on a fork's build (build-fork.mjs, docs/forge-forks.md) in place of the pinned Forge. The adapter's
// FORGE_ADAPTER_* settings pass through (README, Folders and Overlays). FORGE_JAVA_HOME picks the JDK.
import { spawnCommand, stopTree } from './commands.mjs';
import { FORKS_DIR, adapterCommand, checkTools, ensureForge, isListeningLine, listening } from './launch.mjs';

const port = Number(process.env.PORT || 7171);
const at = process.argv.indexOf('--build');
const build = at > 0 ? process.argv[at + 1] : null;

function fail(message) {
  console.error(`\n${message}\n`);
  process.exit(1);
}

let env;
try { env = checkTools(); } catch (e) { fail(e.message); }
if (await listening(port)) fail(`Port ${port} is already in use. Stop what runs there, or set PORT to another number.`);
try { ensureForge(); } catch (e) { fail(e.message); }

let child = null;
let stopping = false;
const stop = () => { stopping = true; if (child) stopTree(child); };
process.on('SIGINT', stop);
process.on('SIGTERM', stop);

function run() {
  const c = adapterCommand({ port, env, build });
  if (build && !c.build) fail(`There is no finished build ${build} in ${FORKS_DIR}.`);
  console.log(`\n== Starting the Forge adapter on port ${port}${c.build ? ` (Forge ${c.build.repo} ${c.build.ref})` : ''}. Stop with Ctrl-C.`);
  child = spawnCommand(c.command, c.args, { cwd: c.cwd, env: c.env, stdio: ['ignore', 'pipe', 'inherit'] });
  let rest = '';
  child.stdout.setEncoding('utf8');
  child.stdout.on('data', chunk => {
    const lines = (rest + chunk).split('\n');
    rest = lines.pop();
    for (const line of lines) {
      process.stdout.write(line + '\n');
      if (isListeningLine(line)) console.log(`\nThe Forge adapter is ready: apps connect to ws://localhost:${port}/ws.\n`);
    }
  });
  child.once('exit', code => {
    console.log(`\nThe Forge adapter stopped${code ? ` (exit code ${code})` : ''}.`);
    process.exitCode = code ?? 0;
  });
}
run();
