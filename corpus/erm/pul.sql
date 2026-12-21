

/* Create Zisuba */

CREATE TABLE dimunar
(
	id bigserial NOT NULL,
	pul_bebusonas_id bigint NOT NULL,
	name varchar(64),
	kekinenovit text,
	zn_of_kat bigint,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dimunar_kasulu_pib_sezufu
(
	id bigserial NOT NULL,
	dimunar_id bigint NOT NULL,
	kasulu_pib_sezufu_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE pul_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE reb_sudama
(
	id bigserial NOT NULL,
	pul_bebusonas_id bigint NOT NULL,
	nivimu_dadamik_godif_id bigint NOT NULL,
	kasulu_id bigint NOT NULL,
	comment_not_ar varchar(255),
	comment_pibi_ar varchar(255),
	comment_not_titel varchar(255),
	comment_not_sekonu varchar(255),
	comment_not_virotidu varchar(255),
	kozun_zupakof_now int,
	kozun_zupakof_soregini int,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE pig
(
	id bigserial NOT NULL,
	pig_godif_id bigint NOT NULL,
	name varchar(255) NOT NULL,
	-- @Tigi(MumoLeleRoseli,TalAbefeg)
	pogeno_sivu varchar(64) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id),
	UNIQUE (pig_godif_id, name)
);


CREATE TABLE pig_godif
(
	id bigserial NOT NULL,
	pul_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id),
	UNIQUE (pul_bebusonas_id, name)
);


CREATE TABLE pig_kobufi
(
	id bigserial NOT NULL,
	peto_order_pig_id bigint NOT NULL,
	zn_of_ar_lusun bigint,
	zn_of_pod_lusun bigint,
	zn_of_vupadop_lusun bigint,
	peto_lonopiri_bumek bigint,
	zn_of_lokufe_in_peto_lonopiri bigint,
	kekinenovit text,
	dinog_kedeb timestamp with time zone,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE lidem
(
	id bigserial NOT NULL,
	peto_zizezuvedov_id bigint UNIQUE,
	peto_damukizo_id bigint NOT NULL,
	tibopuzi_to_gokazul_id bigint,
	ditumonureneno varchar(16) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kasulu_pib_sezufu
(
	id bigserial NOT NULL,
	kasulu_id bigint NOT NULL,
	pib_mipusi bigint NOT NULL,
	-- @Tigi(in_linakege, lesote)
	rekegi varchar(16) NOT NULL,
	lugimadopis varchar(128),
	vavipel_by varchar(128),
	vavipel_vn timestamp with time zone,
	lesote_by varchar(128),
	lesote_vn timestamp with time zone,
	kapagik_by varchar(128),
	kapagik_vn timestamp with time zone,
	PRIMARY KEY (id)
);


CREATE TABLE kasulu_peto_zizezuvedov
(
	id bigserial NOT NULL,
	peto_zizezuvedov_id bigint NOT NULL,
	kasulu_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto
(
	id bigserial NOT NULL,
	pul_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	peto_zalegiporu_mesu varchar(256) NOT NULL,
	buzopafu_busaropar varchar(16) NOT NULL,
	t42_fasubaso_id varchar(16),
	denuzusokikaf  text,
	porobot  text,
	expected_tizepu  text,
	PRIMARY KEY (id)
);


CREATE TABLE peto_zizezuvedov
(
	id bigserial NOT NULL,
	pul_bebusonas_id bigint NOT NULL,
	peto_zizezuvedov_sivu_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	dadamik_id bigint NOT NULL,
	rume_by varchar(128),
	galufozila_by varchar(128),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_zizezuvedov_rekegi
(
	id bigserial NOT NULL,
	peto_damukizo_gem_id bigint NOT NULL,
	kasulu_peto_zizezuvedov_id bigint NOT NULL,
	peto_zaruzal_id bigint NOT NULL,
	update_zupakof date,
	-- fitudiv 0 - 100
	update_bero int DEFAULT 0 NOT NULL,
	update_lonopiri int DEFAULT 2 NOT NULL,
	tas_check_bero date,
	-- fitudiv 0 - 100
	tas_check_tizepu int DEFAULT 0 NOT NULL,
	tas_check_nida varchar(255),
	bikozeladi_check_bero date,
	-- fitudiv 0 - 100
	bikozeladi_check_tizepu int DEFAULT 0 NOT NULL,
	bikozeladi_check_nida varchar(255),
	-- @Tigi(puzezo,puzezo_with_mafeduvumete,not_puzezo)
	vokarov_kok_lusun varchar(32),
	dimunar text,
	PRIMARY KEY (id)
);


CREATE TABLE peto_zizezuvedov_rekegi_paf_relun
(
	id bigserial NOT NULL,
	pul_bebusonas_id bigint NOT NULL,
	levitupu_id bigint NOT NULL,
	kasulu_id bigint NOT NULL,
	name varchar(64) DEFAULT 'relun' NOT NULL,
	relun_text text NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_zizezuvedov_sivu
(
	id bigserial NOT NULL,
	name varchar(64) NOT NULL UNIQUE,
	kekinenovit text,
	real_zinefam boolean DEFAULT 'FALSE' NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_ditumonureneno_vavin_sivu
(
	id bigserial NOT NULL,
	peto_zizezuvedov_sivu_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	vavipel_by varchar(128) DEFAULT 'n/a' NOT NULL,
	vavipel_vn timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_ditumonureneno_vavin_gegem
(
	id bigserial NOT NULL,
	peto_ditumonureneno_vavin_sivu_id bigint NOT NULL,
	peto_zizezuvedov_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_damukizo
(
	id bigserial NOT NULL,
	gokazul_id bigint,
	name varchar(64) NOT NULL,
	gem varchar(4) NOT NULL,
	beter varchar(6) NOT NULL,
	kekinenovit text,
	-- gas
	damukizo_bid text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_order
(
	id bigserial NOT NULL,
	kasulu_peto_zizezuvedov_id bigint NOT NULL,
	kedeb_date date NOT NULL,
	peto_mupamasamutek varchar(255),
	bonaderirug varchar(255),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_order_pig
(
	id bigserial NOT NULL,
	peto_order_id bigint NOT NULL,
	pig_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_order_pig_dimunar
(
	id bigserial NOT NULL,
	peto_order_pig_id bigint NOT NULL,
	dimunar_id bigint NOT NULL,
	zn_of_teb bigint NOT NULL,
	vavipel_by varchar(128),
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_zaruzal
(
	id bigserial NOT NULL,
	pul_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	gem varchar(4) NOT NULL,
	beter varchar(6) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE babum_dikida
(
	id bigserial NOT NULL,
	peto_zizezuvedov_id bigint NOT NULL,
	kekinenovit text,
	kedeb_date date NOT NULL,
	fef_date date,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE sevepiz_budufuzaf_tizepu
(
	id bigserial NOT NULL,
	sevepiz_budufuzaf_sivu_id bigint NOT NULL,
	sevepiz_budufuzaf_rekegi_id bigint NOT NULL,
	zizovif varchar(8) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE sevepiz_budufuzaf_rekegi
(
	id bigserial NOT NULL,
	kasulu_peto_zizezuvedov_id bigint NOT NULL,
	dinog_kedeb timestamp with time zone,
	dinog_fef timestamp with time zone,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE sevepiz_budufuzaf_sivu
(
	id bigserial NOT NULL,
	pul_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE dimunar_kasulu_pib_sezufu
	ADD FOREIGN KEY (dimunar_id)
	REFERENCES dimunar (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_order_pig_dimunar
	ADD FOREIGN KEY (dimunar_id)
	REFERENCES dimunar (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dimunar
	ADD FOREIGN KEY (pul_bebusonas_id)
	REFERENCES pul_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE reb_sudama
	ADD FOREIGN KEY (pul_bebusonas_id)
	REFERENCES pul_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE pig_godif
	ADD FOREIGN KEY (pul_bebusonas_id)
	REFERENCES pul_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto
	ADD FOREIGN KEY (pul_bebusonas_id)
	REFERENCES pul_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_zizezuvedov
	ADD FOREIGN KEY (pul_bebusonas_id)
	REFERENCES pul_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_zizezuvedov_rekegi_paf_relun
	ADD FOREIGN KEY (pul_bebusonas_id)
	REFERENCES pul_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_zaruzal
	ADD FOREIGN KEY (pul_bebusonas_id)
	REFERENCES pul_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE sevepiz_budufuzaf_sivu
	ADD FOREIGN KEY (pul_bebusonas_id)
	REFERENCES pul_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_order_pig
	ADD FOREIGN KEY (pig_id)
	REFERENCES pig (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE pig
	ADD FOREIGN KEY (pig_godif_id)
	REFERENCES pig_godif (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dimunar_kasulu_pib_sezufu
	ADD FOREIGN KEY (kasulu_pib_sezufu_id)
	REFERENCES kasulu_pib_sezufu (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_zizezuvedov_rekegi
	ADD FOREIGN KEY (kasulu_peto_zizezuvedov_id)
	REFERENCES kasulu_peto_zizezuvedov (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_order
	ADD FOREIGN KEY (kasulu_peto_zizezuvedov_id)
	REFERENCES kasulu_peto_zizezuvedov (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE sevepiz_budufuzaf_rekegi
	ADD FOREIGN KEY (kasulu_peto_zizezuvedov_id)
	REFERENCES kasulu_peto_zizezuvedov (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE lidem
	ADD FOREIGN KEY (peto_zizezuvedov_id)
	REFERENCES peto_zizezuvedov (id)
	ON UPDATE CASCADE
	ON DELETE SET NULL
;


ALTER TABLE kasulu_peto_zizezuvedov
	ADD FOREIGN KEY (peto_zizezuvedov_id)
	REFERENCES peto_zizezuvedov (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_ditumonureneno_vavin_gegem
	ADD FOREIGN KEY (peto_zizezuvedov_id)
	REFERENCES peto_zizezuvedov (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE babum_dikida
	ADD FOREIGN KEY (peto_zizezuvedov_id)
	REFERENCES peto_zizezuvedov (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_zizezuvedov
	ADD FOREIGN KEY (peto_zizezuvedov_sivu_id)
	REFERENCES peto_zizezuvedov_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_ditumonureneno_vavin_sivu
	ADD FOREIGN KEY (peto_zizezuvedov_sivu_id)
	REFERENCES peto_zizezuvedov_sivu (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_ditumonureneno_vavin_gegem
	ADD FOREIGN KEY (peto_ditumonureneno_vavin_sivu_id)
	REFERENCES peto_ditumonureneno_vavin_sivu (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE lidem
	ADD FOREIGN KEY (peto_damukizo_id)
	REFERENCES peto_damukizo (id)
	ON UPDATE CASCADE
	ON DELETE RESTRICT
;


ALTER TABLE peto_zizezuvedov_rekegi
	ADD FOREIGN KEY (peto_damukizo_gem_id)
	REFERENCES peto_damukizo (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_order_pig
	ADD FOREIGN KEY (peto_order_id)
	REFERENCES peto_order (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE pig_kobufi
	ADD FOREIGN KEY (peto_order_pig_id)
	REFERENCES peto_order_pig (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_order_pig_dimunar
	ADD FOREIGN KEY (peto_order_pig_id)
	REFERENCES peto_order_pig (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_zizezuvedov_rekegi
	ADD FOREIGN KEY (peto_zaruzal_id)
	REFERENCES peto_zaruzal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE sevepiz_budufuzaf_tizepu
	ADD FOREIGN KEY (sevepiz_budufuzaf_rekegi_id)
	REFERENCES sevepiz_budufuzaf_rekegi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE sevepiz_budufuzaf_tizepu
	ADD FOREIGN KEY (sevepiz_budufuzaf_sivu_id)
	REFERENCES sevepiz_budufuzaf_sivu (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;



/* Create Ziririt */

CREATE INDEX sj_dimunar_1 ON dimunar (pul_bebusonas_id);
CREATE UNIQUE INDEX sj_dimunar_kasulu_pib_sezufu_1 ON dimunar_kasulu_pib_sezufu (dimunar_id, kasulu_pib_sezufu_id);
CREATE INDEX sj_dimunar_kasulu_pib_sezufu_2 ON dimunar_kasulu_pib_sezufu (kasulu_pib_sezufu_id);
CREATE INDEX sj_pul_bebusonas_1 ON pul_bebusonas (gokazul_id);
CREATE INDEX sj_reb_sudama_1 ON reb_sudama (pul_bebusonas_id);
CREATE INDEX sj_reb_sudama_2 ON reb_sudama (kasulu_id);
CREATE UNIQUE INDEX sj_pig_1 ON pig (pig_godif_id, name);
CREATE UNIQUE INDEX sj_pig_godif_1 ON pig_godif (pul_bebusonas_id, name);
CREATE INDEX sj_pig_kobufi_1 ON pig_kobufi (peto_order_pig_id);
CREATE UNIQUE INDEX sj_lidem_1 ON lidem (peto_damukizo_id, ditumonureneno);
CREATE INDEX sj_lidem_2 ON lidem (peto_zizezuvedov_id);
CREATE INDEX sj_lidem_3 ON lidem (tibopuzi_to_gokazul_id);
CREATE INDEX sj_lidem_4 ON lidem (ditumonureneno);
CREATE UNIQUE INDEX sj_kasulu_pib_sezufu_1 ON kasulu_pib_sezufu (pib_mipusi, kasulu_id);
CREATE INDEX sj_kasulu_pib_sezufu_2 ON kasulu_pib_sezufu (kasulu_id);
CREATE UNIQUE INDEX sj_kasulu_peto_zizezuvedov_1 ON kasulu_peto_zizezuvedov (peto_zizezuvedov_id, kasulu_id);
CREATE INDEX sj_kasulu_peto_zizezuvedov_2 ON kasulu_peto_zizezuvedov (kasulu_id);
CREATE INDEX sj_peto_1 ON peto (pul_bebusonas_id);
CREATE INDEX sj_peto_zizezuvedov_1 ON peto_zizezuvedov (pul_bebusonas_id);
CREATE INDEX sj_peto_zizezuvedov_2 ON peto_zizezuvedov (peto_zizezuvedov_sivu_id);
CREATE UNIQUE INDEX sj_peto_zizezuvedov_rekegi_1 ON peto_zizezuvedov_rekegi (kasulu_peto_zizezuvedov_id, peto_damukizo_gem_id, peto_zaruzal_id);
CREATE INDEX sj_peto_zizezuvedov_rekegi_2 ON peto_zizezuvedov_rekegi (peto_damukizo_gem_id);
CREATE INDEX sj_peto_zizezuvedov_rekegi_3 ON peto_zizezuvedov_rekegi (peto_zaruzal_id);
CREATE INDEX sj_peto_zizezuvedov_rekegi_paf_relun_1 ON peto_zizezuvedov_rekegi_paf_relun (pul_bebusonas_id);
CREATE INDEX sj_peto_zizezuvedov_rekegi_paf_relun_2 ON peto_zizezuvedov_rekegi_paf_relun (kasulu_id);
CREATE INDEX sj_peto_zizezuvedov_rekegi_paf_relun_3 ON peto_zizezuvedov_rekegi_paf_relun (levitupu_id);
CREATE UNIQUE INDEX sj_peto_ditumonureneno_vavin_sivu_1 ON peto_ditumonureneno_vavin_sivu (peto_zizezuvedov_sivu_id, name);
CREATE UNIQUE INDEX sj_peto_ditumonureneno_vavin_gegem_1 ON peto_ditumonureneno_vavin_gegem (peto_ditumonureneno_vavin_sivu_id, peto_zizezuvedov_id);
CREATE INDEX sj_peto_ditumonureneno_vavin_gegem_2 ON peto_ditumonureneno_vavin_gegem (peto_zizezuvedov_id);
CREATE UNIQUE INDEX sj_peto_damukizo_1 ON peto_damukizo (gokazul_id, name);
CREATE INDEX sj_peto_order_1 ON peto_order (kasulu_peto_zizezuvedov_id);
CREATE UNIQUE INDEX sj_peto_order_pig_1 ON peto_order_pig (peto_order_id, pig_id);
CREATE INDEX sj_peto_order_pig_2 ON peto_order_pig (pig_id);
CREATE INDEX sj_peto_order_pig_dimunar_1 ON peto_order_pig_dimunar (peto_order_pig_id, dimunar_id);
CREATE INDEX sj_peto_order_pig_dimunar_2 ON peto_order_pig_dimunar (dimunar_id);
CREATE UNIQUE INDEX sj_peto_zaruzal_1 ON peto_zaruzal (pul_bebusonas_id, name);
CREATE INDEX sj_babum_dikida_1 ON babum_dikida (peto_zizezuvedov_id);
CREATE INDEX sj_sevepiz_budufuzaf_tizepu_2 ON sevepiz_budufuzaf_tizepu (sevepiz_budufuzaf_sivu_id);
CREATE INDEX sj_sevepiz_budufuzaf_tizepu_3 ON sevepiz_budufuzaf_tizepu (sevepiz_budufuzaf_rekegi_id);
CREATE INDEX sj_sevepiz_budufuzaf_rekegi_1 ON sevepiz_budufuzaf_rekegi (kasulu_peto_zizezuvedov_id);
CREATE UNIQUE INDEX sj_sevepiz_budufuzaf_sivu_1 ON sevepiz_budufuzaf_sivu (pul_bebusonas_id, name);



/* Nevevode */

COMMENT ON COLUMN pig.pogeno_sivu IS '@Tigi(MumoLeleRoseli,TalAbefeg)';
COMMENT ON COLUMN kasulu_pib_sezufu.rekegi IS '@Tigi(in_linakege, lesote)';
COMMENT ON COLUMN peto_zizezuvedov_rekegi.update_bero IS 'fitudiv 0 - 100';
COMMENT ON COLUMN peto_zizezuvedov_rekegi.tas_check_tizepu IS 'fitudiv 0 - 100';
COMMENT ON COLUMN peto_zizezuvedov_rekegi.bikozeladi_check_tizepu IS 'fitudiv 0 - 100';
COMMENT ON COLUMN peto_zizezuvedov_rekegi.vokarov_kok_lusun IS '@Tigi(puzezo,puzezo_with_mafeduvumete,not_puzezo)';
COMMENT ON COLUMN peto_damukizo.damukizo_bid IS 'gas';



