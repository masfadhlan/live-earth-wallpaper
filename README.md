# Live Earth Wallpaper (HD)

Live wallpaper bumi real-time untuk Android. Bumi berpusat di lokasi kamu (default Surabaya), dan siang/malamnya mengikuti posisi matahari yang sebenarnya. Saat malam, lampu kota menyala bertahap setelah matahari terbenam.

## Pasang sebagai aplikasi (gratis, offline, tanpa iklan)

1. Download **[LiveEarth.apk](https://github.com/masfadhlan/live-earth-wallpaper/releases/download/latest/LiveEarth.apk)** di HP.
2. Install (izinkan "Install unknown apps" untuk browser/file manager).
3. Buka aplikasi **Live Earth** → layar pasang wallpaper terbuka → **Set wallpaper**.

Buka aplikasi **Live Earth** untuk melihat status, memberi izin lokasi, dan memasang wallpaper.

- **Lokasi otomatis (GPS/jaringan, perkiraan ±1 km):** bumi berpusat di lokasi kamu. Agar wallpaper bisa memperbarui lokasi sendiri, pilih izin lokasi "sepanjang waktu"; kalau tidak, lokasi diperbarui setiap kali aplikasi dibuka.
- **Awan live:** citra inframerah global NOAA/NESDIS GMGSI (gabungan satelit GOES, Meteosat, Himawari) dari NOAA nowCOAST, diunduh tiap jam saat Wi-Fi (opsional tiap 3 jam via data seluler). Di daerah kutub (>70°) dan saat belum ada data, dipakai peta awan statis.

APK dibangun otomatis oleh GitHub Actions setiap ada perubahan di folder `android/`. Lokasi dan pengaturan ada di `android/app/src/main/java/id/masfadhlan/liveearth/EarthRenderer.java`.

## Cara pakai di HP (versi web)

1. Aktifkan GitHub Pages: **Settings → Pages → Source: Deploy from a branch → `main` / `(root)` → Save**.
2. Tunggu 1–2 menit. Alamatnya: `https://<username>.github.io/live-earth-wallpaper/`
3. Pasang aplikasi **Lively Wallpapers-With Website** dari Play Store, lalu masukkan alamat di atas.
4. Opsional, lokasi lain: tambahkan `?lat=-7.25&lon=112.75` di akhir URL.

## Pengaturan

Edit bagian `PENGATURAN` di `index.html`: lokasi default, ukuran/posisi bumi, dan ketebalan awan (`CLOUDS`).

## Sumber data

- Bumi siang: NASA Blue Marble Next Generation, Desember 2004, w/ Topography (file asli di `source/`), 8192×4096 di aplikasi (ETC2 + mipmap); warna laut dalam diberi gradasi kedalaman dari Blue Marble lama (via [three-globe](https://github.com/vasturiano/three-globe)). Kredit: NASA Earth Observatory
- Lampu kota: NASA Black Marble 2016 (grayscale, 3 km), file asli di `source/`
- Awan: [Solar System Scope](https://www.solarsystemscope.com/textures/) (CC BY 4.0, berbasis data NASA)
- Relief pegunungan & masker darat/laut (kilau matahari di laut): tekstur bump/roughness Bumi dari contoh [three.js](https://github.com/mrdoob/three.js/tree/dev/examples/textures/planets) (berbasis data NASA)
- Posisi matahari: rumus pendekatan NOAA
