package radio.yl3ask.ft8yl

/** What the transmitter is doing, as the screens show it. */
enum class TxStatus {
    /** Phone mode: there is no FT8/FT4 transmit. */
    UNAVAILABLE,
    OFF,
    ENABLED,
    TRANSMITTING,
    ;

    companion object {
        /** [activated] and [transmitting] are null before the session has a transmitter. */
        @JvmStatic
        fun of(phone: Boolean, activated: Boolean?, transmitting: Boolean?): TxStatus = when {
            phone -> UNAVAILABLE
            transmitting == true -> TRANSMITTING
            activated == true -> ENABLED
            else -> OFF
        }
    }
}
