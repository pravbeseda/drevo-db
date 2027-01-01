package ru.drevoinfo.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/** Runs fetch-main.sh against a fake `gh` that applies the script's own jq filter to a list of releases. */
class FetchMainScriptTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var db: File
    private lateinit var sandbox: ScriptSandbox

    @Before
    fun setUp() {
        sandbox = ScriptSandbox(temp.root, "fetch-main.sh")
        db = temp.newFolder("DB")
        sandbox.executable(
            "bin/gh",
            """
            case "$1 $2" in
                "api "*) jq -r "${'$'}{@: -1}" <<< "${'$'}FAKE_RELEASES" ;;
                "release download")
                    echo "download $3" >> "${'$'}FAKE_LOG/calls"
                    while [ $# -gt 0 ]; do [ "$1" = --dir ] && DIR=$2; shift; done
                    printf 'new main' > "${'$'}DIR/$NEWEST"
                    echo "${'$'}FAKE_SHA256  $NEWEST" > "${'$'}DIR/SHA256SUMS"
                    echo "0000  patch.270301.ru.drevoinfo.obb" >> "${'$'}DIR/SHA256SUMS" ;;
                *) echo "unexpected gh call: $*" >&2; exit 1 ;;
            esac
            """.trimIndent(),
        )
    }

    private fun run(
        releases: String = "[$OLDER_RELEASE, ${release("db-270301-270301", NEWEST)}]",
        sha256: String = sha256("new main"),
    ) = sandbox.run(env = mapOf("FAKE_RELEASES" to releases, "FAKE_SHA256" to sha256))

    private fun databases() =
        db
            .list()!!
            .sorted()

    @Test
    fun fetchesTheNewestPublishedMain() {
        db.resolve("main.254.ru.drevoinfo.obb").writeText("main")

        val run = run()

        assertEquals(run.output, 0, run.exitCode)
        assertEquals(listOf("download db-270301-270301"), sandbox.calls())
        assertEquals(listOf("main.254.ru.drevoinfo.obb", NEWEST), databases())
        assertEquals("new main", db.resolve(NEWEST).readText())
    }

    @Test
    fun downloadsNothingWhenTheNewestMainIsHere() {
        db.resolve(NEWEST).writeText("new main")

        val run = run()

        assertEquals(run.output, 0, run.exitCode)
        assertEquals(emptyList<String>(), sandbox.calls())
    }

    @Test
    fun leavesNoMainBehindWhenItsChecksumDiffers() {
        val run = run(sha256 = sha256("another main"))

        assertNotEquals(0, run.exitCode)
        assertEquals(emptyList<String>(), databases())
    }

    @Test
    fun ignoresTheMainOfAnUnfinishedRelease() {
        db.resolve("main.254.ru.drevoinfo.obb").writeText("main")

        val run = run(releases = "[${release("db-270301-270301", NEWEST, draft = true)}, $OLDER_RELEASE]")

        assertEquals(run.output, 0, run.exitCode)
        assertEquals(emptyList<String>(), sandbox.calls())
    }

    @Test
    fun failsWhenNoReleaseHoldsAMain() {
        val run = run(releases = "[]")

        assertNotEquals(0, run.exitCode)
        assertEquals(emptyList<String>(), sandbox.calls())
    }

    private fun sha256(text: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val NEWEST = "main.270301.ru.drevoinfo.obb"
        val OLDER_RELEASE = release("db-254-258", "main.254.ru.drevoinfo.obb")
    }
}
