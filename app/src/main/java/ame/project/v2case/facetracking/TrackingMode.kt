package ame.project.v2case.facetracking

/**
 * Mode tracking untuk n:2live.
 * skipFrames = jumlah frame yang dilewati sebelum menjalankan Full Detection lagi.
 * Semakin besar skipFrames -> semakin hemat baterai, tapi kurang responsif.
 */
enum class TrackingMode(val skipFrames: Int, val label: String) {
    POWER(30, "Power Saver"),       // Deteksi berat tiap 30 frame (sangat hemat)
    BALANCE(15, "Balanced"),        // Default
    PERFORMANCE(5, "Performance");  // Sangat responsif, lebih boros

    companion object {
        fun fromSliderValue(value: Int): TrackingMode = when (value) {
            1 -> POWER
            3 -> PERFORMANCE
            else -> BALANCE
        }

        fun fromLabel(label: String): TrackingMode =
            values().firstOrNull { it.label == label } ?: BALANCE
    }

    /**
     * Turunkan satu tingkat performa (dipanggil saat device mulai panas).
     */
    fun downgrade(): TrackingMode = when (this) {
        PERFORMANCE -> BALANCE
        BALANCE -> POWER
        POWER -> POWER
    }

    /**
     * Naikkan satu tingkat performa (dipanggil saat device sudah dingin lagi).
     */
    fun upgrade(): TrackingMode = when (this) {
        POWER -> BALANCE
        BALANCE -> PERFORMANCE
        PERFORMANCE -> PERFORMANCE
    }
}
