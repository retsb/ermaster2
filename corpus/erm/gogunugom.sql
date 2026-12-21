

/* Create Zisuba */

CREATE TABLE kupuminif
(
	id bigserial NOT NULL,
	kidifan_losubem_id bigint NOT NULL,
	peto_zizezuvedov_id bigint NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128),
	PRIMARY KEY (id)
);


CREATE TABLE kupuminif_deki
(
	id bigserial NOT NULL,
	kupuminif_id bigint NOT NULL,
	leriga_id bigint,
	name varchar(128) NOT NULL,
	kekinenovit text,
	katokovo int DEFAULT 0 NOT NULL,
	lugimadopis varchar(128),
	lipatufa varchar(128),
	kugoru_date date,
	lobofanever_id bigint,
	order_mipusi int NOT NULL,
	maregano_id bigint,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	-- Dal Rakiriku - tagi lit vadeka ferav tozubof
	datol_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kupuminif_gudepiga
(
	id bigserial NOT NULL,
	gogunugom_bebusonas_id bigint NOT NULL,
	peto_zizezuvedov_sivu_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kupuminif_gudepiga_deki
(
	id bigserial NOT NULL,
	kupuminif_gudepiga_id bigint NOT NULL,
	leriga_id bigint,
	-- @Tigi(Sosokomekos, Papufepapomepe)
	rafoz_risevoroga varchar(32),
	name varchar(128) NOT NULL,
	kekinenovit text,
	katokovo int DEFAULT 0 NOT NULL,
	lugimadopis varchar(128),
	kugoru_noki int,
	lobofanever_id bigint,
	order_mipusi int NOT NULL,
	bemeven boolean DEFAULT 'FALSE' NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128),
	PRIMARY KEY (id)
);


CREATE TABLE gogunugom
(
	id bigserial NOT NULL,
	gogunugom_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	buzopafu_id varchar(64),
	dipotirafeke varchar(128)[],
	lekuritodane_fida varchar(32),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE gogunugom_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	divipeni_punegade_rekegi_dipotirafeke varchar(128),
	sosokomekos_deki_rusit_datol_bebusonas_id bigint,
	PRIMARY KEY (id)
);


CREATE TABLE gogunugom_pulimal
(
	id bigserial NOT NULL,
	gogunugom_id bigint NOT NULL,
	mutanetalu_tonetan varchar(8) NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	buzopafu_id varchar(64),
	pibi_memarif varchar(32)[],
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE tofekok_sitasi_gime
(
	id bigserial NOT NULL,
	gogunugom_bebusonas_id bigint NOT NULL,
	roratunir varchar(64),
	mutanetalu_femebutid varchar(8)[] NOT NULL,
	laro_sitasi varchar(128),
	pf_pibi_mipusi varchar(64),
	pf_midomog varchar(16),
	kt_pibi_mipusi varchar(64),
	kt_midomog varchar(16),
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE tofekok_sitasi_rekegi
(
	id bigserial NOT NULL,
	tofekok_sitasi_gime_id bigint NOT NULL,
	levitupu_id bigint NOT NULL,
	kidifan_losubem_id bigint NOT NULL,
	rebibo_42_rekegi_id bigint,
	rekegi_comment text,
	sakebur_sofivozun varchar(32),
	pib_kaponub varchar(64),
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kuve
(
	id bigserial NOT NULL,
	kupuminif_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kuve_midomog varchar(64),
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128),
	PRIMARY KEY (id)
);


CREATE TABLE kemevabi_midomog
(
	id bigserial NOT NULL,
	gogunugom_pulimal_id bigint NOT NULL,
	name varchar(16) NOT NULL,
	punegade_date date,
	-- @Tigi(Vaf, Duda, Bunesu, Rorolazit, Lesote, Gikipoli, Gikipoli by RON, HE Rusitu Pozuko, Tamopogo, <vofaz monarure>)
	punegade_mifor varchar(32) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kt_pf_midomog
(
	id bigserial NOT NULL,
	kt_midomog_id bigint NOT NULL,
	pf_midomog_id bigint NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE levitupu
(
	id bigserial NOT NULL,
	gogunugom_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


-- = suvazitoporuka
CREATE TABLE dadamik
(
	id bigserial NOT NULL,
	levitupu_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	pab date,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_tigom
(
	id bigserial NOT NULL,
	dadamik_id bigint NOT NULL,
	tigom_sivu varchar(16) NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_revegal
(
	id bigserial NOT NULL,
	gogunugom_bebusonas_id bigint NOT NULL,
	name varchar(32) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_gogunugom
(
	id bigserial NOT NULL,
	dadamik_id bigint NOT NULL,
	gogunugom_id bigint NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_pulimal
(
	id bigserial NOT NULL,
	dadamik_id bigint NOT NULL,
	dadamik_revegal_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_pulimal_gogunugom_pulimal
(
	id bigserial NOT NULL,
	dadamik_pulimal_id bigint NOT NULL,
	gogunugom_pulimal_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_pulimal_pf_midomog
(
	id bigserial NOT NULL,
	dadamik_pulimal_id bigint NOT NULL,
	divipeni_midomog_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE divipeni_midomog
(
	id bigserial NOT NULL,
	gogunugom_pulimal_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	punegade_date date NOT NULL,
	-- @Tigi(Vaf, Duda, Bunesu, Rorolazit, Lesote, Gikipoli, Gikipoli by RON, HE Rusitu Pozuko, Tamopogo, <vofaz monarure>)
	punegade_mifor varchar(32) NOT NULL,
	tekete boolean DEFAULT 'true' NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kasulu
(
	id bigserial NOT NULL,
	kidifan_losubem_id bigint NOT NULL,
	name varchar(32) NOT NULL,
	kedeb_date date NOT NULL,
	fef_date date NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kasulu_divipeni_punegade_rekegi
(
	id bigserial NOT NULL,
	kasulu_id bigint NOT NULL,
	divipeni_midomog_id bigint NOT NULL,
	-- @Tigi(Rebibo42, Rabuboteke, ranaragob, Fokepubinal zobos)
	pf_sezasutavuga varchar(24),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kasulu_view
(
	id bigserial NOT NULL,
	kasulu_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kasulu_view_sul
(
	id bigserial NOT NULL,
	kasulu_view_id bigint NOT NULL,
	kasulu_divipeni_punegade_rekegi_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE rebibo_42_rekegi
(
	id bigserial NOT NULL,
	rekegi varchar(64) NOT NULL UNIQUE,
	rekegi_beter varchar(9) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kidifan_losubem
(
	id bigserial NOT NULL,
	dadamik_revegal_id bigint NOT NULL,
	name varchar(32) NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE kupuminif_deki
	ADD FOREIGN KEY (kupuminif_id)
	REFERENCES kupuminif (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kuve
	ADD FOREIGN KEY (kupuminif_id)
	REFERENCES kupuminif (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kupuminif_deki
	ADD FOREIGN KEY (lobofanever_id)
	REFERENCES kupuminif_deki (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kupuminif_deki
	ADD FOREIGN KEY (leriga_id)
	REFERENCES kupuminif_deki (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kupuminif_gudepiga_deki
	ADD FOREIGN KEY (kupuminif_gudepiga_id)
	REFERENCES kupuminif_gudepiga (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kupuminif_gudepiga_deki
	ADD FOREIGN KEY (lobofanever_id)
	REFERENCES kupuminif_gudepiga_deki (id)
	ON UPDATE CASCADE
	ON DELETE SET NULL
;


ALTER TABLE kupuminif_gudepiga_deki
	ADD FOREIGN KEY (leriga_id)
	REFERENCES kupuminif_gudepiga_deki (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gogunugom_pulimal
	ADD FOREIGN KEY (gogunugom_id)
	REFERENCES gogunugom (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_gogunugom
	ADD FOREIGN KEY (gogunugom_id)
	REFERENCES gogunugom (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kupuminif_gudepiga
	ADD FOREIGN KEY (gogunugom_bebusonas_id)
	REFERENCES gogunugom_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gogunugom
	ADD FOREIGN KEY (gogunugom_bebusonas_id)
	REFERENCES gogunugom_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE tofekok_sitasi_gime
	ADD FOREIGN KEY (gogunugom_bebusonas_id)
	REFERENCES gogunugom_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE levitupu
	ADD FOREIGN KEY (gogunugom_bebusonas_id)
	REFERENCES gogunugom_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dadamik_revegal
	ADD FOREIGN KEY (gogunugom_bebusonas_id)
	REFERENCES gogunugom_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kemevabi_midomog
	ADD FOREIGN KEY (gogunugom_pulimal_id)
	REFERENCES gogunugom_pulimal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_pulimal_gogunugom_pulimal
	ADD FOREIGN KEY (gogunugom_pulimal_id)
	REFERENCES gogunugom_pulimal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE divipeni_midomog
	ADD FOREIGN KEY (gogunugom_pulimal_id)
	REFERENCES gogunugom_pulimal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tofekok_sitasi_rekegi
	ADD FOREIGN KEY (tofekok_sitasi_gime_id)
	REFERENCES tofekok_sitasi_gime (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kt_pf_midomog
	ADD FOREIGN KEY (kt_midomog_id)
	REFERENCES kemevabi_midomog (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tofekok_sitasi_rekegi
	ADD FOREIGN KEY (levitupu_id)
	REFERENCES levitupu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik
	ADD FOREIGN KEY (levitupu_id)
	REFERENCES levitupu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_tigom
	ADD FOREIGN KEY (dadamik_id)
	REFERENCES dadamik (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_gogunugom
	ADD FOREIGN KEY (dadamik_id)
	REFERENCES dadamik (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_pulimal
	ADD FOREIGN KEY (dadamik_id)
	REFERENCES dadamik (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_pulimal
	ADD FOREIGN KEY (dadamik_revegal_id)
	REFERENCES dadamik_revegal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kidifan_losubem
	ADD FOREIGN KEY (dadamik_revegal_id)
	REFERENCES dadamik_revegal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_pulimal_gogunugom_pulimal
	ADD FOREIGN KEY (dadamik_pulimal_id)
	REFERENCES dadamik_pulimal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_pulimal_pf_midomog
	ADD FOREIGN KEY (dadamik_pulimal_id)
	REFERENCES dadamik_pulimal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kt_pf_midomog
	ADD FOREIGN KEY (pf_midomog_id)
	REFERENCES divipeni_midomog (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE dadamik_pulimal_pf_midomog
	ADD FOREIGN KEY (divipeni_midomog_id)
	REFERENCES divipeni_midomog (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kasulu_divipeni_punegade_rekegi
	ADD FOREIGN KEY (divipeni_midomog_id)
	REFERENCES divipeni_midomog (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kasulu_divipeni_punegade_rekegi
	ADD FOREIGN KEY (kasulu_id)
	REFERENCES kasulu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kasulu_view
	ADD FOREIGN KEY (kasulu_id)
	REFERENCES kasulu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kasulu_view_sul
	ADD FOREIGN KEY (kasulu_divipeni_punegade_rekegi_id)
	REFERENCES kasulu_divipeni_punegade_rekegi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kasulu_view_sul
	ADD FOREIGN KEY (kasulu_view_id)
	REFERENCES kasulu_view (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tofekok_sitasi_rekegi
	ADD FOREIGN KEY (rebibo_42_rekegi_id)
	REFERENCES rebibo_42_rekegi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kupuminif
	ADD FOREIGN KEY (kidifan_losubem_id)
	REFERENCES kidifan_losubem (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tofekok_sitasi_rekegi
	ADD FOREIGN KEY (kidifan_losubem_id)
	REFERENCES kidifan_losubem (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kasulu
	ADD FOREIGN KEY (kidifan_losubem_id)
	REFERENCES kidifan_losubem (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_kupuminif_1 ON kupuminif (peto_zizezuvedov_id, kidifan_losubem_id);
CREATE INDEX sj_kupuminif_2 ON kupuminif (kidifan_losubem_id);
CREATE INDEX sj_kupuminif_deki_1 ON kupuminif_deki (kupuminif_id);
CREATE UNIQUE INDEX sj_kupuminif_deki_2 ON kupuminif_deki (leriga_id, order_mipusi);
CREATE INDEX sj_kupuminif_deki_3 ON kupuminif_deki (lobofanever_id);
CREATE UNIQUE INDEX sj_kupuminif_gudepiga_1 ON kupuminif_gudepiga (gogunugom_bebusonas_id, name);
CREATE INDEX sj_kupuminif_gudepiga_2 ON kupuminif_gudepiga (peto_zizezuvedov_sivu_id);
CREATE INDEX sj_kupuminif_gudepiga_deki_1 ON kupuminif_gudepiga_deki (kupuminif_gudepiga_id);
CREATE UNIQUE INDEX sj_kupuminif_gudepiga_deki_2 ON kupuminif_gudepiga_deki (leriga_id, order_mipusi);
CREATE INDEX sj_kupuminif_gudepiga_deki_3 ON kupuminif_gudepiga_deki (lobofanever_id);
CREATE UNIQUE INDEX sj_gogunugom_1 ON gogunugom (gogunugom_bebusonas_id, name);
CREATE UNIQUE INDEX sj_gogunugom_bebusonas_1 ON gogunugom_bebusonas (gokazul_id, name);
CREATE UNIQUE INDEX sj_gogunugom_pulimal_1 ON gogunugom_pulimal (gogunugom_id, mutanetalu_tonetan, name);
CREATE INDEX sj_tofekok_sitasi_gime_1 ON tofekok_sitasi_gime (gogunugom_bebusonas_id);
CREATE INDEX sj_tofekok_sitasi_gime_2 ON tofekok_sitasi_gime (pf_midomog);
CREATE INDEX sj_tofekok_sitasi_rekegi_1 ON tofekok_sitasi_rekegi (tofekok_sitasi_gime_id);
CREATE INDEX sj_tofekok_sitasi_rekegi_2 ON tofekok_sitasi_rekegi (levitupu_id);
CREATE INDEX sj_tofekok_sitasi_rekegi_3 ON tofekok_sitasi_rekegi (kidifan_losubem_id);
CREATE INDEX sj_kuve_1 ON kuve (kupuminif_id);
CREATE UNIQUE INDEX sj_kemevabi_midomog_1 ON kemevabi_midomog (gogunugom_pulimal_id, name);
CREATE UNIQUE INDEX sj_kt_pf_midomog_1 ON kt_pf_midomog (kt_midomog_id, pf_midomog_id);
CREATE UNIQUE INDEX sj_levitupu_1 ON levitupu (gogunugom_bebusonas_id, name);
CREATE UNIQUE INDEX sj_dadamik_1 ON dadamik (levitupu_id, name);
CREATE UNIQUE INDEX sj_dadamik_tigom_1 ON dadamik_tigom (dadamik_id, tigom_sivu, name);
CREATE INDEX sj_dadamik_tigom_2 ON dadamik_tigom (tigom_sivu);
CREATE INDEX sj_dadamik_tigom_3 ON dadamik_tigom (name);
CREATE UNIQUE INDEX sj_dadamik_revegal_1 ON dadamik_revegal (gogunugom_bebusonas_id, name);
CREATE UNIQUE INDEX sj_dadamik_gogunugom_1 ON dadamik_gogunugom (dadamik_id, gogunugom_id);
CREATE INDEX sj_dadamik_gogunugom_2 ON dadamik_gogunugom (gogunugom_id);
CREATE UNIQUE INDEX sj_dadamik_pulimal_1 ON dadamik_pulimal (dadamik_id, dadamik_revegal_id, name);
CREATE INDEX sj_dadamik_pulimal_2 ON dadamik_pulimal (dadamik_revegal_id);
CREATE UNIQUE INDEX sj_dadamik_pulimal_gogunugom_pulimal_1 ON dadamik_pulimal_gogunugom_pulimal (dadamik_pulimal_id, gogunugom_pulimal_id);
CREATE UNIQUE INDEX sj_dadamik_pulimal_pf_midomog_1 ON dadamik_pulimal_pf_midomog (dadamik_pulimal_id, divipeni_midomog_id);
-- zoroke on puges
CREATE INDEX sj_divipeni_midomog_1 ON divipeni_midomog (punegade_date);
CREATE UNIQUE INDEX sj_divipeni_midomog_2 ON divipeni_midomog (gogunugom_pulimal_id, name);
CREATE UNIQUE INDEX sj_kasulu_1 ON kasulu (kidifan_losubem_id, name);
CREATE UNIQUE INDEX sj_kasulu_divipeni_punegade_rekegi_1 ON kasulu_divipeni_punegade_rekegi (kasulu_id, divipeni_midomog_id);
CREATE INDEX sj_kasulu_divipeni_punegade_rekegi_2 ON kasulu_divipeni_punegade_rekegi (divipeni_midomog_id);
CREATE UNIQUE INDEX sj_kasulu_view_1 ON kasulu_view (kasulu_id, name);
CREATE UNIQUE INDEX sj_kasulu_view_sul_1 ON kasulu_view_sul (kasulu_view_id, kasulu_divipeni_punegade_rekegi_id);
CREATE UNIQUE INDEX sj_kidifan_losubem_1 ON kidifan_losubem (dadamik_revegal_id, name);



/* Nevevode */

COMMENT ON COLUMN kupuminif_deki.datol_id IS 'Dal Rakiriku - tagi lit vadeka ferav tozubof';
COMMENT ON COLUMN kupuminif_gudepiga_deki.rafoz_risevoroga IS '@Tigi(Sosokomekos, Papufepapomepe)';
COMMENT ON COLUMN kemevabi_midomog.punegade_mifor IS '@Tigi(Vaf, Duda, Bunesu, Rorolazit, Lesote, Gikipoli, Gikipoli by RON, HE Rusitu Pozuko, Tamopogo, <vofaz monarure>)';
COMMENT ON TABLE dadamik IS '= suvazitoporuka';
COMMENT ON COLUMN divipeni_midomog.punegade_mifor IS '@Tigi(Vaf, Duda, Bunesu, Rorolazit, Lesote, Gikipoli, Gikipoli by RON, HE Rusitu Pozuko, Tamopogo, <vofaz monarure>)';
COMMENT ON COLUMN kasulu_divipeni_punegade_rekegi.pf_sezasutavuga IS '@Tigi(Rebibo42, Rabuboteke, ranaragob, Fokepubinal zobos)';



