// Pesan biner HP ↔ PC. Penjelasan lengkap ada di docs/protokol.md.

import { ACTION_MOVE, MAX_POINTERS } from './scrcpy-protocol.js';

export const PROTOCOL_VERSION = 1;

const OP_TOUCH = 0x01;
const OP_RELEASE_ALL = 0x02;
const OP_PING = 0x03;
const OP_PONG = 0x83;
const OP_SCREENSHOT = 0x84;
const OP_VIDEO = 0x85;

const VIDEO_KEY = 0x01;
const VIDEO_CONFIG = 0x02;

const TOUCH_ITEM_SIZE = 6;
const PING_TOKEN_SIZE = 8;
const MAX_TOUCH_ID = 31;

export const MAX_FRAME_SIZE = 1024;

/** Mengembalikan null kalau isinya tidak sesuai protokol. */
export function decodeFrame(buf) {
  if (buf.length === 0) return null;

  switch (buf[0]) {
    case OP_TOUCH:
      return decodeTouch(buf);
    case OP_RELEASE_ALL:
      return buf.length === 1 ? { op: 'release' } : null;
    case OP_PING:
      return buf.length === 1 + PING_TOKEN_SIZE ? { op: 'ping', token: buf.subarray(1) } : null;
    default:
      return null;
  }
}

function decodeTouch(buf) {
  const count = buf[1];
  if (!count || count > MAX_POINTERS || buf.length !== 2 + count * TOUCH_ITEM_SIZE) return null;

  const items = [];
  for (let at = 2; at < buf.length; at += TOUCH_ITEM_SIZE) {
    const action = buf[at];
    const id = buf[at + 1];
    if (action > ACTION_MOVE || id > MAX_TOUCH_ID) return null;
    items.push({ action, id, x: buf.readUInt16BE(at + 2), y: buf.readUInt16BE(at + 4) });
  }
  return { op: 'touch', items };
}

export function encodePong(token) {
  return Buffer.concat([Buffer.from([OP_PONG]), token]);
}

export function encodeScreenshot(png) {
  return Buffer.concat([Buffer.from([OP_SCREENSHOT]), png]);
}

export function encodeVideo({ config, key, data }) {
  const flags = (key ? VIDEO_KEY : 0) | (config ? VIDEO_CONFIG : 0);
  return Buffer.concat([Buffer.from([OP_VIDEO, flags]), data]);
}
