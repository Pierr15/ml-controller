import { execFile } from 'node:child_process';
import os from 'node:os';

import { PROTOCOL_VERSION } from './phone-protocol.js';

const KINDS = ['usb', 'debug', 'hotspot', 'wifi', 'lan', 'virtual'];
const MAX_ALTERNATIVES = 3; // supaya QR tetap renggang dan mudah dipindai

export const KIND_LABEL = {
  usb: 'USB tethering',
  debug: 'USB debugging',
  hotspot: 'hotspot PC',
  wifi: 'WiFi',
  lan: 'LAN',
  virtual: 'adaptor virtual',
};

export function classifyAdapter(name, description = '', address = '') {
  if (address === '192.168.137.1') return 'hotspot'; // alamat tetap Mobile hotspot Windows
  const text = `${name} ${description}`;
  if (/virtual|vmware|hyper-v|vethernet|vpn|\btap\b|wintun|wireguard|tailscale|zerotier|bluetooth|loopback/i.test(text)) {
    return 'virtual';
  }
  if (/remote ndis|rndis|usbncm|\bncm\b|tether|android/i.test(text)) return 'usb';
  if (/wi-?fi|wireless|wlan|802\.11/i.test(text)) return 'wifi';
  return 'lan';
}

/**
 * Alamat IPv4 PC ini, yang paling cocok untuk HP lebih dulu. Adaptor virtual hanya dipakai
 * kalau tidak ada yang lain.
 */
export function listAddresses(descriptions = new Map(), interfaces = os.networkInterfaces()) {
  const all = Object.entries(interfaces).flatMap(([name, entries]) => entries
    .filter((entry) => entry.family === 'IPv4' && !entry.internal && !entry.address.startsWith('169.254.'))
    .map(({ address }) => ({ address, name, kind: classifyAdapter(name, descriptions.get(name), address) })));
  const real = all.filter((entry) => entry.kind !== 'virtual');
  return sortAddresses(real.length > 0 ? real : all);
}

/** Kabel lebih dulu, karena delay-nya paling stabil. */
export function sortAddresses(addresses) {
  return addresses.toSorted((a, b) => KINDS.indexOf(a.kind) - KINDS.indexOf(b.kind));
}

/** Nama perangkat keras tiap adaptor. Windows hanya memberi "Ethernet 5" lewat os.networkInterfaces(). */
export function readAdapterDescriptions() {
  if (process.platform !== 'win32') return Promise.resolve(new Map());
  const script = '[Console]::OutputEncoding=[Text.Encoding]::UTF8;'
    + 'ConvertTo-Json -Compress @(Get-NetAdapter | Select-Object Name,InterfaceDescription)';
  return new Promise((resolve) => {
    execFile('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command', script],
      { timeout: 15_000, windowsHide: true }, (error, stdout) => {
        try {
          if (error) throw error;
          resolve(new Map(JSON.parse(stdout).map((item) => [item.Name, item.InterfaceDescription])));
        } catch {
          resolve(new Map());
        }
      });
  });
}

/** Teks QR: alamat WebSocket + kode sesi, ditambah alamat cadangan milik PC yang sama. */
export function pairingUrl(addresses, port, code) {
  const [first, ...rest] = addresses.map((entry) => entry.address);
  const others = rest.slice(0, MAX_ALTERNATIVES);
  const url = `ws://${first}:${port}/?v=${PROTOCOL_VERSION}&kode=${code}`;
  return others.length > 0 ? `${url}&lain=${others.join(',')}` : url;
}
