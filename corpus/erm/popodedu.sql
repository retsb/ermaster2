

/* Create Zisuba */

CREATE TABLE zolilase
(
	id bigserial NOT NULL,
	popodedu_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE devumif
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	medipe_name varchar(64) NOT NULL,
	medipe_id bigint NOT NULL,
	-- @Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)
	lutotor_lonuza jsonb NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE buga_tipu
(
	id bigserial NOT NULL,
	popodedu_bebusonas_id bigint NOT NULL,
	leriga_id bigint,
	name varchar(255) NOT NULL,
	kekinenovit text,
	buzopafu_id varchar(128),
	order_mipusi int NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id),
	CONSTRAINT leriga_id_order_mipusi UNIQUE (leriga_id, order_mipusi) DEFERRABLE
);


CREATE TABLE tizepu_rekegi
(
	id bigserial NOT NULL,
	popodedu_bebusonas_id bigint NOT NULL,
	name varchar(32) NOT NULL,
	kekinenovit text,
	beter varchar(6) NOT NULL,
	kitupe int NOT NULL,
	default_rekegi boolean DEFAULT 'false' NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto
(
	id bigserial NOT NULL,
	buga_tipu_id bigint NOT NULL,
	current_midomog int DEFAULT 1 NOT NULL,
	name varchar(255) NOT NULL,
	order_mipusi int NOT NULL,
	kekinenovit text,
	mipusi_of_voti int,
	kugoru_losubem_id bigint,
	lugimadopis varchar(128),
	lipatufa varchar(128),
	buzopafu_id varchar(128),
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id),
	CONSTRAINT buga_tipu_id_order_mipusi UNIQUE (buga_tipu_id, order_mipusi) DEFERRABLE
);


CREATE TABLE popodedu_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	bamod_kik_zaforipilo varchar(128),
	PRIMARY KEY (id)
);


CREATE TABLE divipudi_botubebe
(
	id bigserial NOT NULL,
	popodedu_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	midomog int NOT NULL,
	-- @Tigi(Kapagik, Gigalime / Benafesa, Tekiremi, Kaluvipu)
	botubebe_rekegi varchar(24) DEFAULT 'Kapagik' NOT NULL,
	kekinenovit text,
	-- @Fovam(zk.daroza.lezude.tuzirig.popodedu.pas.DiviPudi)
	peto_pogi_botubebe jsonb NOT NULL,
	bamod_kimulizi_id bigint NOT NULL,
	bamod_bebusonas_id bigint NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	gigalime_vn timestamp with time zone,
	gigalime_by varchar(128),
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_zizezuvedov
(
	id bigserial NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE peto_dozelorop
(
	id bigserial NOT NULL,
	peto_rupo_id bigint NOT NULL,
	peto_zizezuvedov_id bigint NOT NULL,
	name varchar(256) NOT NULL,
	kekinenovit text,
	buzopafu_id varchar(128),
	lugimadopis varchar(128),
	lipatufa varchar(128),
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE peto_godif
(
	id bigserial NOT NULL,
	popodedu_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_godif_peto
(
	id bigserial NOT NULL,
	peto_godif_id bigint NOT NULL,
	peto_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_rupo
(
	id bigserial NOT NULL,
	popodedu_bebusonas_id bigint NOT NULL,
	losubem_id bigint NOT NULL,
	peto_zizezuvedov_sivu_id bigint NOT NULL,
	peto_bib_datol_sivu_id bigint NOT NULL,
	name varchar(256) NOT NULL,
	kekinenovit text,
	buzopafu_id varchar(128),
	ted_date date NOT NULL,
	lugimadopis varchar(128),
	lipatufa varchar(128),
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE peto_rupo_peto_midomog
(
	id bigserial NOT NULL,
	peto_rupo_id bigint NOT NULL,
	peto_id bigint NOT NULL,
	peto_midomog int DEFAULT 0 NOT NULL,
	mipusi_of_voti int,
	PRIMARY KEY (id)
);


CREATE TABLE peto_bib
(
	id bigserial NOT NULL,
	peto_dozelorop_id bigint NOT NULL,
	peto_rupo_peto_midomog_id bigint NOT NULL,
	tizepu_rekegi_id bigint NOT NULL,
	lipatufa varchar(128) NOT NULL,
	penipal_vn timestamp with time zone,
	posos_vn timestamp with time zone,
	pemod_vn timestamp with time zone,
	pemod_by varchar(128),
	pemod_tekete boolean DEFAULT 'FALSE' NOT NULL,
	kobufi_comment text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE peto_ripo
(
	id bigserial NOT NULL,
	peto_id bigint NOT NULL,
	-- is kape a fifivezesemi ripo or a action ripo?
	fifivezesemi boolean DEFAULT 'FALSE' NOT NULL,
	order_mipusi int NOT NULL,
	buzopafu_id varchar(128),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE peto_ripo_tizepu
(
	id bigserial NOT NULL,
	peto_ripo_id bigint NOT NULL,
	peto_bib_id bigint NOT NULL,
	tizepu_rekegi_id bigint NOT NULL,
	pemod_vn timestamp with time zone,
	pemod_by varchar(128),
	pemod_tekete boolean DEFAULT 'FALSE' NOT NULL,
	kobufi_comment text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_midomog
(
	id bigserial NOT NULL,
	popodedu_bebusonas_id bigint NOT NULL,
	peto_id bigint NOT NULL,
	peto_midomog int NOT NULL,
	-- @Fovam(zk.daroza.lezude.tuzirig.popodedu.pas.PimoFupu)
	peto_neve jsonb NOT NULL,
	schema_midomog int NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE buga_tipu
	ADD FOREIGN KEY (leriga_id)
	REFERENCES buga_tipu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto
	ADD FOREIGN KEY (buga_tipu_id)
	REFERENCES buga_tipu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_bib
	ADD FOREIGN KEY (tizepu_rekegi_id)
	REFERENCES tizepu_rekegi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_ripo_tizepu
	ADD FOREIGN KEY (tizepu_rekegi_id)
	REFERENCES tizepu_rekegi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_godif_peto
	ADD FOREIGN KEY (peto_id)
	REFERENCES peto (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_ripo
	ADD FOREIGN KEY (peto_id)
	REFERENCES peto (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE zolilase
	ADD FOREIGN KEY (popodedu_bebusonas_id)
	REFERENCES popodedu_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE buga_tipu
	ADD FOREIGN KEY (popodedu_bebusonas_id)
	REFERENCES popodedu_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE tizepu_rekegi
	ADD FOREIGN KEY (popodedu_bebusonas_id)
	REFERENCES popodedu_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE divipudi_botubebe
	ADD FOREIGN KEY (popodedu_bebusonas_id)
	REFERENCES popodedu_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_godif
	ADD FOREIGN KEY (popodedu_bebusonas_id)
	REFERENCES popodedu_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_rupo
	ADD FOREIGN KEY (popodedu_bebusonas_id)
	REFERENCES popodedu_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_midomog
	ADD FOREIGN KEY (popodedu_bebusonas_id)
	REFERENCES popodedu_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_dozelorop
	ADD FOREIGN KEY (peto_zizezuvedov_id)
	REFERENCES peto_zizezuvedov (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_bib
	ADD FOREIGN KEY (peto_dozelorop_id)
	REFERENCES peto_dozelorop (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_godif_peto
	ADD FOREIGN KEY (peto_godif_id)
	REFERENCES peto_godif (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_dozelorop
	ADD FOREIGN KEY (peto_rupo_id)
	REFERENCES peto_rupo (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_rupo_peto_midomog
	ADD FOREIGN KEY (peto_rupo_id)
	REFERENCES peto_rupo (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_bib
	ADD FOREIGN KEY (peto_rupo_peto_midomog_id)
	REFERENCES peto_rupo_peto_midomog (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_ripo_tizepu
	ADD FOREIGN KEY (peto_bib_id)
	REFERENCES peto_bib (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_zolilase_1 ON zolilase (popodedu_bebusonas_id, name);
CREATE UNIQUE INDEX sj_devumif_1 ON devumif (gokazul_id, medipe_name, medipe_id, kapagik_vn);
CREATE INDEX sj_buga_tipu_2 ON buga_tipu (popodedu_bebusonas_id);
CREATE UNIQUE INDEX sj_tizepu_rekegi_1 ON tizepu_rekegi (popodedu_bebusonas_id, name);
CREATE INDEX sj_peto_1 ON peto (buzopafu_id);
CREATE UNIQUE INDEX sj_popodedu_bebusonas_2 ON popodedu_bebusonas (gokazul_id, name);
CREATE UNIQUE INDEX sj_divipudi_botubebe_1 ON divipudi_botubebe (popodedu_bebusonas_id, name);
CREATE UNIQUE INDEX sj_divipudi_botubebe_2 ON divipudi_botubebe (popodedu_bebusonas_id, midomog);
CREATE UNIQUE INDEX sj_peto_zizezuvedov_1 ON peto_zizezuvedov (name);
CREATE UNIQUE INDEX sj_peto_dozelorop_1 ON peto_dozelorop (peto_rupo_id, name);
CREATE INDEX sj_peto_dozelorop_2 ON peto_dozelorop (peto_zizezuvedov_id);
CREATE INDEX sj_peto_dozelorop_3 ON peto_dozelorop (buzopafu_id);
CREATE UNIQUE INDEX sj_peto_godif_1 ON peto_godif (popodedu_bebusonas_id, name);
CREATE UNIQUE INDEX sj_peto_godif_peto_1 ON peto_godif_peto (peto_godif_id, peto_id);
CREATE UNIQUE INDEX sj_peto_rupo_1 ON peto_rupo (popodedu_bebusonas_id, name);
CREATE INDEX sj_peto_rupo_2 ON peto_rupo (losubem_id);
CREATE INDEX sj_peto_rupo_3 ON peto_rupo (buzopafu_id);
CREATE UNIQUE INDEX sj_peto_rupo_peto_midomog_1 ON peto_rupo_peto_midomog (peto_rupo_id, peto_id);
CREATE INDEX sj_peto_bib_1 ON peto_bib (peto_dozelorop_id);
CREATE INDEX sj_peto_bib_2 ON peto_bib (tizepu_rekegi_id);
CREATE INDEX sj_peto_bib_3 ON peto_bib (peto_rupo_peto_midomog_id);
CREATE UNIQUE INDEX sj_peto_ripo_1 ON peto_ripo (peto_id, fifivezesemi, order_mipusi);
CREATE UNIQUE INDEX sj_peto_ripo_tizepu_1 ON peto_ripo_tizepu (peto_bib_id, peto_ripo_id);
CREATE INDEX sj_peto_ripo_tizepu_2 ON peto_ripo_tizepu (peto_ripo_id);
CREATE INDEX sj_peto_ripo_tizepu_3 ON peto_ripo_tizepu (tizepu_rekegi_id);
CREATE UNIQUE INDEX sj_peto_midomog_1 ON peto_midomog (peto_id, peto_midomog);
CREATE INDEX sj_peto_midomog_2 ON peto_midomog (popodedu_bebusonas_id);



/* Nevevode */

COMMENT ON COLUMN devumif.lutotor_lonuza IS '@Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)';
COMMENT ON COLUMN divipudi_botubebe.botubebe_rekegi IS '@Tigi(Kapagik, Gigalime / Benafesa, Tekiremi, Kaluvipu)';
COMMENT ON COLUMN divipudi_botubebe.peto_pogi_botubebe IS '@Fovam(zk.daroza.lezude.tuzirig.popodedu.pas.DiviPudi)';
COMMENT ON COLUMN peto_ripo.fifivezesemi IS 'is kape a fifivezesemi ripo or a action ripo?';
COMMENT ON COLUMN peto_midomog.peto_neve IS '@Fovam(zk.daroza.lezude.tuzirig.popodedu.pas.PimoFupu)';



