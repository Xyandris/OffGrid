/**
 * @file app/src/main/java/com/example/offgrid/ChatIds.kt
 * @brief Identyfikatory prywatnych rozmów użytkowników.
 * @details Udostępnia deterministyczny klucz dokumentu chats/{chatId}, wspólny dla obu kont.
 */

package com.example.offgrid

import java.security.MessageDigest

/**
 * @brief Wyznacza wspólny identyfikator dokumentu rozmowy dla pary kont.
 * @details Sortowanie UID przed obliczeniem skrótu zapewnia tę samą ścieżkę dla obu rozmówców.
 */
internal object ChatIds {
    /**
     * @brief Oblicza deterministyczny identyfikator rozmowy dwóch różnych użytkowników.
     * @details Koduje posortowane UID z prefiksami długości, a następnie oblicza SHA-256.
     *          Prefiksy odróżniają pary również wtedy, gdy identyfikatory zawierają separatory.
     * @param firstUid UID pierwszego konta Firebase Authentication.
     * @param secondUid UID drugiego konta Firebase Authentication.
     * @return Skrót zapisany jako 64 małe znaki szesnastkowe.
     * @throws IllegalArgumentException Gdy UID są puste, zawierają tylko białe znaki albo są identyczne.
     */
    fun between(firstUid: String, secondUid: String): String {
        require(firstUid.isNotBlank() && secondUid.isNotBlank())
        require(firstUid != secondUid) { "Choose another user" }
        val input = listOf(firstUid, secondUid).sorted().joinToString("") { "${it.length}:$it" }
        return MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
