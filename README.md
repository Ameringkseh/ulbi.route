# Rute Kampus ULBI

Website rute jalan kaki terpendek antar gedung di kampus ULBI. Dibuat hanya dengan **CrootJS**
(`map.js`, `mapmarker.js`, `mapcontrol.js`, `georoute.js`, `element.js`, `toast.js`), tanpa Leaflet
atau library peta lain. Rute dihitung langsung di browser dari data GeoJSON.

## Struktur

```
index.html              halaman utama rute kampus (CrootJS)
vmt.html                viewer MapLibre GL (opsi Vector .pbf & Raster .png)
android.html            landing page aplikasi Android (CrootJS)
android-landing.js      pengambil info rilis APK terbaru via CrootJS api.min.js
android/                proyek Android native (Kotlin + MapLibre Native SDK)
.github/workflows/release.yml   workflow auto-tag semver, build APK/AAB & release
style.css               tampilan
app.js                  logika peta dan rute (ES module)
data/ulbi_lengkap.geojson   gedung, kanopi, jaringan jalan, dan pintu gedung
tiles/{z}/{x}/{y}.png   piramida raster tile (z=14..21)
tiles/tilejson.json     metadata TileJSON raster
vmt/{z}/{x}/{y}.pbf     piramida vector tile MVT (z=0..21)
vmt/tiles.json          metadata TileJSON vector
scripts/generate-tiles.mjs          generator raster tile (.png)
scripts/generate-vector-tiles.mjs   generator vector tile (.pbf)
test_curl.ps1 / test_curl.sh        skrip pengujian curl x,y,z
```

## Server VMT (Piramida Tile XYZ)

Tersedia dua format piramida tile XYZ di folder terpisah agar tidak bertabrakan dengan file aplikasi utama:

1. **Vector Tile (`.pbf` / MVT, `z=0..21`, 237 tile)** di `vmt/{z}/{x}/{y}.pbf`
   - Generate ulang: `node scripts/generate-vector-tiles.mjs`
   - Endpoint GitHub Pages: `https://ameringkseh.github.io/ulbi.route/vmt/{z}/{x}/{y}.pbf`
2. **Raster Tile (`.png`, `z=14..21`, 1.933 tile)** di `tiles/{z}/{x}/{y}.png`
   - Generate ulang: `node scripts/generate-tiles.mjs`
   - Endpoint GitHub Pages: `https://ameringkseh.github.io/ulbi.route/tiles/{z}/{x}/{y}.png`

Viewer MapLibre GL tersedia di `vmt.html` dengan tombol pindah antara **Vector (.pbf)** dan **Raster (.png)**.

Contoh pengujian dengan `curl`:

```powershell
.\test_curl.ps1 -Base http://localhost:3000
.\test_curl.ps1 -Base https://ameringkseh.github.io/ulbi.route
```

## Deploy ke GitHub Pages

1. Buat repo baru di GitHub, misalnya `ulbi-rute`.
2. Upload semua isi folder ini ke root repo.
3. Buka **Settings > Pages**, pilih **Deploy from a branch**, branch `main`, folder `/ (root)`.
4. Tunggu satu sampai dua menit, lalu buka `https://<username>.github.io/ulbi-rute/`.

## Coba di komputer sendiri

Data dimuat lewat `fetch`, jadi jangan buka `index.html` dengan klik dua kali (`file://`). Jalankan server lokal:

```
python -m http.server 8000
```

lalu buka http://localhost:8000.

## Cara kerja rute

`findRoute(asal, tujuan, geojson)` dari `georoute.js` memakai algoritma Dijkstra pada ruas-ruas
`LineString` di data. Ruas hanya dianggap tersambung kalau berbagi koordinat yang sama. Titik asal dan tujuan
yang tidak tepat di jalan akan dipindah ke titik terdekat pada jalan.

## Data jalan: status estimasi

Jaringan jalan (`jenis: "jalan"`) **belum hasil survei**. Jalan dibuat otomatis dari ruang kosong di antara gedung
(medial axis), lalu tiap gedung bernama disambungkan ke jalan lewat ruas `tipe: "akses"` dan titik `jenis: "pintu"`.
Sebelum dipakai sebagai acuan, bandingkan dengan citra satelit (pilih "Citra satelit" di panel) dan koreksi.

Cara mengoreksi:

1. Buka `data/ulbi_lengkap.geojson` di https://geojson.io.
2. Geser, hapus, atau gambar ulang garis `jenis: "jalan"`.
3. Pastikan pertemuan dua jalan memakai **koordinat yang sama persis** di ujung garis. Kalau tidak, rute tidak menyambung.
4. Simpan, lalu ganti file di repo.

Gedung bernama dikenali lewat properti `nama`. Ada 9 fitur yang belum bernama (`perlu_verifikasi: true`).
Isi `nama`-nya supaya muncul di daftar gedung (dan tambahkan titik `pintu` untuk fitur tersebut).

## Versi CrootJS

Semua import dipin ke tag `0.0.16` dan memakai varian `.min.js` dari jsDelivr. Kalau salah satu modul gagal dimuat,
cek tag terbaru di https://github.com/crootjs/lib/tags dan ganti angka versi pada 6 baris import di `app.js`.

## Atribusi

- Peta dasar OpenStreetMap: © kontributor OpenStreetMap.
- Citra satelit: Esri, Maxar, Earthstar Geographics, dan komunitas pengguna GIS.
