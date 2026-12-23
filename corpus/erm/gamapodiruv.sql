

/* Create Zisuba */

-- Rud dotimamib of rud kimulizi
CREATE TABLE vudazap
(
	id bigserial NOT NULL,
	kimulizi_id bigint NOT NULL,
	leriga_id bigint,
	name varchar(256) NOT NULL,
	kekinenovit text,
	order_mipusi int NOT NULL,
	buzopafu_id varchar(128),
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id),
	CONSTRAINT leriga_id_order_mipusi UNIQUE (leriga_id, order_mipusi) DEFERRABLE
);


-- raluvefor zuduvapab kok rutedenekaro
CREATE TABLE zolilase
(
	id bigserial NOT NULL,
	gamapodiruv_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	fida varchar(16),
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


-- raluvefor zuduvapab of rutedenekaro
CREATE TABLE zolilase_gegem
(
	id bigserial NOT NULL,
	zolilase_id bigint NOT NULL,
	text_gegem text NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kimulizi
(
	id bigserial NOT NULL,
	gamapodiruv_bebusonas_id bigint NOT NULL,
	name varchar(256) NOT NULL,
	kekinenovit text,
	bamod_kik_zaforipilo varchar(128),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
	PRIMARY KEY (id)
);


-- botubebe dekosonu of rud kimulizi
CREATE TABLE kimulizi_botubebe
(
	id bigserial NOT NULL,
	kimulizi_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	midomog int NOT NULL,
	-- @Tigi(Kapagik, Gigalime / Benafesa, Tekiremi, Kaluvipu)
	botubebe_rekegi varchar(24) DEFAULT 'Kapagik' NOT NULL,
	kekinenovit text,
	-- @Fovam(zk.daroza.lezude.tuzirig.gamapodiruv.pas.BakOper)
	tir_pogi_botubebe jsonb NOT NULL,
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


CREATE TABLE kimulizi_pulimal
(
	id bigserial NOT NULL,
	kimulizi_id bigint NOT NULL,
	name varchar(256) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kimulizi_pulimal_zolilase_gegem
(
	id bigserial NOT NULL,
	kimulizi_pulimal_id bigint NOT NULL,
	zolilase_gegem_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE kimulizi_pulimal_gamapodiruv
(
	id bigserial NOT NULL,
	gamapodiruv_id bigint NOT NULL,
	kimulizi_pulimal_id bigint NOT NULL,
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


CREATE TABLE gamapodiruv
(
	id bigserial NOT NULL,
	vudazap_id bigint NOT NULL,
	name varchar(256) NOT NULL,
	kekinenovit text,
	order_mipusi int NOT NULL,
	kugoru_losubem_id bigint,
	lugimadopis varchar(128),
	lipatufa varchar(128),
	current_midomog int DEFAULT 1 NOT NULL,
	buzopafu_id varchar(128),
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id),
	CONSTRAINT vudazap_id_order_mipusi UNIQUE (vudazap_id, order_mipusi) DEFERRABLE
);


CREATE TABLE gamapodiruv_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE vudazap
	ADD FOREIGN KEY (leriga_id)
	REFERENCES vudazap (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gamapodiruv
	ADD FOREIGN KEY (vudazap_id)
	REFERENCES vudazap (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE zolilase_gegem
	ADD FOREIGN KEY (zolilase_id)
	REFERENCES zolilase (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kimulizi_pulimal_zolilase_gegem
	ADD FOREIGN KEY (zolilase_gegem_id)
	REFERENCES zolilase_gegem (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vudazap
	ADD FOREIGN KEY (kimulizi_id)
	REFERENCES kimulizi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE kimulizi_botubebe
	ADD FOREIGN KEY (kimulizi_id)
	REFERENCES kimulizi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kimulizi_pulimal
	ADD FOREIGN KEY (kimulizi_id)
	REFERENCES kimulizi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kimulizi_pulimal_zolilase_gegem
	ADD FOREIGN KEY (kimulizi_pulimal_id)
	REFERENCES kimulizi_pulimal (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kimulizi_pulimal_gamapodiruv
	ADD FOREIGN KEY (kimulizi_pulimal_id)
	REFERENCES kimulizi_pulimal (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kimulizi_pulimal_gamapodiruv
	ADD FOREIGN KEY (gamapodiruv_id)
	REFERENCES gamapodiruv (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE zolilase
	ADD FOREIGN KEY (gamapodiruv_bebusonas_id)
	REFERENCES gamapodiruv_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE kimulizi
	ADD FOREIGN KEY (gamapodiruv_bebusonas_id)
	REFERENCES gamapodiruv_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;



/* Create Ziririt */

CREATE INDEX sj_vudazap_2 ON vudazap (kimulizi_id);
CREATE UNIQUE INDEX sj_gamapodiruv_teniromi_1 ON zolilase (gamapodiruv_bebusonas_id, name);
CREATE INDEX sj_zolilase_gegem_1 ON zolilase_gegem (zolilase_id);
CREATE UNIQUE INDEX sj_kimulizi_1 ON kimulizi (gamapodiruv_bebusonas_id, name);
CREATE UNIQUE INDEX sj_kimulizi_botubebe_1 ON kimulizi_botubebe (kimulizi_id, name);
CREATE UNIQUE INDEX sj_kimulizi_botubebe_2 ON kimulizi_botubebe (kimulizi_id, midomog);
CREATE UNIQUE INDEX sj_kimulizi_pulimal_1 ON kimulizi_pulimal (kimulizi_id, name);
CREATE UNIQUE INDEX sj_kimulizi_pulimal_teniromi_gegem_1 ON kimulizi_pulimal_zolilase_gegem (kimulizi_pulimal_id, zolilase_gegem_id);
CREATE UNIQUE INDEX sj_kimulizi_pulimal_gamapodiruv_1 ON kimulizi_pulimal_gamapodiruv (gamapodiruv_id, kimulizi_pulimal_id);
CREATE UNIQUE INDEX sj_devumif_1 ON devumif (gokazul_id, medipe_name, medipe_id, kapagik_vn);
CREATE INDEX sj_gamapodiruv_2 ON gamapodiruv (kugoru_losubem_id);
CREATE INDEX sj_gamapodiruv_3 ON gamapodiruv (buzopafu_id);
CREATE UNIQUE INDEX sj_gamapodiruv_bebusonas_1 ON gamapodiruv_bebusonas (gokazul_id, name);



/* Nevevode */

COMMENT ON TABLE vudazap IS 'Rud dotimamib of rud kimulizi';
COMMENT ON TABLE zolilase IS 'raluvefor zuduvapab kok rutedenekaro';
COMMENT ON TABLE zolilase_gegem IS 'raluvefor zuduvapab of rutedenekaro';
COMMENT ON TABLE kimulizi_botubebe IS 'botubebe dekosonu of rud kimulizi';
COMMENT ON COLUMN kimulizi_botubebe.botubebe_rekegi IS '@Tigi(Kapagik, Gigalime / Benafesa, Tekiremi, Kaluvipu)';
COMMENT ON COLUMN kimulizi_botubebe.tir_pogi_botubebe IS '@Fovam(zk.daroza.lezude.tuzirig.gamapodiruv.pas.BakOper)';
COMMENT ON COLUMN devumif.lutotor_lonuza IS '@Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)';



