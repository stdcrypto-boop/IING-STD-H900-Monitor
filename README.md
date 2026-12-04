# IING-STD WiFi Connect

Sambungkan HP ke **WIFI 2 STD**, lalu simpan password admin perangkat.
**CONNECT** menyambungkan penerima ke profil **05052005** yang sudah tersimpan.
**REFRESH STATUS** hanya membaca status. Aplikasi menampilkan hijau setelah
perangkat melaporkan status connect dan SSID yang tepat. Seusai CONNECT,
aplikasi membaca status beberapa kali dalam satu jendela konfirmasi pendek.
Tidak ada Auto Recovery, layanan, notifikasi, atau polling berkala.

Level baterai berasal dari respons perangkat. Jika hanya kode level
yang tersedia, aplikasi menampilkan level itu tanpa menaksir persentase.
Password admin tersimpan dengan AES-GCM menggunakan Android Keystore.
Aplikasi memakai jaringan Wi-Fi perangkat dengan gateway 192.168.0.1 meskipun
Android menggunakan data seluler untuk internet.

Versi 5.0 beridentitas paket baru agar bisa dipasang berdampingan dengan
rilis lama yang memakai tanda tangan debug berbeda. Simpan ulang password
admin pada pemasangan pertama.

### V5.1

Akses admin melalui rute Wi-Fi lokal, termasuk saat Android tidak mendapat gateway internet.
CONNECT memeriksa status terbaru sebelum mengirim perintah dan menunggu konfirmasi dari perangkat.
REFRESH STATUS membaca ulang respons perangkat. Status kosong atau gagal baca dibedakan dari terputus.
