package com.bookshelf.pdfsplitter.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitPlanTest {

    private fun pages(r: PlanResult): List<List<Int>> = (r as PlanResult.Ok).parts.map { it.pages }
    private fun error(r: PlanResult): String = (r as PlanResult.Error).message

    @Test fun everyPage() {
        assertEquals(listOf(listOf(1), listOf(2), listOf(3)), pages(SplitPlan.everyPage(3)))
        assertTrue(SplitPlan.everyPage(0) is PlanResult.Error)
    }

    @Test fun everyN() {
        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7)), pages(SplitPlan.everyN(7, 3)))
        assertEquals(5, pages(SplitPlan.everyN(10, 2)).size)
        assertTrue(SplitPlan.everyN(10, 0) is PlanResult.Error)
        assertTrue(SplitPlan.everyN(10, null) is PlanResult.Error)
        assertTrue(SplitPlan.everyN(10, 10) is PlanResult.Error)
    }

    @Test fun ranges() {
        assertEquals(
            listOf((1..5).toList(), (6..10).toList(), (11..12).toList()),
            pages(SplitPlan.ranges(12, "1-5, 6-10, 11-"))
        )
        assertEquals(listOf((1..3).toList(), listOf(7)), pages(SplitPlan.ranges(12, " -3 ;7 ")))
        assertEquals(listOf((2..4).toList()), pages(SplitPlan.ranges(12, "2 – 4")))
        // Overlaps are allowed: each range is its own file.
        assertEquals(listOf((1..5).toList(), (3..8).toList()), pages(SplitPlan.ranges(12, "1-5,3-8")))
    }

    @Test fun rangeErrors() {
        assertTrue(error(SplitPlan.ranges(12, "")).contains("Type"))
        assertTrue(error(SplitPlan.ranges(12, "1-20")).contains("12 pages"))
        assertTrue(error(SplitPlan.ranges(12, "8-3")).contains("backwards"))
        assertTrue(error(SplitPlan.ranges(12, "0-3")).contains("start at 1"))
        assertTrue(error(SplitPlan.ranges(12, "abc")).contains("abc"))
        assertTrue(error(SplitPlan.ranges(12, "1-2-3")).contains("1-2-3"))
        assertTrue(error(SplitPlan.ranges(12, "-")).contains("range"))
    }

    @Test fun pick() {
        assertEquals(listOf(listOf(3, 1, 7)), pages(SplitPlan.pick(10, listOf(3, 1, 7, 3), oneFile = true)))
        assertEquals(listOf(listOf(3), listOf(1)), pages(SplitPlan.pick(10, listOf(3, 1), oneFile = false)))
        assertTrue(SplitPlan.pick(10, emptyList(), true) is PlanResult.Error)
        assertTrue(error(SplitPlan.pick(10, listOf(11), true)).contains("11"))
    }

    @Test fun parsePageList() {
        val (list, err) = SplitPlan.parsePageList("1, 3, 5-7, 3", 10)
        assertNull(err)
        assertEquals(listOf(1, 3, 5, 6, 7), list)
        assertTrue(SplitPlan.parsePageList("1, 30", 10).second!!.contains("10 pages"))
    }

    @Test fun labelsAndNames() {
        assertEquals("1-3_5_7-8", SplitPlan.compactLabel(listOf(1, 2, 3, 5, 7, 8)))
        assertEquals("4", SplitPlan.compactLabel(listOf(4)))
        val long = SplitPlan.compactLabel((1..200 step 2).toList())
        assertTrue(long.length <= 40)
        assertTrue(long.endsWith("_etc"))
        assertEquals("My Book (final)", SplitPlan.baseName("My Book (final).PDF"))
        assertEquals("a_b_c", SplitPlan.baseName("a/b:c.pdf"))
        assertEquals("document", SplitPlan.baseName(null))
        assertEquals("Report_p1-5.pdf", SplitPlan.fileName("Report", OutputPart((1..5).toList())))
        assertEquals("1–5; 6–10 and 1 more",
            SplitPlan.describe(listOf(OutputPart((1..5).toList()), OutputPart((6..10).toList()), OutputPart(listOf(11))), show = 2))
    }

    @Test fun sizeLimit() {
        fun ok(mb: String, pages: String = "") = (SplitPlan.sizeLimit(20, mb, pages) as SizeLimitResult.Ok).limit
        fun err(mb: String, pages: String = "") = (SplitPlan.sizeLimit(20, mb, pages) as SizeLimitResult.Error).message
        assertEquals(SizeLimit(5_000_000, null), ok("5"))
        assertEquals(SizeLimit(2_500_000, null), ok("2.5"))
        assertEquals(SizeLimit(2_500_000, 30), ok(" 2,5 ", "30"))
        assertTrue(err("").contains("MB"))
        assertTrue(err("abc").contains("isn't a size"))
        assertTrue(err("0.05").contains("at least 0.1"))
        assertTrue(err("5", "0").contains("at least 1"))
        assertTrue(err("5", "x").contains("page count"))
        assertEquals("Each file up to 2.5 MB and 30 pages", SplitPlan.describe(ok("2.5", "30")))
        assertEquals("Each file up to 10 MB", SplitPlan.describe(ok("10")))
        assertEquals("1.25 MB", SplitPlan.mbText(1_250_000))
    }
}
