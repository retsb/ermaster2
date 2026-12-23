SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

/* Schemas */

IF SCHEMA_ID(N'shop') IS NULL EXEC(N'CREATE SCHEMA shop');

/* Tabellen löschen */

DECLARE @drop nvarchar(max) = N'';
SELECT @drop += N'ALTER TABLE ' + QUOTENAME(OBJECT_SCHEMA_NAME(parent_object_id)) + N'.' + QUOTENAME(OBJECT_NAME(parent_object_id)) + N' DROP CONSTRAINT ' + QUOTENAME(name) + N';'
FROM sys.foreign_keys WHERE referenced_object_id IN (OBJECT_ID(N'shop.customer'), OBJECT_ID(N'shop.purchase'), OBJECT_ID(N'shop.tag'));
EXEC sp_executesql @drop;
DROP VIEW IF EXISTS shop.active_customer;
DROP TABLE IF EXISTS shop.tag;
DROP TABLE IF EXISTS shop.purchase;
DROP TABLE IF EXISTS shop.customer;

/* Tabellen */

CREATE TABLE shop.customer
(
	id bigint IDENTITY(1,1) NOT NULL,
	email nvarchar(200) NOT NULL CONSTRAINT customer_email_uq UNIQUE,
	created datetime2 DEFAULT CURRENT_TIMESTAMP,
	status varchar(10) DEFAULT 'new',
	"Order" int,
	value decimal(10,2),
	active bit DEFAULT 1 NOT NULL,
	profile nvarchar(max),
	uid uniqueidentifier DEFAULT NEWID() NOT NULL,
	nick nvarchar(30) COLLATE Latin1_General_CS_AS DEFAULT N'Kunde ä',
	born date,
	photo varbinary(max),
	CONSTRAINT customer_pk PRIMARY KEY (id),
	CONSTRAINT customer_status_known CHECK (status IN ('new', 'active', 'gone'))
);

CREATE TABLE shop.purchase
(
	id int IDENTITY(1,1) NOT NULL,
	customer_id bigint NOT NULL,
	amount decimal(10,2),
	note varchar(max),
	tag_name nvarchar(40),
	paid datetimeoffset(3),
	at time(0),
	price float,
	data varbinary(16),
	PRIMARY KEY NONCLUSTERED (id),
	CONSTRAINT purchase_customer_amount UNIQUE (customer_id, amount)
);

CREATE TABLE shop.tag
(
	name nvarchar(40) NOT NULL,
	parent nvarchar(40),
	PRIMARY KEY (name)
);


/* Indizes */

CREATE INDEX customer_status ON shop.customer (status, created DESC) INCLUDE (born) WITH (fillfactor = 90);
CREATE UNIQUE INDEX customer_nick ON shop.customer (nick) WHERE nick IS NOT NULL;
CREATE CLUSTERED INDEX purchase_paid ON shop.purchase (paid);

/* Fremdschlüssel */

ALTER TABLE shop.purchase
	ADD CONSTRAINT purchase_customer FOREIGN KEY (customer_id)
	REFERENCES shop.customer (id)
	ON DELETE CASCADE
;

ALTER TABLE shop.purchase
	ADD CONSTRAINT purchase_tag FOREIGN KEY (tag_name)
	REFERENCES shop.tag (name)
	ON DELETE SET NULL
	ON UPDATE CASCADE
;

ALTER TABLE shop.tag
	ADD FOREIGN KEY (parent)
	REFERENCES shop.tag (name)
;


/* Views */

GO
CREATE VIEW shop.active_customer AS
SELECT c.id, c.email, c.created AS since FROM shop.customer c WHERE c.status = 'active';
GO


/* Kommentare */

DECLARE @schema sysname = SCHEMA_NAME();
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'Customers
of the shop – 顧客', @level0type = N'SCHEMA', @level0name = N'shop', @level1type = N'TABLE', @level1name = N'customer';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'login', @level0type = N'SCHEMA', @level0name = N'shop', @level1type = N'TABLE', @level1name = N'customer', @level2type = N'COLUMN', @level2name = N'email';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'for the status list', @level0type = N'SCHEMA', @level0name = N'shop', @level1type = N'TABLE', @level1name = N'customer', @level2type = N'INDEX', @level2name = N'customer_status';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'Who buys', @level0type = N'SCHEMA', @level0name = N'shop', @level1type = N'VIEW', @level1name = N'active_customer';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'the customer', @level0type = N'SCHEMA', @level0name = N'shop', @level1type = N'VIEW', @level1name = N'active_customer', @level2type = N'COLUMN', @level2name = N'id';
GO

