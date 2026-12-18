# Security policy

## Supported versions

Security fixes go into the latest release only. Please check that the problem still exists there.

## Reporting a vulnerability

Please **do not open a public issue** for a security problem. Report it privately via
[GitHub's private vulnerability reporting](https://github.com/retsb/ermaster2/security/advisories/new) instead.

Please include what is affected, how to reproduce it and what an attacker could achieve. You will get an answer within
a week; once the problem is fixed and released, the report is published as a security advisory, with credit if you like.

## Scope

Examples of what matters here:

- Opening a crafted `.erm`, `.erm2` or SQL file executes code, reads or writes files, or contacts the network.
- The database import changes data in the database (it only ever reads), or leaks connection data.
- The JDBC driver download accepts a file whose checksum does not match.
- The web viewer runs script from a model file.

The packages are currently not code-signed; that is known and not a vulnerability.
