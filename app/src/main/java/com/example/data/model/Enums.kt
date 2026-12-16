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
    CHANNEL_NUMBER("chno", "Nomor Saluran (ch-number) & Penyedia"),
    NAME_ASC("name", "Nama Saluran (A-Z)"),
    GROUP("group", "Kategori Grup")
}

enum class RecordingStorageMode(
    val id: String,
    val label: String
) {
    INTERNAL("internal", "Penyimpanan Internal Perangkat"),
    EXTERNAL_SAF("external_saf", "Penyimpanan Eksternal Perangkat (SD Card/USB)")
}

enum class AppOrientationMode(
    val id: String,
    val label: String
) {
    AUTO("auto", "Otomatis (Ikuti Sensor)"),
    LANDSCAPE("landscape", "Landscape (Menu, Beranda & Semua Layar)"),
    PORTRAIT("portrait", "Potret (Menu & Beranda)")
}

enum class RemoteAction(
    val id: String,
    val label: String
) {
    NONE("none", "Tidak Dipetakan (Bawaan)"),
    CH_NEXT("ch_next", "Saluran Berikutnya"),
    CH_PREV("ch_prev", "Saluran Sebelumnya"),
    TOGGLE_OSD("toggle_osd", "Tampilkan / Sembunyikan OSD"),
    OPEN_MENU("open_menu", "Buka Menu Parameter"),
    PLAY_PAUSE("play_pause", "Putar / Jeda"),
    TOGGLE_RECORD("toggle_record", "Mulai / Hentikan Rekaman"),
    OPEN_TELETEXT("open_teletext", "Buka / Tutup Teletext"),
    ENTER_PIP("enter_pip", "Mode Picture in Picture (PiP)"),
    OPEN_MULTISCREEN("open_multiscreen", "Buka Multi Layar"),
    OPEN_EPG("open_epg", "Buka Jadwal Acara"),
    SWITCH_AUDIO_LR("switch_audio_lr", "Ganti Trek Audio L/R")
}

enum class RemoteButtonSlot(
    val id: String,
    val label: String,
    val defaultKeyCode: Int,
    val defaultAction: RemoteAction
) {
    CH_UP("ch_up", "Tombol CH+ / Page Up", android.view.KeyEvent.KEYCODE_CHANNEL_UP, RemoteAction.CH_NEXT),
    CH_DOWN("ch_down", "Tombol CH- / Page Down", android.view.KeyEvent.KEYCODE_CHANNEL_DOWN, RemoteAction.CH_PREV),
    MENU("menu", "Tombol Menu", android.view.KeyEvent.KEYCODE_MENU, RemoteAction.OPEN_MENU),
    INFO("info", "Tombol Info", android.view.KeyEvent.KEYCODE_INFO, RemoteAction.TOGGLE_OSD),
    PLAY_PAUSE("play_pause", "Tombol Play / Pause", android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, RemoteAction.PLAY_PAUSE),
    RECORD("record", "Tombol Rekam (REC)", android.view.KeyEvent.KEYCODE_MEDIA_RECORD, RemoteAction.TOGGLE_RECORD),
    TELETEXT("teletext", "Tombol Teks / Teletext", android.view.KeyEvent.KEYCODE_TV_TELETEXT, RemoteAction.OPEN_TELETEXT),
    RED("prog_red", "Tombol Merah", android.view.KeyEvent.KEYCODE_PROG_RED, RemoteAction.ENTER_PIP),
    GREEN("prog_green", "Tombol Hijau", android.view.KeyEvent.KEYCODE_PROG_GREEN, RemoteAction.OPEN_EPG),
    YELLOW("prog_yellow", "Tombol Kuning", android.view.KeyEvent.KEYCODE_PROG_YELLOW, RemoteAction.SWITCH_AUDIO_LR),
    BLUE("prog_blue", "Tombol Biru", android.view.KeyEvent.KEYCODE_PROG_BLUE, RemoteAction.OPEN_MULTISCREEN)
}
