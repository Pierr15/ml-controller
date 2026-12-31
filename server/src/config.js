import { readFileSync } from 'node:fs';
import { parseArgs } from 'node:util';

export const DEFAULTS = {
  adb: '127.0.0.1:16384',
  adbExe: '',
  port: 8765,
  videoSize: 960,
  videoFps: 60,
  videoLog: false,
};

export const USAGE = `
Pemakaian: npm start -- [pilihan]

  --adb <alamat>      alamat ADB MuMu (bawaan ${DEFAULTS.adb})
  --port <nomor>      port WebSocket untuk HP (bawaan ${DEFAULTS.port})
  --adb-exe <lokasi>  adb.exe yang dipakai (bawaan: dicari otomatis)
  --help              tampilkan bantuan ini

Nilai tetap bisa disimpan di server/config.json.
`;

/** Gabungkan nilai bawaan, config.json, lalu argumen baris perintah (yang terakhir menang). */
export function loadConfig(file, argv = []) {
  const { values } = parseArgs({
    args: argv,
    options: {
      adb: { type: 'string' },
      port: { type: 'string' },
      'adb-exe': { type: 'string' },
      help: { type: 'boolean' },
    },
  });

  const config = { ...DEFAULTS, ...readConfigFile(file) };
  if (values.adb !== undefined) config.adb = values.adb;
  if (values.port !== undefined) config.port = values.port;
  if (values['adb-exe'] !== undefined) config.adbExe = values['adb-exe'];

  return { ...checkConfig(config), help: Boolean(values.help) };
}

/** Kembalikan [config] kalau semua isinya masuk akal, atau gagal dengan pesan yang menyebut kuncinya. */
export function checkConfig(config) {
  config.port = Number(config.port);
  if (!Number.isInteger(config.port) || config.port < 1 || config.port > 65535) {
    throw new Error('port harus angka 1 sampai 65535');
  }
  if (typeof config.adb !== 'string' || !/^[\w.-]+(:\d{1,5})?$/.test(config.adb)) {
    throw new Error(`Alamat ADB tidak valid: ${config.adb}. Contoh: 127.0.0.1:16384`);
  }
  requireRange(config, 'videoSize', 320, 1920);
  requireRange(config, 'videoFps', 10, 60);
  if (typeof config.videoLog !== 'boolean') throw new Error('videoLog harus true atau false');
  return config;
}

function requireRange(config, key, min, max) {
  if (!Number.isInteger(config[key]) || config[key] < min || config[key] > max) {
    throw new Error(`${key} harus angka ${min} sampai ${max}`);
  }
}

function readConfigFile(file) {
  let text;
  try {
    text = readFileSync(file, 'utf8');
  } catch (error) {
    if (error.code === 'ENOENT') return {};
    throw error;
  }
  try {
    return JSON.parse(text.replace(/^\uFEFF/, '')); // Notepad bisa menambahkan BOM
  } catch (error) {
    throw new Error(`config.json tidak bisa dibaca: ${error.message}`);
  }
}
