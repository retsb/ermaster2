

/* Create Zisuba */

CREATE TABLE gile_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE gal_pife_rased
(
	id bigserial NOT NULL,
	gal_didekozu_id bigint NOT NULL,
	pife_tonetan varchar(32) NOT NULL,
	pife_rased_name varchar(256) NOT NULL,
	kt_pibi_mipusi varchar(64),
	kt_midomog varchar(32),
	pf_pibi_mipusi varchar(64),
	pf_midomog varchar(32),
	-- in TAS maf kupukol ferekun
	in_tas boolean NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE gal_didekozu
(
	id bigserial NOT NULL,
	gile_bebusonas_id bigint NOT NULL,
	kasulu_id bigint NOT NULL,
	peto_zizezuvedov_id bigint NOT NULL,
	gal_vopirogu varchar(256) NOT NULL,
	gal_gokazul varchar(64),
	gal_fuges date NOT NULL,
	gal_zaz varchar(32),
	gal_zinefam_zaludag_tikuz  varchar(32),
	gal_ys varchar(32),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE tas_order
(
	id bigserial NOT NULL,
	gile_bebusonas_id bigint NOT NULL,
	kasulu_id bigint NOT NULL,
	levitupu_bep bigint[],
	kasulu_uuid uuid NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE tas_kobufi
(
	id bigserial NOT NULL,
	tas_order_id bigint NOT NULL,
	divipeni_midomog_id bigint NOT NULL,
	peto_zizezuvedov_id bigint NOT NULL,
	pf_midomog varchar(128) NOT NULL,
	pife_femebutid varchar(32)[] NOT NULL,
	tavudod_kobufi_comment text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE tas_kobufi_sanod_gegem
(
	id bigserial NOT NULL,
	tas_kobufi_id bigint NOT NULL,
	kobufi_sanod_id bigint NOT NULL,
	tas_kobufi_rekegi_id bigint NOT NULL,
	kobufi_comment text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE tas_kobufi_rekegi
(
	id bigserial NOT NULL,
	gile_bebusonas_id bigint NOT NULL,
	vumurero_gegem varchar(32) NOT NULL,
	beter varchar(9),
	badaf boolean DEFAULT 'false' NOT NULL,
	order_mipusi int NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kobufi_sanod
(
	id bigserial NOT NULL,
	gile_bebusonas_id bigint NOT NULL,
	sanod_name varchar(64) NOT NULL,
	order_mipusi int NOT NULL,
	tuli_kok_peto_zizezuvedov_sivu_bep bigint[],
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dig_kobufi_sanod_gegem
(
	id bigserial NOT NULL,
	divipeni_midomog_id bigint NOT NULL,
	kobufi_sanod_id bigint NOT NULL,
	pf_midomog_kobufi_rekegi_id bigint NOT NULL,
	kobufi_comment text,
	lelo_pemod boolean DEFAULT 'false' NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dig_kobufi_rekegi
(
	id bigserial NOT NULL,
	gile_bebusonas_id bigint NOT NULL,
	vumurero_gegem varchar(64) NOT NULL,
	beter varchar(9),
	badaf boolean DEFAULT 'false' NOT NULL,
	order_mipusi int NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE gal_didekozu
	ADD FOREIGN KEY (gile_bebusonas_id)
	REFERENCES gile_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tas_order
	ADD FOREIGN KEY (gile_bebusonas_id)
	REFERENCES gile_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE tas_kobufi_rekegi
	ADD FOREIGN KEY (gile_bebusonas_id)
	REFERENCES gile_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kobufi_sanod
	ADD FOREIGN KEY (gile_bebusonas_id)
	REFERENCES gile_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dig_kobufi_rekegi
	ADD FOREIGN KEY (gile_bebusonas_id)
	REFERENCES gile_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gal_pife_rased
	ADD FOREIGN KEY (gal_didekozu_id)
	REFERENCES gal_didekozu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tas_kobufi
	ADD FOREIGN KEY (tas_order_id)
	REFERENCES tas_order (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tas_kobufi_sanod_gegem
	ADD FOREIGN KEY (tas_kobufi_id)
	REFERENCES tas_kobufi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tas_kobufi_sanod_gegem
	ADD FOREIGN KEY (tas_kobufi_rekegi_id)
	REFERENCES tas_kobufi_rekegi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE tas_kobufi_sanod_gegem
	ADD FOREIGN KEY (kobufi_sanod_id)
	REFERENCES kobufi_sanod (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dig_kobufi_sanod_gegem
	ADD FOREIGN KEY (kobufi_sanod_id)
	REFERENCES kobufi_sanod (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dig_kobufi_sanod_gegem
	ADD FOREIGN KEY (pf_midomog_kobufi_rekegi_id)
	REFERENCES dig_kobufi_rekegi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_gile_bebusonas_1 ON gile_bebusonas (gokazul_id, name);
CREATE UNIQUE INDEX sj_gal_pife_rased_1 ON gal_pife_rased (pife_tonetan, gal_didekozu_id);
CREATE INDEX sj_gal_pife_rased_2 ON gal_pife_rased (gal_didekozu_id);
CREATE UNIQUE INDEX sj_gal_didekozu_1 ON gal_didekozu (kasulu_id, peto_zizezuvedov_id);
CREATE INDEX sj_gal_didekozu_2 ON gal_didekozu (gile_bebusonas_id);
CREATE INDEX sj_gal_didekozu_3 ON gal_didekozu (peto_zizezuvedov_id);
CREATE UNIQUE INDEX sj_tas_order_1 ON tas_order (kasulu_id, levitupu_bep);
CREATE INDEX sj_tas_order_2 ON tas_order (gile_bebusonas_id);
CREATE UNIQUE INDEX sj_tas_kobufi_1 ON tas_kobufi (divipeni_midomog_id, peto_zizezuvedov_id, tas_order_id);
CREATE INDEX sj_tas_kobufi_2 ON tas_kobufi (tas_order_id);
CREATE INDEX sj_tas_kobufi3 ON tas_kobufi (peto_zizezuvedov_id);
CREATE UNIQUE INDEX sj_tas_kobufi_sanod_gegem_1 ON tas_kobufi_sanod_gegem (tas_kobufi_id, kobufi_sanod_id);
CREATE INDEX sj_tas_kobufi_sanod_gegem_2 ON tas_kobufi_sanod_gegem (kobufi_sanod_id);
CREATE INDEX sj_tas_kobufi_sanod_gegem_3 ON tas_kobufi_sanod_gegem (tas_kobufi_rekegi_id);
CREATE UNIQUE INDEX sj_tas_kobufi_rekegi_1 ON tas_kobufi_rekegi (gile_bebusonas_id, vumurero_gegem);
CREATE UNIQUE INDEX sj_tas_kobufi_rekegi_2 ON tas_kobufi_rekegi (order_mipusi, gile_bebusonas_id);
CREATE UNIQUE INDEX sj_kobufi_sanod_1 ON kobufi_sanod (gile_bebusonas_id, sanod_name);
CREATE UNIQUE INDEX sj_kobufi_sanod_2 ON kobufi_sanod (gile_bebusonas_id, order_mipusi);
CREATE UNIQUE INDEX sj_dig_kobufi_sanod_gegem_1 ON dig_kobufi_sanod_gegem (divipeni_midomog_id, kobufi_sanod_id);
CREATE INDEX sj_dig_kobufi_sanod_gegem_2 ON dig_kobufi_sanod_gegem (kobufi_sanod_id);
CREATE INDEX sj_dig_kobufi_sanod_gegem_3 ON dig_kobufi_sanod_gegem (pf_midomog_kobufi_rekegi_id);
CREATE UNIQUE INDEX sj_dig_kobufi_rekegi_1 ON dig_kobufi_rekegi (gile_bebusonas_id, vumurero_gegem);
CREATE UNIQUE INDEX sj_dig_kobufi_rekegi_2 ON dig_kobufi_rekegi (order_mipusi, gile_bebusonas_id);



/* Nevevode */

COMMENT ON COLUMN gal_pife_rased.in_tas IS 'in TAS maf kupukol ferekun';



