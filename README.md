# Live Earth Wallpaper (HD)

Live wallpaper bumi real-time untuk Android. Bumi berpusat di lokasi kamu (default Surabaya), dan siang/malamnya mengikuti posisi matahari yang sebenarnya. Saat malam, lampu kota menyala bertahap setelah matahari terbenam.

## Cara pakai di HP

1. Aktifkan GitHub Pages: **Settings → Pages → Source: Deploy from a branch → `main` / `(root)` → Save**.
2. Tunggu 1–2 menit. Alamatnya: `https://<username>.github.io/live-earth-wallpaper/`
3. Pasang aplikasi **Lively Wallpapers-With Website** dari Play Store, lalu masukkan alamat di atas.
4. Opsional, lokasi lain: tambahkan `?lat=-7.25&lon=112.75` di akhir URL.

## Pengaturan

Edit bagian `PENGATURAN` di `index.html`: lokasi default, ukuran/posisi bumi, dan ketebalan awan (`CLOUDS`).

## Sumber data

- Bumi siang: NASA Blue Marble (via [three-globe](https://github.com/vasturiano/three-globe))
- Lampu kota: NASA Earth at Night / Black Marble (via three-globe)
- Awan: [Solar System Scope](https://www.solarsystemscope.com/textures/) (CC BY 4.0, berbasis data NASA)
- Posisi matahari: rumus pendekatan NOAA
