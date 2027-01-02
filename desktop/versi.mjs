/**
 * Jendela, server, dan aplikasi HP dirilis bersama, jadi versinya harus sama. Dipakai build.mjs, dan bisa dijalankan
 * sendiri: node versi.mjs
 */
import { readFileSync, realpathSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = fileURLToPath(import.meta.url);
const ROOT = path.dirname(path.dirname(HERE));
const read = (...parts) => readFileSync(path.join(ROOT, ...parts), 'utf8');

export function readVersion() {
  const versions = {
    'desktop/MlController.csproj': read('desktop', 'MlController.csproj').match(/<Version>(.+?)<\/Version>/)?.[1],
    'server/package.json': JSON.parse(read('server', 'package.json')).version,
    'android/app/build.gradle.kts': read('android', 'app', 'build.gradle.kts').match(/versionName = "(.+?)"/)?.[1],
  };
  const [version] = Object.values(versions);
  if (!version || new Set(Object.values(versions)).size !== 1) {
    throw new Error(`Versinya belum sama:\n${Object.entries(versions).map(([file, v]) => `  ${file}: ${v ?? 'tidak ditemukan'}`).join('\n')}`);
  }
  return version;
}

// Lokasi aslinya yang dibandingkan: kalau dipanggil lewat symlink, skrip ini akan diam dan dikira lulus.
const real = realpathSync.native;
if (process.argv[1] && real(process.argv[1]) === real(HERE)) {
  try {
    console.log(`Versi ${readVersion()} di ketiga berkas`);
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
