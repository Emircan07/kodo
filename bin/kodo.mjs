#!/usr/bin/env node
// Opens Kōdo. On the first run, and after an update, it builds the app from its source.
import { spawn, spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { cpSync, existsSync, mkdirSync, openSync, readdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const app = fileURLToPath(new URL('..', import.meta.url));
const data = process.env.KODO_DATA ? resolve(process.env.KODO_DATA) : join(homedir(), 'kodo-data');
const build = join(data, 'build');
const jar = join(data, 'kodo.jar');
const log = join(data, 'kodo.log');
const marker = join(data, 'built.txt');
const address = `http://127.0.0.1:${process.env.KODO_PORT || 8322}`;
const windows = process.platform === 'win32';
const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', windows ? 'java.exe' : 'java') : 'java';

const say = (turkish, english) => (/^tr\b/i.test(Intl.DateTimeFormat().resolvedOptions().locale) ? turkish : english);
const stop = text => { console.error('\n' + text); process.exit(1); };

async function running() {
  try { return (await fetch(`${address}/actuator/health`, { signal: AbortSignal.timeout(2000) })).ok; } catch { return false; }
}
function openBrowser() {
  if (process.env.KODO_NO_BROWSER) return;
  const [command, ...args] = windows ? ['cmd', '/c', 'start', '', address] : [process.platform === 'darwin' ? 'open' : 'xdg-open', address];
  spawn(command, args, { stdio: 'ignore', detached: true }).on('error', () => {}).unref();
}
function requireJava() {
  const version = spawnSync(java, ['-version'], { encoding: 'utf8' });
  const major = Number(/version "(\d+)/.exec(version.stderr || '')?.[1]);
  if (!(major >= 25)) {
    stop(say('Java 25 veya üstü gerekli. Kurup yeni bir pencerede yeniden dene', 'Java 25 or later is required. Install it and try again in a new window')
      + (windows ? ':\n  winget install EclipseAdoptium.Temurin.25.JDK' : ': https://adoptium.net'));
  }
}
function sources() {
  const files = ['pom.xml', 'mvnw', 'mvnw.cmd'];
  for (const folder of ['.mvn', join('src', 'main')]) {
    for (const entry of readdirSync(join(app, folder), { recursive: true, withFileTypes: true })) {
      if (entry.isFile()) files.push(join(entry.parentPath, entry.name).slice(app.length));
    }
  }
  return files.sort();
}
function buildApp(files) {
  console.log(say('Kōdo hazırlanıyor. İlk seferde birkaç dakika sürer.', 'Preparing Kōdo. The first time takes a few minutes.'));
  rmSync(build, { recursive: true, force: true });
  mkdirSync(build, { recursive: true });
  for (const file of files) cpSync(join(app, file), join(build, file));
  const [command, ...args] = windows ? ['cmd', '/d', '/c', '.\\mvnw.cmd'] : ['sh', 'mvnw'];
  const result = spawnSync(command, [...args, '-q', '-B', '-Dmaven.test.skip=true', 'package'], {
    cwd: build, stdio: 'inherit',
    env: { ...process.env, MAVEN_OPTS: '--sun-misc-unsafe-memory-access=allow' } // Hides Lombok's warnings on newer Java.
  });
  if (result.status !== 0) stop(say('Kōdo hazırlanamadı. İnternetini kontrol edip yeniden dene.', 'Could not prepare Kōdo. Check your internet and try again.'));
  const built = readdirSync(join(build, 'target')).find(name => name.endsWith('.jar'));
  renameSync(join(build, 'target', built), jar);
  rmSync(build, { recursive: true, force: true });
}

if (await running()) {
  console.log(say(`Kōdo zaten açık: ${address}`, `Kōdo is already running: ${address}`));
  openBrowser();
  process.exit(0);
}
requireJava();
const files = sources();
const hash = createHash('sha256');
for (const file of files) hash.update(file).update(readFileSync(join(app, file)));
const wanted = hash.digest('hex');
if (!existsSync(jar) || !existsSync(marker) || readFileSync(marker, 'utf8') !== wanted) {
  buildApp(files);
  writeFileSync(marker, wanted);
}

console.log(say('Kōdo açılıyor…', 'Starting Kōdo…'));
const output = openSync(log, 'w');
const server = spawn(java, ['-jar', jar], { stdio: ['ignore', output, output], env: { ...process.env, KODO_DATA: data } });
let open = false;
server.on('exit', code => {
  if (!open) stop(say(`Kōdo açılamadı. Ayrıntılar: ${log}`, `Kōdo could not start. Details: ${log}`));
  process.exit(code ?? 0);
});
process.on('SIGINT', () => {}); // Ctrl+C also reaches the server; let it close the database first.
process.on('SIGTERM', () => server.kill('SIGTERM'));
while (!(await running())) await new Promise(done => setTimeout(done, 500));
open = true;
console.log(say(`\nKōdo çalışıyor: ${address}\nKapatmak için Ctrl+C. Kapalıyken botlar ve stoplar çalışmaz.`,
  `\nKōdo is running: ${address}\nPress Ctrl+C to stop. Bots and stops do not work while it is closed.`));
openBrowser();
