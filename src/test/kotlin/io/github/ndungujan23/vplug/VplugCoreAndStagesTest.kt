package io.github.ndungujan23.vplug

import io.github.ndungujan23.vplug.actions.VpDryRunPlanDialog
import io.github.ndungujan23.vplug.cli.VpExecutable
import io.github.ndungujan23.vplug.cli.VpJsonParser
import io.github.ndungujan23.vplug.graph.VpGraphHtmlRenderer
import io.github.ndungujan23.vplug.models.VpPlanStep
import io.github.ndungujan23.vplug.run.VpRunSettings
import io.github.ndungujan23.vplug.run.VpSubcommand
import io.github.ndungujan23.vplug.run.VpTaskExecutionManager
import io.github.ndungujan23.vplug.settings.VpCacheMode
import java.nio.file.Files
import kotlin.io.path.writeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import com.intellij.util.execution.ParametersListUtil
import org.junit.Test

class VplugCoreAndStagesTest {

    @Test
    fun `Stage 1 - parses TaskGraph JSON with CLI banner and warning preamble`() {
        val raw = """
            \u001B[35mVITE+\u001B[0m - The Unified Toolchain for the Web

            warn: This project does not use vite-plus. Learn how to migrate: https://viteplus.dev/guide/migrate
            {
              "${'$'}schema": "file:///tmp/vp_run-1000/task-graph.json",
              "version": 1,
              "workspaceRoot": "/workspace/acme",
              "packages": {
                ".": { "name": "acme-monorepo" },
                "apps/web": {
                  "name": "@acme/web",
                  "dependencies": ["packages/ui", "packages/utils"]
                },
                "packages/ui": {
                  "name": "@acme/ui",
                  "dependencies": ["packages/utils"]
                },
                "packages/utils": {
                  "name": "@acme/utils"
                }
              },
              "tasks": {
                "ready": {
                  "package": ".",
                  "name": "ready",
                  "command": "vp check && vp run -r build"
                },
                "apps/web#build": {
                  "package": "apps/web",
                  "name": "build",
                  "command": ["vp", "build"],
                  "dependsOn": ["packages/ui#build", "packages/utils#build"]
                },
                "packages/ui#build": {
                  "package": "packages/ui",
                  "name": "build",
                  "command": "vp pack"
                }
              }
            }
        """.trimIndent().replace("\\u001B", "\u001B")

        val graph = VpJsonParser.parseTaskGraph(raw)
        assertEquals("/workspace/acme", graph.workspaceRoot)
        assertEquals(4, graph.packages.size)
        assertEquals("@acme/web", graph.packageDisplayName("apps/web"))
        assertEquals(listOf("packages/ui", "packages/utils"), graph.packages["apps/web"]!!.allWorkspaceDependencies)

        val webBuild = graph.tasks["apps/web#build"]
        assertNotNull(webBuild)
        assertEquals("vp build", webBuild!!.commandDisplay)
        // vp run addresses tasks by package *name*; the path-keyed JSON id is rejected by the CLI.
        assertEquals("@acme/web#build", webBuild.specifier)
        assertEquals(listOf("packages/ui#build", "packages/utils#build"), webBuild.dependsOn)

        val rootReady = graph.tasks["ready"]
        assertNotNull(rootReady)
        assertEquals("ready", rootReady!!.specifier)

        assertEquals("apps/web", graph.findPackagePathForFile("apps/web/src/main.ts"))
        assertEquals("packages/ui", graph.findPackagePathForFile("packages/ui/package.json"))
        assertEquals(".", graph.findPackagePathForFile("vite.config.ts"))
    }

    @Test
    fun `Stage 1 - VpRunSettings places vp run flags BEFORE task specifier`() {
        val settings = VpRunSettings(
            subcommand = VpSubcommand.RUN,
            taskSpecifier = "apps/web#build",
            recursive = true,
            transitive = false,
            filter = "@acme/*",
            cacheMode = VpCacheMode.NO_CACHE,
            parallel = true,
            additionalArguments = "--sourcemap --minify false",
        )

        val cli = settings.toCliParameters()
        assertEquals(
            listOf(
                "run",
                "-r",
                "--filter",
                "@acme/*",
                "--no-cache",
                "--parallel",
                "apps/web#build",
                "--sourcemap",
                "--minify",
                "false",
            ),
            cli,
        )
    }

    @Test
    fun `Stage 1 - VpExecutable detects Vite+ workspaces and resolves vp binary`() {
        val tmpWorkspace = Files.createTempDirectory("vplug-ws-test")
        try {
            assertFalse(VpExecutable.isVitePlusWorkspace(tmpWorkspace.toString()))

            tmpWorkspace.resolve("vite.config.ts").writeText(
                """
                import { defineConfig } from 'vite-plus';
                export default defineConfig({ run: { cache: true } });
                """.trimIndent()
            )
            assertTrue(VpExecutable.isVitePlusWorkspace(tmpWorkspace.toString()))

            val binDir = Files.createDirectories(tmpWorkspace.resolve("node_modules/.bin"))
            val fakeVp = binDir.resolve("vp").toFile()
            fakeVp.writeText("#!/bin/sh\necho vp\n")
            fakeVp.setExecutable(true)

            val resolved = VpExecutable.findVpExecutable(tmpWorkspace.toString(), customPath = null, userHome = "")
            assertEquals(fakeVp.absolutePath, resolved)
        } finally {
            tmpWorkspace.toFile().deleteRecursively()
        }
    }

    @Test
    fun `Stage 2 - parses Run Anything vp run arguments into structured VpRunSettings`() {
        val parsed = VpTaskExecutionManager.parseRunArgsToSettings(
            listOf("-r", "-F", "./packages/*", "--cache", "test", "--reporter=dot")
        )
        assertEquals(VpSubcommand.RUN, parsed.subcommand)
        assertTrue(parsed.recursive)
        assertEquals("./packages/*", parsed.filter)
        assertEquals(VpCacheMode.FORCE_CACHE, parsed.cacheMode)
        assertEquals("test", parsed.taskSpecifier)
        assertEquals("--reporter=dot", parsed.additionalArguments)
    }

    @Test
    fun `Stage 3 - parses RunPlan JSON with cache hits, file invalidations, and topological order`() {
        val rawPlan = """
            VITE+ - The Unified Toolchain for the Web
            {
              "${'$'}schema": "file:///tmp/vp_run/run-plan.json",
              "version": 1,
              "workspaceRoot": "/workspace/acme",
              "plan": {
                "apps/web#build": {
                  "package": "apps/web",
                  "name": "build",
                  "dependsOn": ["packages/ui#build"],
                  "steps": [
                    {
                      "program": "vp",
                      "args": ["build"],
                      "cache": {
                        "status": "changed",
                        "baseline": { "durationMs": 820 },
                        "changes": [
                          { "kind": "file", "path": "apps/web/src/main.ts", "change": "changed" },
                          { "kind": "env", "name": "VITE_API_URL", "change": "added" }
                        ]
                      }
                    }
                  ]
                },
                "packages/ui#build": {
                  "package": "packages/ui",
                  "name": "build",
                  "steps": [
                    {
                      "program": "vp",
                      "args": ["pack"],
                      "cache": {
                        "status": "hit",
                        "baseline": { "durationMs": 450 }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val plan = VpJsonParser.parseRunPlan(rawPlan)
        val ordered = VpDryRunPlanDialog.topologicalOrder(plan)
        assertEquals(listOf("packages/ui#build", "apps/web#build"), ordered.map { it.first })

        val uiStep = ordered[0].second.parsedSteps().single() as VpPlanStep.Command
        assertEquals("hit", uiStep.cache?.status)
        assertEquals(450L, uiStep.cache?.savedDurationMs)

        val webStep = ordered[1].second.parsedSteps().single() as VpPlanStep.Command
        assertEquals("changed", webStep.cache?.status)
        assertEquals(
            listOf("file changed: apps/web/src/main.ts", "env added: VITE_API_URL"),
            webStep.cache?.changes,
        )
    }

    @Test
    fun `Stage 3 - parses ToolchainGraph and renders interactive HTML graph safely`() {
        val rawToolchain = """
            {
              "schemaVersion": 1,
              "source": { "scope": "global", "vitePlusVersion": "1.7.0" },
              "nodes": [
                { "id": "vite", "name": "vite", "version": "8.3.8", "kind": "tool" },
                { "id": "rolldown", "name": "rolldown", "version": "1.2.19", "kind": "tool" },
                { "id": "vite-task", "name": "vite-task", "revision": "cb1ea8d214b26a0f", "kind": "tool" }
              ],
              "edges": [
                { "from": "vite", "to": "rolldown", "relationship": "uses" }
              ]
            }
        """.trimIndent()

        val tc = VpJsonParser.parseToolchainGraph(rawToolchain)
        assertEquals("1.7.0", tc.source?.vitePlusVersion)
        assertEquals("8.3.8", tc.nodes[0].displayVersion)
        assertEquals("cb1ea8d2", tc.nodes[2].displayVersion)

        val graph = VpJsonParser.parseTaskGraph(
            """
            {
              "${'$'}schema": "file:///tmp/s.json",
              "version": 1,
              "workspaceRoot": "/workspace/acme",
              "packages": {
                "apps/web": { "name": "@acme/web", "dependencies": ["packages/ui"] },
                "packages/ui": { "name": "@acme/ui" }
              },
              "tasks": {
                "apps/web#dev": { "package": "apps/web", "name": "dev", "command": "echo </script>" }
              }
            }
            """.trimIndent()
        )
        val html = VpGraphHtmlRenderer.renderHtml(graph, focusPackage = "apps/web", isDark = true, bridgeJsInjection = "console.log(payload);")
        assertTrue(html.contains("@acme/web"))
        assertTrue(html.contains("@acme/web#dev"))
        assertFalse(html.contains("echo </script>"))
    }

    @Test
    fun `workspace detection ignores plain Vite projects and pnpm monorepos`() {
        val ws = Files.createTempDirectory("vplug-ws-plain")
        try {
            ws.resolve("vite.config.ts").writeText(
                "import { defineConfig } from 'vite';\nexport default defineConfig({ server: { proxy: { '/api': { target: 'x' } } }, build: { rollupOptions: { output: {} } } });"
            )
            ws.resolve("pnpm-workspace.yaml").writeText("packages:\n  - 'packages/*'\n")
            ws.resolve("package.json").writeText("""{ "scripts": { "dev": "vite", "env": "echo vp is not here" } }""")
            assertFalse(VpExecutable.isVitePlusWorkspace(ws.toString()))

            ws.resolve("package.json").writeText("""{ "scripts": { "build": "vp build" } }""")
            assertTrue(VpExecutable.isVitePlusWorkspace(ws.toString()))
        } finally {
            ws.toFile().deleteRecursively()
        }
    }

    @Test
    fun `run args keep quoting so arguments with spaces survive`() {
        val parsed = VpTaskExecutionManager.parseRunArgsToSettings(
            listOf("apps/web#test", "--grep", "renders the header", "--reporter=dot")
        )
        assertEquals("apps/web#test", parsed.taskSpecifier)
        assertEquals(
            listOf("--grep", "renders the header", "--reporter=dot"),
            ParametersListUtil.parse(parsed.additionalArguments),
        )
        assertEquals(
            listOf("run", "apps/web#test", "--grep", "renders the header", "--reporter=dot"),
            parsed.toCliParameters(),
        )
    }

    @Test
    fun `specifiers use package names, matching real vp 1_7 output`() {
        // Captured from `vp run --json` (vp v1.7.0) on an example workspace.
        val raw = """{"version":1,"workspaceRoot":"/ws","packages":{".":{"name":"vplug-example"},"apps/website":{"name":"website"},"packages/api":{"name":"@somohq/api"}},"tasks":{"apps/website#build":{"package":"apps/website","name":"build","command":"tsc && vp build"},"packages/api#dev":{"package":"packages/api","name":"dev","command":"vp dev"},"dev":{"package":".","name":"dev","command":"vp run website#dev"}}}"""
        val graph = VpJsonParser.parseTaskGraph(raw)
        assertEquals("website#build", graph.tasks["apps/website#build"]!!.specifier)
        assertEquals("@somohq/api#dev", graph.tasks["packages/api#dev"]!!.specifier)
        assertEquals("dev", graph.tasks["dev"]!!.specifier)
    }
}
