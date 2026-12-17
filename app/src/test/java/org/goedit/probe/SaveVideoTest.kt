package org.goedit.probe

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class SaveVideoTest {
    private val destinations = listOf("Movies", "Download")

    @Test
    fun onlyPublishesAfterBothWrites() {
        val events = mutableListOf<String>()
        writeCopies(destinations, { it }, { events.add(it) }, { events.add("published") }, { fail() })
        assertEquals(destinations + "published", events)
    }

    @Test
    fun failedSecondWriteCleansUpBothFiles() {
        val deleted = mutableListOf<String>()
        val exception = assertThrows(IOException::class.java) {
            writeCopies(destinations, { it }, {
                if (it == "Download") throw IOException("ENOSPC")
            }, { fail() }, { deleted.add(it) })
        }
        assertTrue(exception.isOutOfSpace())
        assertEquals(destinations, deleted)
    }

    @Test
    fun failedInsertOnlyRemovesNewFiles() {
        val deleted = mutableListOf<String>()
        assertThrows(IllegalStateException::class.java) {
            writeCopies(destinations, {
                check(it != "Download")
                it
            }, {}, { fail() }, { deleted.add(it) })
        }
        assertEquals(listOf("Movies"), deleted)
    }
}
