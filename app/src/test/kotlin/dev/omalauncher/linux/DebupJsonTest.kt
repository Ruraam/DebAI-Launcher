package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebupJsonTest {
    @Test
    fun progressKeepsIndentationAndLatestRedraw() {
        assertEquals("  95%", DebupJson.eventText("10%\r  \u001b[32m95%\u001b[0m\r"))
    }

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
            Package(
                "fastfetch", "2.40.4+dfsg-1", "neofetch-like tool for fetching system information", "APT", true, null, false,
                installedVersion = "2.40.4+dfsg-1", installedSource = "APT", architecture = "arm64",
            ),
            results?.firstOrNull { it.debupRepo == null },
        )
        assertEquals(
            Package(
                "fastfetch", "2.72.0", "", "fastfetch-cli/fastfetch", false, "fastfetch-cli/fastfetch", true,
                installedVersion = "2.40.4+dfsg-1", installedSource = "fastfetch-cli/fastfetch", architecture = "arm64",
            ),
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

    @Test fun readsCatalogHistoryQuotaAndInspect() {
        val catalog =
            DebupJson.parseCatalog(
                """{"schema":1,"command":"catalog","entries":[{"name":"hyperfine","repo":"sharkdp/hyperfine","source":"catalog","expected_package":null},{"name":"bottom","repo":"ClementTsang/bottom","source":"catalog","expected_package":"bottom-arm64"}],"errors":[],"complete":true}""",
            )
        assertEquals(2, catalog?.size)
        assertEquals(Package("hyperfine", "", "", "sharkdp/hyperfine", false, "sharkdp/hyperfine"), catalog?.firstOrNull())
        assertEquals("ClementTsang/bottom", catalog?.getOrNull(1)?.debupRepo)

        val history =
            DebupJson.parseHistory(
                """{"schema":1,"command":"history","entries":[{"id":3,"time":"2026-12-15T12:00:00Z","action":"update","package":"termscp","repo":"veeso/termscp","source":"github","old_version":"1.2.3-1","new_version":"1.2.4-1","success":true,"error":null}],"errors":[],"complete":true}""",
            )
        assertEquals(3L, history?.firstOrNull()?.id)
        assertEquals("veeso/termscp", history?.firstOrNull()?.repo)
        assertEquals("1.2.3-1", history?.firstOrNull()?.oldVersion)
        assertTrue(history?.firstOrNull()?.success == true)

        assertEquals(
            4999 to 5000,
            DebupJson.parseQuota("""{"schema":1,"command":"stats","quota":{"remaining":4999,"limit":5000,"reset_at":1}}"""),
        )
        assertNull(DebupJson.parseQuota("""{"schema":1,"command":"stats","quota":null}"""))

        val inspect =
            DebupJson.parseInspect(
                """{"schema":1,"command":"inspect","repo":"fastfetch-cli/fastfetch","data":{"repo":"fastfetch-cli/fastfetch","package":"fastfetch","version":"2.72.0","architecture":"arm64","description":"tool","maintainer":"Someone","tag":"2.72.0","size_bytes":1234,"sha256":"abc","maintainer_scripts":{"postinst":{"content":"echo hi","truncated":false}},"files":["./usr/bin/fastfetch"]},"errors":[],"complete":true}""",
            )
        assertEquals("fastfetch", inspect?.packageName)
        assertEquals("echo hi", inspect?.scripts?.get("postinst"))
        assertEquals(listOf("./usr/bin/fastfetch"), inspect?.files)
        assertEquals(1234L, inspect?.sizeBytes)
    }

    @Test fun readsTransactionPlansAndStreamedEntries() {
        val plan =
            DebupJson.parsePlan(
                "{\"event\":\"stage\",\"stage\":\"simulating\"}\n" +
                    "{\"schema\":1,\"command\":\"remove\",\"action\":\"plan\",\"plan\":{\"transaction_id\":\"t-9\",\"action\":\"remove\",\"package\":\"termscp\",\"repo\":\"veeso/termscp\",\"source_from\":\"installed\",\"source_to\":\"none\",\"version_from\":\"1.2.3-1\",\"version_to\":null,\"removals\":[\"libdep\"],\"size_bytes\":null},\"applied\":false,\"complete\":true}",
            )
        assertEquals("t-9", plan?.transactionId)
        assertEquals("remove", plan?.action)
        assertEquals(listOf("libdep"), plan?.removals)
        assertEquals(
            "termscp",
            DebupJson.parseEntryEvent(
                "{\"event\":\"entry\",\"entry\":{\"name\":\"termscp\",\"source\":\"github\",\"repo\":\"veeso/termscp\",\"version_available\":\"1.2.4\",\"version_installed\":\"1.2.3-1\",\"architecture\":\"arm64\",\"state\":\"update_available\"}}",
            )?.name,
        )
        assertEquals(null, DebupJson.parseEntryEvent("{\"event\":\"stage\",\"stage\":\"apt\"}"))
        assertEquals(null, DebupJson.parsePlan("{\"schema\":1,\"plan\":null}"))
    }

    @Test fun readsDoctorConfigAndTotals() {
        val checks =
            DebupJson.parseDoctor(
                """{"schema":1,"command":"doctor","checks":[{"name":"dpkg_audit","status":"ok","detail":"clean"},{"name":"github_api","status":"warn","detail":"offline"}],"errors":[],"complete":true}""",
            )
        assertEquals(2, checks?.size)
        assertEquals("warn", checks?.getOrNull(1)?.status)
        val config =
            DebupJson.parseConfig(
                """{"schema":1,"command":"config","data":{"version":"5.0.0~exp2","authenticated":true,"quota":{"remaining":4997,"limit":5000,"reset_at":1},"sources":[{"package":"termscp","repo":"veeso/termscp","status":"active"}],"tracked_count":1,"cache_size_bytes":2048,"catalog_entries":591,"probe_concurrency":6,"locked_packages":["lockedpkg"]},"errors":[],"complete":true}""",
            )
        assertEquals("5.0.0~exp2", config?.version)
        assertEquals(4997, config?.quotaRemaining)
        assertEquals(6, config?.probeConcurrency)
        assertEquals(listOf("lockedpkg"), config?.lockedPackages)
        assertEquals(591, config?.catalogEntries)
        assertEquals(406, DebupJson.parseAptTotal("""{"schema":1,"command":"stats","apt_packages":406}"""))
        assertNull(DebupJson.parseDoctor("""{"schema":2,"command":"doctor","checks":[]}"""))
    }

    @Test fun readsUndoProposalAndUpgradePlan() {
        val proposal =
            DebupJson.parseUndo(
                """{"schema":1,"command":"undo","proposal":{"action":"reinstall","package":"termscp","repo":"veeso/termscp","tag":"v1.2.3","from_version":"1.2.3-1","current_version":"1.2.4-1"},"limitations":[],"errors":[],"complete":true}""",
            )
        assertEquals("termscp", proposal?.packageName)
        assertEquals("1.2.3-1", proposal?.fromVersion)
        assertEquals("1.2.4-1", proposal?.currentVersion)
        assertNull(DebupJson.parseUndo("""{"schema":1,"command":"undo","proposal":null,"limitations":["apt_downgrade_not_supported"],"errors":[],"complete":true}"""))
        assertNull(DebupJson.parseUndo("""{"schema":2,"command":"undo","proposal":{"package":"x","repo":"a/b","from_version":"1"}}"""))
        val upgrade =
            DebupJson.parsePlan(
                """{"event":"stage","stage":"plan_ready"}""" + "\n" +
                    """{"schema":1,"command":"upgrade","action":"plan","plan":{"transaction_id":"up-1","action":"upgrade","package":null,"repo":null,"source_from":"installed","source_to":"apt+github","version_from":null,"version_to":null},"applied":false,"complete":true}""",
            )
        assertEquals("up-1", upgrade?.transactionId)
        assertEquals("upgrade", upgrade?.action)
        assertEquals("", upgrade?.packageName)
    }

    @Test fun readsMultipleArchitecturesAndPlanCancellation() {
        val catalog =
            DebupJson.parseCatalog(
                """{"schema":1,"command":"catalog","entries":[{"name":"ali","repo":"owner/ali","architectures":["amd64","arm64","armhf","i386"]},{"name":"bleachbit","repo":"owner/bleachbit","architectures":["all"]},{"name":"mystery","repo":"owner/mystery"}],"errors":[],"complete":true}""",
            )
        assertEquals(listOf("amd64", "arm64", "armhf", "i386"), catalog?.firstOrNull()?.architectures)
        assertEquals(listOf("all"), catalog?.getOrNull(1)?.architectures)
        assertEquals(emptyList<String>(), catalog?.getOrNull(2)?.architectures)
        val entry =
            DebupJson.parseEntryEvent(
                """{"event":"entry","entry":{"name":"ali","source":"github","repo":"owner/ali","version_available":"1.0","version_installed":null,"architecture":"arm64","architectures":["amd64","arm64"],"state":"available"}}""",
            )
        assertEquals(listOf("amd64", "arm64"), entry?.architectures)
        assertEquals(
            true,
            DebupJson.parsePlanCancelled("""{"schema":1,"command":"plan","action":"cancel","transaction_id":"t-1","cancelled":true,"errors":[],"complete":true}"""),
        )
        assertEquals(
            false,
            DebupJson.parsePlanCancelled("""{"schema":1,"command":"plan","action":"cancel","cancelled":false}"""),
        )
        assertEquals(
            false,
            DebupJson.parsePlanCancelled("""{"schema":2,"command":"plan","action":"cancel","cancelled":true}"""),
        )
        assertEquals(false, DebupJson.parsePlanCancelled("not json"))
    }

    @Test fun readsTrackedListFromJsonEnvelope() {
        val tracked =
            DebupJson.parseTrackedList(
                """{"schema":1,"command":"list","packages":[{"package":"uraam","repo":"Ruraam/Uraam","status":"active","installed_version":"5.2.0","latest_version":"5.2.0","state":"up_to_date"},{"package":"fastfetch","repo":"fastfetch-cli/fastfetch","status":"active","installed_version":"2.72.0","latest_version":"2.72.0","state":"up_to_date"},{"package":"broken","status":"active"}]}""",
            )
        assertEquals(mapOf("uraam" to "Ruraam/Uraam", "fastfetch" to "fastfetch-cli/fastfetch"), tracked)
        assertEquals(emptyMap<String, String>(), DebupJson.parseTrackedList("""{"schema":1,"command":"list","packages":[]}"""))
        assertNull(DebupJson.parseTrackedList("""{"schema":2,"command":"list","packages":[]}"""))
        assertNull(DebupJson.parseTrackedList("""{"schema":1,"command":"stats","packages":[]}"""))
        assertNull(DebupJson.parseTrackedList("not json"))
    }

    @Test fun rejectsUnknownSchemaAndMalformedOutput() {
        assertNull(DebupJson.parseSearchResults(fixture.replace("\"schema\":1", "\"schema\":2")))
        assertNull(DebupJson.parseSearchResults(fixture.replace("\"command\":\"search\"", "\"command\":\"list\"")))
        assertNull(DebupJson.parseSearchResults("not json at all"))
        assertNull(DebupJson.parseSearchResults(""))
        assertNull(DebupJson.parseSearchResults("{\"schema\":1,\"command\":\"search\",\"results\":["))
    }
}
