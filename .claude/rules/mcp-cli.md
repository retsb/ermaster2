---
paths:
  - "mcp/**"
  - "cli/**"
  - "app/launchers/**"
  - "app/build.gradle.kts"
---

# MCP servers (`mcp`) and command line (`cli`)

| Module | Content | Rule |
|---|---|---|
| `mcp` | MCP tools (`McpTools`: names, schemas, mapping onto `ModelOps`; `ModelHost`) shared by both servers; standalone stdio server (`StdioServer`, `FileHost`: reads the `.erm2` file before every call, writes every change at once), started by the app's launcher with `--mcp-stdio` (for development: `./gradlew :app:createDistributable`, then `app/build/compose/binaries/main/app/ermaster2/bin/ermaster2 --mcp-stdio`) | JVM only; stdout belongs to the protocol; the app's HTTP server (`McpServer`, `McpService`, Ktor CIO on 127.0.0.1 with a bearer token) stays in `app` |
| `cli` | command line `ermaster2-cli <file.erm2> <command>` (`Cli`: commands, arguments and help derived from `McpTools`; `ColumnText`: columns as in SQL; `Arguments`: read as Unicode from the system); second launcher of the packages (`app/launchers/`, set up in `app/build.gradle.kts`) | JVM only; a new MCP tool becomes a command by itself, a new kind of argument needs `Cli.item`; stdout holds only the result; try changes with the packaged program (`:app:createDistributable`), the launcher has its own pitfalls |

**Updating the MCP SDK** (#252): the SDK and Ktor go together (Dependabot groups them). Ktor is at least the version the SDK's POM names
and at least 3.6.2 (`McpServer.start` relies on how it reports a taken port); newer minor versions are fine when the tests pass, a major one waits for the SDK.
The BOM in `mcp/build.gradle.kts` keeps Ktor's modules at one version only as long as the SDK does not ask for a newer one. Then:
- Read the release notes of both for what our three files use (`McpServer`, `McpTools`, `StdioServer`), and for workarounds of ours that are no longer needed.
- Compare `./gradlew :app:dependencies --configuration runtimeClasspath` before and after; new libraries and versions go into `THIRD-PARTY-NOTICES.md`.
- Ktor's content negotiation, which the SDK installs, needs `ktor-server-routing-openapi` at run time, with sign-in, an HTTP client and a YAML parser behind it: excluding it breaks the server.
- The token check stays our own: `mcpStatelessStreamableHttp` sets up its own routing, so Ktor's `authenticate { }` cannot be put around it.
