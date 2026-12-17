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
| [JetBrains Java Annotations](https://github.com/JetBrains/java-annotations) | | Apache-2.0 |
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

## Web viewer

| Component | Version | License |
|---|---|---|
| Kotlin standard library (Wasm), kotlinx.serialization, kotlinx.coroutines, kotlinx-datetime, [kotlinx-browser](https://github.com/Kotlin/kotlinx-browser) | see above | Apache-2.0 |
| Compose Multiplatform for Web, Skiko (Wasm build of Skia) | see above | Apache-2.0; Skia: BSD-3-Clause |
| [Noto Sans](https://fonts.google.com/noto/specimen/Noto+Sans) Regular and Bold, © 2010, 2012-2020 Google Inc., 2015-2020 Google LLC | | SIL Open Font License 1.1, full text in [web/src/wasmJsMain/composeResources/files/NotoSans-LICENSE.txt](web/src/wasmJsMain/composeResources/files/NotoSans-LICENSE.txt) |

## Build and tests only (not distributed)

Gradle (Apache-2.0), JUnit (EPL-2.0), Testcontainers (MIT), networknt json-schema-validator (Apache-2.0), the JDBC
drivers above as test dependencies, and the container images used by the database tests (PostgreSQL with pgvector,
MySQL, MariaDB), which are pulled from Docker Hub by the tests and are not part of this repository.
