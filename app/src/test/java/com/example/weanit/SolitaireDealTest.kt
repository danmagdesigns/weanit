package com.example.weanit

import com.example.weanit.SolitairePile.Kind
import org.junit.Assert.*
import org.junit.Test

class SolitaireDealTest {
    @Test fun dealsSevenColumnsAndRecyclesDrawThreeInOrder() {
        val game = SolitaireDeal(3, SolitaireDeal.deck())
        assertEquals((1..7).toList(), game.columns.map { it.size })
        assertArrayEquals(IntArray(7) { it }, game.hidden)
        val original = game.stock.toList()
        repeat(8) { game.draw() }
        assertEquals(original.asReversed(), game.waste)
        game.draw()
        assertTrue(game.waste.isEmpty())
        assertEquals(original, game.stock)
        game.draw()
        assertEquals(original.takeLast(3).asReversed(), game.waste)
        val single = SolitaireDeal(1)
        single.draw()
        assertEquals(1, single.waste.size)
    }

    @Test fun latestDrawShrinksWithoutRefillingFromEarlierDraws() {
        val game = SolitaireDeal(3)
        val aces = SolitaireSuit.entries.take(3).map { SolitaireCard(it, 1) }
        game.draw()
        val previousDraw = game.waste.toList()
        game.stock.addAll(aces)
        game.draw()
        val source = SolitairePile(Kind.WASTE)
        assertEquals(aces.asReversed(), game.visibleWaste)
        for ((index, ace) in aces.withIndex()) {
            assertTrue(game.move(source, SolitairePile(Kind.FOUNDATION, ace.suit.ordinal)))
            assertEquals(2 - index, game.visibleWaste.size)
        }
        assertTrue(game.cards(source).isEmpty())
        assertEquals(previousDraw, game.waste)
        assertTrue(game.draw())
        assertEquals(3, game.visibleWaste.size)
    }

    @Test fun autoMovesOntoOppositeColourAndInvalidDropsLeaveCardsInPlace() {
        val game = SolitaireDeal(1)
        game.hidden.fill(0)
        game.columns.forEach { it.clear() }
        val eight = SolitaireCard(SolitaireSuit.CLUBS, 8)
        val nine = SolitaireCard(SolitaireSuit.HEARTS, 9)
        game.stock.add(eight)
        game.draw()
        game.columns[1].add(nine)
        val waste = SolitairePile(Kind.WASTE)
        assertFalse(game.move(waste, SolitairePile(Kind.TABLEAU)))
        assertEquals(eight, game.waste.last())
        assertTrue(game.autoMove(waste))
        assertEquals(listOf(nine, eight), game.columns[1])
        assertTrue(game.waste.isEmpty())
    }

    @Test fun movesAStackAndRevealsTheCardBeneathIt() {
        val game = SolitaireDeal(1)
        val concealed = SolitaireCard(SolitaireSuit.CLUBS, 4)
        val queen = SolitaireCard(SolitaireSuit.DIAMONDS, 12)
        val jack = SolitaireCard(SolitaireSuit.SPADES, 11)
        val king = SolitaireCard(SolitaireSuit.CLUBS, 13)
        game.columns[0].apply { clear(); addAll(listOf(concealed, queen, jack)) }
        game.columns[1].apply { clear(); add(king) }
        game.hidden[0] = 1
        game.hidden[1] = 0
        assertFalse(game.move(SolitairePile(Kind.TABLEAU), SolitairePile(Kind.TABLEAU, 1)))
        assertTrue(game.move(SolitairePile(Kind.TABLEAU, depth = 1), SolitairePile(Kind.TABLEAU, 1)))
        assertEquals(listOf(king, queen, jack), game.columns[1])
        assertEquals(0, game.hidden[0])
        assertEquals(listOf(concealed), game.cards(SolitairePile(Kind.TABLEAU)))
    }

    @Test fun autoCompleteRequiresAnEmptyDrawAreaAndRevealedTableau() {
        val game = SolitaireDeal(3)
        assertFalse(game.canComplete)
        game.stock.clear()
        assertFalse(game.canComplete)
        game.hidden.fill(0)
        game.waste.add(SolitaireCard(SolitaireSuit.HEARTS, 1))
        assertFalse(game.canComplete)
        game.waste.clear()
        assertTrue(game.canComplete)
    }

    @Test fun autoCompleteMovesAllCardsToTheirFoundationsInOrder() {
        val game = SolitaireDeal(1)
        game.stock.clear()
        game.hidden.fill(0)
        game.columns.forEach { it.clear() }
        SolitaireSuit.entries.forEachIndexed { index, suit ->
            game.columns[index].addAll((13 downTo 1).map { SolitaireCard(suit, it) })
        }
        repeat(52) {
            val (source, target) = checkNotNull(game.nextCompletionMove())
            assertTrue(game.move(source, target))
        }
        assertTrue(game.won)
        assertNull(game.nextCompletionMove())
    }

    @Test fun foundationsRequireTheirSuitInOrderAndFasterFinishesScoreMore() {
        val game = SolitaireDeal(1)
        val ace = SolitaireCard(SolitaireSuit.SPADES, 1)
        val source = SolitairePile(Kind.WASTE)
        game.stock.add(ace)
        game.draw()
        assertFalse(game.move(source, SolitairePile(Kind.FOUNDATION, 0)))
        assertTrue(game.autoMove(source))
        assertEquals(listOf(ace), game.foundations[ace.suit.ordinal])
        assertTrue(game.score(10) > game.score(40))
        game.foundations.forEachIndexed { index, pile ->
            pile.clear()
            pile.addAll((1..13).map { SolitaireCard(SolitaireSuit.entries[index], it) })
        }
        assertTrue(game.won)
        assertEquals(8200, game.score(0))
    }
}
