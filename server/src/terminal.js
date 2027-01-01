import { encode } from 'uqr';

import { KIND_LABEL } from './network.js';

const INK = '\x1b[30;107m'; // hitam di atas putih terang, tidak tergantung tema terminal
const RESET = '\x1b[0m';

/** QR dari setengah blok: satu karakter memuat dua modul, jadi bentuknya tetap persegi. */
export function renderQr(text) {
  const { data } = encode(text, { ecc: 'L', border: 2 });
  const lines = [];
  for (let y = 0; y < data.length; y += 2) {
    const upper = data[y];
    const lower = data[y + 1] ?? [];
    const cells = upper.map((top, x) => {
      const bottom = lower[x] ?? false;
      if (top && bottom) return '█';
      if (top) return '▀';
      return bottom ? '▄' : ' ';
    });
    lines.push(`  ${INK}${cells.join('')}${RESET}`);
  }
  return lines.join('\n');
}

export function renderPairing({ url, addresses, port, code }) {
  const rows = addresses.map(({ address, kind }, i) => {
    const title = i === 0 ? 'Alamat' : '';
    return `  ${title.padEnd(8)}${`${address}:${port}`.padEnd(23)}${KIND_LABEL[kind]}`;
  });
  return [
    '',
    renderQr(url),
    '',
    ...rows,
    `  ${'Kode'.padEnd(8)}${code}`,
    '',
    ...(addresses.some(({ kind }) => kind === 'debug') ? ['  Lewat kabel, cukup tekan Kabel USB di HP.'] : []),
    '  Ketik alamat dan kode di aplikasi ML Controller, atau pindai QR.',
    '  Ctrl+C untuk berhenti.',
    '',
  ].join('\n');
}

export function log(message) {
  const time = new Date().toTimeString().slice(0, 8);
  console.log(`  ${time}  ${message}`);
}
