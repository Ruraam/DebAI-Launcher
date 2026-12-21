package dev.omalauncher.linux

import java.util.Base64
import java.util.concurrent.TimeUnit

class UmlHelloTest : junit.framework.TestCase() {
    fun testSerialHelloOnAndroid() {
        val backend = UmlBackend({})
        val hello = """{"t":"hello","v":1}"""
        assertTrue(backend.onLine("@@" + Base64.getEncoder().encodeToString(hello.toByteArray())))
        backend.hello.get(1, TimeUnit.SECONDS)
    }
}
