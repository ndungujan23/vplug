# vplug — Vite+ Monorepo Plugin for WebStorm & IntelliJ

## 1. Problem Identification: What Problem Are We Solving?

**Vite+** (`vp` by VoidZero) unifies web development and monorepo orchestration behind a single Rust-accelerated CLI (`vp`): Vite, Rolldown, Vitest, tsdown, Oxlint, Oxfmt, `vp env`, and **Vite Task** (`vp run` — a dependency-aware, file-fingerprint-cached monorepo task runner).

When developers open a Vite+ monorepo in **WebStorm**, built-in IDE tooling falls short in four major ways:

1. **Invisible Unified Tasks (`vite.config.ts` + `package.json`)**  
   WebStorm's built-in `npm` tool window only reads `package.json#scripts`. It is completely blind to tasks configured in `vite.config.ts` (`defineConfig({ run: { tasks: { ... } } })`), workspace-level task dependencies (`dependsOn`), and Vite+ task specifiers (`<packagePath>#<taskName>`, e.g. `apps/website#dev` or `packages/utils#build`).
2. **Broken Caching & Dependency Ordering from Editor Gutter Runs**  
   Clicking WebStorm's default ▶ icon in `package.json` runs `pnpm run build` or `npm run build` in isolation — bypassing `vp run`'s topological `dependsOn` graph and skipping `vite-task` file-fingerprint caching.
3. **`vp` Binary & Toolchain Discovery in Desktop IDEs**  
   `vp` installs to `~/.local/share/vite-plus/bin/vp` (or `$VP_HOME/bin/vp` or `node_modules/.bin/vp`). Desktop-launched IDEs frequently lack `~/.local/share/vite-plus/bin` in `PATH`, causing commands or shimmed `node`/`pnpm` invocations to fail.
4. **No Visibility into Monorepo Graph, Cache Miss Reasons, or Active Toolchain**  
   `vp` exposes rich machine-readable JSON APIs (`vp run --json`, `vp run --dry-run --json -v`, `vp toolchain --json`) and built-in scaffolding (`vp create vite:monorepo`, `vite:application`, `vite:library`, `vite:generator`), but developers have had no graphical IDE interface to visualize package/task graphs or inspect *why* a cached step missed (`changed` files, env vars, or commands).

---

## 2. Three-Stage Delivery Plan

Inspired by the battle-tested architecture of `nx-console` (`apps/intellij`), `vplug` is architected and delivered in **3 clear stages**:

```mermaid
flowchart LR
    S1["Stage 1: MVP Core\n• VpExecutable & Discovery\n• TaskGraph (vp run --json)\n• Vite+ Tool Window & Tree\n• Vp Run Configuration"] --> S2["Stage 2: IDE Ergonomics\n• Gutter ▶ in package.json & vite.config.ts\n• Run Anything (vp ...)\n• Search Everywhere Tab\n• Context Actions & Settings"]
    S2 --> S3["Stage 3: Monorepo Intelligence\n• Interactive JCEF Graph Editor\n• Dry-Run & Cache Plan Inspector\n• Toolchain Panel (vp toolchain --json)\n• Scaffolding (vp create)"]
```

### Stage 1: What Can We Get at the Least to Get Started? (Foundation & MVP)
The smallest complete vertical slice that makes WebStorm immediately productive in a Vite+ monorepo:
- **Project trust (`VpTrust`)**: `vp` may resolve to a project-controlled binary, so no command runs automatically until the project is trusted, and explicit runs ask first.
- **Resilient `vp` Discovery (`VpExecutable`)**: Resolves `vp` from project settings, `<workspace>/node_modules/.bin/vp`, `$VP_HOME/bin/vp`, `~/.local/share/vite-plus/bin/vp`, or `PATH`, and prepends `~/.local/share/vite-plus/bin` to child process environments.
- **Workspace Graph Sync (`VpWorkspaceService` + `VpJsonParser`)**: Runs `vp run --json` asynchronously, strips CLI banner/warning preambles, parses the v1 `TaskGraph` schema (`packages`, `tasks`, `dependsOn`, workspace dependencies), and watches `package.json`, `vite.config.*`, and `pnpm-workspace.yaml` via JetBrains VFS `BulkFileListener`.
- **Vite+ Tool Window (`VpToolWindowFactory`, `VpToolWindowPanel`, `VpTreeStructure`)**:
  - Three tree organization modes: **By Package**, **By Folder**, and **By Task**.
  - Dedicated sections for **Recursive Workspace Tasks (`-r`)**, **Workspace Root (`.`)**, and **Monorepo Packages** (`apps/*`, `packages/*`, `tools/*`).
  - Double-click / `Enter` / right-click context menu to run or customize any task.
- **Vite+ Run Configuration (`VpCommandConfiguration`)**: Native JetBrains Run Configuration executing `vp` with support for `run`, `check`, `test`, `dev`, `build`, `pack`, task specifiers, `--recursive`, `--transitive`, `--filter`, `--cache` / `--no-cache`, `--parallel`, custom arguments, and environment variables.

### Stage 2: Deep Editor & Workflow Ergonomics (Daily Driver Speed)
Seamless integration into WebStorm's code editors, navigation popups, and settings:
- **Editor Gutter Line Markers (`VpRunLineMarkerContributor` + `VpRunConfigurationProducer`)**:
  - Places Vite+ ▶ Run icons next to scripts in `package.json` AND task definitions inside `run: { tasks: { ... } }` in `vite.config.ts` / `vite.config.js` / `vite.config.mts`.
  - Automatically produces and matches `VpCommandConfiguration` for `<pkgPath>#<taskName>`.
- **Run Anything (`VpRunAnythingProvider`)**: Type `vp ...` in double-`Ctrl` with zero-latency autocompletion of every `<pkg>#<task>`, `-r <task>`, `check --fix`, `cache clean`, etc. from the in-memory `TaskGraph` snapshot.
- **Search Everywhere (`VpSearchEverywhereContributor`)**: Adds a **Vite+** tab in `Shift+Shift` to fuzzy-jump to any package config or trigger any monorepo task.
- **Project View Context Menu & Settings (`VpSettingsConfigurable`)**: Right-click any package folder in the Project tree to run its Vite+ tasks; configure `vp` binary path, workspace subdirectory, tree style, and cache flags under **Settings > Tools > Vite+**.

### Stage 3: Monorepo Intelligence (Graph, Cache Plan Inspector, Toolchain & Scaffolding)
Advanced capabilities tailored specifically to Vite+'s monorepo engine:
- **Interactive Dependency & Task Graph (`VpGraphFileEditor`)**: JCEF-powered interactive graph editor (with Swing fallback) visualizing both **Package Dependencies** (`dependencies` / `devDependencies` / `peerDependencies`) and **Task Execution DAGs** (`dependsOn`), with search, package focus, upstream/downstream filtering, click-to-open `package.json`/`vite.config.ts`, and click-to-run task.
- **Dry-Run & Cache Plan Inspector (`VpDryRunPlanDialog`)**: Executes `vp run --dry-run --json -v <specifier>` and inspects every step's cache status (`HIT` with saved ms, `CHANGED` with exact modified files / env vars / command diff, `NO_BASELINE`, `UNKNOWN`, `DISABLED`, `ERROR`).
- **Toolchain Inspector Panel (`vp toolchain --json`)**: Displays live versions and relationships of `vite-plus`, `vite`, `rolldown`, `vitest`, `oxlint`, `oxfmt`, `tsdown`, `vite-task`, and `oxc` inside a collapsible lower splitter in the Vite+ Tool Window, alongside one-click `vp cache clean` and `vp check --fix`.
- **Project & Package Scaffolding (`VpCreateWorkspaceGenerator` & `VpScaffoldDialog`)**:
  - WebStorm *New Project* generator (`vp create vite:monorepo`).
  - In-monorepo *Scaffold with Vite+* dialog (`vite:application`, `vite:library`, `vite:generator`, or custom template), handling `vp create`'s relative-directory rules and refreshing the workspace graph automatically.
