import { EventEmitter, once } from 'node:events';
import net from 'node:net';

/** Meniru adb dan scrcpy-server: menutup beberapa koneksi pertama, lalu mengirim 1 + 64 byte. */
export class FakeAdb {
  serial = 'emulator-5554';
  size = { width: 1920, height: 1080 };
  calls = [];
  refuseFirst = 2;
  sockets = [];
  received = Buffer.alloc(0);
  afterGreeting = Buffer.alloc(0);

  constructor() {
    this.device = net.createServer((socket) => {
      socket.on('error', () => {});
      if (this.refuseFirst > 0) {
        this.refuseFirst -= 1;
        socket.destroy();
        return;
      }
      this.sockets.push(socket);
      socket.on('data', (chunk) => {
        this.received = Buffer.concat([this.received, chunk]);
      });
      socket.write(Buffer.alloc(1));
      // Digabung, supaya terlihat kalau byte setelah nama perangkat ikut terbuang.
      socket.write(Buffer.concat([Buffer.alloc(64, 'MuMu'), this.afterGreeting]));
    });
  }

  async startServer() {}

  async connect() {
    this.calls.push('connect');
    if (this.connectError) throw new Error(this.connectError);
  }

  async displaySize() {
    return this.size;
  }

  async push(local, remote) {
    this.calls.push(`push ${local} ${remote}`);
  }

  async forward(name) {
    this.calls.push(`forward ${name}`);
    return this.device.address().port;
  }

  async removeForward() {
    this.calls.push('removeForward');
    await this.duringRemoveForward?.();
  }

  spawnShell(args) {
    this.shellArgs = args;
    this.process = Object.assign(new EventEmitter(), {
      stdout: new EventEmitter(),
      stderr: new EventEmitter(),
      kill: () => {
        this.killed = true;
      },
    });
    if (this.crash) {
      setTimeout(() => {
        this.process.stderr.emit('data', this.crash);
        this.process.emit('exit', 1);
      }, 10);
    }
    return this.process;
  }

  async screencap() {
    return Buffer.from('89504e47', 'hex');
  }

  async listen() {
    this.device.listen(0, '127.0.0.1');
    await once(this.device, 'listening');
  }

  /** Pesan sentuh yang diterima, dalam bentuk [aksi, id, x, y]. */
  get touches() {
    const messages = [];
    for (let at = 0; at + 32 <= this.received.length; at += 32) {
      const m = this.received.subarray(at, at + 32);
      messages.push([m[1], Number(m.readBigUInt64BE(2)), m.readInt32BE(10), m.readInt32BE(14)]);
    }
    return messages;
  }
}
