const CHECK_MS = 250;

/**
 * Baca ulang ukuran layar MuMu begitu HP tersambung dan berkala sesudahnya, karena MuMu bisa
 * berputar dari potret ke lanskap saat ML dibuka. Ditunda selama ada jari yang menempel.
 *
 * Setiap pembacaan menjalankan adb.exe dan menahan sentuhan serta gambar sebentar. Selama video menyala tidak perlu
 * berkala: scrcpy mengirim pengaturan decoder baru setiap kali layarnya berputar.
 */
export function watchScreenSize({ phones, emulator, everyMs = 5000 }) {
  let due = 0;
  let playing = false;
  let reading = false;
  const check = async () => {
    // Satu per satu: pembacaan lama yang selesai belakangan akan mengembalikan ukuran sebelum layarnya berputar.
    if (reading || !phones.connected || phones.activeTouches > 0 || performance.now() < due) return;
    reading = true;
    due = playing ? Infinity : performance.now() + everyMs;
    try {
      // Permintaan yang datang selama membaca membuat due menjadi 0, dan itu tidak boleh tertimpa.
      if (await emulator.refreshSize() === false) due = Math.min(due, performance.now() + everyMs);
    } finally {
      reading = false;
    }
  };
  const checkNow = () => {
    due = 0;
    check();
  };
  phones.on('connected', checkNow);
  phones.on('screen', checkNow);
  phones.on('video', (on) => {
    playing = on;
    due = 0;
  });
  return setInterval(check, CHECK_MS);
}

/**
 * Siapkan proses video selama HP tersambung dan tidak sedang menonton. Dimatikan begitu MuMu terputus, karena
 * sesi berikutnya menulis ulang berkas scrcpy-server yang dipakainya.
 *
 * Mengembalikan fungsi yang mengganti proses yang menunggu, untuk dipakai setelah pengaturan videonya berubah.
 */
export function keepVideoReady({ phones, emulator, standby }) {
  let playing = false;
  const update = () => {
    if (!phones.connected || !emulator.ready) standby.drop();
    else if (!playing) standby.prepare();
  };
  phones.on('connected', update);
  phones.on('disconnected', update);
  phones.on('video', (on) => {
    playing = on;
    update();
  });
  emulator.on('status', update);
  return () => {
    standby.drop();
    update();
  };
}

/** Ikuti keyboard di MuMu hanya selama ada HP yang bisa memakainya. */
export function watchKeyboard({ phones, emulator, keyboard }) {
  const update = () => {
    if (phones.connected && emulator.ready) keyboard.start();
    else keyboard.stop();
  };
  phones.on('connected', update);
  phones.on('disconnected', update);
  emulator.on('status', update);
}

/** HP dilepas dulu, supaya pesan angkat masuk ke soket MuMu sebelum soket itu ditutup. */
export async function shutdown({ phones, emulator, cable, standby, keyboard }) {
  await phones.close();
  keyboard?.stop();
  await Promise.all([emulator.stop(), cable?.close(), standby?.drop()]);
}
