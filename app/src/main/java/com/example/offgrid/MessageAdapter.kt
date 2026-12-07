/**
 * @file app/src/main/java/com/example/offgrid/MessageAdapter.kt
 * @brief Adapter historii wiadomości rozmowy.
 * @details Wiąże modele ChatMessage z układem item_message.xml i rozróżnia wiadomości własne oraz odebrane.
 */

package com.example.offgrid

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.offgrid.databinding.ItemMessageBinding
import java.text.DateFormat
import java.util.Date

/**
 * @brief Łączy modele ChatMessage z wierszami RecyclerView.
 * @details Wyświetla treść wiadomości, datę albo stan oczekiwania oraz kierunek bąbelka.
 * @param currentUid UID bieżącego użytkownika używane do rozpoznania własnych wiadomości.
 */
internal class MessageAdapter(private val currentUid: String) :
    ListAdapter<ChatMessage, MessageAdapter.Holder>(DIFF) {
    /**
     * @brief Tworzy uchwyt widoku pojedynczego elementu listy.
     * @param parent Kontener RecyclerView, do którego trafi wiersz.
     * @param viewType Typ widoku; adapter używa jednego układu.
     * @return Uchwyt z wygenerowanym powiązaniem ItemMessageBinding.
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        ItemMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    /**
     * @brief Przypisuje aktualny model do widoku wskazanego wiersza.
     * @param holder Uchwyt wiersza przeznaczonego do odświeżenia.
     * @param position Indeks modelu w bieżącej liście adaptera.
     */
    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    /**
     * @brief Przechowuje widoki i wiąże je z modelem pojedynczego wiersza.
     * @param binding Powiązanie układu ItemMessageBinding.
     */
    inner class Holder(private val binding: ItemMessageBinding) : RecyclerView.ViewHolder(binding.root) {
        /**
         * @brief Ustawia treść, wygląd i informację o czasie wiadomości.
         * @details Własne wiadomości wyrównuje do prawej i dobiera paletę wiadomości wychodzących.
         *          Dla pending pokazuje oczekiwanie na serwer; dla potwierdzonej wiadomości wyświetla datę.
         * @param message Wiadomość przypisana do bąbelka.
         */
        fun bind(message: ChatMessage) {
            val outgoing = message.senderId == currentUid
            binding.root.gravity = if (outgoing) Gravity.END else Gravity.START
            binding.messageBubble.setBackgroundResource(
                if (outgoing) R.drawable.bg_bubble_outgoing else R.drawable.bg_bubble_incoming
            )
            val context = binding.root.context
            binding.messageText.setTextColor(ContextCompat.getColor(context,
                if (outgoing) R.color.offgrid_message_outgoing_text else R.color.offgrid_text))
            binding.messageTime.setTextColor(ContextCompat.getColor(context,
                if (outgoing) R.color.offgrid_message_outgoing_secondary else R.color.offgrid_text_secondary))
            binding.messageText.text = message.text
            val point = message.location
            binding.messageText.visibility = if (point == null) View.VISIBLE else View.GONE
            binding.locationCard.visibility = if (point == null) View.GONE else View.VISIBLE
            if (point == null) {
                binding.locationMap.clearLocation()
                binding.locationMap.setOnClickListener(null)
                binding.locationOpen.setOnClickListener(null)
            } else {
                val primaryColor = ContextCompat.getColor(context,
                    if (outgoing) R.color.offgrid_message_outgoing_text else R.color.offgrid_text)
                val secondaryColor = ContextCompat.getColor(context,
                    if (outgoing) R.color.offgrid_message_outgoing_secondary else R.color.offgrid_text_secondary)
                binding.locationTitle.setTextColor(primaryColor)
                listOf(binding.locationDescription, binding.locationAttribution, binding.locationCoordinates,
                    binding.locationAccuracy, binding.locationCaptured, binding.locationOpen).forEach {
                    it.setTextColor(secondaryColor)
                }
                binding.locationCoordinates.text = context.getString(R.string.chat_location_coordinates,
                    point.latitude, point.longitude)
                binding.locationAccuracy.visibility = if (point.accuracyMeters == null) View.GONE else View.VISIBLE
                point.accuracyMeters?.let {
                    binding.locationAccuracy.text = context.getString(R.string.chat_location_accuracy, it)
                }
                binding.locationCaptured.text = context.getString(R.string.chat_location_captured,
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        .format(Date(point.capturedAtMillis)))
                binding.locationMap.setLocation(point)
                binding.locationMap.setOnClickListener { LocationMapIntents.openPoint(context, point) }
                binding.locationOpen.setOnClickListener { LocationMapIntents.openPoint(context, point) }
                binding.locationAttribution.setOnClickListener { LocationMapIntents.openAttribution(context) }
            }
            binding.messageTime.text = if (message.pending) context.getString(R.string.chat_pending)
            else message.sentAt?.let {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(it)
            }.orEmpty()
        }
    }

    /**
     * @brief Udostępnia reguły porównywania elementów listy.
     */
    companion object {
        /**
         * @brief Strategia wykrywania tożsamości i zmian zawartości modeli ChatMessage.
         */
        private val DIFF = object : DiffUtil.ItemCallback<ChatMessage>() {
            /**
             * @brief Porównuje tożsamość dwóch elementów po identyfikatorze dokumentu.
             * @param old Model z poprzedniej listy.
             * @param new Model z nowej listy.
             * @return Wartość true dla tego samego ID dokumentu.
             */
            override fun areItemsTheSame(old: ChatMessage, new: ChatMessage) = old.id == new.id
            /**
             * @brief Porównuje pełną zawartość modeli przed odświeżeniem wiersza.
             * @param old Model z poprzedniej listy.
             * @param new Model z nowej listy.
             * @return Wartość true, gdy wszystkie pola modeli są równe.
             */
            override fun areContentsTheSame(old: ChatMessage, new: ChatMessage) = old == new
        }
    }
}
