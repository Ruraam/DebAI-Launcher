package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebupJsonTest {
    private val fixture =
        """
        {"schema":1,"command":"search","query":"fastfetch","source":"all","complete":true,"errors":[],"results":[
        {"name":"fastfetch","description":"neofetch-like tool for fetching system information","source":"apt","repo":null,"version_available":"2.40.4+dfsg-1","version_installed":"2.40.4+dfsg-1","architecture":"arm64","compatible":true,"size_bytes":506000,"state":"installed","protected":false,"actions":["remove"],"limitations":[]},
        {"name":"fastfetch","description":"","source":"catalog","repo":"fastfetch-cli/fastfetch","version_available":"2.72.0","version_installed":"2.40.4+dfsg-1","architecture":"arm64","compatible":true,"size_bytes":1556270,"state":"update_available","protected":false,"actions":["update"],"limitations":["publisher_checksum_unavailable"]},
        {"name":"termscp","description":"terminal \"file\" transfert \u00e9","source":"github","repo":"veeso/termscp","version_available":"1.2.4","version_installed":"1.2.3-1","architecture":"arm64","compatible":true,"size_bytes":777,"state":"update_available","protected":false,"actions":["update"],"limitations":["package_name_unverified"]}
        ]}
        """.trimIndent()

    @Test fun readsSearchResultsAcrossSources() {
        val results = DebupJson.parseSearchResults(fixture)
        assertEquals(3, results?.size)
        assertEquals(
            Package("fastfetch", "2.40.4+dfsg-1", "neofetch-like tool for fetching system information", "APT", true, null, false),
            results?.firstOrNull { it.debupRepo == null },
        )
        assertEquals(
            Package("fastfetch", "2.72.0", "", "fastfetch-cli/fastfetch", false, "fastfetch-cli/fastfetch", true),
            results?.firstOrNull { it.repo == "fastfetch-cli/fastfetch" },
        )
        val github = results?.firstOrNull { it.debupRepo == "veeso/termscp" }
        assertEquals("termscp", github?.name)
        assertEquals("terminal \"file\" transfert é", github?.description)
        assertTrue(github?.updateAvailable == true)
    }

    @Test fun readsPlanIdFromTransactionOutput() {
        val out =
            "{\"event\":\"stage\",\"stage\":\"simulating\",\"transaction_id\":\"t-1\"}\n" +
                "{\"schema\":1,\"command\":\"install\",\"action\":\"plan\",\"plan\":{\"transaction_id\":\"t-1\"},\"complete\":true}\n"
        assertEquals("t-1", DebupJson.parsePlanId(out))
        assertEquals(null, DebupJson.parsePlanId("{\"schema\":1,\"plan\":null}"))
        assertEquals(null, DebupJson.parsePlanId("not json"))
    }

    @Test fun translatesTransactionEventsForLogs() {
        assertEquals(
            "debup: simulating",
            DebupJson.eventText("{\"event\":\"stage\",\"stage\":\"simulating\",\"transaction_id\":\"t-1\"}"),
        )
        assertEquals(
            "debup: plan ready",
            DebupJson.eventText("{\"schema\":1,\"command\":\"install\",\"action\":\"plan\",\"plan\":{},\"applied\":false,\"complete\":true}"),
        )
        assertEquals(
            "debup: finished",
            DebupJson.eventText("{\"schema\":1,\"command\":\"install\",\"action\":\"apply\",\"applied\":true,\"complete\":true}"),
        )
        assertEquals("plain apt output line", DebupJson.eventText("plain apt output line"))
    }

    @Test fun rejectsUnknownSchemaAndMalformedOutput() {
        assertNull(DebupJson.parseSearchResults(fixture.replace("\"schema\":1", "\"schema\":2")))
        assertNull(DebupJson.parseSearchResults(fixture.replace("\"command\":\"search\"", "\"command\":\"list\"")))
        assertNull(DebupJson.parseSearchResults("not json at all"))
        assertNull(DebupJson.parseSearchResults(""))
        assertNull(DebupJson.parseSearchResults("{\"schema\":1,\"command\":\"search\",\"results\":["))
    }
}
