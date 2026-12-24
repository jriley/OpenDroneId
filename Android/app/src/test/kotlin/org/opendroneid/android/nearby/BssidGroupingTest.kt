package org.opendroneid.android.nearby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BssidGroupingTest {
    private fun bssid(text: String) = checkNotNull(Bssid.parse(text))

    private fun groupsOf(vararg bssids: String): List<List<String>> =
        BssidGrouping.group(bssids.map { network(it) }).map { group -> group.map { it.bssid.toString() } }

    @Test
    fun `a derived first byte with identical other bytes is a sibling`() {
        assertTrue(BssidGrouping.areSiblings(bssid("a0:68:7e:11:22:33"), bssid("a6:68:7e:11:22:33")))
    }

    @Test
    fun `a different first byte alone, with neither locally administered, is not enough`() {
        assertFalse(BssidGrouping.areSiblings(bssid("a0:68:7e:11:22:33"), bssid("b0:68:7e:11:22:33")))
    }

    @Test
    fun `the same first 5 bytes with last bytes within 8 are siblings`() {
        assertTrue(BssidGrouping.areSiblings(bssid("a0:68:7e:11:22:30"), bssid("a0:68:7e:11:22:38")))
        assertFalse(BssidGrouping.areSiblings(bssid("a0:68:7e:11:22:30"), bssid("a0:68:7e:11:22:39")))
    }

    @Test
    fun `a derived first byte and a near last byte together are siblings`() {
        assertTrue(BssidGrouping.areSiblings(bssid("a0:68:7e:11:22:30"), bssid("a6:68:7e:11:22:33")))
        assertFalse(BssidGrouping.areSiblings(bssid("a0:68:7e:11:22:30"), bssid("a6:68:7e:11:22:39")))
    }

    @Test
    fun `a BSSID is no sibling of itself, and different makers are never siblings`() {
        assertFalse(BssidGrouping.areSiblings(bssid("a0:68:7e:11:22:33"), bssid("a0:68:7e:11:22:33")))
        assertFalse(BssidGrouping.areSiblings(bssid("a0:68:7e:11:22:33"), bssid("a0:68:7f:11:22:33")))
    }

    @Test
    fun `groups are chained, ordered by their lowest BSSID`() {
        val groups = groupsOf(
            "c0:c1:c0:00:00:10",
            "a6:68:7e:11:22:33",
            "a0:68:7e:11:22:33",
            "a0:68:7e:11:22:3a",
            "a0:68:7e:11:22:42", // within 8 of ...3a, so chained in
            "c0:c1:c0:00:00:70",
        )

        assertEquals(
            listOf(
                listOf("a0:68:7e:11:22:33", "a0:68:7e:11:22:3a", "a0:68:7e:11:22:42", "a6:68:7e:11:22:33"),
                listOf("c0:c1:c0:00:00:10"),
                listOf("c0:c1:c0:00:00:70"),
            ),
            groups,
        )
    }

    @Test
    fun `nothing in, nothing out`() {
        assertEquals(emptyList<List<String>>(), groupsOf())
    }
}
