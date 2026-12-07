package com.example.offgrid

/** Niezmienny punkt z chwili udostępnienia. Nie zawiera danych śledzenia. */
internal data class ChatLocation(
    val latitude: Double,
    val longitude: Double,
    val capturedAtMillis: Long,
    val accuracyMeters: Double? = null
) {
    init {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        require(capturedAtMillis > 0)
        require(accuracyMeters == null || (accuracyMeters.isFinite() && accuracyMeters >= 0))
    }

    fun toMap(): Map<String, Any> = buildMap {
        put("latitude", latitude)
        put("longitude", longitude)
        put("capturedAtMillis", capturedAtMillis)
        accuracyMeters?.let { put("accuracyMeters", it) }
    }

    companion object {
        const val MESSAGE_TYPE = "location"
        // Podgląd zgodny także ze starszymi klientami, które czytają wyłącznie pole text.
        const val MESSAGE_PREVIEW = "📍 Location"

        fun fromMap(value: Any?): ChatLocation? {
            val fields = value as? Map<*, *> ?: return null
            val latitude = (fields["latitude"] as? Number)?.toDouble() ?: return null
            val longitude = (fields["longitude"] as? Number)?.toDouble() ?: return null
            val capturedAt = fields["capturedAtMillis"] as? Long ?: return null
            val rawAccuracy = fields["accuracyMeters"]
            if (rawAccuracy != null && rawAccuracy !is Number) return null
            return runCatching {
                ChatLocation(latitude, longitude, capturedAt, (rawAccuracy as? Number)?.toDouble())
            }.getOrNull()
        }
    }
}
