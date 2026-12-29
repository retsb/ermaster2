-- Showcase: the database of a home network monitor that uses what the model has for MariaDB beyond MySQL (mysql.erm2
-- covers the features both share). Reference for mariadb.erm2: importing this file gives the same model, apart from
-- the layout and what only the diagram has. Written for ERMaster2's test corpus; free to use.

CREATE TABLE device
(
	id uuid NOT NULL DEFAULT (uuid()),
	hostname varchar(63) NOT NULL,
	mac char(17) NOT NULL COMMENT 'aa:bb:cc:dd:ee:ff',
	address4 inet4,
	address6 inet6,
	kind enum('router','computer','phone','tv','sensor') NOT NULL DEFAULT 'computer',
	trusted boolean NOT NULL DEFAULT FALSE,
	notes text UNIQUE COMMENT 'unique over TEXT: MariaDB keeps a hash',
	PRIMARY KEY (id),
	CONSTRAINT device_mac UNIQUE (mac)
) COMMENT = 'Every device seen in the network';

CREATE TABLE rule
(
	id int NOT NULL AUTO_INCREMENT,
	device_id uuid,
	port smallint unsigned CHECK (port > 0),
	action varchar(10) NOT NULL DEFAULT 'allow',
	settings json DEFAULT '{}',
	PRIMARY KEY (id),
	CONSTRAINT rule_action CHECK (action IN ('allow', 'block', 'log'))
) COMMENT = 'Firewall rules, with their history' WITH SYSTEM VERSIONING;

CREATE TABLE reading
(
	device_id uuid NOT NULL,
	taken datetime(3) NOT NULL DEFAULT current_timestamp(3),
	celsius decimal(4,1),
	signal_dbm tinyint,
	fingerprint vector(4) COMMENT 'traffic profile for similarity search',
	PRIMARY KEY (device_id, taken)
);


CREATE INDEX device_hostname ON device (hostname);
CREATE INDEX reading_taken ON reading (taken DESC) COMMENT 'newest readings first';

ALTER TABLE rule
	ADD CONSTRAINT rule_device FOREIGN KEY (device_id)
	REFERENCES device (id)
	ON DELETE CASCADE
;

ALTER TABLE reading
	ADD FOREIGN KEY (device_id)
	REFERENCES device (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


CREATE VIEW blocked AS
SELECT d.hostname, d.address4, r.port
FROM rule r
JOIN device d ON d.id = r.device_id
WHERE r.action = 'block';


-- Own SQL: what the model keeps as text

CREATE SEQUENCE ticket_no START WITH 100 INCREMENT BY 1;

CREATE TRIGGER device_mac_lower BEFORE INSERT ON device FOR EACH ROW SET NEW.mac = LOWER(NEW.mac);
