package ru.drevoinfo.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Runs make.sh from a scratch root whose downloads, Gradle, generator, publish.sh and `date` are fakes that log their calls. */
class MakeScriptTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var db: File
    private lateinit var sandbox: ScriptSandbox

    @Before
    fun setUp() {
        sandbox = ScriptSandbox(temp.root, "make.sh")
        db = temp.newFolder("DB")
        db.resolve("main.254.ru.drevoinfo.obb").writeText("main")
        sandbox.executable("DB/download.sh", "echo download >> \"\$FAKE_LOG/calls\"")
        sandbox.executable("fetch-main.sh", "echo fetch-main >> \"\$FAKE_LOG/calls\"")
        // Gradle forwards its standard input to the daemon, so the fake takes all of it.
        sandbox.executable("gradlew", "cat > /dev/null")
        sandbox.executable("publish.sh", "read -r ANSWER; echo \"publish \$ANSWER\" >> \"\$FAKE_LOG/calls\"")
        sandbox.executable(
            "build/install/drevo-db/bin/drevo-db",
            """
            echo "generator $*" >> "${'$'}FAKE_LOG/calls"
            [ "$1" = full ] && echo built > "DB/main.$2.ru.drevoinfo.obb"
            echo built > "DB/patch.$3.ru.drevoinfo.obb"
            echo "Count: 37865 Added: 185 (0%) Patched: 29063 (76%)"
            """.trimIndent(),
        )
        sandbox.executable("bin/date", "[ \"$1\" = +%y%m%d ] && echo 261101 || echo 1.11.2026")
    }

    private fun run(mode: String) = sandbox.run(mode, input = "y\nn\n")

    private fun history() = temp.root.resolve("build-history.txt")

    @Test
    fun patchBuildIdsThePatchByTheBuildDate() {
        val run = run("patch")

        assertEquals(run.output, 0, run.exitCode)
        assertEquals(listOf("download", "fetch-main", "generator patch 254 261101", "publish n"), sandbox.calls())
        assertEquals("254/261101\t1.11.2026 - Count: 37865 Added: 185 (0%) Patched: 29063 (76%) - 0\n", history().readText())
    }

    @Test
    fun patchBuildUsesTheMainThatWasFetched() {
        sandbox.executable("fetch-main.sh", "echo main > DB/main.261001.ru.drevoinfo.obb")

        run("patch")

        assertTrue(sandbox.calls().toString(), "generator patch 261001 261101" in sandbox.calls())
    }

    @Test
    fun fullBuildNeedsNoDatabasesAndIdsBothByTheBuildDate() {
        db.resolve("main.254.ru.drevoinfo.obb").delete()

        val run = run("full")

        assertEquals(run.output, 0, run.exitCode)
        assertEquals(listOf("download", "generator full 261101 261101", "publish n"), sandbox.calls())
        assertTrue(history().readText().startsWith("261101/261101\t"))
    }

    @Test
    fun refusesASecondPatchBuildOnTheSameDay() {
        db.resolve("patch.261101.ru.drevoinfo.obb").writeText("today's patch")

        val run = run("patch")

        assertNotEquals(0, run.exitCode)
        assertTrue(run.output, run.output.contains("patch.261101.ru.drevoinfo.obb"))
        assertEquals(emptyList<String>(), sandbox.calls())
        assertFalse(history().exists())
    }

    @Test
    fun refusesAFullBuildOnTheDayOfAPatchBuild() {
        db.resolve("patch.261101.ru.drevoinfo.obb").writeText("today's patch")

        val run = run("full")

        assertNotEquals(0, run.exitCode)
        assertEquals(emptyList<String>(), sandbox.calls())
    }

    @Test
    fun refusesASecondBuildOnTheSameDayOnAnotherMachine() {
        history().writeText("254/261101\t1.11.2026 - Count: 37865 Added: 185 (0%) Patched: 29063 (76%) - 17\n")

        val run = run("full")

        assertNotEquals(0, run.exitCode)
        assertTrue(run.output, run.output.contains("254/261101"))
        assertEquals(emptyList<String>(), sandbox.calls())
    }
}
