package com.aura.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

enum class AuraGuideTopic(val fullTitle: String, val subtitle: String) {
    KARAOKE(
        fullTitle = "Panduan Aura Karaoke Studio",
        subtitle = "Langkah pakai, fungsi slider & rentang ideal"
    ),
    LYRIC_MAKER(
        fullTitle = "Panduan Aura Lirik & Subtitle Otomatis",
        subtitle = "Langkah pakai, pilihan kualitas AI & format file"
    ),
    THEME_CATALOG(
        fullTitle = "Panduan Aura Thema Katalog",
        subtitle = "Pratinjau, unduh di aplikasi & pasang tema"
    )
}

/**
 * Tombol informasi bulat (i) untuk ditaruh di TopAppBar actions
 * pada halaman Karaoke Studio, Lyric Maker, dan Katalog Tema.
 */
@Composable
fun AuraInfoButton(
    onClick: () -> Unit,
    tint: Color = Color(0xFF00E5FF),
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .padding(end = 4.dp)
            .size(34.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.55f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = "Panduan Fitur",
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Dialog panduan khusus satu halaman (tanpa tab campuran).
 */
@Composable
fun AuraFeatureGuideDialog(
    topic: AuraGuideTopic,
    accentColor: Color = Color(0xFF00E5FF),
    onDismiss: () -> Unit
) {
    val bgCard = Color(0xFF141923)
    val textPrimary = Color(0xFFF1F5F9)
    val textMuted = Color(0xFF94A3B8)
    val borderColor = Color.White.copy(alpha = 0.1f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.86f)
                .border(1.dp, borderColor, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = bgCard
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = topic.fullTitle,
                            color = textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = topic.subtitle,
                            color = textMuted,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Tutup",
                            tint = textMuted
                        )
                    }
                }

                HorizontalDivider(color = borderColor)

                // Isi Panduan Sesuai Halaman
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (topic) {
                        AuraGuideTopic.KARAOKE -> KaraokeGuideContent(accentColor)
                        AuraGuideTopic.LYRIC_MAKER -> LyricMakerGuideContent(accentColor)
                        AuraGuideTopic.THEME_CATALOG -> ThemeCatalogGuideContent(accentColor)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }

                HorizontalDivider(color = borderColor)

                // Tombol Tutup Bawah
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            contentColor = Color(0xFF081018)
                        )
                    ) {
                        Text(
                            text = "Mengerti, Tutup Panduan",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KaraokeGuideContent(accentColor: Color) {
    val bgSurface = Color(0xFF1C2331)
    val textPrimary = Color(0xFFE2E8F0)
    val borderSubtle = Color.White.copy(alpha = 0.08f)

    // Peringatan Paling Atas
    GuideCard(
        title = "Penting: Aturan Pemakaian Live On (Monitor Mic)",
        titleColor = Color(0xFFFBBF24),
        bgColor = Color(0xFF2B1B12),
        borderColor = Color(0xFFF59E0B).copy(alpha = 0.55f)
    ) {
        GuideRichBullet(
            label = "Pakai headset/earphone kabel: ",
            body = "Live On boleh dinyalakan agar Anda bisa mendengar suara sendiri beserta efeknya secara langsung tanpa jeda.",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Pakai speaker (HP / Bluetooth / AUX): ",
            body = "Live On wajib dimatikan (0%). Jika menyala, suara dari speaker akan masuk kembali ke mic dan berbunyi melengking (\"tiiiitttt\"). Tenang saja, rekaman dan efek vokal tetap tersimpan normal dan akan terdengar saat Anda menekan Stop lalu Play (Dengar Hasil).",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Jangan pakai headset Bluetooth saat Live On: ",
            body = "Ada jeda nirkabel sekitar 100–300 ms yang membuat suara terdengar terlambat dan mengganggu tempo nyanyi.",
            textColor = textPrimary
        )
    }

    // Langkah demi Langkah
    GuideCard(
        title = "Cara Menggunakan (Langkah demi Langkah)",
        titleColor = accentColor,
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        GuideNumberedItem("1.", "Pilih lagu lewat tombol Pustaka atau File Manager.", textPrimary)
        GuideNumberedItem(
            "2.",
            "Pisahkan vokal dengan AI. Pilih mesin AI lalu tekan Mulai Pisahkan Vokal. Lagu akan dipecah menjadi instrumen.wav (musik bersih) dan vokal.wav (suara penyanyi). Jika sudah pernah dipisahkan atau sudah minus-one, tekan Langsung ke Karaoke.",
            textPrimary
        )
        GuideNumberedItem(
            "3.",
            "Siapkan mic & efek. Tekan ikon pengaturan (Tune) di pojok kanan atas untuk membuka Rak Efek Vokal Studio. Colok headset kabel bila ingin menyalakan Live On.",
            textPrimary
        )
        GuideNumberedItem(
            "4.",
            "Mulai merekam. Tekan tombol Rekam (ikon mic merah) lalu bernyanyi mengikuti lirik berjalan. Pantau meter MIC di atas layar — usahakan di zona hijau/kuning dan hindari merah (CLIP!).",
            textPrimary
        )
        GuideNumberedItem(
            "5.",
            "Periksa & simpan. Tekan Stop Rekam, lalu Dengar Hasil. Bila tempo vokal terasa sedikit cepat atau lambat, geser Offset Mic. Jika sudah pas, tekan Simpan.",
            textPrimary
        )
    }

    // Fungsi Slider & Rentang Ideal
    GuideCard(
        title = "Fungsi Tiap Slider di Rak Efek Vokal & Rentang Idealnya",
        titleColor = accentColor,
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        GuideSliderItem(
            name = "Pre-Amp Boost Mic (0 s.d. +18 dB)",
            desc = "Penguat awal sinyal mic sebelum diolah. Berguna jika suara mic terasa terlalu pelan.",
            ideal = "+3 s.d. +9 dB (terlalu tinggi memicu noise & CLIP!)"
        )
        GuideSliderItem(
            name = "Volume Mic (0% – 300%)",
            desc = "Mengatur keras-pelannya suara vokal Anda di atas musik.",
            ideal = "80% – 130% saat memakai headset kabel"
        )
        GuideSliderItem(
            name = "Peredam Noise (0% – 100%)",
            desc = "Memangkas suara latar seperti kipas angin atau desis ruangan.",
            ideal = "25% – 50% (terlalu tinggi membuat suara tipis/terpotong)"
        )
        GuideSliderItem(
            name = "Low-Cut / Buang Dengung (60 – 180 Hz)",
            desc = "Memotong frekuensi rendah agar bebas suara menggelegar (boomy) atau angin/napas.",
            ideal = "80 – 110 Hz (pria), 100 – 130 Hz (wanita)"
        )
        GuideSliderItem(
            name = "Warmth 300 Hz (-6 s.d. +6 dB)",
            desc = "Mengatur ketebalan suara. Turunkan jika suara terasa mendem; naikkan jika terlalu tipis.",
            ideal = "-2 dB s.d. +1 dB"
        )
        GuideSliderItem(
            name = "Clarity 3.8 kHz (-6 s.d. +6 dB)",
            desc = "Menambah kejelasan pengucapan huruf agar vokal tidak tenggelam oleh musik.",
            ideal = "+1 dB s.d. +3 dB"
        )
        GuideSliderItem(
            name = "Air / Jernih 10 kHz (-6 s.d. +6 dB)",
            desc = "Memberi kesan suara terbuka, halus, dan jernih ala rekaman studio.",
            ideal = "+1 dB s.d. +2.5 dB"
        )
        GuideSliderItem(
            name = "Vocal Compressor (0% – 100%)",
            desc = "Meratakan volume: bagian pelan diangkat, teriakan keras ditahan agar stabil dan padat.",
            ideal = "35% – 60%"
        )
        GuideSliderItem(
            name = "De-Esser (0% – 100%)",
            desc = "Meredam bunyi desis tajam dari huruf \"S\", \"C\", dan \"Z\".",
            ideal = "30% – 55%"
        )
        GuideSliderItem(
            name = "Master Limiter (Anti Pecah)",
            desc = "Rem pengaman otomatis agar suara gabungan tidak pecah saat bernyanyi keras.",
            ideal = "Selalu aktif (ON)"
        )
        GuideSliderItem(
            name = "Echo Mix (0% – 100%) & Delay (60 – 450 ms)",
            desc = "Efek pantulan suara berulang.",
            ideal = "Mix 10% – 25%, Delay 180 – 280 ms"
        )
        GuideSliderItem(
            name = "Reverb / Gema, Ukuran Ruangan & Redaman",
            desc = "Memberi suasana ruang agar suara menyatu dengan musik, tidak kering.",
            ideal = "Mix 15% – 35%, Ruangan 40% – 65%, Redaman 40% – 60%"
        )
        GuideSliderItem(
            name = "Volume Musik (0% – 100%)",
            desc = "Mengatur keras-pelannya instrumen pengiring.",
            ideal = "65% – 85% agar vokal tetap dominan di depan"
        )
        GuideSliderItem(
            name = "Guide Vocal (0% – 100%)",
            desc = "Memunculkan suara penyanyi asli sebagai pemandu nada.",
            ideal = "0% (karaoke penuh) atau 15% – 25% (belajar lagu)"
        )
        GuideSliderItem(
            name = "Nada / Key (-6 s.d. +6)",
            desc = "Menaikkan atau menurunkan tangga nada musik agar pas dengan jangkauan suara Anda.",
            ideal = "Sesuaikan kenyamanan suara"
        )
        GuideSliderItem(
            name = "Offset Mic (-500 s.d. +500 ms)",
            desc = "Muncul setelah selesai merekam untuk menggeser waktu masuk suara vokal agar pas dengan musik.",
            ideal = "Geser sedikit hingga ketukan menyatu"
        )
        GuideSliderItem(
            name = "Warna Teks Lirik & Format Ekspor",
            desc = "Mengubah warna sapuan lirik (khusus Karaoke Studio) dan memilih format simpan akhir (WAV, M4A, atau MP3).",
            ideal = "WAV untuk kualitas terbaik, M4A/MP3 untuk ukuran ringan"
        )
    }

    // Batasan
    GuideCard(
        title = "Batasan yang Perlu Diketahui",
        titleColor = Color(0xFFF87171),
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        GuideBullet("Mic bawaan speaker Bluetooth karaoke umumnya hanya terhubung ke speaker, bukan ke HP, sehingga tidak akan terekam oleh aplikasi.", textPrimary)
        GuideBullet("Untuk Live TikTok, efek vokal dari AuraPlayer tidak otomatis masuk ke jalur mikrofon TikTok tanpa bantuan soundcard eksternal.", textPrimary)
    }

    // Lokasi Simpan
    GuideCard(
        title = "Lokasi Penyimpanan",
        titleColor = accentColor,
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        Text(
            text = "Semua hasil pemisahan vokal dan rekaman karaoke tersimpan rapi di:\nInternal/Music/AuraPlayer_Karaoke/<Judul Lagu>/",
            color = textPrimary,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun LyricMakerGuideContent(accentColor: Color) {
    val bgSurface = Color(0xFF1C2331)
    val textPrimary = Color(0xFFE2E8F0)
    val borderSubtle = Color.White.copy(alpha = 0.08f)

    GuideCard(
        title = "Cara Menggunakan (Langkah demi Langkah)",
        titleColor = accentColor,
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        GuideNumberedItem("1.", "Pastikan internet aktif saat membuka pertama kali untuk memuat halaman dan mengunduh mesin AI transkripsi ke penyimpanan sementara (cache).", textPrimary)
        GuideNumberedItem("2.", "Pilih file audio atau video dari penyimpanan HP lewat kotak unggah di bagian atas. File diproses langsung di memori HP — tidak diunggah ke server mana pun.", textPrimary)
        GuideNumberedItem("3.", "Atur Kualitas Transkripsi AI & Bahasa Audio, lalu tekan Buat Lirik / Subtitle Otomatis dan tunggu sampai 100%.", textPrimary)
        GuideNumberedItem("4.", "Periksa teks di kotak editor (bisa langsung diedit jika ada salah ketik), lalu pilih tab format: .LRC, .SRT, atau .VTT.", textPrimary)
        GuideNumberedItem("5.", "Tekan tombol Download dan tunggu hingga muncul notifikasi berhasil tersimpan.", textPrimary)
    }

    GuideCard(
        title = "Fungsi Tiap Pilihan & Saran Terbaiknya",
        titleColor = accentColor,
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        GuideRichBullet(
            label = "Cepat (Standar): ",
            body = "Paling ringan dan cepat; cocok untuk draf cepat di HP spek standar.",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Tinggi (Direkomendasikan): ",
            body = "Titik ideal antara akurasi dan kecepatan serta lebih tahan musik pengiring (disarankan pakai Wi-Fi saat unduh pertama).",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Sangat Tinggi / Maksimal (Pro): ",
            body = "Akurasi tertinggi, namun butuh RAM besar dan waktu proses lebih lama.",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Bahasa Audio: ",
            body = "Pilih sesuai bahasa utama lagu (misal Bahasa Indonesia atau English) agar AI lebih akurat. Pilih Deteksi Otomatis untuk lagu campuran.",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Format File: ",
            body = ".LRC untuk lirik berjalan di pemutar musik & Aura Karaoke Studio, .SRT untuk subtitle video, .VTT untuk subtitle web.",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Tombol Salin Teks: ",
            body = "Menyalin isi editor ke clipboard untuk ditempel ke aplikasi lain.",
            textColor = textPrimary
        )
    }

    GuideCard(
        title = "Catatan Penting & Lokasi Penyimpanan",
        titleColor = Color(0xFFFBBF24),
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        GuideBullet("Agar lirik otomatis terbaca di AuraPlayer, pastikan nama file .lrc sama dengan nama file lagu (atau letakkan di folder yang sama).", textPrimary)
        GuideBullet("Jangan menutup halaman sebelum proses simpan selesai dan muncul notifikasi \"Tersimpan\".", textPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Lokasi file hasil unduhan:\nInternal/Music/Aura_Liryc/<nama_lirik>.lrc",
            color = accentColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun ThemeCatalogGuideContent(accentColor: Color) {
    val bgSurface = Color(0xFF1C2331)
    val textPrimary = Color(0xFFE2E8F0)
    val borderSubtle = Color.White.copy(alpha = 0.08f)

    GuideCard(
        title = "Cara Menggunakan (Langkah demi Langkah)",
        titleColor = accentColor,
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        GuideNumberedItem("1.", "Pastikan internet aktif agar daftar tema dan gambar pratinjau dapat dimuat.", textPrimary)
        GuideNumberedItem("2.", "Geser galeri gambar ke kiri/kanan pada kartu tema. Ketuk gambar untuk memperbesar layar penuh, lalu geser untuk pindah gambar.", textPrimary)
        GuideNumberedItem("3.", "Tekan tombol Unduh Tema (.auratheme). Unduhan berjalan langsung di dalam aplikasi (tanpa keluar ke Chrome).", textPrimary)
        GuideNumberedItem("4.", "Kembali ke Pengaturan → Tampilan & Tema → tekan Impor Tema → pilih file .auratheme yang baru diunduh. Tema akan langsung aktif.", textPrimary)
    }

    GuideCard(
        title = "Fungsi Fitur & Hal yang Perlu Diketahui",
        titleColor = accentColor,
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        GuideRichBullet(
            label = "Pratinjau Penuh (Lightbox): ",
            body = "Memeriksa detail warna, ikon, dan tata letak tema sebelum mengunduhnya.",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Penimpaan Otomatis: ",
            body = "Mengunduh ulang tema dengan nama sama akan otomatis mengganti file lama sehingga tidak menumpuk.",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Kembali ke Standar: ",
            body = "Nonaktifkan tema kustom kapan saja dengan memilih Tema Bawaan di menu Tampilan & Tema.",
            textColor = textPrimary
        )
        GuideRichBullet(
            label = "Tombol Muat Ulang (Refresh): ",
            body = "Gunakan ikon panah melingkar di pojok kanan atas bila ada tema baru atau gambar belum termuat sempurna.",
            textColor = textPrimary
        )
    }

    GuideCard(
        title = "Lokasi Penyimpanan",
        titleColor = accentColor,
        bgColor = bgSurface,
        borderColor = borderSubtle
    ) {
        Text(
            text = "Semua file tema yang diunduh otomatis tersimpan di:\nInternal/Music/Aura Thema/<nama_tema>.auratheme",
            color = textPrimary,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun GuideCard(
    title: String,
    titleColor: Color,
    bgColor: Color,
    borderColor: Color,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            text = title,
            color = titleColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
        content()
    }
}

@Composable
private fun GuideBullet(text: String, textColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "•",
            color = textColor.copy(alpha = 0.7f),
            fontSize = 12.sp,
            modifier = Modifier.padding(end = 6.dp, top = 1.dp)
        )
        Text(
            text = text,
            color = textColor,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun GuideRichBullet(label: String, body: String, textColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "•",
            color = textColor.copy(alpha = 0.7f),
            fontSize = 12.sp,
            modifier = Modifier.padding(end = 6.dp, top = 1.dp)
        )
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) {
                    append(label)
                }
                append(body)
            },
            color = textColor,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun GuideNumberedItem(number: String, text: String, textColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = number,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(20.dp)
        )
        Text(
            text = text,
            color = textColor,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun GuideSliderItem(name: String, desc: String, ideal: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "• $name",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = desc,
            color = Color(0xFFCBD5E1),
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = 10.dp)
        )
        Text(
            text = "Ideal: $ideal",
            color = Color(0xFF34D399),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 15.sp,
            modifier = Modifier.padding(start = 10.dp)
        )
    }
}
