/**
 * @file offgrid/LocationMapIntents.kt
 * @brief Otwiera udostępniony punkt na mapie i wyświetla informacje o autorstwie mapy.
 */
package com.example.offgrid

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * @brief Otwiera widoki mapy i informacje o autorstwie poza aplikacją OffGrid.
 */
internal object LocationMapIntents {
    /**
     * @brief Otwiera współrzędne punktu w aplikacji mapowej, a w razie potrzeby kieruje do strony OpenStreetMap.
     * @param context Kontekst używany do uruchomienia zewnętrznej aktywności.
     * @param point Punkt zapisany w wiadomości.
     * @details Wyświetla komunikat, gdy nie można otworzyć żadnego z obu adresów.
     */
    fun openPoint(context: Context, point: ChatLocation) {
        val coordinates = "${point.latitude},${point.longitude}"
        val label = Uri.encode(context.getString(R.string.chat_location_title))
        val geo = Uri.parse("geo:$coordinates?q=$coordinates($label)&z=15")
        if (!open(context, geo)) {
            val web = Uri.parse("https://www.openstreetmap.org/?mlat=${point.latitude}" +
                    "&mlon=${point.longitude}#map=15/${point.latitude}/${point.longitude}")
            if (!open(context, web)) showError(context)
        }
    }

    /**
     * @brief Otwiera stronę OpenStreetMap z informacjami o autorstwie i licencji.
     * @param context Kontekst używany do uruchomienia zewnętrznej aktywności.
     */
    fun openAttribution(context: Context) {
        if (!open(context, Uri.parse("https://www.openstreetmap.org/copyright"))) showError(context)
    }

    /**
     * @brief Próbuje przekazać adres zewnętrznej aktywności.
     * @param context Kontekst używany do uruchomienia aktywności.
     * @param uri Adres do otwarcia.
     * @return true po uruchomieniu aktywności albo false, gdy system nie może jej znaleźć lub zezwolić na uruchomienie.
     */
    private fun open(context: Context, uri: Uri): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /**
     * @brief Wyświetla komunikat o braku możliwości otwarcia mapy.
     * @param context Kontekst potrzebny do wyświetlenia komunikatu.
     */
    private fun showError(context: Context) {
        Toast.makeText(context, R.string.chat_location_no_map_app, Toast.LENGTH_LONG).show()
    }
}