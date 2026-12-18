// Running npm and Maven from our scripts on every platform.
//
// On Windows, npm and mvn are .cmd scripts. Node runs a .cmd only through the shell (it refuses
// otherwise since its 2024 security fix), and the shell takes one command line, so each argument
// is quoted for cmd.exe. Elsewhere the command runs as it is.
import { execFileSync, spawn } from 'node:child_process';

const SCRIPTS = ['npm', 'mvn'];

/** The file, arguments and shell option for running a command on this platform. */
export function command(name, args, platform = process.platform) {
  if (platform !== 'win32' || !SCRIPTS.includes(name)) return { file: name, args, shell: false };
  const quote = a => (a === '' || /[\s"&|<>^()%!]/.test(a) ? `"${a.replace(/"/g, '""')}"` : a);
  return { file: `${name}.cmd`, args: args.map(quote), shell: true };
}

/** execFileSync for npm, mvn and anything else. */
export function execSync(name, args, opts = {}) {
  const c = command(name, args);
  return execFileSync(c.file, c.args, { ...opts, shell: c.shell });
}

/** spawn for npm, mvn and anything else. */
export function spawnCommand(name, args, opts = {}) {
  const c = command(name, args);
  return spawn(c.file, c.args, { ...opts, shell: c.shell });
}

/**
 * Stops a child and what it started. On Windows a signal ends only the process it is sent to,
 * which for mvn is the shell, not the Java under it, so taskkill ends the whole tree there.
 */
export function stopTree(child, platform = process.platform) {
  if (child.exitCode !== null || child.signalCode !== null) return;
  if (platform === 'win32') spawn('taskkill', ['/pid', String(child.pid), '/T', '/F'], { stdio: 'ignore' });
  else child.kill('SIGTERM');
}
