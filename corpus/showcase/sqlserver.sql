-- Showcase: the database of a small medical practice (appointments and billing) that uses about every feature the
-- model has for SQL Server. Reference for sqlserver.erm2: importing this file gives the same model, apart from the
-- layout and what only the diagram has (notes, categories, colors). Written for ERMaster2's test corpus; free to use.

SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF SCHEMA_ID(N'billing') IS NULL EXEC(N'CREATE SCHEMA billing');

CREATE TABLE patient
(
	id int IDENTITY(1,1) NOT NULL,
	insurance_no char(10),
	last_name nvarchar(80) NOT NULL,
	first_name nvarchar(80) NOT NULL,
	born date NOT NULL,
	email varchar(254) COLLATE Latin1_General_CI_AS,
	phone varchar(30),
	consent bit DEFAULT 0 NOT NULL,
	history nvarchar(max),
	public_id uniqueidentifier DEFAULT NEWID() NOT NULL,
	CONSTRAINT patient_pk PRIMARY KEY NONCLUSTERED (id),
	CONSTRAINT patient_public_id UNIQUE (public_id),
	CONSTRAINT patient_born CHECK (born >= '1900-01-01')
);

CREATE TABLE doctor
(
	id smallint IDENTITY(1,1) NOT NULL,
	"name" nvarchar(120) NOT NULL,
	speciality nvarchar(60) DEFAULT N'Allgemeinmedizin' NOT NULL,
	room tinyint,
	signature varbinary(max),
	PRIMARY KEY (id)
);

CREATE TABLE appointment
(
	id bigint IDENTITY(1,1) NOT NULL,
	patient_id int NOT NULL,
	doctor_id smallint NOT NULL,
	starts datetime2(0) NOT NULL,
	minutes smallint DEFAULT 15 NOT NULL CHECK (minutes BETWEEN 5 AND 240),
	booked datetimeoffset(3) DEFAULT SYSDATETIMEOFFSET() NOT NULL,
	cancelled bit DEFAULT 0 NOT NULL,
	reason nvarchar(400),
	PRIMARY KEY (id)
);

CREATE TABLE treatment
(
	code varchar(10) NOT NULL,
	title nvarchar(200) NOT NULL,
	points decimal(7,2) NOT NULL,
	PRIMARY KEY (code)
);

CREATE TABLE billing.invoice
(
	id int IDENTITY(1,1) NOT NULL,
	patient_id int NOT NULL,
	issued date DEFAULT CAST(GETDATE() AS date) NOT NULL,
	due date,
	total money,
	paid smallmoney,
	"status" varchar(10) DEFAULT 'open' NOT NULL,
	document xml,
	balance AS (total-paid),
	PRIMARY KEY (id),
	CONSTRAINT invoice_status CHECK ("status" IN ('open', 'paid', 'reminded', 'cancelled'))
);

CREATE TABLE billing.invoice_line
(
	invoice_id int NOT NULL,
	line_no smallint NOT NULL,
	appointment_id bigint,
	treatment_code varchar(10) NOT NULL,
	factor real DEFAULT 1.0,
	amount decimal(9,2) NOT NULL,
	PRIMARY KEY (invoice_id, line_no)
);

CREATE TABLE billing."Mahnung"
(
	invoice_id int NOT NULL,
	"Stufe" tinyint NOT NULL,
	sent datetime DEFAULT GETDATE(),
	fee smallmoney DEFAULT 5,
	PRIMARY KEY (invoice_id, "Stufe")
);


CREATE CLUSTERED INDEX patient_name ON patient (last_name, first_name);
CREATE UNIQUE INDEX patient_insurance ON patient (insurance_no) WHERE insurance_no IS NOT NULL;
CREATE INDEX appointment_day ON appointment (doctor_id, starts DESC) INCLUDE (minutes, patient_id) WHERE cancelled = 0 WITH (fillfactor = 80);
CREATE INDEX invoice_open ON billing.invoice (due) INCLUDE (total) WHERE "status" = 'open';

ALTER TABLE appointment
	ADD CONSTRAINT appointment_patient FOREIGN KEY (patient_id)
	REFERENCES patient (id)
	ON DELETE CASCADE
;

ALTER TABLE appointment
	ADD FOREIGN KEY (doctor_id)
	REFERENCES doctor (id)
;

ALTER TABLE billing.invoice
	ADD CONSTRAINT invoice_patient FOREIGN KEY (patient_id)
	REFERENCES patient (id)
;

ALTER TABLE billing.invoice_line
	ADD CONSTRAINT invoice_line_invoice FOREIGN KEY (invoice_id)
	REFERENCES billing.invoice (id)
	ON DELETE CASCADE
;

ALTER TABLE billing.invoice_line
	ADD FOREIGN KEY (appointment_id)
	REFERENCES appointment (id)
	ON DELETE SET NULL
;

ALTER TABLE billing.invoice_line
	ADD FOREIGN KEY (treatment_code)
	REFERENCES treatment (code)
	ON UPDATE CASCADE
;

ALTER TABLE billing."Mahnung"
	ADD FOREIGN KEY (invoice_id)
	REFERENCES billing.invoice (id)
	ON DELETE CASCADE
;


GO
CREATE VIEW todays_appointments AS
SELECT a.id, a.starts, d.name AS doctor, p.last_name, p.first_name
FROM appointment a
JOIN doctor d ON d.id = a.doctor_id
JOIN patient p ON p.id = a.patient_id
WHERE a.cancelled = 0 AND CAST(a.starts AS date) = CAST(GETDATE() AS date);
GO
CREATE VIEW billing.open_amounts AS
SELECT i.patient_id, SUM(i.total - COALESCE(i.paid, 0)) AS open_amount
FROM billing.invoice i
WHERE i."status" <> 'paid'
GROUP BY i.patient_id;
GO


EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'Patients of the practice', @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'patient';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'health insurance number', @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'patient', @level2type = N'COLUMN', @level2name = N'insurance_no';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'Appointments, also cancelled ones', @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'appointment';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'the day view of a doctor', @level0type = N'SCHEMA', @level0name = N'dbo', @level1type = N'TABLE', @level1name = N'appointment', @level2type = N'INDEX', @level2name = N'appointment_day';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'Rechnungen – one per patient and quarter', @level0type = N'SCHEMA', @level0name = N'billing', @level1type = N'TABLE', @level1name = N'invoice';
EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'What the patients still owe', @level0type = N'SCHEMA', @level0name = N'billing', @level1type = N'VIEW', @level1name = N'open_amounts';
GO


-- Own SQL: what the model keeps as text

CREATE SEQUENCE dbo.InvoiceNo AS int START WITH 1000;
GO

CREATE FUNCTION billing.vat(@total money) RETURNS money AS
BEGIN
	DECLARE @vat money = @total * 0.19;
	RETURN @vat;
END;
GO

CREATE TRIGGER billing.invoice_paid ON billing.invoice AFTER UPDATE AS
UPDATE billing.invoice SET "status" = 'paid' WHERE paid >= total AND id IN (SELECT id FROM inserted);
GO

GRANT SELECT ON billing.open_amounts TO public;
DENY DELETE ON billing.invoice TO public;
GO
