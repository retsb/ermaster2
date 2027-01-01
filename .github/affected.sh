#!/bin/sh
# Which database tests does a change affect, and does it need the tests on Windows (#144)? Used by the Build workflow
# and by hand, e.g. before a commit:
#
#   sh .github/affected.sh [<base>]     compares the working tree with where it left <base> (default: origin/develop)
#   sh .github/affected.sh --files      reads the changed files from stdin, one per line
#   sh .github/affected.sh --all        everything
#
# Prints "databases=<JSON list of modules in dialect/>" and "windows=true|false". A file that is not known to be
# harmless counts for all databases: better one run too many than one too few.
set -eu
cd "$(git rev-parse --show-toplevel)"

all="postgres mysql oracle sqlserver"

case "${1:-}" in
    --all) files="gradle.properties" ;;
    --files) files=$(cat) ;;
    *)
        base=$(git merge-base "${1:-origin/develop}" HEAD)
        files=$(git -c core.quotePath=false diff --name-only --no-renames "$base"; git -c core.quotePath=false ls-files --others --exclude-standard)
        ;;
esac

databases=""
windows=false
add() { databases="$databases $*"; }

while IFS= read -r file; do
    # what depends on the operating system: programs, launchers, files, the build itself
    case "$file" in
        *.md | docs/*) ;;
        cli/* | mcp/* | app/launchers/* | app/icons/* | app/build.gradle.kts | .gitattributes) windows=true ;;
        *Files.kt | */JdbcDrivers*.kt | */FileWatcher.kt | */FileChooser.kt | */AppSettings.kt | */TestCorpus.kt) windows=true ;;
        build.gradle.kts | settings.gradle.kts | gradle.properties | gradle/* | gradlew* | .github/workflows/build.yml | .github/affected.sh) windows=true ;;
    esac
    case "$file" in
        # the queries of the website that read a schema, run by the test of their database (#244)
        site/queries/postgresql.sql) add postgres ;;
        site/queries/mysql.sql | site/queries/mariadb.sql) add mysql ;;
        site/queries/oracle.sql) add oracle ;;
        site/queries/sqlserver.sql) add sqlserver ;;
        # documentation, texts of the user interface, files on disk, unit tests: no database notices them
        "" | *.md | docs/* | LICENSE | .gitignore | .editorconfig | .git-blame-ignore-revs | .githooks/* | .claude/* | samples/* | site/*) ;;
        core/model/src/commonMain/texts/* | core/format/src/jvmMain/* | core/*/src/jvmTest/* | core/*/src/test/*) ;;
        app/* | ui/* | cli/* | mcp/* | web/* | web-test/* | render/* | core/ai-ops/* | dialect/all/* | dialect/h2/* | dialect/sqlite/*) ;;
        # how the database tests themselves are started (this line stands before the next: * also matches a /)
        .github/workflows/build.yml | .github/affected.sh) add "$all" ;;
        .github/check-packages.sh | .github/assemble-site.sh | .github/workflows/release.yml | .github/workflows/pull-request.yml | .github/*.yml | .github/*.png | .github/ISSUE_TEMPLATE/*) ;;
        # one database
        dialect/postgres/* | corpus/public/postgresql/* | */PostgresImporter.kt) add postgres ;;
        dialect/mysql/* | corpus/public/mysql/* | corpus/public/mariadb/* | */MysqlImporter.kt) add mysql ;;
        dialect/oracle/* | corpus/public/oracle/* | */OracleImporter.kt) add oracle ;;
        dialect/sqlserver/* | corpus/public/sqlserver/* | */SqlServerImporter.kt) add sqlserver ;;
        # other databases, and what only unit tests read
        corpus/public/h2/* | corpus/public/sqlite/* | corpus/public/licenses/* | corpus/public/expected.txt | corpus/erm/*.sql | corpus/showcase/*.sql) ;;
        corpus/known-differences-ddl.tsv | corpus/known-differences-import.tsv) ;;
        */H2Importer.kt | */SqliteImporter.kt | */JdbcDrivers.kt) ;;
        # everything else, also the configurations of all databases (every test converts the corpus from the others)
        *) add "$all" ;;
    esac
done <<EOF
$files
EOF

list=""
for database in $all; do
    case " $databases " in *" $database "*) list="$list${list:+,}\"$database\"" ;; esac
done
echo "databases=[$list]"
echo "windows=$windows"
