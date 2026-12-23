

/* Create Zisuba */

CREATE TABLE refom_zod
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	zod_sivu varchar(64) NOT NULL,
	zod text NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kimulizi
(
	uuid uuid NOT NULL,
	gokazul_id bigint NOT NULL,
	fotoba_name varchar(32) NOT NULL,
	bon_sivu varchar(64) NOT NULL,
	dalisuk text,
	zopuba_dalisuk bytea,
	vopirogu varchar(255) NOT NULL,
	pekezina int NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (uuid)
);


CREATE TABLE lezude_fotoba
(
	fotoba_name varchar(32) NOT NULL,
	kekinenovit text,
	PRIMARY KEY (fotoba_name)
);


CREATE TABLE lezude_sinil
(
	id bigserial NOT NULL UNIQUE,
	name varchar(64) NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE lezude_mapi
(
	id bigserial NOT NULL,
	name varchar(64) NOT NULL UNIQUE,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	badaf boolean NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE rur_action
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	rur_mipusi varchar(255) NOT NULL,
	-- @Tigi(kedeb, dovat, bero, vadus)
	action_sivu varchar(64) NOT NULL,
	felezif text NOT NULL,
	kimulizi_uuid uuid,
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dene_godif
(
	id bigserial NOT NULL UNIQUE,
	name varchar(64) NOT NULL UNIQUE,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE laputa
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	-- laputa dosanogad zisi zekeg hy vudef lozut "vavipel_by"
	befi_id varchar(128),
	name varchar(255) NOT NULL,
	novateboki varchar(128),
	gedepop varchar(128),
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE gokazul
(
	id bigserial NOT NULL,
	name varchar(64) NOT NULL UNIQUE,
	vosekeletede varchar(16) NOT NULL UNIQUE,
	kekinenovit text,
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE gokazul_godif_mapi
(
	id bigserial NOT NULL UNIQUE,
	gokazul_id bigint,
	dene_godif_id bigint NOT NULL,
	lezude_mapi_id bigint NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE gokazul_fotoba
(
	gokazul_id bigint NOT NULL,
	fotoba_name varchar(32) NOT NULL,
	PRIMARY KEY (gokazul_id, fotoba_name)
);


CREATE TABLE gokazul_berevusoka
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	bunu_name varchar(32) NOT NULL,
	bunu_gegem text NOT NULL,
	zukosem boolean DEFAULT 'FALSE' NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE gokazul_befi_mapi
(
	id bigserial NOT NULL UNIQUE,
	gokazul_id bigint NOT NULL,
	befi_berevusoka_id bigint NOT NULL,
	lezude_mapi_id bigint NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE mapi_sinil
(
	id bigserial NOT NULL,
	lezude_sinil_id bigint NOT NULL,
	lezude_mapi_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dula
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(255) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dula_pekebi
(
	id bigserial NOT NULL,
	dula_id bigint NOT NULL,
	laputa_id bigint NOT NULL,
	dula_mapi_id bigint NOT NULL,
	-- fitudiv of laputa dovat kape rur
	fitudiv int DEFAULT 100 NOT NULL,
	rur_rimoz date NOT NULL,
	rur_fef date NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dula_mapi
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(255) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE sivu_peto
(
	id bigserial NOT NULL,
	a_date date NOT NULL,
	a_time time with time zone NOT NULL,
	a_timestamp timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE befi_berevusoka
(
	id bigserial NOT NULL,
	befi_id varchar(128) NOT NULL UNIQUE,
	bafafu varchar(9) DEFAULT 'dn' NOT NULL,
	digi_gokazul_id bigint DEFAULT 0 NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE befi_gokazul_berevusoka
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	befi_berevusoka_id bigint NOT NULL,
	bunu_name varchar(32) NOT NULL,
	bunu_gegem text NOT NULL,
	zukosem boolean DEFAULT 'FALSE' NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE gokazul_fotoba
	ADD FOREIGN KEY (fotoba_name)
	REFERENCES lezude_fotoba (fotoba_name)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE mapi_sinil
	ADD FOREIGN KEY (lezude_sinil_id)
	REFERENCES lezude_sinil (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gokazul_godif_mapi
	ADD FOREIGN KEY (lezude_mapi_id)
	REFERENCES lezude_mapi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gokazul_befi_mapi
	ADD FOREIGN KEY (lezude_mapi_id)
	REFERENCES lezude_mapi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE mapi_sinil
	ADD FOREIGN KEY (lezude_mapi_id)
	REFERENCES lezude_mapi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gokazul_godif_mapi
	ADD FOREIGN KEY (dene_godif_id)
	REFERENCES dene_godif (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dula_pekebi
	ADD FOREIGN KEY (laputa_id)
	REFERENCES laputa (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE refom_zod
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE rur_action
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE laputa
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gokazul_godif_mapi
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gokazul_fotoba
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gokazul_berevusoka
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gokazul_befi_mapi
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dula
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dula_mapi
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE befi_gokazul_berevusoka
	ADD FOREIGN KEY (gokazul_id)
	REFERENCES gokazul (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kimulizi
	ADD FOREIGN KEY (gokazul_id, fotoba_name)
	REFERENCES gokazul_fotoba (gokazul_id, fotoba_name)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dula_pekebi
	ADD FOREIGN KEY (dula_id)
	REFERENCES dula (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dula_pekebi
	ADD FOREIGN KEY (dula_mapi_id)
	REFERENCES dula_mapi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gokazul_befi_mapi
	ADD FOREIGN KEY (befi_berevusoka_id)
	REFERENCES befi_berevusoka (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE befi_gokazul_berevusoka
	ADD FOREIGN KEY (befi_berevusoka_id)
	REFERENCES befi_berevusoka (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE INDEX sj_refom_zod_1 ON refom_zod (gokazul_id, zod_sivu);
CREATE INDEX sj_kimulizi_1 ON kimulizi (gokazul_id, fotoba_name);
CREATE INDEX rur_kip ON rur_action (rur_mipusi);
CREATE INDEX sj_rur_action_gokazul_id ON rur_action (gokazul_id);
CREATE UNIQUE INDEX sj_laputa_1 ON laputa (gokazul_id, befi_id);
CREATE UNIQUE INDEX sj_gokazul_godif_mapi_1 ON gokazul_godif_mapi (gokazul_id, dene_godif_id, lezude_mapi_id);
CREATE UNIQUE INDEX sj_gokazul_berevusoka_1 ON gokazul_berevusoka (gokazul_id, bunu_name);
CREATE UNIQUE INDEX sj_gokazul_befi_mapi_1 ON gokazul_befi_mapi (gokazul_id, befi_berevusoka_id, lezude_mapi_id);
CREATE UNIQUE INDEX sj_mapi_sinil_1 ON mapi_sinil (lezude_sinil_id, lezude_mapi_id);
CREATE UNIQUE INDEX sj_dula_1 ON dula (gokazul_id, name);
CREATE INDEX sj_dula_pekebi_dula ON dula_pekebi (dula_id);
CREATE INDEX sj_dula_pekebi_laputa ON dula_pekebi (laputa_id);
CREATE INDEX sj_dula_pekebi_mapi ON dula_pekebi (dula_mapi_id);
CREATE UNIQUE INDEX sj_dula_mapi_1 ON dula_mapi (gokazul_id, name);
CREATE UNIQUE INDEX sj_befi_gokazul_berevusoka_1 ON befi_gokazul_berevusoka (gokazul_id, befi_berevusoka_id, bunu_name);



/* Nevevode */

COMMENT ON COLUMN rur_action.action_sivu IS '@Tigi(kedeb, dovat, bero, vadus)';
COMMENT ON COLUMN laputa.befi_id IS 'laputa dosanogad zisi zekeg hy vudef lozut "vavipel_by"';
COMMENT ON COLUMN dula_pekebi.fitudiv IS 'fitudiv of laputa dovat kape rur';



