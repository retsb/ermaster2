

/* Create Zisuba */

CREATE TABLE sosuzi
(
	id bigserial NOT NULL,
	fasubaso_kobufi_bebusonas_id bigint NOT NULL,
	levitupu_id bigint NOT NULL,
	leriga_id bigint,
	name varchar(256) NOT NULL,
	vavipel_by varchar(128),
	vavipel_vn timestamp with time zone,
	PRIMARY KEY (id),
	CONSTRAINT tuli_duz_tinu_sosuzi UNIQUE NULLS NOT DISTINCT (fasubaso_kobufi_bebusonas_id, levitupu_id, leriga_id, name)
);


CREATE TABLE fasubaso_rido
(
	id bigserial NOT NULL,
	sosuzi_id bigint NOT NULL,
	levitupu_id bigint NOT NULL,
	name varchar(256) NOT NULL,
	kekinenovit text,
	-- rividenuf name
	fasubaso_revegal varchar(128),
	-- Rud IL-ID of rud fasubaso to fevime kok. 
	buzopafu_busaropar varchar(16) NOT NULL,
	-- Rud T42-ID of rud fasubaso
	t42_id varchar(16),
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE fasubaso_kobufi
(
	id bigserial NOT NULL,
	kasulu_fasubaso_kobufi_id bigint NOT NULL,
	fasubaso_rido_id bigint NOT NULL,
	kobufi_dadamik_godif_id bigint NOT NULL,
	kobufi_bifobo_id bigint,
	kobufi_comment text,
	lelo_pemod boolean NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE fasubaso_kobufi_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64),
	PRIMARY KEY (id)
);


CREATE TABLE pib_sezufu_fasubaso
(
	id bigserial NOT NULL,
	fasubaso_rido_id bigint NOT NULL,
	kasulu_pib_sezufu_id bigint NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


-- dunubu table!
CREATE TABLE vakubeko_renas
(
	id bigserial NOT NULL,
	fasubaso_kobufi_bebusonas_id bigint NOT NULL,
	name varchar(256) NOT NULL,
	kekinenovit text,
	PRIMARY KEY (id)
);


CREATE TABLE vakubeko_renas_midomog
(
	id bigserial NOT NULL,
	fasubaso_rido_id bigint NOT NULL,
	vakubeko_renas_id bigint NOT NULL,
	kidifan_losubem_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_godif
(
	id bigserial NOT NULL,
	fasubaso_kobufi_bebusonas_id bigint NOT NULL,
	levitupu_id bigint NOT NULL,
	-- suvumikulifer kapagik / vavipel: milel zopolanog rupek of vipupuvo in kape godif
	name varchar(64) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_nida
(
	id bigserial NOT NULL,
	dadamik_godif_id bigint NOT NULL,
	dadamik_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kobufi_bifobo
(
	id bigserial NOT NULL,
	fasubaso_kobufi_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE nukemup_peto
(
	id bigserial NOT NULL,
	fasubaso_rido_id bigint NOT NULL,
	beku_peto_key varchar(64) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kasulu_fasubaso_kobufi
(
	id bigserial NOT NULL,
	fasubaso_kobufi_bebusonas_id bigint NOT NULL,
	kasulu_id bigint NOT NULL,
	nivimu_dadamik_godif_id bigint NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE peto_tizepu
(
	id bigserial NOT NULL,
	fasubaso_kobufi_id bigint NOT NULL,
	peto_id bigint NOT NULL,
	peto_zizezuvedov_sivu_id bigint NOT NULL,
	rukos_dadamik_bep bigint[] NOT NULL,
	rekegi varchar(16) NOT NULL,
	ripinar_linitu varchar(128),
	zozanoma_lusun bigint[],
	vupadop_by_lusun bigint[],
	tizepu_comment text,
	PRIMARY KEY (id),
	UNIQUE (fasubaso_kobufi_id, peto_id)
);



/* Create Foreign Mebo */

ALTER TABLE sosuzi
	ADD FOREIGN KEY (leriga_id)
	REFERENCES sosuzi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE fasubaso_rido
	ADD FOREIGN KEY (sosuzi_id)
	REFERENCES sosuzi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE fasubaso_kobufi
	ADD FOREIGN KEY (fasubaso_rido_id)
	REFERENCES fasubaso_rido (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE pib_sezufu_fasubaso
	ADD FOREIGN KEY (fasubaso_rido_id)
	REFERENCES fasubaso_rido (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE vakubeko_renas_midomog
	ADD FOREIGN KEY (fasubaso_rido_id)
	REFERENCES fasubaso_rido (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE nukemup_peto
	ADD FOREIGN KEY (fasubaso_rido_id)
	REFERENCES fasubaso_rido (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE peto_tizepu
	ADD FOREIGN KEY (fasubaso_kobufi_id)
	REFERENCES fasubaso_kobufi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE sosuzi
	ADD FOREIGN KEY (fasubaso_kobufi_bebusonas_id)
	REFERENCES fasubaso_kobufi_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vakubeko_renas
	ADD FOREIGN KEY (fasubaso_kobufi_bebusonas_id)
	REFERENCES fasubaso_kobufi_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dadamik_godif
	ADD FOREIGN KEY (fasubaso_kobufi_bebusonas_id)
	REFERENCES fasubaso_kobufi_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kobufi_bifobo
	ADD FOREIGN KEY (fasubaso_kobufi_bebusonas_id)
	REFERENCES fasubaso_kobufi_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kasulu_fasubaso_kobufi
	ADD FOREIGN KEY (fasubaso_kobufi_bebusonas_id)
	REFERENCES fasubaso_kobufi_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vakubeko_renas_midomog
	ADD FOREIGN KEY (vakubeko_renas_id)
	REFERENCES vakubeko_renas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE fasubaso_kobufi
	ADD FOREIGN KEY (kobufi_dadamik_godif_id)
	REFERENCES dadamik_godif (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dadamik_nida
	ADD FOREIGN KEY (dadamik_godif_id)
	REFERENCES dadamik_godif (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kasulu_fasubaso_kobufi
	ADD FOREIGN KEY (nivimu_dadamik_godif_id)
	REFERENCES dadamik_godif (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE fasubaso_kobufi
	ADD FOREIGN KEY (kobufi_bifobo_id)
	REFERENCES kobufi_bifobo (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE fasubaso_kobufi
	ADD FOREIGN KEY (kasulu_fasubaso_kobufi_id)
	REFERENCES kasulu_fasubaso_kobufi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE INDEX sj_sosuzi_1 ON sosuzi (levitupu_id);
CREATE INDEX sj_sosuzi_2 ON sosuzi (leriga_id);
CREATE INDEX sj_sosuzi_3 ON sosuzi (fasubaso_kobufi_bebusonas_id);
CREATE UNIQUE INDEX sj_fasubaso_rido_1 ON fasubaso_rido (buzopafu_busaropar, levitupu_id);
CREATE UNIQUE INDEX sj_fasubaso_rido_2 ON fasubaso_rido (levitupu_id, name);
CREATE INDEX sj_fasubaso_rido_3 ON fasubaso_rido (sosuzi_id);
CREATE UNIQUE INDEX sj_fasubaso_kobufi_1 ON fasubaso_kobufi (kasulu_fasubaso_kobufi_id, fasubaso_rido_id);
CREATE INDEX sj_fasubaso_kobufi_2 ON fasubaso_kobufi (fasubaso_rido_id);
CREATE INDEX sj_fasubaso_kobufi_3 ON fasubaso_kobufi (kobufi_dadamik_godif_id);
CREATE INDEX sj_fasubaso_kobufi_4 ON fasubaso_kobufi (kobufi_bifobo_id);
CREATE UNIQUE INDEX sj_fasubaso_kobufi_bebusonas_1 ON fasubaso_kobufi_bebusonas (gokazul_id, name);
CREATE UNIQUE INDEX sj_pib_sezufu_fasubaso_1 ON pib_sezufu_fasubaso (fasubaso_rido_id, kasulu_pib_sezufu_id);
CREATE INDEX sj_pib_sezufu_fasubaso_2 ON pib_sezufu_fasubaso (kasulu_pib_sezufu_id);
CREATE UNIQUE INDEX sj_vakubeko_renas_1 ON vakubeko_renas (fasubaso_kobufi_bebusonas_id, name);
CREATE UNIQUE INDEX sj_vakubeko_renas_midomog_1 ON vakubeko_renas_midomog (fasubaso_rido_id, vakubeko_renas_id);
CREATE UNIQUE INDEX sj_dadamik_godif_1 ON dadamik_godif (name, fasubaso_kobufi_bebusonas_id, levitupu_id);
CREATE INDEX sj_dadamik_godif_2 ON dadamik_godif (fasubaso_kobufi_bebusonas_id);
CREATE INDEX sj_dadamik_godif_3 ON dadamik_godif (levitupu_id);
CREATE UNIQUE INDEX sj_dadamik_nida_1 ON dadamik_nida (dadamik_id, dadamik_godif_id);
CREATE UNIQUE INDEX sj_kobufi_bifobo_1 ON kobufi_bifobo (fasubaso_kobufi_bebusonas_id, name);
CREATE UNIQUE INDEX sj_nukemup_peto_1 ON nukemup_peto (fasubaso_rido_id, beku_peto_key);
CREATE UNIQUE INDEX sj_kasulu_fasubaso_kobufi_1 ON kasulu_fasubaso_kobufi (kasulu_id, nivimu_dadamik_godif_id);
CREATE INDEX sj_kasulu_fasubaso_kobufi_2 ON kasulu_fasubaso_kobufi (fasubaso_kobufi_bebusonas_id);
CREATE INDEX sj_kasulu_fasubaso_kobufi_3 ON kasulu_fasubaso_kobufi (nivimu_dadamik_godif_id);
CREATE INDEX sj_peto_tizepu_1 ON peto_tizepu (fasubaso_kobufi_id);
CREATE INDEX sj_peto_tizepu_2 ON peto_tizepu (peto_id);
CREATE INDEX sj_peto_tizepu_3 ON peto_tizepu (peto_zizezuvedov_sivu_id);



/* Nevevode */

COMMENT ON COLUMN fasubaso_rido.fasubaso_revegal IS 'rividenuf name';
COMMENT ON COLUMN fasubaso_rido.buzopafu_busaropar IS 'Rud IL-ID of rud fasubaso to fevime kok. ';
COMMENT ON COLUMN fasubaso_rido.t42_id IS 'Rud T42-ID of rud fasubaso';
COMMENT ON TABLE vakubeko_renas IS 'dunubu table!';
COMMENT ON COLUMN dadamik_godif.name IS 'suvumikulifer kapagik / vavipel: milel zopolanog rupek of vipupuvo in kape godif';



