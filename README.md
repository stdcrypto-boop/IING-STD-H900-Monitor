# IING-STD-H900-Monitor
## V4.1 · Bolt Auto Recovery

Sambungkan Android ke Wi-Fi Bolt, buka **BOLT AUTO RECOVERY**, isi password
admin, lalu aktifkan layanan. Satu notifikasi tetap dan senyap memungkinkan layanan dihentikan. Pembaruan status hanya ditampilkan di aplikasi.
Sambungan HTTP dibatasi ke 192.168.0.1 lewat Wi-Fi dengan gateway Bolt, meski
Android memilih data seluler untuk internet. Base64 mengikuti API login MF90.
Password tersimpan memakai AES-GCM dengan kunci Android Keystore; sesi dan
kredensial Wi-Fi dari profil hanya digunakan sementara.

Layanan membaca status STA kira-kira setiap 10 detik. Reconnect hanya dikirim
untuk profil tersimpan `05052005` jika pemeriksaan ulang masih `disconnect`.
Status `connect`, `connecting`, atau status tak dikenal tidak memicu perubahan.
Tiga percobaan per putus, dengan jeda percobaan dan timeout. Status `connect`
mereset batas. Riwayat menyimpan 100 peristiwa terbaru tanpa kredensial, termasuk status pemeriksaan dan kegagalan.
Layanan tidak mengubah profil, mode radio, DHCP, NAT, atau firmware.
Pemulihan berjalan saat layanan Android aktif dan ponsel masih terhubung ke Bolt.
