/**
 * Membuat pemasang Windows: node build.mjs [--tanpa-pemasang]
 *
 * Perlu .NET SDK 9 dan Inno Setup 6.5.2 atau lebih baru, serta APK rilis yang sudah dibangun di folder android. Hasilnya
 * dist/ML-Controller-<versi>.exe, dan isinya sebelum dibungkus ada di dist/isi. node.exe yang ikut dibungkus adalah
 * yang menjalankan skrip ini.
 */
import { execFileSync } from 'node:child_process';
import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, statSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.dirname(HERE);
const OUT = path.join(HERE, 'dist');
const APP = path.join(OUT, 'isi');

const read = (...parts) => readFileSync(path.join(ROOT, ...parts), 'utf8');

/** Jendela, server, dan aplikasi HP dirilis bersama, jadi versinya harus sama. */
function readVersion() {
  const versions = {
    'desktop/MlController.csproj': read('desktop', 'MlController.csproj').match(/<Version>(.+?)<\/Version>/)?.[1],
    'server/package.json': JSON.parse(read('server', 'package.json')).version,
    'android/app/build.gradle.kts': read('android', 'app', 'build.gradle.kts').match(/versionName = "(.+?)"/)?.[1],
  };
  const [version] = Object.values(versions);
  if (new Set(Object.values(versions)).size !== 1) {
    throw new Error(`Versinya belum sama:\n${Object.entries(versions).map(([file, v]) => `  ${file}: ${v}`).join('\n')}`);
  }
  return version;
}

/** Nama versi yang benar-benar tertulis di APK, dari berkas keterangan buatan Gradle. */
function findApk(version) {
  const folder = path.join(ROOT, 'android', 'app', 'build', 'outputs', 'apk', 'release');
  const about = path.join(folder, 'output-metadata.json');
  if (!existsSync(about)) throw new Error('APK rilis belum ada. Jalankan "gradlew assembleRelease" di folder android');
  const [apk] = JSON.parse(readFileSync(about, 'utf8')).elements;
  if (apk.versionName !== version) throw new Error(`APK-nya masih versi ${apk.versionName}. Bangun ulang di folder android`);
  return path.join(folder, apk.outputFile);
}

function findInnoSetup() {
  const { LOCALAPPDATA = '', ProgramFiles = '', 'ProgramFiles(x86)': x86 = '' } = process.env;
  const found = [path.join(LOCALAPPDATA, 'Programs'), x86, ProgramFiles]
    .map((folder) => path.join(folder, 'Inno Setup 6', 'ISCC.exe')).find((file) => existsSync(file));
  if (!found) throw new Error('Inno Setup 6 belum terpasang. Pasang versi 6.5.2 atau lebih baru dengan "winget install JRSoftware.InnoSetup"');
  return found;
}

function copyLicenses(to) {
  const files = {
    'ML Controller.txt': ['LICENSE'],
    'Node.js.txt': ['desktop', 'licenses', 'Node.js.txt'],
    'ws.txt': ['server', 'node_modules', 'ws', 'LICENSE'],
    'uqr.txt': ['server', 'node_modules', 'uqr', 'LICENSE'],
    'scrcpy.txt': ['server', 'vendor', 'LICENSE-scrcpy.txt'],
    'Outfit.txt': ['android', 'licenses', 'Outfit-OFL.txt'],
    'IBM Plex.txt': ['android', 'licenses', 'IBM-Plex-OFL.txt'],
    'Lucide.txt': ['android', 'licenses', 'lucide-ISC.txt'],
    'Pustaka Android.txt': ['desktop', 'licenses', 'Pustaka-Android.txt'],
    'Inno Setup.txt': ['desktop', 'licenses', 'Inno-Setup.txt'],
  };
  for (const [name, parts] of Object.entries(files)) cpSync(path.join(ROOT, ...parts), path.join(to, name));
}

const version = readVersion();
const apk = findApk(version);
if (process.platform !== 'win32' || process.arch !== 'x64') throw new Error('Jalankan dengan Node.js 64-bit di Windows');

execFileSync('dotnet', ['build', path.join(HERE, 'MlController.csproj'), '-c', 'Release', '-v', 'quiet', '--nologo'], { stdio: 'inherit' });

rmSync(APP, { recursive: true, force: true });
mkdirSync(path.join(APP, 'lisensi'), { recursive: true });
for (const file of ['ML Controller.exe', 'ML Controller.exe.config']) {
  cpSync(path.join(HERE, 'bin', 'Release', 'net48', file), path.join(APP, file));
}
for (const item of ['src', 'vendor', 'package.json']) cpSync(path.join(ROOT, 'server', item), path.join(APP, 'server', item), { recursive: true });
for (const name of Object.keys(JSON.parse(read('server', 'package.json')).dependencies)) {
  cpSync(path.join(ROOT, 'server', 'node_modules', name), path.join(APP, 'server', 'node_modules', name), { recursive: true });
}
cpSync(process.execPath, path.join(APP, 'server', 'node.exe'));
cpSync(apk, path.join(APP, 'hp', `ml-controller-${version}.apk`));
copyLicenses(path.join(APP, 'lisensi'));

if (process.argv.includes('--tanpa-pemasang')) {
  console.log(`Isi aplikasi ${version}: ${APP}`);
} else {
  execFileSync(findInnoSetup(), ['/Qp', `/DVersion=${version}`, `/DSource=${APP}`, `/O${OUT}`, path.join(HERE, 'installer', 'ml-controller.iss')], { stdio: 'inherit' });
  const installer = path.join(OUT, `ML-Controller-${version}.exe`);
  console.log(`${installer}, ${(statSync(installer).size / 1024 / 1024).toFixed(1)} MB`);
}
