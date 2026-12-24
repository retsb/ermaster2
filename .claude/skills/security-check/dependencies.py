"""Checks the libraries ERMaster2 ships, and the JDBC drivers it downloads, against the vulnerability database osv.dev.

Run from anywhere in the repository; sends only the public names and versions of the libraries. Exit code 1: something found.
"""

import json
import re
import subprocess
import sys
import urllib.request

root = subprocess.run(["git", "rev-parse", "--show-toplevel"], capture_output=True, text=True, check=True).stdout.strip()
tree = subprocess.run(
    ["./gradlew", "-q", "--console=plain", ":app:dependencies", "--configuration", "runtimeClasspath", ":cli:dependencies", "--configuration", "runtimeClasspath"],
    cwd=root, capture_output=True, text=True, check=True,
).stdout
libraries = set()
# "group:name:1.0", "group:name:1.0 -> 1.1", "group:name -> 1.1", "group:name:{prefer 1.0} -> 1.1"
for group, name, asked, resolved in re.findall(r"--- ([\w.-]+):([\w.-]+)(?::(\{[^}]*\}|[^\s]+))?(?: -> ([\w.+-]+))?", tree):
    version = resolved or asked
    if version and not version.startswith("{"):
        libraries.add((f"{group}:{name}", version))
drivers = re.findall(
    r'^    [A-Z0-9]+\("[^"]+", "([^"]+)", "([^"]+)", "([^"]+)", "[0-9a-f]{64}"',
    open(f"{root}/core/db-import/src/main/kotlin/org/ermaster2/dbimport/JdbcDrivers.kt", encoding="utf-8").read(), re.M,
)
libraries |= {(f"{group}:{name}", version) for group, name, version in drivers}
if len(libraries) < 50 or len(drivers) < 6:
    sys.exit(f"Only {len(libraries)} libraries and {len(drivers)} drivers found; the script no longer fits the build.")

libraries = sorted(libraries)
query = {"queries": [{"package": {"ecosystem": "Maven", "name": name}, "version": version} for name, version in libraries]}
request = urllib.request.Request("https://api.osv.dev/v1/querybatch", json.dumps(query).encode(), {"Content-Type": "application/json"})
with urllib.request.urlopen(request, timeout=60) as response:
    results = json.load(response)["results"]
found = [(name, version, [v["id"] for v in r["vulns"]]) for (name, version), r in zip(libraries, results, strict=True) if r.get("vulns")]
for name, version, ids in found:
    print(f"{name} {version}: " + ", ".join(f"https://osv.dev/{i}" for i in ids))
print(f"{len(libraries)} libraries checked (with {len(drivers)} JDBC drivers), {len(found)} with known vulnerabilities")
sys.exit(1 if found else 0)
