package com.example.data.model

enum class DecoderEngine(
    val id: String,
    val displayName: String,
    val subtitle: String
) {
    EXOPLAYER("exoplayer", "ExoPlayer", "Adaptive HLS/DASH/RTSP/PHP (Media3)"),
    MEDIACODEC("mediacodec", "MediaCodec", "Dekoder perangkat keras langsung Android"),
    FFMPEG("ffmpeg", "FFMpeg", "Dekoder lunak lintas format & PCM audio"),
    OPENMAX("openmax", "OpenMax", "Prioritas codec OMX perangkat keras TV"),
    MEDIA_PLAYER("mediaplayer", "MediaPlayer", "Pemutar sistem Android standar"),
    MEDIA_PLAYER_PLUS("mediaplayer_plus", "MediaPlayer+", "MediaPlayer dengan resolver PHP & buffer")
}

enum class AspectRatioMode(
    val id: String,
    val label: String
) {
    FIT("fit", "Pas dengan layar"),
    FILL("fill", "Isi penuh"),
    ZOOM("zoom", "Perbesar (Zoom)"),
    RATIO_16_9("16_9", "16:9 Layar Lebar"),
    RATIO_4_3("4_3", "4:3 Klasik"),
    ORIGINAL("original", "Resolusi Asli")
}

enum class AudioChannelMode(
    val id: String,
    val label: String,
    val shortLabel: String
) {
    STEREO("stereo", "Stereo (L + R)", "Stereo"),
    LEFT_ONLY("left", "Kiri saja (Left Audio)", "Kiri"),
    RIGHT_ONLY("right", "Kanan saja (Right Audio)", "Kanan")
}

enum class VisualStylePreset(
    val id: String,
    val label: String
) {
    MARBLE_GOLD("marble_gold", "Marmer Gelap • Emas Hangat"),
    MARBLE_STEEL("marble_steel", "Marmer Gelap • Biru Baja"),
    OBSIDIAN("obsidian", "Hitam Obsidian Minimalis")
}

enum class ChannelSortMode(
    val id: String,
    val label: String
) {
    CHANNEL_NUMBER("chno", "Nomor Saluran (tvg-chno)"),
    NAME_ASC("name", "Nama Saluran (A-Z)"),
    GROUP("group", "Kategori Grup")
}

enum class RecordingStorageMode(
    val id: String,
    val label: String
) {
    INTERNAL("internal", "Penyimpanan Internal Aplikasi"),
    EXTERNAL_SAF("external_saf", "Penyimpanan Eksternal (Folder Pilihan)")
}

enum class AppOrientationMode(
    val id: String,
    val label: String
) {
    AUTO("auto", "Otomatis (Ikuti Sensor)"),
    LANDSCAPE("landscape", "Landscape (Menu, Beranda & Semua Layar)"),
    PORTRAIT("portrait", "Potret (Menu & Beranda)")
}
