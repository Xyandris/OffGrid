/**
 * @file app/src/main/java/com/example/offgrid/ConversationAdapter.kt
 * @brief Adapter listy prywatnych rozmów.
 * @details Wiąże modele Conversation z układem item_conversation.xml.
 */

package com.example.offgrid

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.offgrid.databinding.ItemConversationBinding
import java.text.DateFormat

/**
 * @brief Łączy modele Conversation z wierszami RecyclerView.
 * @details Wyświetla nazwę rozmówcy, inicjały, podgląd ostatniej wiadomości oraz lokalnie sformatowaną datę.
 * @param onClick Akcja wywoływana po kliknięciu podglądu rozmowy.
 */
internal class ConversationAdapter(private val onClick: (Conversation) -> Unit) :
    ListAdapter<Conversation, ConversationAdapter.Holder>(DIFF) {
    private var unreadCounts: Map<String, Int> = emptyMap()

    fun submitUnreadCounts(counts: Map<String, Int>) {
        val previous = unreadCounts
        unreadCounts = counts.toMap()
        currentList.forEachIndexed { index, conversation ->
            if (previous[conversation.id] != unreadCounts[conversation.id]) notifyItemChanged(index)
        }
    }

    /**
     * @brief Tworzy uchwyt widoku pojedynczego elementu listy.
     * @param parent Kontener RecyclerView, do którego trafi wiersz.
     * @param viewType Typ widoku; adapter używa jednego układu.
     * @return Uchwyt z wygenerowanym powiązaniem ItemConversationBinding.
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        ItemConversationBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    /**
     * @brief Przypisuje aktualny model do widoku wskazanego wiersza.
     * @param holder Uchwyt wiersza przeznaczonego do odświeżenia.
     * @param position Indeks modelu w bieżącej liście adaptera.
     */
    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    /**
     * @brief Przechowuje widoki i wiąże je z modelem pojedynczego wiersza.
     * @param binding Powiązanie układu ItemConversationBinding.
     */
    inner class Holder(private val binding: ItemConversationBinding) : RecyclerView.ViewHolder(binding.root) {
        /**
         * @brief Ustawia podgląd rozmowy i akcję otwarcia czatu.
         * @details Dla pustej historii pokazuje tekst zastępczy, a datę formatuje zgodnie z ustawieniami urządzenia.
         * @param conversation Rozmowa wyświetlana w tym wierszu.
         */
        fun bind(conversation: Conversation) {
            binding.conversationName.text = conversation.peerName
            binding.conversationAvatar.text = UserSearchText.initials(conversation.peerName)
            binding.conversationPreview.text = conversation.lastMessageText.ifEmpty {
                binding.root.context.getString(R.string.chat_no_messages)
            }
            binding.conversationTime.text = conversation.updatedAt?.let {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(it)
            }.orEmpty()
            val unread = unreadCounts[conversation.id] ?: 0
            binding.conversationUnreadCount.text = unread.toString()
            binding.conversationUnreadCount.visibility = if (unread > 0) View.VISIBLE else View.GONE
            binding.conversationUnreadCount.contentDescription = binding.root.resources.getQuantityString(
                R.plurals.chat_unread_messages, unread, unread
            )
            binding.root.setOnClickListener { onClick(conversation) }
        }
    }

    /**
     * @brief Udostępnia reguły porównywania elementów listy.
     */
    companion object {
        /**
         * @brief Strategia wykrywania tożsamości i zmian zawartości modeli Conversation.
         */
        private val DIFF = object : DiffUtil.ItemCallback<Conversation>() {
            /**
             * @brief Porównuje tożsamość dwóch elementów po identyfikatorze dokumentu.
             * @param old Model z poprzedniej listy.
             * @param new Model z nowej listy.
             * @return Wartość true dla tego samego ID dokumentu.
             */
            override fun areItemsTheSame(old: Conversation, new: Conversation) = old.id == new.id
            /**
             * @brief Porównuje pełną zawartość modeli przed odświeżeniem wiersza.
             * @param old Model z poprzedniej listy.
             * @param new Model z nowej listy.
             * @return Wartość true, gdy wszystkie pola modeli są równe.
             */
            override fun areContentsTheSame(old: Conversation, new: Conversation) = old == new
        }
    }
}
