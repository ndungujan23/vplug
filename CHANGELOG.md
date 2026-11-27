# Changelog

The topmost section is published as the Marketplace "What's New" notes.

## 0.3.1

- **Fix**: running a package task failed with `Package 'apps/website' not found in the workspace`. Tasks are now run as `packageName#task` (e.g. `website#build`, `@scope/api#build`), which is what `vp run` expects, from the tool window, gutter icons, graph, Search Everywhere, Run Anything and dry-run.
- Replaced APIs scheduled for removal in upcoming IDE versions, and cleared most deprecated/experimental API warnings.

## 0.3.0

- First public release on the JetBrains Marketplace.
- **Security**: nothing runs until the project is trusted; explicit runs ask for trust first.
- Supports WebStorm and IntelliJ-based IDEs 2025.3 and newer.
- Run gutter icons now appear only on real workspace packages (never inside `node_modules`).
- Run Anything keeps quoting, so arguments with spaces reach `vp` intact.
- Stricter Vite+ workspace detection: plain Vite projects and pnpm monorepos are left alone.
- Graph editor no longer leaks when closed and keeps zoom/pan across unrelated file changes.
- Concurrent workspace refreshes can no longer overwrite newer results with stale ones.
