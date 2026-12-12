package com.example.weanit

import kotlin.random.Random

internal enum class SolitaireSuit(val symbol: String, val red: Boolean) {
    HEARTS("♥", true), CLUBS("♣", false), DIAMONDS("♦", true), SPADES("♠", false)
}

internal data class SolitaireCard(val suit: SolitaireSuit, val rank: Int) {
    val label get() = when (rank) {
        1 -> "A"
        11 -> "J"
        12 -> "Q"
        13 -> "K"
        else -> rank.toString()
    }
}

internal data class SolitairePile(val kind: Kind, val index: Int = 0, val depth: Int = 0) {
    enum class Kind { STOCK, WASTE, FOUNDATION, TABLEAU }
}

internal class SolitaireDeal(val drawCount: Int, deck: List<SolitaireCard> = deck().shuffled(Random.Default)) {
    val stock = deck.toMutableList()
    val waste = mutableListOf<SolitaireCard>()
    private var drawRemaining = 0
    val visibleWaste: List<SolitaireCard> get() = waste.takeLast(drawRemaining)
    val foundations = List(4) { mutableListOf<SolitaireCard>() }
    val columns = List(7) { column -> MutableList(column + 1) { stock.removeAt(stock.lastIndex) } }
    val hidden = IntArray(7) { it }
    val placed get() = foundations.sumOf { it.size }
    val won get() = placed == 52

    val canComplete get() = !won && stock.isEmpty() && waste.isEmpty() && hidden.all { it == 0 }

    fun nextCompletionMove(): Pair<SolitairePile, SolitairePile>? {
        if (!canComplete) return null
        return columns.indices.firstNotNullOfOrNull { index ->
            val card = columns[index].lastOrNull() ?: return@firstNotNullOfOrNull null
            val suit = card.suit.ordinal
            if (card.rank != foundations[suit].size + 1) return@firstNotNullOfOrNull null
            SolitairePile(SolitairePile.Kind.TABLEAU, index, columns[index].lastIndex) to
                SolitairePile(SolitairePile.Kind.FOUNDATION, suit)
        }
    }

    fun draw(): Boolean {
        if (stock.isEmpty()) {
            if (waste.isEmpty()) return false
            stock.addAll(waste.asReversed())
            waste.clear()
            drawRemaining = 0
        } else {
            drawRemaining = minOf(drawCount, stock.size)
            repeat(drawRemaining) { waste.add(stock.removeAt(stock.lastIndex)) }
        }
        return true
    }

    fun cards(source: SolitairePile): List<SolitaireCard> = when (source.kind) {
        SolitairePile.Kind.WASTE -> listOfNotNull(visibleWaste.lastOrNull()).takeIf { source.depth == 0 }.orEmpty()
        SolitairePile.Kind.FOUNDATION -> listOfNotNull(foundations[source.index].lastOrNull())
        SolitairePile.Kind.TABLEAU -> columns[source.index].let { column ->
            if (source.depth in hidden[source.index] until column.size) column.drop(source.depth) else emptyList()
        }
        SolitairePile.Kind.STOCK -> emptyList()
    }

    fun move(source: SolitairePile, target: SolitairePile): Boolean {
        if (source.kind == target.kind && source.index == target.index) return false
        val moving = cards(source)
        val first = moving.firstOrNull() ?: return false
        val destination = when (target.kind) {
            SolitairePile.Kind.FOUNDATION -> foundations[target.index].takeIf {
                moving.size == 1 && target.index == first.suit.ordinal && first.rank == it.size + 1
            }
            SolitairePile.Kind.TABLEAU -> columns[target.index].takeIf {
                val bottom = it.lastOrNull()
                if (bottom == null) first.rank == 13
                else bottom.rank == first.rank + 1 && bottom.suit.red != first.suit.red
            }
            else -> null
        } ?: return false
        when (source.kind) {
            SolitairePile.Kind.WASTE -> {
                waste.removeAt(waste.lastIndex)
                drawRemaining--
            }
            SolitairePile.Kind.FOUNDATION -> foundations[source.index].removeAt(foundations[source.index].lastIndex)
            SolitairePile.Kind.TABLEAU -> {
                val column = columns[source.index]
                column.subList(source.depth, column.size).clear()
                hidden[source.index] = minOf(hidden[source.index], (column.size - 1).coerceAtLeast(0))
            }
            SolitairePile.Kind.STOCK -> return false
        }
        destination.addAll(moving)
        return true
    }

    fun autoMove(source: SolitairePile): Boolean {
        val first = cards(source).firstOrNull() ?: return false
        return move(source, SolitairePile(SolitairePile.Kind.FOUNDATION, first.suit.ordinal)) ||
            columns.indices.any { move(source, SolitairePile(SolitairePile.Kind.TABLEAU, it)) }
    }

    fun score(seconds: Long): Int =
        (placed * 100 + if (won) 3000 else 0) * 600 / (600 + seconds.coerceAtLeast(0)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    companion object {
        fun deck() = SolitaireSuit.entries.flatMap { suit -> (1..13).map { SolitaireCard(suit, it) } }
    }
}
