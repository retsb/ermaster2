# Tutorial: one model, two ways

A small library with books, members and loans, built once **by hand** on the command line and once **with an AI** that uses the
same commands. Each takes only a few minutes.

German version: [tutorial-cli.md](tutorial-cli.md).

![Commands in the terminal, beside it ERMaster2 shows the same file with the changes highlighted](images/tutorial-cli-en.png)

**Tip:** after the first command, open the file in ERMaster2 and put the window beside the terminal. Every command then appears in
the diagram after about a second, highlighted.

You need `ermaster2-cli`, which is installed with ERMaster2. The [manual](manual.en.md#command-line) says where it is; its
folder should be in `PATH`. The examples are for bash (Linux, macOS, Git Bash on Windows). In PowerShell, write a command on one
line, without the `\` at the end of the lines.

## Part A: by hand

### 1. An empty model

```bash
ermaster2-cli library.erm2 new-model postgresql
```

```text
Created library.erm2. Database: PostgreSQL.
```

### 2. Three tables

Columns are written as in SQL, each in quotes:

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

![Three tables without relationships](images/tutorial-cli-1.png)

### 3. Relationships

First the table that is referenced, then the one that refers to it. The foreign key columns `book_id` and `member_id` are created
along the way, and `auto-arrange` lays out the diagram.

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

![The loan is connected to book and member](images/tutorial-cli-2.png)

### 4. A mistake, and how to find it

A late fee is added, with a typo: a dot instead of a comma.

```bash
ermaster2-cli library.erm2 add-columns loan "fee numeric(6.2)"
ermaster2-cli library.erm2 validate-model
```

```text
error: Column loan.fee: invalid type “numeric(6.2)”
hint: loan(book_id) → book: no index on the foreign key columns (add-foreign-key-indexes adds them)
hint: loan(member_id) → member: no index on the foreign key columns (add-foreign-key-indexes adds them)
```

`validate-model` names the error and ends with exit code 1, so a CI run fails. It also points out missing indexes. Both are
quickly fixed:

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

### 5. The SQL

```bash
ermaster2-cli library.erm2 generate-ddl > library.sql
```

```text
CREATE TABLE loan
    lent_on date DEFAULT current_date NOT NULL,
    fee numeric(6,2),
```

`library.sql` creates the schema in PostgreSQL. `export-image` writes the diagram as PNG or SVG, and `convert-model sqlite`
turns it into a model for another database.

## Part B: with an AI

The same task, this time as one sentence. Any AI that may run commands in a terminal can do this; here it was
[Claude Code](https://claude.com/claude-code). The session is real, recorded on 2026-12-22. **An AI answers a little differently
every time**, so your model will look different.

### 1. The task

> Build a database model for a small library in library-ai.erm2 (PostgreSQL): books, members and loans.
> Use the command line tool ermaster2-cli; ermaster2-cli --help explains it. Check the model at the end.

No more instructions are needed. The AI first reads the help and then runs these commands:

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

![The AI's model: books, members, loans](images/tutorial-cli-3.png)

It thought of a few things by itself: the return date must not be before the loan, and a unique index with a condition keeps a
book from being lent twice at the same time. At the end it names its simplifications: every row in `books` is a single copy, and
the author is just a text field.

### 2. The follow-up

> A book can have several authors, and we want to know which copy of a book was lent.

Now it has to rebuild: three new tables, and the loan points to the copy instead of the book.

<details>
<summary>The AI's commands</summary>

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

![The rebuilt model with authors and copies](images/tutorial-cli-4.png)

### 3. Have a look

The AI has checked the model, but whether it fits your library is your decision. If the file is open in ERMaster2, the changes are
highlighted, with **Keep** and **Discard**. If it is in git, `git diff` shows what changed.

The finishing touch is often quicker by hand. Here, lines run behind `members`, so one command moves the table down
(`get-layout` gives the positions; in ERMaster2, use the mouse):

```bash
ermaster2-cli library-ai.erm2 move-elements members=709,360
```

![The same model, the members are now at the bottom](images/tutorial-cli-5.png)

## Which way when?

| By hand | With an AI |
|---|---|
| small, clear changes: a column, an index | a first draft, larger rebuilds |
| scripts and CI that should always do the same | questions such as "What is missing in this model?" |
| you already know what you want | you want a proposal that you then check |

The two mix well, since both work on the same file. If ERMaster2 is running anyway, the AI can also work with the app directly,
through the [AI interface (MCP)](manual.en.md#ai-interface-mcp). All commands: `ermaster2-cli --help` and
[command line](manual.en.md#command-line) in the manual.
