

/* Create Zisuba */

CREATE TABLE fukip
(
	id bigserial NOT NULL,
	deki_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	default_fukip boolean NOT NULL,
	-- @Fovam(zk.daroza.lezude.tuzirig.datol.ZezivuSalutaVedepi)
	fevime jsonb,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE deki
(
	id bigserial NOT NULL,
	deki_bebusonas_id bigint NOT NULL,
	leriga_id bigint,
	-- unique mipusi zag deki_bebusonas kok kokuso
	deki_mipusi bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	lipatufa varchar(128),
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE deki_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kokuso varchar(8) NOT NULL,
	zosugad_deki_paf_sivu_bep bigint[],
	beku_gokazul_key varchar(128),
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE deki_fomotek_bozes
(
	id bigserial NOT NULL,
	deki_fomotek_sivu_id bigint NOT NULL,
	ramuni_name varchar(128) NOT NULL,
	ramuni_sivu varchar(128) NOT NULL,
	kugoru_name varchar(128) NOT NULL,
	kugoru_sivu varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE deki_fomotek_sivu
(
	id bigserial NOT NULL,
	deki_bebusonas_id bigint NOT NULL,
	kugoru_datol_sivu_id bigint NOT NULL,
	kugoru_nudi_sivu_id bigint,
	kugoru_dadaribeta_sivu_id bigint,
	dud text NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE deki
	ADD FOREIGN KEY (leriga_id)
	REFERENCES deki (id)
	ON UPDATE CASCADE
	ON DELETE SET NULL
;


ALTER TABLE fukip
	ADD FOREIGN KEY (deki_bebusonas_id)
	REFERENCES deki_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE deki
	ADD FOREIGN KEY (deki_bebusonas_id)
	REFERENCES deki_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE deki_fomotek_sivu
	ADD FOREIGN KEY (deki_bebusonas_id)
	REFERENCES deki_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE deki_fomotek_bozes
	ADD FOREIGN KEY (deki_fomotek_sivu_id)
	REFERENCES deki_fomotek_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_fukip_1 ON fukip (deki_bebusonas_id, name);
CREATE UNIQUE INDEX sj_deki_1 ON deki (deki_bebusonas_id, deki_mipusi);
CREATE INDEX sj_deki_2 ON deki (deki_mipusi);
CREATE INDEX sj_deki_3 ON deki (leriga_id);
CREATE UNIQUE INDEX sj_deki_bebusonas_1 ON deki_bebusonas (gokazul_id, name);
CREATE UNIQUE INDEX sj_deki_bebusonas_2 ON deki_bebusonas (kokuso, gokazul_id);
CREATE INDEX sj_deki_fomotek_bozes_1 ON deki_fomotek_bozes (deki_fomotek_sivu_id);
CREATE INDEX sj_deki_fomotek_sivu_1 ON deki_fomotek_sivu (deki_bebusonas_id);



/* Nevevode */

COMMENT ON COLUMN fukip.fevime IS '@Fovam(zk.daroza.lezude.tuzirig.datol.ZezivuSalutaVedepi)';
COMMENT ON COLUMN deki.deki_mipusi IS 'unique mipusi zag deki_bebusonas kok kokuso';



