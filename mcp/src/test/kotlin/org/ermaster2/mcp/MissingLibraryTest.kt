package org.ermaster2.mcp

import org.ermaster2.aiops.AiOpException
import org.jetbrains.skiko.LibraryLoadException
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame

class MissingLibraryTest {

    private val file = "/opt/ermaster2/lib/app/libskiko-linux-x64.so"

    /** As Skiko and Java really throw it. */
    private fun notLoaded(reason: String) =
        ExceptionInInitializerError(LibraryLoadException("Failed to load library $file", UnsatisfiedLinkError("$file: $reason")))

    private val again = NoClassDefFoundError("Could not initialize class org.jetbrains.skia.Font")
        .apply { initCause(ExceptionInInitializerError("Exception org.jetbrains.skiko.LibraryLoadException: Failed to load library $file [in thread \"main\"]")) }

    @BeforeTest
    fun forget() {
        McpTools.loadError = null
    }

    private fun refused(error: Error) = assertFailsWith<AiOpException> { McpTools.drawing { throw error } }.message!!

    @Test
    fun `without the graphics libraries the answer names the missing one`() {
        for (reason in listOf("cannot open shared object file: No such file or directory", "Kann die Shared-Object-Datei nicht öffnen: Datei oder Verzeichnis nicht gefunden")) {
            forget()
            assertContains(refused(notLoaded("libGL.so.1: $reason")), "the system library libGL.so.1 is missing")
            // the second attempt in the same process
            assertContains(refused(again), "the system library libGL.so.1 is missing")
        }
    }

    @Test
    fun `another reason is passed on`() {
        val answer = refused(notLoaded("/lib/x86_64-linux-gnu/libc.so.6: version `GLIBC_2.38' not found"))
        assertContains(answer, "GLIBC_2.38")
        assertFalse("is missing" in answer)
    }

    @Test
    fun `other errors stay as they are`() {
        val error = NoClassDefFoundError("org/example/Missing")
        assertSame<Throwable>(error, assertFailsWith<NoClassDefFoundError> { McpTools.drawing { throw error } })
    }
}
