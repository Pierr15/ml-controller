import { execFile, spawn } from 'node:child_process';
import { existsSync } from 'node:fs';
import path from 'node:path';

const PNG_SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

export class Adb {
  #starting = null;

  constructor(exe, serial) {
    this.exe = exe;
    this.serial = serial;
  }

  /**
   * Hidupkan daemon adb tanpa pipa. Daemon bisa mewarisi stdout pemanggilnya, dan execFile
   * akan menunggu pipa itu tertutup, yaitu selama daemon hidup. Pemanggil yang bersamaan menunggu
   * proses yang sama.
   */
  startServer() {
    this.#starting ??= this.#spawnDaemon().finally(() => {
      this.#starting = null;
    });
    return this.#starting;
  }

  /** Matikan daemon adb, lalu hidupkan lagi. Semua yang memakainya terputus, termasuk MuMu dan program lain di PC. */
  async restartServer() {
    await this.#starting?.catch(() => {});
    this.#starting ??= this.#spawnDaemon('kill-server')
      .catch(() => {}) // daemon yang sudah mati tidak perlu dimatikan
      .then(() => this.#spawnDaemon())
      .finally(() => {
        this.#starting = null;
      });
    return this.#starting;
  }

  #spawnDaemon(command = 'start-server') {
    return new Promise((resolve, reject) => {
      const child = spawn(this.exe, [command], { stdio: 'ignore', windowsHide: true, timeout: 15_000 });
      child.once('error', reject);
      child.once('exit', (code) => {
        if (code === 0) resolve();
        else reject(new Error(`adb ${command} gagal (kode ${code})`));
      });
    });
  }

  run(args, { timeout = 10_000, encoding = 'utf8', maxBuffer = 16 * 1024 * 1024 } = {}) {
    return new Promise((resolve, reject) => {
      const options = { timeout, encoding, maxBuffer, windowsHide: true };
      execFile(this.exe, args, options, (error, stdout, stderr) => {
        if (!error) {
          resolve(stdout);
        } else if (error.killed) {
          const late = new Error(`adb ${args.join(' ')} tidak selesai dalam ${timeout / 1000} detik`);
          reject(Object.assign(late, { timedOut: true }));
        } else {
          reject(new Error(String(stderr).trim() || String(stdout).trim() || error.message));
        }
      });
    });
  }

  device(args, options) {
    return this.run(['-s', this.serial, ...args], options);
  }

  /** Sambungkan ke emulator dan pastikan statusnya "device". */
  async connect() {
    await this.#connectTcp();
    let state = await this.#state();
    if (/offline/.test(state)) {
      // Sisa sambungan lama, misalnya setelah MuMu dimulai ulang.
      await this.run(['disconnect', this.serial]).catch(() => {});
      await this.#connectTcp();
      state = await this.#state();
    }
    if (state !== 'device') throw new Error(`ADB ${this.serial} belum siap: ${state}`);
  }

  async #connectTcp() {
    if (!this.serial.includes(':')) return;
    let out;
    try {
      out = (await this.run(['connect', this.serial])).trim();
    } catch (error) {
      // Port MuMu sudah terbuka sejak awal booting, tapi ADB di dalamnya baru menjawab belakangan.
      throw error.timedOut ? new Error('MuMu masih booting, menunggu ADB-nya siap') : error;
    }
    // "adb connect" keluar dengan kode 0 walaupun gagal, jadi teksnya yang diperiksa.
    if (!/^(already )?connected to /m.test(out)) throw new Error(out);
  }

  async #state() {
    try {
      return (await this.device(['get-state'])).trim();
    } catch (error) {
      return error.message;
    }
  }

  push(local, remote) {
    return this.device(['push', local, remote]);
  }

  /** Teruskan port lokal bebas ke soket abstract di emulator. Mengembalikan nomor port. */
  async forward(socketName) {
    const out = await this.device(['forward', 'tcp:0', `localabstract:${socketName}`]);
    const port = Number(out.trim());
    if (!port) throw new Error(`adb forward tidak memberi nomor port: ${out.trim()}`);
    return port;
  }

  removeForward(port) {
    return this.device(['forward', '--remove', `tcp:${port}`]);
  }

  spawnShell(args) {
    return spawn(this.exe, ['-s', this.serial, 'shell', ...args], {
      stdio: ['ignore', 'pipe', 'pipe'],
      windowsHide: true,
    });
  }

  /** Ukuran layar utama sesuai rotasi saat ini. */
  async displaySize() {
    const size = parseDisplaySize(await this.device(['shell', 'dumpsys', 'window', 'displays']));
    if (!size) throw new Error('Ukuran layar MuMu tidak terbaca');
    return size;
  }

  async screencap() {
    const raw = await this.device(['exec-out', 'screencap', '-p'], {
      encoding: 'buffer',
      maxBuffer: 64 * 1024 * 1024,
      timeout: 15_000,
    });
    return trimToPng(raw);
  }
}

/** Baca "cur=LxT" milik layar 0 dari keluaran "dumpsys window displays". */
export function parseDisplaySize(dump) {
  const displays = dump.split(/^\s*Display: mDisplayId=/m);
  const main = displays.find((part) => /^0\b/.test(part)) ?? dump;
  const match = main.match(/\bcur=(\d+)x(\d+)/);
  return match ? { width: Number(match[1]), height: Number(match[2]) } : null;
}

/** exec-out menggabungkan stderr, jadi peringatan screencap bisa muncul sebelum data PNG. */
export function trimToPng(raw) {
  const start = raw.indexOf(PNG_SIGNATURE);
  if (start === -1) {
    throw new Error(`screencap gagal: ${raw.toString('utf8', 0, 200).trim() || 'tanpa keluaran'}`);
  }
  return raw.subarray(start);
}

export async function findAdb(configured) {
  if (configured) {
    if (!existsSync(configured)) throw new Error(`adbExe tidak ditemukan: ${configured}`);
    return configured;
  }

  const exe = process.platform === 'win32' ? 'adb.exe' : 'adb';
  const { ANDROID_HOME, ANDROID_SDK_ROOT, LOCALAPPDATA, PATH = '' } = process.env;
  const sdkFolders = [
    ANDROID_HOME,
    ANDROID_SDK_ROOT,
    LOCALAPPDATA && path.join(LOCALAPPDATA, 'Android', 'Sdk'),
  ].filter(Boolean);

  const found = [
    ...sdkFolders.map((dir) => path.join(dir, 'platform-tools', exe)),
    ...PATH.split(path.delimiter).filter(Boolean).map((dir) => path.join(dir, exe)),
  ].find((file) => existsSync(file)) ?? (await findMumuAdb());

  if (!found) {
    throw new Error('adb.exe tidak ditemukan. Isi "adbExe" di server/config.json, misalnya '
      + '"D:\\\\Program Files\\\\Netease\\\\MuMuPlayer\\\\nx_main\\\\adb.exe"');
  }
  return found;
}

/** MuMu membawa adb.exe sendiri; lokasinya diambil dari daftar program Windows. */
async function findMumuAdb() {
  if (process.platform !== 'win32') return undefined;
  const uninstall = 'SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall';
  const outputs = await Promise.all(['HKLM', 'HKCU'].map((root) => new Promise((resolve) => {
    execFile('reg.exe', ['query', `${root}\\${uninstall}`, '/s', '/v', 'InstallLocation'],
      { windowsHide: true, maxBuffer: 4 * 1024 * 1024 }, (_error, stdout) => resolve(stdout ?? ''));
  })));

  return outputs.join('\n').split(/\r?\n/)
    .map((line) => line.match(/InstallLocation\s+REG_SZ\s+(.*MuMu.*)$/i)?.[1].trim())
    .filter(Boolean)
    .flatMap((dir) => ['nx_main', 'shell'].map((sub) => path.join(dir, sub, 'adb.exe')))
    .find((file) => existsSync(file));
}
