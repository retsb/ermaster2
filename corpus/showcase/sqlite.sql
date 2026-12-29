-- Showcase: the local database of a recipe and shopping-list app that uses about every feature the model has for
-- SQLite. Reference for sqlite.erm2: importing this file gives the same model, apart from the layout and what only the
-- diagram has (notes, categories, colors). Written for ERMaster2's test corpus; free to use.

PRAGMA foreign_keys = ON;

CREATE TABLE cook
(
	-- People who use the app on this device
	id INTEGER PRIMARY KEY AUTOINCREMENT,
	email TEXT NOT NULL COLLATE NOCASE UNIQUE, -- sign-in name
	display_name VARCHAR(80) NOT NULL,
	joined DATETIME DEFAULT CURRENT_TIMESTAMP,
	is_admin BOOLEAN DEFAULT 0 NOT NULL,
	settings TEXT DEFAULT '{}',
	CHECK (is_admin IN (0, 1))
);

CREATE TABLE cuisine
(
	code TEXT NOT NULL,
	"name" TEXT NOT NULL COLLATE RTRIM,
	parent_code TEXT,
	PRIMARY KEY (code),
	FOREIGN KEY (parent_code) REFERENCES cuisine (code) ON UPDATE CASCADE ON DELETE SET NULL
) WITHOUT ROWID;

CREATE TABLE recipe
(
	-- A recipe with its steps as text
	id INTEGER PRIMARY KEY,
	cook_id INTEGER NOT NULL,
	title TEXT NOT NULL,
	cuisine_code TEXT DEFAULT 'misc',
	servings INTEGER DEFAULT 2 NOT NULL CHECK (servings BETWEEN 1 AND 100),
	minutes INTEGER,
	difficulty TEXT DEFAULT 'easy',
	rating REAL,
	steps TEXT,
	photo BLOB,
	created INTEGER DEFAULT (strftime('%s', 'now')) NOT NULL, -- seconds since 1970
	CONSTRAINT recipe_title_per_cook UNIQUE (cook_id, title),
	CONSTRAINT recipe_difficulty CHECK (difficulty IN ('easy', 'medium', 'hard')),
	CONSTRAINT recipe_cook FOREIGN KEY (cook_id) REFERENCES cook (id) ON DELETE CASCADE,
	FOREIGN KEY (cuisine_code) REFERENCES cuisine (code) ON DELETE SET DEFAULT
);

CREATE TABLE ingredient
(
	id INTEGER NOT NULL,
	"name" TEXT NOT NULL,
	unit TEXT DEFAULT 'g' NOT NULL,
	kcal_per_100 REAL,
	barcode TEXT UNIQUE,
	PRIMARY KEY (id)
) STRICT;

CREATE TABLE recipe_ingredient
(
	recipe_id INTEGER NOT NULL,
	position INTEGER NOT NULL,
	ingredient_id INTEGER NOT NULL,
	amount REAL,
	note ANY,
	PRIMARY KEY (recipe_id, position),
	FOREIGN KEY (recipe_id) REFERENCES recipe (id) ON DELETE CASCADE,
	CONSTRAINT recipe_ingredient_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredient (id) ON DELETE RESTRICT
) STRICT, WITHOUT ROWID;

CREATE TABLE shopping_list
(
	cook_id INTEGER NOT NULL,
	list_no INTEGER NOT NULL,
	title TEXT DEFAULT 'Einkauf' NOT NULL,
	done INTEGER DEFAULT FALSE NOT NULL,
	PRIMARY KEY (cook_id, list_no),
	FOREIGN KEY (cook_id) REFERENCES cook (id) ON DELETE CASCADE
);

CREATE TABLE shopping_item
(
	id INTEGER PRIMARY KEY AUTOINCREMENT,
	cook_id INTEGER NOT NULL,
	list_no INTEGER NOT NULL,
	ingredient_barcode TEXT,
	"text" TEXT NOT NULL,
	"order" INTEGER DEFAULT -1,
	bought_at TEXT,
	FOREIGN KEY (cook_id, list_no) REFERENCES shopping_list (cook_id, list_no) ON UPDATE CASCADE ON DELETE CASCADE,
	FOREIGN KEY (ingredient_barcode) REFERENCES ingredient (barcode)
);

CREATE TABLE "größe"
(
	"Größe" TEXT NOT NULL PRIMARY KEY,
	gramm REAL CHECK (gramm > 0)
);

-- quick recipes for weekdays
CREATE INDEX recipe_quick ON recipe (minutes, rating DESC) WHERE minutes <= 30;

CREATE UNIQUE INDEX ingredient_lower_name ON ingredient (lower("name"));

CREATE INDEX shopping_item_open ON shopping_item (cook_id, list_no) WHERE bought_at IS NULL;

-- Recipes with their cook, newest first
CREATE VIEW recipe_overview AS
SELECT r.id, r.title, c.display_name AS cook, r.minutes, r.rating
FROM recipe r
JOIN cook c ON c.id = r.cook_id
ORDER BY r.created DESC;

CREATE VIEW open_items AS
SELECT i.cook_id, i.list_no, count(*) AS items
FROM shopping_item i
WHERE i.bought_at IS NULL
GROUP BY i.cook_id, i.list_no;


-- Own SQL: what the model keeps as text

CREATE TRIGGER recipe_title AFTER INSERT ON recipe
BEGIN
	UPDATE recipe SET title = trim(title) WHERE id = NEW.id;
END;
