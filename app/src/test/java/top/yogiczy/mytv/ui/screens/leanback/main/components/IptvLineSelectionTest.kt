package top.yogiczy.mytv.ui.screens.leanback.main.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IptvLineSelectionTest {
    @Test
    fun failedLineTwoShouldTryLineThreeThenLineOne() {
        val lineThree = IptvLineSelection.nextUntriedIndex(
            currentIndex = 1,
            urlCount = 3,
            triedIndices = setOf(1),
        )
        assertEquals(2, lineThree)

        val lineOne = IptvLineSelection.nextUntriedIndex(
            currentIndex = 2,
            urlCount = 3,
            triedIndices = setOf(1, 2),
        )
        assertEquals(0, lineOne)
    }

    @Test
    fun allFailedLinesShouldReturnNull() {
        val next = IptvLineSelection.nextUntriedIndex(
            currentIndex = 0,
            urlCount = 3,
            triedIndices = setOf(0, 1, 2),
        )
        assertNull(next)
    }

    @Test
    fun rememberedUrlShouldBeSelectedEvenWhenNotFirst() {
        val index = IptvLineSelection.findRememberedIndex(
            urls = listOf("line1", "line2", "line3"),
            rememberedUrl = "line2",
        )
        assertEquals(1, index)
    }
}
