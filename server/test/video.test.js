import assert from 'node:assert/strict';
import { once } from 'node:events';
import { test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';

import { LateWatch, VideoGate, VideoParser, VideoStandby, VideoStream, launchVideo } from '../src/video.js';
import { FakeAdb } from './fake-adb.js';

const HEADER = Buffer.from('68323634' + '00000500' + '000002d0', 'hex'); // h264, 1280×720

function packet(flags, hex) {
  const data = Buffer.from(hex, 'hex');
  const head = Buffer.alloc(12);
  head.writeBigUInt64BE((BigInt(flags) << 56n) | 123456n);
  head.writeUInt32BE(data.length, 8);
  return Buffer.concat([head, data]);
}

const STREAM = Buffer.concat([HEADER, packet(0x80, '6742'), packet(0x40, '6588aabb'), packet(0, '41')]);
const EXPECTED = [
  { config: true, key: false, hex: '6742' },
  { config: false, key: true, hex: '6588aabb' },
  { config: false, key: false, hex: '41' },
];
const flat = ({ config, key, data }) => ({ config, key, hex: data.toString('hex') });

test('paket utuh kembali, di mana pun alirannya terpotong', () => {
  for (let step = 1; step <= STREAM.length; step++) {
    const sizes = [];
    const packets = [];
    const parser = new VideoParser({ onSize: (s) => sizes.push(s), onPacket: (p) => packets.push(flat(p)) });
    for (let at = 0; at < STREAM.length; at += step) parser.push(STREAM.subarray(at, at + step));
    assert.deepEqual(sizes, [{ width: 1280, height: 720 }], `potongan ${step} byte`);
    assert.deepEqual(packets, EXPECTED, `potongan ${step} byte`);
  }
});

test('sendatan singkat tidak membuang gambar, sambungan yang tertinggal membuang sampai gambar kunci', () => {
  const packet = (kind) => ({ config: kind === 'atur', key: kind === 'kunci', data: Buffer.alloc(100) });
  const gate = new VideoGate(500);
  assert.equal(gate.admits(packet('kunci'), 0, 0), true);
  assert.equal(gate.admits(packet('biasa'), 100, 16), true);
  assert.equal(gate.admits(packet('biasa'), 200, 400), true, 'tertahan 0,4 detik masih dibiarkan');
  assert.equal(gate.admits(packet('biasa'), 0, 700), true, 'antrean yang sudah kosong tidak dihitung');

  assert.equal(gate.admits(packet('biasa'), 100, 1201), false, 'yang pertama tertahan lebih dari 0,5 detik');
  assert.equal(gate.admits(packet('biasa'), 0, 1210), false, 'bergantung pada gambar yang dibuang');
  assert.equal(gate.admits(packet('atur'), 0, 1211), true, 'pengaturan decoder tidak pernah dibuang');
  assert.equal(gate.admits(packet('kunci'), 100, 1720), false, 'antrean masih tertinggal');
  assert.equal(gate.admits(packet('kunci'), 0, 1730), true);
  assert.equal(gate.admits(packet('biasa'), 100, 1746), true);
});

test('gambar kunci tetap tiap detik, dan fps hanya dibatasi kalau di bawah 60', async () => {
  const optionsAt = async (fps) => {
    const adb = new FakeAdb();
    await adb.listen();
    await launchVideo({ adb, size: 960, fps });
    adb.device.close();
    return adb.shellArgs.join(' ');
  };
  assert.match(await optionsAt(60), /i-frame-interval:float=1,/);
  assert.doesNotMatch(await optionsAt(60), /max_fps/, 'pembatas 60 membuang gambar yang lebih baru');
  assert.match(await optionsAt(30), /max_fps=30 .*i-frame-interval:float=0\.5,/);
});

async function withStream(setup, use) {
  const adb = new FakeAdb();
  setup(adb);
  await adb.listen();
  const stream = new VideoStream(() => launchVideo({ adb, size: 1280, fps: 60 }));
  try {
    await use(adb, stream);
  } finally {
    stream.stop();
    for (const socket of adb.sockets) socket.destroy();
    adb.device.close();
  }
}

test('proses video terpisah tanpa kontrol; data yang menempel di jabat tangan tidak hilang', async () => {
  await withStream((adb) => { adb.afterGreeting = STREAM; }, async (adb, stream) => {
    const packets = [];
    stream.on('packet', (p) => packets.push(flat(p)));
    const size = once(stream, 'size', { signal: AbortSignal.timeout(2000) });
    stream.start();
    assert.deepEqual(await size, [{ width: 1280, height: 720 }]);
    while (packets.length < 3) await sleep(5);
    assert.deepEqual(packets, EXPECTED);
    for (const option of ['video=true', 'control=false', 'max_size=1280']) {
      assert.ok(adb.shellArgs.includes(option), option);
    }

    while (!adb.calls.includes('removeForward')) await sleep(5);
    await sleep(10);
    const end = once(stream, 'end', { signal: AbortSignal.timeout(2000) });
    stream.stop();
    assert.deepEqual(await end, [null]);
    assert.equal(adb.killed, true);
  });
});

test('alasan video berhenti dilaporkan', async () => {
  const reasonOf = async (setup, during = () => {}) => {
    let reason;
    await withStream(setup, async (adb, stream) => {
      const end = once(stream, 'end', { signal: AbortSignal.timeout(3000) });
      stream.start();
      await during(adb, stream);
      [reason] = await end;
      assert.equal(adb.killed, true);
    });
    return reason;
  };

  assert.equal(await reasonOf((adb) => { adb.afterGreeting = Buffer.from('00000001', 'hex'); }),
    'MuMu tidak bisa membuat video H.264');
  assert.equal(await reasonOf((adb) => { adb.afterGreeting = HEADER; }, async (adb, stream) => {
    await once(stream, 'size');
    await sleep(20);
    adb.sockets[0].destroy();
  }), 'Video dari MuMu terputus');
  assert.match(await reasonOf((adb) => {
    adb.refuseFirst = Infinity;
    adb.crash = 'java.io.IOException: encoder\n';
  }), /^scrcpy-server berhenti: .*encoder/);
});

test('dihentikan sebelum sempat tersambung', async () => {
  await withStream((adb) => { adb.refuseFirst = Infinity; }, async (adb, stream) => {
    const end = once(stream, 'end', { signal: AbortSignal.timeout(2000) });
    stream.start();
    await sleep(20);
    stream.stop();
    assert.deepEqual(await end, [null]);
    assert.equal(adb.killed, true);
  });
});

/** Proses palsu dengan catatan nasibnya. */
function fakeLaunches() {
  const made = [];
  const launch = async () => {
    const item = { alive: true, discarded: false, discard: async () => { item.discarded = true; } };
    made.push(item);
    return item;
  };
  return { made, launch };
}

test('proses video yang sudah disiapkan dipakai sekali, lalu yang berikutnya dibuat baru', async () => {
  const { made, launch } = fakeLaunches();
  const standby = new VideoStandby(launch);
  standby.prepare();
  standby.prepare();
  assert.equal(made.length, 1, 'cukup satu yang menunggu');
  assert.equal(await standby.take(), made[0]);
  assert.equal(await standby.take(), made[1]);
  assert.equal(made.length, 2);
});

test('proses yang mati atau gagal selagi menunggu diganti', async () => {
  const { made, launch } = fakeLaunches();
  const standby = new VideoStandby(launch);
  standby.prepare();
  await sleep(1);
  made[0].alive = false;
  assert.equal(await standby.take(), made[1]);
  assert.equal(made[0].discarded, true, 'penerusan portnya tidak boleh tertinggal');

  await standby.prepare();
  made[2].alive = false;
  await standby.prepare();
  assert.equal(made[2].discarded, true);
  assert.equal(await standby.take(), made[3], 'yang mati selagi menunggu diganti saat disiapkan lagi');

  let fail = true;
  const shaky = new VideoStandby(async () => {
    if (fail) throw new Error('adb forward gagal');
    return launch();
  });
  shaky.prepare();
  fail = false;
  assert.equal(await shaky.take(), made[4]);
});

test('proses yang tidak jadi dipakai dimatikan, juga kalau masih dijalankan', async () => {
  const { made, launch } = fakeLaunches();
  const standby = new VideoStandby(launch);
  standby.prepare();
  await standby.drop();
  assert.equal(made[0].discarded, true);
  await standby.drop();
  standby.prepare();
  assert.equal(made.length, 2, 'bisa disiapkan lagi sesudahnya');
});

test('proses yang menunggu sudah jalan tanpa disambung, dan penerusan portnya dihapus saat dibuang', async () => {
  const adb = new FakeAdb();
  await adb.listen();
  try {
    const launch = await launchVideo({ adb, size: 960, fps: 60 });
    assert.equal(launch.alive, true);
    assert.equal(adb.sockets.length, 0);
    assert.match(adb.shellArgs.at(-1), /video-qp-min:int=24/);
    await launch.discard();
    assert.equal(adb.killed, true);
    assert.equal(adb.calls.at(-1), 'removeForward');
    adb.process.emit('exit', 0);
    assert.equal(launch.alive, false);
  } finally {
    adb.device.close();
  }
});

test('waktu ambil gambar dibaca dalam milidetik, tanpa tanda di depannya', () => {
  const times = [];
  new VideoParser({ onSize: () => {}, onPacket: (p) => times.push(p.capturedAt) }).push(STREAM);
  assert.deepEqual(times, [123.456, 123.456, 123.456]);
});

test('gambar yang telat tapi tetap mulus dilaporkan sekali, setelah kembali normal', () => {
  const watch = new LateWatch();
  const seen = [];
  const play = (from, to, late) => {
    for (let t = from; t < to; t += 16) {
      const episode = watch.add(t, 5_000_000 + t + 20 + late);
      if (episode) seen.push(episode);
    }
  };
  play(0, 2000, 0);
  play(2000, 2160, 100);
  play(2160, 4000, 0);
  assert.deepEqual(seen, [], 'terlalu singkat untuk terasa');
  play(4000, 5600, 120);
  assert.deepEqual(seen, [], 'belum berakhir');
  play(5600, 6000, 0);
  assert.equal(seen.length, 1);
  assert.equal(Math.round(seen[0].worstMs), 120);
  assert.ok(seen[0].durationMs > 1300 && seen[0].durationMs < 1700, String(seen[0].durationMs));
});

test('selisih jam MuMu dan PC yang bergeser pelan tidak dianggap telat', () => {
  const watch = new LateWatch();
  for (let t = 0; t < 600_000; t += 16) assert.equal(watch.add(t, t * 1.0001), null);
});

test('keterlambatan panjang terus dilaporkan, juga yang belum selesai saat video dimatikan', () => {
  const watch = new LateWatch();
  const seen = [];
  for (let t = 0; t < 125_000; t += 16) {
    const episode = watch.add(t, t + (t < 5000 ? 20 : 220));
    if (episode) seen.push(episode);
  }
  assert.ok(seen.length >= 11, `${seen.length} laporan`);
  assert.ok(seen.every((e) => e.durationMs > 9000 && e.worstMs > 150));
  assert.ok(watch.end().durationMs > 300);
  assert.equal(watch.end(), null);
});

test('layar yang diam tidak dihitung sebagai keterlambatan', () => {
  const watch = new LateWatch();
  watch.add(0, 20);
  assert.equal(watch.add(16, 16 + 100), null);
  assert.equal(watch.add(20_000, 20_000 + 100), null, 'dua gambar telat dengan jeda di antaranya');
  assert.equal(watch.add(40_000, 40_000 + 20), null);
});

test('sebaran keterlambatan gambar bisa dibaca di akhir', () => {
  const watch = new LateWatch();
  assert.equal(watch.percentile(0.5), null);
  for (let i = 0; i < 1000; i++) watch.add(i * 16, i * 16 + 20 + (i % 50 === 49 ? 45 : i % 10 === 0 ? 0 : 4));
  assert.equal(watch.percentile(0.5), 4);
  assert.equal(watch.percentile(0.99), 45);
});
