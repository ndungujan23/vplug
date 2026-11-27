# vplug - Vite+ Monorepo Tools for JetBrains IDEs

Monorepo tooling for [Vite+](https://viteplus.dev) (`vp`) in WebStorm and other JetBrains IDEs, inspired by Nx Console.

> Community plugin. Not affiliated with or endorsed by VoidZero. Requires the `vp` CLI.

## Features

- **Vite+ Tool Window**: explore monorepo packages, `package.json` scripts, `vite.config.ts` `run.tasks` and recursive `-r` tasks, grouped by package, folder or task.
- **`vp` Run Configurations**: `vp run <pkg>#<task>`, `vp check`, `vp test`, `vp dev`, `vp build`, `vp pack`, with `--recursive`, `--transitive`, `--filter`, `--cache` / `--no-cache` and `--parallel`.
- **Gutter ▶ icons** in `package.json` scripts and `vite.config.ts` `run.tasks`, running through `vp run` so `dependsOn` ordering and caching are respected.
- **Run Anything & Search Everywhere**: `vp …` completion (`Ctrl Ctrl`) and a Vite+ tab (`Shift Shift`).
- **Dependency & task graph**: interactive package and `dependsOn` graph; click to open configs or run tasks.
- **Dry-run & cache plan inspector**: preview `vp run --dry-run --json -v` to see cache hits and why steps were invalidated.
- **Scaffolding & toolchain**: `vp create` templates and the active bundled tool versions.

## Security

The plugin runs the project's `vp` binary (which may be `node_modules/.bin/vp`) to read the workspace. It does nothing in an untrusted project until you trust it.

## Requirements

- WebStorm, IntelliJ IDEA Ultimate or another IDE with JavaScript support, **2025.3 or newer**
- Vite+ installed (`vp` on `PATH`, in `node_modules/.bin`, `$VP_HOME/bin` or `~/.local/share/vite-plus/bin`), or its path set under **Settings › Tools › Vite+**

## Development

```bash
./gradlew test           # unit tests
./gradlew buildPlugin    # installable zip in build/distributions/
./gradlew runIde         # sandboxed IDE with the plugin installed
./gradlew verifyPlugin   # JetBrains Plugin Verifier against the IDEs in build.gradle.kts
```

By default the build downloads the IDE version from `gradle.properties`. To use a local install, pass `-PlocalIdePath=/path/to/webstorm`.

### Releasing

1. Bump `version` in `gradle.properties` and add a new top section to `CHANGELOG.md`.
2. Set `CERTIFICATE_CHAIN`, `PRIVATE_KEY`, `PRIVATE_KEY_PASSWORD` ([plugin signing](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html)) and `PUBLISH_TOKEN` (Marketplace token).
3. `./gradlew publishPlugin`. The first upload must be made by hand on [plugins.jetbrains.com](https://plugins.jetbrains.com/plugin/add).

See [ARCHITECTURE.md](ARCHITECTURE.md) for the design.

## License

[MIT](LICENSE)
