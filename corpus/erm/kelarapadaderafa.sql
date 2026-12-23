

/* Create Zisuba */

CREATE TABLE kelarapadaderafa_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	-- vudazap "Vibenunosirativisoro" - lanidifi zarube dal Lusun
	kudak_peto_kebikasa_zaforipilo varchar(255) NOT NULL,
	kegi_peto_kebikasa_zaforipilo varchar(255),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kelarapadaderafa_datol
(
	id bigserial NOT NULL,
	peto_tizepu_id bigint NOT NULL,
	datol_mipusi varchar(32) NOT NULL,
	kekinenovit text,
	-- @Tigi(A1, A, B, C, D)
	katokovo varchar(2),
	datol_comment text,
	lesote_by varchar(128),
	lesote_vn timestamp with time zone,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE sitasi_lozut_peto
(
	id bigserial NOT NULL,
	rafoz_peto_rupo_id bigint NOT NULL,
	lob_mipusi varchar(64) NOT NULL,
	belovovele_renas varchar(16) NOT NULL,
	kt_midomog varchar(16) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE sitasi_rume
(
	id bigserial NOT NULL,
	sitasi_lozut_peto_id bigint NOT NULL,
	peto_tizepu_id bigint NOT NULL,
	pf_midomog varchar(16) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE rafoz_peto_rupo
(
	id bigserial NOT NULL,
	pepota_rafoz_id bigint NOT NULL,
	peto_budosag_id bigint NOT NULL,
	name varchar(32) NOT NULL,
	peto_kedeb date NOT NULL,
	peto_fef date NOT NULL,
	belovovele_renas varchar(16) NOT NULL,
	vusuletu text,
	nazesagi text,
	kt_midomog varchar(16) NOT NULL,
	pf_midomog varchar(16) NOT NULL,
	gigalime boolean,
	gigalime_by varchar(128),
	gigalime_vn timestamp with time zone,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE pepota_rafoz
(
	id bigserial NOT NULL,
	peto_gogunugom_id bigint NOT NULL,
	kekinenovit text,
	-- @Tigi(A,B,C,D)
	rafoz_luniba varchar(2) NOT NULL,
	rafoz_index int NOT NULL,
	peto_kedeb date NOT NULL,
	peto_fef date NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


-- Gatimatipinav väfop üora Nozigi-Nemudepi
CREATE TABLE peto_budosag
(
	id bigserial NOT NULL,
	peto_gogunugom_id bigint NOT NULL,
	-- Vipozeratidog / Peto-Fesetuzovebis
	bamod_kimulizi_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_kebikasa
(
	id bigserial NOT NULL,
	peto_budosag_id bigint NOT NULL,
	name varchar(255) NOT NULL,
	pogi_kasonu_zaforipilo varchar(255) NOT NULL,
	vudazap_mipusi varchar(32) NOT NULL,
	order_mipusi int NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_gogunugom
(
	id bigserial NOT NULL,
	kelarapadaderafa_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	-- SI-ID
	pibi_mipusi varchar(16) NOT NULL,
	kekinenovit text,
	manofofo_name varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_godif
(
	id bigserial NOT NULL,
	rafoz_peto_rupo_id bigint NOT NULL,
	peto_godif_gudepiga_id bigint NOT NULL,
	name varchar(32) NOT NULL,
	pf_midomog varchar(16),
	bazasave_no int NOT NULL,
	tekerisu_lusun_zuzamutubo boolean NOT NULL,
	order_mipusi int NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_godif_gudepiga
(
	id bigserial NOT NULL,
	peto_budosag_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	bazasave_no int NOT NULL,
	tekerisu_lusun_zuzamutubo boolean NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_godif_gudepiga_peto
(
	id bigserial NOT NULL,
	peto_godif_gudepiga_id bigint NOT NULL,
	peto_gamapodiruv_id bigint NOT NULL,
	-- @Tigi(gif, tekerisu, zaka)
	kulezeb_rafoz varchar(16) NOT NULL,
	order_mipusi int NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_godif_peto
(
	id bigserial NOT NULL,
	peto_godif_id bigint NOT NULL,
	peto_godif_gudepiga_peto_id bigint NOT NULL,
	order_mipusi int,
	is_rume boolean DEFAULT 'TRUE' NOT NULL,
	zupakof_from date,
	zupakof_pufor date,
	peto_kebikasa_name varchar(255) NOT NULL,
	peto_gamapodiruv_name varchar(255) NOT NULL,
	peto_gamapodiruv_vudazap_mipusi varchar(32) NOT NULL,
	-- @Tigi(gif, tekerisu, zaka)
	kulezeb_rafoz varchar(16) NOT NULL,
	bazasave_no int NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_gamapodiruv
(
	id bigserial NOT NULL,
	peto_kebikasa_id bigint NOT NULL,
	name varchar(255) NOT NULL,
	pogi_kasonu_zaforipilo varchar(255) NOT NULL,
	vudazap_mipusi varchar(32) NOT NULL,
	order_mipusi int NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_tizepu
(
	id bigserial NOT NULL,
	peto_godif_peto_id bigint NOT NULL UNIQUE,
	actual_rimoz date,
	actual_fef date,
	bazasave_no int NOT NULL,
	detekilabikapu int DEFAULT 0 NOT NULL,
	linakege_fitudiv int DEFAULT 0 NOT NULL,
	-- @Tigi(pod,ar,numuvim,tobogid,default)
	peto_rekegi varchar(16) DEFAULT 'default' NOT NULL,
	rekegi_comment text,
	belovovele_renas_sekonu varchar(16) NOT NULL,
	kt_midomog_sekonu varchar(16) NOT NULL,
	pf_midomog_sekonu varchar(16) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE peto_gogunugom
	ADD FOREIGN KEY (kelarapadaderafa_bebusonas_id)
	REFERENCES kelarapadaderafa_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE sitasi_rume
	ADD FOREIGN KEY (sitasi_lozut_peto_id)
	REFERENCES sitasi_lozut_peto (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE sitasi_lozut_peto
	ADD FOREIGN KEY (rafoz_peto_rupo_id)
	REFERENCES rafoz_peto_rupo (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_godif
	ADD FOREIGN KEY (rafoz_peto_rupo_id)
	REFERENCES rafoz_peto_rupo (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE rafoz_peto_rupo
	ADD FOREIGN KEY (pepota_rafoz_id)
	REFERENCES pepota_rafoz (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE rafoz_peto_rupo
	ADD FOREIGN KEY (peto_budosag_id)
	REFERENCES peto_budosag (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_kebikasa
	ADD FOREIGN KEY (peto_budosag_id)
	REFERENCES peto_budosag (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_godif_gudepiga
	ADD FOREIGN KEY (peto_budosag_id)
	REFERENCES peto_budosag (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_gamapodiruv
	ADD FOREIGN KEY (peto_kebikasa_id)
	REFERENCES peto_kebikasa (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE pepota_rafoz
	ADD FOREIGN KEY (peto_gogunugom_id)
	REFERENCES peto_gogunugom (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_budosag
	ADD FOREIGN KEY (peto_gogunugom_id)
	REFERENCES peto_gogunugom (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_godif_peto
	ADD FOREIGN KEY (peto_godif_id)
	REFERENCES peto_godif (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_godif
	ADD FOREIGN KEY (peto_godif_gudepiga_id)
	REFERENCES peto_godif_gudepiga (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_godif_gudepiga_peto
	ADD FOREIGN KEY (peto_godif_gudepiga_id)
	REFERENCES peto_godif_gudepiga (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_godif_peto
	ADD FOREIGN KEY (peto_godif_gudepiga_peto_id)
	REFERENCES peto_godif_gudepiga_peto (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_tizepu
	ADD FOREIGN KEY (peto_godif_peto_id)
	REFERENCES peto_godif_peto (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE peto_godif_gudepiga_peto
	ADD FOREIGN KEY (peto_gamapodiruv_id)
	REFERENCES peto_gamapodiruv (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kelarapadaderafa_datol
	ADD FOREIGN KEY (peto_tizepu_id)
	REFERENCES peto_tizepu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE sitasi_rume
	ADD FOREIGN KEY (peto_tizepu_id)
	REFERENCES peto_tizepu (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_kelarapadaderafa_bebusonas_1 ON kelarapadaderafa_bebusonas (gokazul_id, name);
CREATE INDEX sj_kelarapadaderafa_datol_1 ON kelarapadaderafa_datol (peto_tizepu_id);
CREATE INDEX sj_sitasi_lozut_peto_1 ON sitasi_lozut_peto (rafoz_peto_rupo_id);
CREATE UNIQUE INDEX sj_sitasi_rume_1 ON sitasi_rume (sitasi_lozut_peto_id, peto_tizepu_id);
CREATE INDEX sj_sitasi_rume_2 ON sitasi_rume (peto_tizepu_id);
CREATE INDEX sj_rafoz_peto_rupo_1 ON rafoz_peto_rupo (pepota_rafoz_id);
CREATE INDEX sj_rafoz_peto_rupo_2 ON rafoz_peto_rupo (peto_budosag_id);
CREATE UNIQUE INDEX sj_pepota_rafoz_1 ON pepota_rafoz (peto_gogunugom_id, rafoz_luniba, rafoz_index);
CREATE INDEX sj_peto_budosag_1 ON peto_budosag (peto_gogunugom_id);
CREATE UNIQUE INDEX sj_peto_kebikasa_1 ON peto_kebikasa (peto_budosag_id, name);
CREATE UNIQUE INDEX sj_peto_gogunugom_1 ON peto_gogunugom (kelarapadaderafa_bebusonas_id, name);
CREATE UNIQUE INDEX sj_peto_godif_1 ON peto_godif (rafoz_peto_rupo_id, name);
CREATE INDEX sj_peto_godif_2 ON peto_godif (peto_godif_gudepiga_id);
CREATE INDEX sj_peto_godif_gudepiga_1 ON peto_godif_gudepiga (peto_budosag_id, name);
CREATE UNIQUE INDEX sj_peto_godif_gudepiga_peto_1 ON peto_godif_gudepiga_peto (peto_godif_gudepiga_id, peto_gamapodiruv_id);
CREATE INDEX sj_peto_godif_gudepiga_peto_2 ON peto_godif_gudepiga_peto (peto_gamapodiruv_id);
CREATE UNIQUE INDEX sj_peto_godif_peto_1 ON peto_godif_peto (peto_godif_id, peto_godif_gudepiga_peto_id);
CREATE INDEX sj_peto_godif_peto_2 ON peto_godif_peto (peto_godif_gudepiga_peto_id);
CREATE INDEX sj_peto_gamapodiruv_1 ON peto_gamapodiruv (peto_kebikasa_id);
CREATE INDEX sj_peto_gamapodiruv_2 ON peto_gamapodiruv (pogi_kasonu_zaforipilo);
CREATE INDEX sj_peto_tizepu_1 ON peto_tizepu (peto_godif_peto_id);



/* Nevevode */

COMMENT ON COLUMN kelarapadaderafa_bebusonas.kudak_peto_kebikasa_zaforipilo IS 'vudazap "Vibenunosirativisoro" - lanidifi zarube dal Lusun';
COMMENT ON COLUMN kelarapadaderafa_datol.katokovo IS '@Tigi(A1, A, B, C, D)';
COMMENT ON COLUMN pepota_rafoz.rafoz_luniba IS '@Tigi(A,B,C,D)';
COMMENT ON TABLE peto_budosag IS 'Gatimatipinav väfop üora Nozigi-Nemudepi';
COMMENT ON COLUMN peto_budosag.bamod_kimulizi_id IS 'Vipozeratidog / Peto-Fesetuzovebis';
COMMENT ON COLUMN peto_gogunugom.pibi_mipusi IS 'SI-ID';
COMMENT ON COLUMN peto_godif_gudepiga_peto.kulezeb_rafoz IS '@Tigi(gif, tekerisu, zaka)';
COMMENT ON COLUMN peto_godif_peto.kulezeb_rafoz IS '@Tigi(gif, tekerisu, zaka)';
COMMENT ON COLUMN peto_tizepu.peto_rekegi IS '@Tigi(pod,ar,numuvim,tobogid,default)';



