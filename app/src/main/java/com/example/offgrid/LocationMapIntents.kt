package com.example.offgrid

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

internal object LocationMapIntents {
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

    fun openAttribution(context: Context) {
        if (!open(context, Uri.parse("https://www.openstreetmap.org/copyright"))) showError(context)
    }

    private fun open(context: Context, uri: Uri): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun showError(context: Context) {
        Toast.makeText(context, R.string.chat_location_no_map_app, Toast.LENGTH_LONG).show()
    }
}
