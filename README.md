# APIClient Desktop

Aplikasi **API Client & Stress Tester** berbasis desktop lintas platform yang ringan, mandiri (*offline-first*), dan tidak bergantung pada cloud sync, akun, atau kolaborasi tim. Dibangun menggunakan **Java 21 LTS (Eclipse Temurin)**, **Swing + FlatLaf**, **Apache HttpClient 5**, dan **Virtual Threads**.

---

## Fitur Utama

* **HTTP Request Builder (MVP Inti)**
  * Mendukung method `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`, dan `OPTIONS`.
  * Tab editor Query Params, Headers, Auth, dan Body (`None`, `JSON`, `XML`, `Text`, `x-www-form-urlencoded`).
  * Response Viewer dengan *syntax highlighting* (`RSyntaxTextArea`), *pretty/raw toggle*, inspeksi header, serta metrik status HTTP, waktu respons (ms), dan ukuran payload.
  * Eksekusi request asinkron non-blocking dengan tombol **Cancel** instan.
* **Produktivitas & Manajemen Lokal**
  * **Multi-Tab Workspace** dengan indikator perubahan belum disimpan (*dirty check*).
  * **Koleksi & Folder Bersarang** berbasis file JSON ramah Git (*atomic write* via Jackson).
  * **Environment & Variabel `{{variable}}`** dengan substitusi otomatis dan *autocomplete*.
  * **Riwayat Request Lokal** menggunakan **SQLite (WAL mode, maks. 500 baris terbaru)** lengkap dengan filter pencarian.
  * **Auth & Keamanan Kredensial**: Pemisahan metadata non-secret (`auth-meta.json`) dan field secret (API Key, Basic Auth, Bearer Token, OAuth) menggunakan **OS SecretStore** (Windows DPAPI / macOS Keychain / Linux Secret Service dengan fallback memory).
  * **Import & Export**: Perintah `cURL` serta Koleksi JSON (format native & subset Postman v2.1).
  * **Tema Dark / Light** modern menggunakan FlatLaf.
* **Stress Testing & Load Testing Dashboard**
  * Orkestrasi beban tinggi menggunakan **Java 21 Virtual Threads**.
  * Konfigurasi Virtual Users (konkurensi), durasi / total request, profil *Fixed* & *Ramp-Up*, serta *rate limiting* (RPS).
  * Pengukuran metrik latensi presisi (`min/avg/max/p50/p95/p99`) berbasis **HdrHistogram**, RPS live, *error rate*, dan distribusi status code HTTP.
  * Guardrail keamanan (batas maksimum VU/RPS, konfirmasi otorisasi target non-localhost, **Emergency Stop / Kill-Switch** instan) serta **Report Sanitizer** untuk masking otomatis header sensitif (`***REDACTED***`) saat ekspor laporan.

---

## Struktur Paket Distribusi Portabel

Hasil build menghasilkan satu arsip `.zip` portabel yang sudah menyertakan **Custom Minimal JRE** hasil `jlink`, sehingga pengguna tidak perlu memasang Java di komputer target:

```text
apiclient-0.1.0-<platform>/
├── app.jar                   # Fat/Uber JAR aplikasi
├── run.bat                   # Launcher Windows (tanpa jendela CMD)
├── run.sh                    # Launcher Linux/macOS
├── LICENSE                   # Lisensi aplikasi
├── THIRD_PARTY_NOTICES.txt   # Lisensi dependensi pihak ketiga & Temurin
└── jre/                      # Custom minimal JRE hasil jlink
    ├── bin/
    ├── conf/
    └── lib/