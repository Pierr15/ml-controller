import { randomInt } from 'node:crypto';
import net from 'node:net';
import { setTimeout as sleep } from 'node:timers/promises';

import { SCRCPY_VERSION } from './scrcpy-protocol.js';

export const REMOTE_JAR = `/data/local/tmp/ml-controller-scrcpy-${SCRCPY_VERSION}.jar`;

const HANDSHAKE_SIZE = 1 + 64; // byte pembuka + nama perangkat (DesktopConnection.java)
const HANDSHAKE_ATTEMPTS = 100;
const HANDSHAKE_DELAY_MS = 100;

/**
 * Jalankan scrcpy-server di MuMu dan buka soket pertamanya. REMOTE_JAR harus sudah ada di sana.
 * [onData] menerima semua byte setelah jabat tangan. Pemanggil yang menutup soket dan mematikan proses.
 */
export async function openScrcpy({ adb, options, signal, onData }) {
  const launch = await launchScrcpy({ adb, options });
  return launch.connect({ signal, onData });
}

/** Jalankan scrcpy-server tanpa menyambung. Prosesnya diam menunggu sampai connect() atau discard(). */
export async function launchScrcpy({ adb, options }) {
  // scid membuat nama soket unik, jadi tidak bentrok dengan scrcpy lain di emulator yang sama.
  const scid = randomInt(0x7fffffff).toString(16).padStart(8, '0');
  const port = await adb.forward(`scrcpy_${scid}`);
  return new ScrcpyLaunch(adb, port, adb.spawnShell([
    `CLASSPATH=${REMOTE_JAR}`, 'app_process', '/', 'com.genymobile.scrcpy.Server', SCRCPY_VERSION,
    `scid=${scid}`, 'log_level=info', 'tunnel_forward=true', 'cleanup=false', ...options,
  ]));
}

class ScrcpyLaunch {
  #adb;
  #port;
  #server;
  #output = '';
  #exited = false;

  constructor(adb, port, server) {
    this.#adb = adb;
    this.#port = port;
    this.#server = server;
    const collect = (chunk) => {
      this.#output = (this.#output + chunk).slice(-2000);
    };
    server.stdout.on('data', collect);
    server.stderr.on('data', collect);
    server.once('error', (error) => {
      this.#output = error.message;
      this.#exited = true;
    });
    server.once('exit', () => {
      this.#exited = true;
    });
  }

  get alive() {
    return !this.#exited;
  }

  async connect({ signal, onData }) {
    let socket;
    try {
      socket = await this.#openSocket(signal, onData);
    } catch (error) {
      this.#server.kill();
      throw error;
    } finally {
      // Soket yang sudah terbuka tetap hidup setelah penerusan port dihapus.
      await this.#adb.removeForward(this.#port).catch(() => {});
    }
    if (signal.aborted) {
      socket.destroy();
      this.#server.kill();
      signal.throwIfAborted();
    }
    return { socket, server: this.#server };
  }

  async discard() {
    this.#server.kill();
    await this.#adb.removeForward(this.#port).catch(() => {});
  }

  /** adb menerima koneksi walaupun scrcpy-server belum siap, jadi tanda siapnya adalah data pertama. */
  async #openSocket(signal, onData) {
    for (let i = 0; i < HANDSHAKE_ATTEMPTS && !this.#exited; i++) {
      signal.throwIfAborted();
      const socket = await tryHandshake(this.#port, onData);
      if (socket) return socket;
      await sleep(HANDSHAKE_DELAY_MS);
    }

    const lines = this.#output.split('\n').map((line) => line.trim());
    const reason = lines.find((line) => /error|exception|does not match/i.test(line)) ?? lines.filter(Boolean).pop() ?? '';
    throw new Error(this.#exited ? `scrcpy-server berhenti: ${reason}` : 'scrcpy-server tidak menjawab');
  }
}

function tryHandshake(port, onData) {
  return new Promise((resolve) => {
    const socket = net.connect({ host: '127.0.0.1', port, noDelay: true });
    let greeting = Buffer.alloc(0);
    const fail = () => {
      socket.destroy();
      resolve(null);
    };
    const onGreeting = (chunk) => {
      greeting = Buffer.concat([greeting, chunk]);
      if (greeting.length < HANDSHAKE_SIZE) return;
      socket.off('data', onGreeting);
      socket.off('error', fail);
      socket.off('close', fail);
      socket.on('error', () => {}); // selalu diikuti "close"; tanpa pendengar, Node berhenti
      socket.on('data', onData);
      // Awal video bisa menempel di belakang jabat tangan.
      if (greeting.length > HANDSHAKE_SIZE) onData(greeting.subarray(HANDSHAKE_SIZE));
      resolve(socket);
    };
    socket.on('data', onGreeting);
    socket.once('error', fail);
    socket.once('close', fail);
  });
}
