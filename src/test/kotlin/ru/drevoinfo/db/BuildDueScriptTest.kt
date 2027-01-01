package ru.drevoinfo.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Runs build-due.sh in February 2027 with fake `gh`, `curl` and `date`. */
class BuildDueScriptTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var sandbox: ScriptSandbox

    @Before
    fun setUp() {
        sandbox = ScriptSandbox(temp.root, "build-due.sh")
        sandbox.executable(
            "bin/gh",
            """
            [ -n "${'$'}FAKE_GH_FAILS" ] && exit 1
            [[ " $* " == *" --exclude-drafts "* ]] || echo "${'$'}FAKE_DRAFT"
            printf '%b' "${'$'}FAKE_TAGS"
            """.trimIndent(),
        )
        sandbox.executable("bin/curl", "[ -n \"\$FAKE_MODIFIED\" ] && printf 'HTTP/2 200\\r\\nlast-modified: %s\\r\\n' \"\$FAKE_MODIFIED\"")
        sandbox.executable(
            "bin/date",
            """
            case "$*" in
                *%y%m*) echo 2702 ;;
                *%b*) echo "Feb 2027" ;;
                *%d*) echo "${'$'}FAKE_DAY" ;;
            esac
            """.trimIndent(),
        )
    }

    private fun run(
        event: String = "schedule",
        day: String = "01",
        modified: String = FEBRUARY,
        tags: String = "db-254-270101\\ndb-254-259\\n",
        draft: String = "",
        ghFails: Boolean = false,
    ) = sandbox.run(
        event,
        env =
            mapOf(
                "FAKE_DAY" to day,
                "FAKE_MODIFIED" to modified,
                "FAKE_TAGS" to tags,
                "FAKE_DRAFT" to draft,
                "FAKE_GH_FAILS" to if (ghFails) "1" else "",
            ),
    )

    private fun assertBuild(
        expected: Boolean,
        run: ScriptSandbox.Run,
    ) {
        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output, "build=$expected" in run.output.lines())
    }

    @Test
    fun buildsOnceTheExportOfTheMonthIsOut() = assertBuild(true, run())

    @Test
    fun skipsAMonthThatIsPublished() = assertBuild(false, run(tags = "db-254-270201\\ndb-254-270101\\n"))

    @Test
    fun buildsWhenTheReleaseOfTheMonthIsOnlyADraft() = assertBuild(true, run(draft = "db-254-270201"))

    @Test
    fun waitsOnTheFirstForALateExport() = assertBuild(false, run(modified = JANUARY))

    @Test
    fun waitsOnTheFirstWhenTheSiteDoesNotAnswer() = assertBuild(false, run(modified = ""))

    @Test
    fun failsOnTheSecondWithoutTheExport() {
        val run = run(day = "02", modified = JANUARY)

        assertNotEquals(0, run.exitCode)
        assertTrue(run.output, run.output.contains(JANUARY))
    }

    @Test
    fun buildsByHandInAMonthThatIsPublished() = assertBuild(true, run(event = "workflow_dispatch", tags = "db-254-270201\\n"))

    @Test
    fun failsByHandWithoutTheExport() = assertNotEquals(0, run(event = "workflow_dispatch", modified = JANUARY).exitCode)

    @Test
    fun failsWhenTheReleasesCannotBeListed() {
        val run = run(ghFails = true)

        assertNotEquals(0, run.exitCode)
        assertFalse(run.output, run.output.contains("build="))
    }

    private companion object {
        const val JANUARY = "Fri, 01 Jan 2027 01:38:25 GMT"
        const val FEBRUARY = "Mon, 01 Feb 2027 01:38:25 GMT"
    }
}
