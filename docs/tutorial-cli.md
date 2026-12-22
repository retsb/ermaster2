# Tutorial: ein Modell, zwei Wege

Eine kleine Bibliothek mit Büchern, Mitgliedern und Ausleihen, einmal **von Hand** mit der Kommandozeile gebaut und einmal
**mit einer KI**, die dieselben Befehle benutzt. Beides dauert nur ein paar Minuten.

English version: [tutorial-cli.en.md](tutorial-cli.en.md).

![Befehle im Terminal, daneben zeigt ERMaster2 dieselbe Datei mit den Änderungen hervorgehoben](images/tutorial-cli.png)

**Tipp:** Nach dem ersten Befehl die Datei in ERMaster2 öffnen und das Fenster neben das Terminal stellen. Jeder Befehl erscheint
dann nach etwa einer Sekunde im Diagramm, hervorgehoben.

Gebraucht wird `ermaster2-cli`, das mit ERMaster2 installiert ist. Wo es liegt, steht im
[Handbuch](manual.md#kommandozeile); der Ordner sollte in `PATH` stehen. Die Beispiele sind für bash (Linux, macOS, Git Bash
unter Windows). In der PowerShell schreibt man einen Befehl in eine Zeile, ohne die `\` am Zeilenende.

## Teil A: von Hand

### 1. Ein leeres Modell

```bash
ermaster2-cli library.erm2 new-model postgresql
```

```text
Created library.erm2. Database: PostgreSQL.
```

### 2. Drei Tabellen

Spalten schreibt man wie in SQL, jede in Anführungszeichen:

```bash
ermaster2-cli library.erm2 add-table book \
    "id bigint primary key identity always" \
    "title text not null" \
    "isbn varchar(17) unique"
ermaster2-cli library.erm2 add-table member \
    "id bigint primary key identity always" \
    "name text not null" \
    "email text not null unique"
ermaster2-cli library.erm2 add-table loan \
    "id bigint primary key identity always" \
    "lent_on date not null default current_date" \
    "returned_on date"
```

![Drei Tabellen ohne Beziehungen](images/tutorial-cli-1.png)

### 3. Beziehungen

Zuerst die Tabelle, auf die verwiesen wird, dann die verweisende. Die Fremdschlüsselspalten `book_id` und `member_id` entstehen
von selbst, `auto-arrange` ordnet das Diagramm.

```bash
ermaster2-cli library.erm2 add-relationship book loan
ermaster2-cli library.erm2 add-relationship member loan --on-delete restrict
ermaster2-cli library.erm2 auto-arrange
```

```text
Created loan -> book (book_id -> id).
Created loan -> member (member_id -> id) ON DELETE RESTRICT.
Arranged 3 table(s) and view(s).
```

![Die Ausleihe ist mit Buch und Mitglied verbunden](images/tutorial-cli-2.png)

### 4. Ein Fehler, und wie man ihn findet

Eine Mahngebühr kommt dazu, mit einem Tippfehler: Punkt statt Komma.

```bash
ermaster2-cli library.erm2 add-columns loan "fee numeric(6.2)"
ermaster2-cli library.erm2 validate-model
```

```text
error: Column loan.fee: invalid type “numeric(6.2)”
hint: loan(book_id) → book: no index on the foreign key columns (add-foreign-key-indexes adds them)
hint: loan(member_id) → member: no index on the foreign key columns (add-foreign-key-indexes adds them)
```

`validate-model` nennt den Fehler und endet mit Exit-Code 1. In einer CI schlägt der Lauf also fehl. Nebenbei weist es auf fehlende
Indizes hin. Beides ist schnell behoben:

```bash
ermaster2-cli library.erm2 update-column loan fee --type "numeric(6,2)"
ermaster2-cli library.erm2 add-foreign-key-indexes
ermaster2-cli library.erm2 validate-model
```

```text
Updated column loan.fee: fee numeric(6,2).
Created loan_book_id_idx on loan, loan_member_id_idx on loan.
No problems found.
```

### 5. Das SQL

```bash
ermaster2-cli library.erm2 generate-ddl > library.sql
```

```text
CREATE TABLE loan
    lent_on date DEFAULT current_date NOT NULL,
    fee numeric(6,2),
```

`library.sql` legt das Schema in PostgreSQL an. `export-image` schreibt das Diagramm als PNG oder SVG, und
`convert-model sqlite` macht daraus ein Modell für eine andere Datenbank.

## Teil B: mit KI

Dieselbe Aufgabe, diesmal als ein Satz. Jede KI, die Befehle im Terminal ausführen darf, kann das; hier war es
[Claude Code](https://claude.com/claude-code). Die Sitzung ist echt und am 22.12.2026 aufgezeichnet, die Eingaben sind aus dem
Englischen übersetzt. **Eine KI antwortet jedes Mal etwas anders**, dein Modell wird also anders aussehen.

### 1. Der Auftrag

> Baue in library-ai.erm2 ein Datenbankmodell für eine kleine Bibliothek (PostgreSQL): Bücher, Mitglieder und Ausleihen.
> Nimm das Kommandozeilenprogramm ermaster2-cli; ermaster2-cli --help erklärt es. Prüfe das Modell am Ende.

Mehr Anleitung braucht es nicht. Die KI liest zuerst die Hilfe und führt dann diese Befehle aus:

```bash
ermaster2-cli library-ai.erm2 new-model postgresql
ermaster2-cli library-ai.erm2 add-table books \
    "id bigint primary key identity always" \
    "inventory_number varchar(30) not null unique comment 'Label on the physical copy'" \
    "isbn varchar(13) comment 'ISBN-10 or ISBN-13 without hyphens; empty for older books'" \
    "title varchar(300) not null" \
    "author varchar(300) not null" \
    "publisher varchar(200)" \
    "publication_year smallint" \
    --comment "Physical books; one row per copy"
ermaster2-cli library-ai.erm2 add-table members \
    "id bigint primary key identity always" \
    "membership_number varchar(30) not null unique" \
    "first_name varchar(100) not null" \
    "last_name varchar(100) not null" \
    "email varchar(254) unique" \
    "phone varchar(30)" \
    "joined_on date not null default CURRENT_DATE" \
    --comment "Library members"
ermaster2-cli library-ai.erm2 add-table loans \
    "id bigint primary key identity always" \
    "book_id bigint not null" \
    "member_id bigint not null" \
    "loaned_on date not null default CURRENT_DATE" \
    "due_on date not null" \
    "returned_on date comment 'Empty while the book is on loan'" \
    --comment "Loans of books to members"
ermaster2-cli library-ai.erm2 add-relationship books loans --columns book_id=id --on-delete RESTRICT
ermaster2-cli library-ai.erm2 add-relationship members loans --columns member_id=id --on-delete RESTRICT
ermaster2-cli library-ai.erm2 add-check-constraint loans "due_on >= loaned_on" --name loans_due_on_check
ermaster2-cli library-ai.erm2 add-check-constraint loans "returned_on >= loaned_on" --name loans_returned_on_check
ermaster2-cli library-ai.erm2 add-index loans book_id --unique --name loans_open_book_key --where "returned_on IS NULL"
ermaster2-cli library-ai.erm2 add-index books title
ermaster2-cli library-ai.erm2 add-index members last_name first_name
ermaster2-cli library-ai.erm2 add-foreign-key-indexes
ermaster2-cli library-ai.erm2 auto-arrange
ermaster2-cli library-ai.erm2 validate-model
```

```text
Created table loans with 6 column(s).
Created check constraint loans_due_on_check on loans: due_on >= loaned_on.
No problems found.
```

![Das Modell der KI: Bücher, Mitglieder, Ausleihen](images/tutorial-cli-3.png)

An einiges hat sie von selbst gedacht: Das Rückgabedatum darf nicht vor der Ausleihe liegen, und ein eindeutiger Index mit
Bedingung verhindert, dass ein Buch zweimal gleichzeitig verliehen ist. Zum Schluss nennt sie ihre Vereinfachungen: Jede Zeile in
`books` ist ein einzelnes Exemplar, und der Autor ist nur ein Textfeld.

### 2. Die Nachfrage

> Ein Buch kann mehrere Autoren haben, und wir wollen wissen, welches Exemplar verliehen wurde.

Jetzt muss sie umbauen: drei neue Tabellen, und die Ausleihe zeigt auf das Exemplar statt auf das Buch.

<details>
<summary>Die Befehle der KI</summary>

```bash
ermaster2-cli library-ai.erm2 add-table authors \
    "id bigint primary key identity always" \
    "first_name varchar(100) comment 'Empty for single names and organizations'" \
    "last_name varchar(200) not null" \
    --comment "Authors of books"
ermaster2-cli library-ai.erm2 add-table book_authors \
    "book_id bigint not null primary key" \
    "author_id bigint not null primary key" \
    "author_position smallint not null default 1 comment 'Order of the authors on the title page, starting at 1'" \
    --comment "Which authors wrote which book"
ermaster2-cli library-ai.erm2 add-table book_copies \
    "id bigint primary key identity always" \
    "book_id bigint not null" \
    "inventory_number varchar(30) not null unique comment 'Label on the physical copy'" \
    --comment "Physical copies of the books"
ermaster2-cli library-ai.erm2 add-relationship books book_authors --columns book_id=id --on-delete CASCADE
ermaster2-cli library-ai.erm2 add-relationship authors book_authors --columns author_id=id --on-delete RESTRICT
ermaster2-cli library-ai.erm2 add-relationship books book_copies --columns book_id=id --on-delete RESTRICT
ermaster2-cli library-ai.erm2 add-check-constraint book_authors "author_position >= 1" --name book_authors_position_check
ermaster2-cli library-ai.erm2 add-unique-constraint book_authors book_id author_position --name book_authors_position_key
ermaster2-cli library-ai.erm2 add-index authors last_name first_name
ermaster2-cli library-ai.erm2 drop-relationship books loans
ermaster2-cli library-ai.erm2 drop-index loans loans_open_book_key
ermaster2-cli library-ai.erm2 drop-index loans loans_book_id_idx
ermaster2-cli library-ai.erm2 update-column loans book_id --new-name book_copy_id
ermaster2-cli library-ai.erm2 add-relationship book_copies loans --columns book_copy_id=id --on-delete RESTRICT
ermaster2-cli library-ai.erm2 add-index loans book_copy_id --unique --name loans_open_copy_key --where "returned_on IS NULL"
ermaster2-cli library-ai.erm2 update-column loans returned_on --comment "Empty while the copy is on loan"
ermaster2-cli library-ai.erm2 update-table loans --comment "Loans of book copies to members"
ermaster2-cli library-ai.erm2 drop-columns books inventory_number author
ermaster2-cli library-ai.erm2 update-column books isbn --unique
ermaster2-cli library-ai.erm2 update-table books --comment "Titles; the physical copies are in book_copies"
ermaster2-cli library-ai.erm2 add-foreign-key-indexes
ermaster2-cli library-ai.erm2 auto-arrange
ermaster2-cli library-ai.erm2 validate-model
```

```text
Created table book_copies with 3 column(s).
Deleted loans -> books (book_id -> id) ON DELETE RESTRICT.
Updated column loans.book_copy_id: book_copy_id bigint NOT NULL.
No problems found.
```

</details>

![Das umgebaute Modell mit Autoren und Exemplaren](images/tutorial-cli-4.png)

### 3. Nachsehen

Die KI hat das Modell geprüft, aber ob es zu deiner Bibliothek passt, entscheidest du. Ist die Datei in ERMaster2 offen, sind die
Änderungen hervorgehoben, mit **Behalten** und **Verwerfen**. Liegt sie in git, zeigt `git diff`, was sich geändert hat.

Den letzten Schliff macht man oft schneller selbst. Hier laufen Linien hinter `members` hindurch, also rückt ein Befehl die
Tabelle nach unten (`get-layout` nennt die Positionen; in ERMaster2 geht es mit der Maus):

```bash
ermaster2-cli library-ai.erm2 move-elements members=709,360
```

![Dasselbe Modell, die Mitglieder stehen jetzt unten](images/tutorial-cli-5.png)

## Welcher Weg wann?

| Von Hand | Mit KI |
|---|---|
| kleine, klare Änderungen: eine Spalte, ein Index | ein erster Entwurf, größere Umbauten |
| Skripte und CI, die immer dasselbe tun sollen | Fragen wie „Was fehlt in diesem Modell?“ |
| du weißt schon, was du willst | du willst einen Vorschlag, den du dann prüfst |

Beides lässt sich mischen, denn beide arbeiten an derselben Datei. Läuft ERMaster2 ohnehin, kann die KI auch direkt mit der App
arbeiten, über die [KI-Schnittstelle (MCP)](manual.md#ki-schnittstelle-mcp). Alle Befehle: `ermaster2-cli --help` und
[Kommandozeile](manual.md#kommandozeile) im Handbuch.
