-- Showcase: the database of a small online bookshop that uses about every feature the model has for MySQL.
-- Reference for mysql.erm2: importing this file gives the same model, apart from the layout and what only the diagram
-- has (notes, categories, colors). Written for ERMaster2's test corpus; free to use.

CREATE TABLE author
(
	id int unsigned NOT NULL AUTO_INCREMENT,
	full_name varchar(150) NOT NULL,
	sort_name varchar(150) COLLATE utf8mb4_bin NOT NULL COMMENT 'last name first, sorted byte by byte',
	born year,
	died year,
	country char(2),
	biography mediumtext,
	PRIMARY KEY (id),
	CONSTRAINT author_lived CHECK (died IS NULL OR died >= born)
) COMMENT = 'Writers, translators and illustrators';

CREATE TABLE publisher
(
	id smallint unsigned NOT NULL AUTO_INCREMENT,
	`name` varchar(120) NOT NULL UNIQUE,
	website varchar(255),
	parent_id smallint unsigned,
	PRIMARY KEY (id)
) ENGINE = InnoDB;

CREATE TABLE book
(
	isbn char(13) NOT NULL COMMENT 'ISBN-13 without dashes',
	title varchar(255) NOT NULL,
	subtitle varchar(255),
	publisher_id smallint unsigned,
	published date,
	edition tinyint unsigned NOT NULL DEFAULT 1,
	pages mediumint unsigned,
	format enum('hardcover','paperback','ebook','audio') NOT NULL DEFAULT 'paperback',
	genres set('fiction','crime','fantasy','science','history','children'),
	price decimal(8,2) unsigned NOT NULL,
	weight_kg float,
	blurb text,
	cover mediumblob,
	attributes json,
	PRIMARY KEY (isbn),
	CONSTRAINT book_pages CHECK (pages > 0)
) COMMENT = 'One edition of a title';

CREATE TABLE book_author
(
	isbn char(13) NOT NULL,
	author_id int unsigned NOT NULL,
	`role` enum('author','translator','illustrator') NOT NULL DEFAULT 'author',
	position tinyint NOT NULL DEFAULT 1,
	PRIMARY KEY (isbn, author_id, `role`)
);

CREATE TABLE customer
(
	id bigint unsigned NOT NULL AUTO_INCREMENT,
	email varchar(255) NOT NULL,
	password_hash binary(32) NOT NULL,
	display_name varchar(80),
	newsletter boolean NOT NULL DEFAULT FALSE,
	flags bit(8) NOT NULL DEFAULT b'0',
	registered datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
	token char(36) DEFAULT (uuid()),
	PRIMARY KEY (id),
	CONSTRAINT customer_email UNIQUE (email)
);

CREATE TABLE store
(
	id tinyint unsigned NOT NULL AUTO_INCREMENT,
	city varchar(80) NOT NULL,
	location point NOT NULL SRID 4326,
	opens time,
	closes time,
	PRIMARY KEY (id)
);

CREATE TABLE `order`
(
	id bigint unsigned NOT NULL AUTO_INCREMENT,
	customer_id bigint unsigned NOT NULL,
	store_id tinyint unsigned,
	ordered timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
	status varchar(12) NOT NULL DEFAULT 'open',
	total decimal(10,2),
	PRIMARY KEY (id),
	CONSTRAINT order_status CHECK (status IN ('open', 'paid', 'shipped', 'returned'))
);

CREATE TABLE order_line
(
	order_id bigint unsigned NOT NULL,
	line_no smallint NOT NULL,
	isbn char(13) NOT NULL,
	quantity smallint unsigned NOT NULL DEFAULT 1,
	unit_price decimal(8,2) NOT NULL,
	discount double,
	PRIMARY KEY (order_id, line_no),
	CONSTRAINT order_line_book UNIQUE (order_id, isbn)
);

CREATE TABLE `Bestand`
(
	store_id tinyint unsigned NOT NULL,
	isbn char(13) NOT NULL,
	`Anzahl` int NOT NULL DEFAULT 0,
	shelf varbinary(16),
	PRIMARY KEY (store_id, isbn)
);


CREATE INDEX author_sort ON author (sort_name, born DESC);
CREATE FULLTEXT INDEX book_text ON book (title, blurb) COMMENT 'for the search box';
CREATE INDEX book_published ON book (published DESC);
CREATE UNIQUE INDEX customer_lower_name ON customer ((lower(display_name)));
CREATE SPATIAL INDEX store_location ON store (location);
CREATE INDEX order_customer_time ON `order` (customer_id, ordered DESC);

ALTER TABLE publisher
	ADD CONSTRAINT publisher_parent FOREIGN KEY (parent_id)
	REFERENCES publisher (id)
	ON UPDATE CASCADE
	ON DELETE SET NULL
;

ALTER TABLE book
	ADD CONSTRAINT book_publisher FOREIGN KEY (publisher_id)
	REFERENCES publisher (id)
	ON DELETE SET NULL
;

ALTER TABLE book_author
	ADD CONSTRAINT book_author_book FOREIGN KEY (isbn)
	REFERENCES book (isbn)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;

ALTER TABLE book_author
	ADD FOREIGN KEY (author_id)
	REFERENCES author (id)
	ON DELETE RESTRICT
;

ALTER TABLE `order`
	ADD CONSTRAINT order_customer FOREIGN KEY (customer_id)
	REFERENCES customer (id)
;

ALTER TABLE `order`
	ADD FOREIGN KEY (store_id)
	REFERENCES store (id)
	ON DELETE SET NULL
;

ALTER TABLE order_line
	ADD CONSTRAINT order_line_order FOREIGN KEY (order_id)
	REFERENCES `order` (id)
	ON DELETE CASCADE
;

ALTER TABLE order_line
	ADD FOREIGN KEY (isbn)
	REFERENCES book (isbn)
	ON UPDATE CASCADE
;

ALTER TABLE `Bestand`
	ADD FOREIGN KEY (store_id)
	REFERENCES store (id)
	ON DELETE CASCADE
;

ALTER TABLE `Bestand`
	ADD FOREIGN KEY (isbn)
	REFERENCES book (isbn)
	ON UPDATE CASCADE
	ON DELETE NO ACTION
;


CREATE VIEW book_list AS
SELECT b.isbn, b.title, p.name AS publisher, b.price, b.format
FROM book b
LEFT JOIN publisher p ON p.id = b.publisher_id;

CREATE VIEW sales_per_book AS
SELECT l.isbn, SUM(l.quantity) AS copies, SUM(l.quantity * l.unit_price) AS revenue
FROM order_line l
JOIN `order` o ON o.id = l.order_id
WHERE o.status <> 'returned'
GROUP BY l.isbn;


-- Own SQL: what the model keeps as text

DELIMITER $$
CREATE FUNCTION full_title(title varchar(255), subtitle varchar(255)) RETURNS varchar(520) DETERMINISTIC
BEGIN
	IF subtitle IS NULL THEN
		RETURN title;
	END IF;
	RETURN CONCAT(title, ': ', subtitle);
END$$
DELIMITER ;

DELIMITER $$
CREATE TRIGGER book_isbn BEFORE INSERT ON book FOR EACH ROW
BEGIN
	SET NEW.isbn = REPLACE(NEW.isbn, '-', '');
END$$
DELIMITER ;
