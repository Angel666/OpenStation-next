package com.openstation.launcher.ui.home

/** Logical page ids stay stable while their visual order is music, home, assistant. */
object HomePageOrder {
    private val pages = intArrayOf(1, 0, 2)

    fun orderedPages(): List<Int> = pages.toList()

    fun label(page: Int): String = when (page) {
        1 -> "Музыка"
        0 -> "Главная"
        2 -> "Ассистент"
        else -> ""
    }

    fun position(page: Int): Int = pages.indexOf(page).also { require(it >= 0) }

    fun adjacent(page: Int, direction: Int): Int? {
        require(direction == -1 || direction == 1)
        return pages.getOrNull(position(page) + direction)
    }
}
