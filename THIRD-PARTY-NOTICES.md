# Third-party notices

ERMaster2 itself is licensed under the Apache License 2.0 (see [LICENSE](LICENSE)). It uses the third-party
components listed below. Their copyright holders retain all rights; each component is used under the license named
here. Versions are those of this source tree (`gradle/libs.versions.toml`).

The installed app carries this file and `LICENSE` in its resources folder (Linux: `/opt/ermaster2/lib/app/resources/`,
Windows: `app\resources\` inside the installation folder).

ERMaster2 is an independent project. It is inspired by [ERMaster](https://ermaster.sourceforge.net/) (Apache 2.0),
but contains no code from it and is not affiliated with the original ERMaster project.

## Desktop app (`.deb`, `.rpm`, `.msi`, `.exe`)

| Component | Version | License |
|---|---|---|
| [Kotlin standard library](https://github.com/JetBrains/kotlin) | 2.5.0 | Apache-2.0 |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | 1.11.0 | Apache-2.0 |
| [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) | 1.13.0 | Apache-2.0 |
| [kotlinx-datetime](https://github.com/Kotlin/kotlinx-datetime), [atomicfu](https://github.com/Kotlin/kotlinx-atomicfu) (transitive) | | Apache-2.0 |
| [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) (UI, foundation, material3, runtime, animation) | 1.13.0 | Apache-2.0 |
| AndroidX libraries used by Compose (lifecycle, savedstate, navigationevent, collection, annotation, graphics, arch core) | | Apache-2.0 |
| [Skiko](https://github.com/JetBrains/skiko) (Kotlin bindings and native libraries) | 0.156.1 | Apache-2.0 |
| [Skia](https://skia.org/), contained in Skiko's native libraries together with the libraries Skia builds on | | BSD-3-Clause; licenses of the bundled libraries: see the Skia and Skiko repositories |
| [JSqlParser](https://github.com/JSQLParser/JSqlParser) | 5.4 | dual-licensed LGPL-2.1 or Apache-2.0; used under Apache-2.0 |
| [MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk) (server and core), © 2024-2026 Model Context Protocol a Series of LF Projects, LLC | 0.17.1 | Apache-2.0 (text in LICENSE), older contributions MIT (text below) |
| [Ktor](https://github.com/ktor/ktor) (server core, CIO engine, SSE, WebSockets, content negotiation, serialization; transitive: OpenAPI, authentication, sessions, CSRF, client core) | 3.6.3 | Apache-2.0 |
| [Typesafe Config](https://github.com/lightbend/config), [kaml](https://github.com/charleskorn/kaml), [snakeyaml-engine-kmp](https://github.com/krzema12/snakeyaml-engine-kmp), [UrlEncoder](https://github.com/ethauvin/urlencoder), [Okio](https://github.com/square/okio) (transitive, through Ktor) | | Apache-2.0 |
| [kotlin-logging](https://github.com/oshai/kotlin-logging) | 8.0.7 | Apache-2.0 |
| [SLF4J API](https://www.slf4j.org/), © 2004-2022 QOS.ch Sarl (Switzerland) | 2.0.20 | MIT (text below) |
| [kotlinx-io](https://github.com/Kotlin/kotlinx-io), [kotlinx.collections.immutable](https://github.com/Kotlin/kotlinx.collections.immutable) (transitive) | | Apache-2.0 |
| [JetBrains Java Annotations](https://github.com/JetBrains/java-annotations) | | Apache-2.0 |
| [Kotlin reflection](https://github.com/JetBrains/kotlin), [JetBrains Runtime API](https://github.com/JetBrains/JetBrainsRuntimeApi) (transitive) | | Apache-2.0 |
| [JSpecify](https://jspecify.dev/) | 1.0.0 | Apache-2.0 |
| Java runtime ([Eclipse Temurin](https://adoptium.net/) 25, reduced with jlink) | 25 | GPL-2.0 with Classpath Exception; the notices of the runtime are in its `legal/` folder inside the package |

## Database drivers (downloaded on demand, not shipped)

The packages contain no JDBC driver. When the user imports from a database for the first time, ERMaster2 offers to
download the pinned driver version from Maven Central (checked against a SHA-256 checksum) and keeps it for the
running session only. The user may load a local driver jar instead.

| Driver | Version | License |
|---|---|---|
| [PostgreSQL JDBC Driver](https://jdbc.postgresql.org/) | 42.7.15 | BSD-2-Clause |
| [SQLite JDBC](https://github.com/xerial/sqlite-jdbc) (contains [SQLite](https://sqlite.org/), public domain) | 3.55.0.0 | Apache-2.0 |
| [MariaDB Connector/J](https://mariadb.com/kb/en/about-mariadb-connector-j/) (used for MySQL and MariaDB) | 4.0.0 | LGPL-2.1-or-later |
| [H2 Database Engine](https://h2database.com/) (the driver is the database itself) | 2.6.260 | MPL-2.0 or EPL-1.0 |
| [Oracle JDBC driver](https://www.oracle.com/database/technologies/appdev/jdbc.html) (ojdbc17) | 23.26.4.0.0 | Oracle Free Use Terms and Conditions |
| [Microsoft JDBC Driver for SQL Server](https://github.com/microsoft/mssql-jdbc) (mssql-jdbc) | 13.6.3.jre11 | MIT |

## Web editor

| Component | Version | License |
|---|---|---|
| Kotlin standard library (Wasm), kotlinx.serialization, kotlinx.coroutines, kotlinx-datetime, [kotlinx-browser](https://github.com/Kotlin/kotlinx-browser) | see above | Apache-2.0 |
| Compose Multiplatform for Web, Skiko (Wasm build of Skia) | see above | Apache-2.0; Skia: BSD-3-Clause |
| [Noto Sans](https://fonts.google.com/noto/specimen/Noto+Sans) Regular and Bold (also in the desktop app and the MCP server), © 2010, 2012-2020 Google Inc., 2015-2020 Google LLC | | SIL Open Font License 1.1, full text in [web/src/wasmJsMain/composeResources/files/NotoSans-LICENSE.txt](web/src/wasmJsMain/composeResources/files/NotoSans-LICENSE.txt) |
| [Noto Sans Math](https://fonts.google.com/noto/specimen/Noto+Sans+Math) and [Noto Sans Symbols 2](https://fonts.google.com/noto/specimen/Noto+Sans+Symbols+2), ten symbols of them in one font, with three characters of Noto Sans JP, © 2017 Google Inc., 2018 Google LLC | | SIL Open Font License 1.1, full text in [web/src/wasmJsMain/composeResources/files/NotoSansSymbols-LICENSE.txt](web/src/wasmJsMain/composeResources/files/NotoSansSymbols-LICENSE.txt) |
| [Noto Sans JP](https://fonts.google.com/noto/specimen/Noto+Sans+JP) Regular, subset to JIS X 0208 (loaded only once Japanese text comes up), © 2014-2021 Adobe, with Reserved Font Name 'Source' | | SIL Open Font License 1.1, full text in [web/src/wasmJsMain/composeResources/files/NotoSansJP-LICENSE.txt](web/src/wasmJsMain/composeResources/files/NotoSansJP-LICENSE.txt) |

## Build and tests only (not distributed)

Gradle (Apache-2.0), JUnit (EPL-2.0), Testcontainers (MIT), Playwright (Apache-2.0; it downloads the browsers for the tests), networknt json-schema-validator (Apache-2.0), the JDBC
drivers above as test dependencies, and the container images used by the database tests (PostgreSQL with pgvector,
MySQL, MariaDB, Oracle Database Free from Docker Hub; SQL Server Developer edition from the Microsoft Container
Registry), which are pulled by the tests and are not part of this repository.

The test corpus holds DDL scripts and ERMaster models of other projects in `corpus/public/`; they are in the source repository, and five of the scripts are on the website as examples (with the license texts beside them, `viewer/examples/licenses/`). Origin,
version and license of each: [corpus/public/README.md](corpus/public/README.md).

| Scripts and models | License |
|---|---|
| Camunda, Apache Hive, Quartz, Spring Batch; the models of JeeSite, DBFlute and Metadata Management System | Apache-2.0 (text in LICENSE; the notices of the projects in `corpus/public/licenses/`) |
| Oracle sample schemas HR, CO, SH; Microsoft AdventureWorks, Northwind, pubs; the model of Reactive SchoolApp | MIT |
| Sakila (jOOQ) | BSD |
| Pagila | PostgreSQL License |

## MIT license text

Applies to the MCP Kotlin SDK (contributions not yet relicensed to Apache-2.0) and the SLF4J API, with the copyright
lines given in the table above:

> Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
> documentation files (the "Software"), to deal in the Software without restriction, including without limitation the
> rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit
> persons to whom the Software is furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all copies or substantial portions of the
> Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE
> WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
> COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR
> OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
