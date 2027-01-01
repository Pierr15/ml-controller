// Pesan kontrol scrcpy 3.3.4.
// Acuan: app/src/control_msg.c dan ControlMessageReader.java di tag v3.3.4.

export const SCRCPY_VERSION = '3.3.4';
export const SCRCPY_SHA256 = '8588238c9a5a00aa542906b6ec7e6d5541d9ffb9b5d0f6e1bc0e365e2303079e';

export const ACTION_DOWN = 0;
export const ACTION_UP = 1;
export const ACTION_MOVE = 2;
export const ACTION_CANCEL = 3; // hanya untuk membersihkan sisa sesi lama, lihat Emulator

export const MAX_POINTERS = 10; // PointersState.MAX_POINTERS
export const TOUCH_MESSAGE_SIZE = 32;

export const KEY_ENTER = 66; // KeyEvent.KEYCODE_ENTER
export const KEY_DELETE = 67; // KeyEvent.KEYCODE_DEL

const TYPE_INJECT_KEYCODE = 0;
const TYPE_INJECT_TEXT = 1;
const TYPE_INJECT_TOUCH_EVENT = 2;

export function encodeKey({ action, keycode, repeat = 0, metaState = 0 }) {
  const b = Buffer.allocUnsafe(14);
  b.writeUInt8(TYPE_INJECT_KEYCODE, 0);
  b.writeUInt8(action, 1);
  b.writeInt32BE(keycode, 2);
  b.writeInt32BE(repeat, 6);
  b.writeInt32BE(metaState, 10);
  return b;
}

/** Android mengubahnya menjadi ketukan keyboard, jadi hanya huruf yang ada di keyboard biasa yang masuk. */
export function encodeText(text) {
  const bytes = Buffer.from(text, 'utf8');
  const b = Buffer.allocUnsafe(5 + bytes.length);
  b.writeUInt8(TYPE_INJECT_TEXT, 0);
  b.writeUInt32BE(bytes.length, 1);
  bytes.copy(b, 5);
  return b;
}

export function encodeTouch({
  action, pointerId, x, y, width, height, pressure = 1, actionButton = 0, buttons = 0,
}) {
  const b = Buffer.allocUnsafe(TOUCH_MESSAGE_SIZE);
  b.writeUInt8(TYPE_INJECT_TOUCH_EVENT, 0);
  b.writeUInt8(action, 1);
  b.writeBigUInt64BE(BigInt(pointerId), 2);
  b.writeInt32BE(x, 10);
  b.writeInt32BE(y, 14);
  b.writeUInt16BE(width, 18);
  b.writeUInt16BE(height, 20);
  b.writeUInt16BE(pressure >= 1 ? 0xffff : Math.floor(pressure * 0x10000), 22);
  b.writeUInt32BE(actionButton, 24);
  b.writeUInt32BE(buttons, 28);
  return b;
}
