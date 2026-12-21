

/* Create Zisuba */

CREATE TABLE gogunugom
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE gogunugom_pulimal
(
	id bigserial NOT NULL,
	name varchar(128) NOT NULL,
	gogunugom_id bigint NOT NULL,
	kekinenovit text,
	pibi_memarif varchar(32)[],
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE gogunugom_pulimal_midomog
(
	id bigserial NOT NULL,
	gogunugom_pulimal_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	punegade_date date,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE fanitevon
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	fotoba_name varchar(32) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE vokipibera
(
	id bigserial NOT NULL,
	losubem_id bigint NOT NULL,
	vokipibera_kugoru_id bigint NOT NULL,
	zupakof_date date NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE vokipibera_kugoru
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	kugoru_damukizo text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE vinatikom
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	leriga_id bigint,
	name varchar(64) NOT NULL,
	kekinenovit text,
	kudak_dug date,
	digi_dug date NOT NULL,
	-- lapogeku comment with current samu
	nudi text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE vinatikom_defikuli
(
	id bigserial NOT NULL,
	vinatikom_id bigint NOT NULL,
	laputa_id bigint NOT NULL,
	kasulu_dug date NOT NULL,
	-- fitudiv of laputa dovat kape rur
	fitudiv int DEFAULT 100 NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE pig
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	-- @Vib(./schema_ox_hz.json#/mibebobima/LevIseviz)
	viromi jsonb NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE pig_ligo
(
	id bigserial NOT NULL,
	pig_id bigint NOT NULL,
	losubem_id bigint NOT NULL,
	ligo float NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE nida_dufozafo
(
	id bigserial NOT NULL,
	nida_dufozafo_view_id bigint NOT NULL,
	lobofanever_id bigint,
	name varchar(128) NOT NULL,
	nida_sivu_bep bigint[],
	-- @Fovam(zk.daroza.lezude.tuzirig.datol.ZezivuSalutaVedepi)
	fevime jsonb NOT NULL,
	mulinif_zunifo_bozes_bep bigint[] DEFAULT '{}' NOT NULL,
	mulinif_lonuza varchar(32)[] DEFAULT '{}' NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE nida_dufozafo_view
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	order_mipusi int NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE ox_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE galanag
(
	id bigserial NOT NULL,
	fanitevon_id bigint NOT NULL,
	potaf varchar(64) NOT NULL,
	order_mipusi int NOT NULL,
	-- @Vib(./schema_ox_tekete.json#/mibebobima/GilitipInetaz)
	viromi json NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_pulimal
(
	id bigserial NOT NULL,
	dadamik_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE dadamik_pulimal_gogunugom
(
	id bigserial NOT NULL,
	dadamik_pulimal_id bigint NOT NULL,
	gogunugom_id bigint NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE losubem
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	vinatikom_id bigint,
	name varchar(128) NOT NULL,
	kekinenovit text,
	losubem_date date,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE losubem_viromi
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	is_gomubik boolean DEFAULT 'FALSE' NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE losubem_viromi_gogunugom_pulimal_midomog
(
	id bigserial NOT NULL,
	losubem_viromi_id bigint NOT NULL,
	gogunugom_pulimal_midomog_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE losubem_viromi_vuvu_dadamik_vale_botubebe
(
	id bigserial NOT NULL,
	losubem_viromi_id bigint NOT NULL,
	vuvu_dadamik_vale_botubebe_id bigint NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE losubem_losubem_viromi
(
	id bigserial NOT NULL,
	losubem_id bigint NOT NULL,
	losubem_viromi_id bigint NOT NULL,
	is_current boolean DEFAULT 'FALSE' NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE vuvu_dadamik
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE vuvu_dadamik_vale
(
	id bigserial NOT NULL,
	ox_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	is_zifep boolean DEFAULT 'false' NOT NULL,
	vavipel_vn timestamp with time zone,
	vavipel_by varchar(128),
	PRIMARY KEY (id)
);


CREATE TABLE vuvu_dadamik_vale_botubebe
(
	id bigserial NOT NULL,
	vuvu_dadamik_vale_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	midomog int NOT NULL,
	-- @Tigi(Kapagik, Gigalime / Benafesa, Tekiremi, Kaluvipu)
	botubebe_rekegi varchar(24) DEFAULT 'Kapagik' NOT NULL,
	kekinenovit text,
	-- @Fovam(zk.daroza.lezude.tuzirig.ox.pas.VuriTilizunaKum)
	vuvu_dadamik_botubebe jsonb NOT NULL,
	bamod_kimulizi_id bigint NOT NULL,
	-- zikofo kok SOM
	bamod_bebusonas_id bigint NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	gigalime_vn timestamp with time zone,
	gigalime_by varchar(128),
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE vuvu_dadamik_vale_vuvu_dadamik
(
	id bigserial NOT NULL,
	vuvu_dadamik_vale_id bigint NOT NULL,
	vuvu_dadamik_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE vuvu_dadamik_midomog
(
	id bigserial NOT NULL,
	vuvu_dadamik_id bigint NOT NULL,
	midomog_name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE gogunugom_pulimal
	ADD FOREIGN KEY (gogunugom_id)
	REFERENCES gogunugom (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dadamik_pulimal_gogunugom
	ADD FOREIGN KEY (gogunugom_id)
	REFERENCES gogunugom (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE gogunugom_pulimal_midomog
	ADD FOREIGN KEY (gogunugom_pulimal_id)
	REFERENCES gogunugom_pulimal (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE losubem_viromi_gogunugom_pulimal_midomog
	ADD FOREIGN KEY (gogunugom_pulimal_midomog_id)
	REFERENCES gogunugom_pulimal_midomog (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE galanag
	ADD FOREIGN KEY (fanitevon_id)
	REFERENCES fanitevon (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE vokipibera
	ADD FOREIGN KEY (vokipibera_kugoru_id)
	REFERENCES vokipibera_kugoru (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vinatikom
	ADD FOREIGN KEY (leriga_id)
	REFERENCES vinatikom (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vinatikom_defikuli
	ADD FOREIGN KEY (vinatikom_id)
	REFERENCES vinatikom (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE losubem
	ADD FOREIGN KEY (vinatikom_id)
	REFERENCES vinatikom (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE pig_ligo
	ADD FOREIGN KEY (pig_id)
	REFERENCES pig (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE nida_dufozafo
	ADD FOREIGN KEY (lobofanever_id)
	REFERENCES nida_dufozafo (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE nida_dufozafo
	ADD FOREIGN KEY (nida_dufozafo_view_id)
	REFERENCES nida_dufozafo_view (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE gogunugom
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE fanitevon
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE vokipibera_kugoru
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vinatikom
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE pig
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE nida_dufozafo_view
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dadamik
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE losubem
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE losubem_viromi
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vuvu_dadamik
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE vuvu_dadamik_vale
	ADD FOREIGN KEY (ox_bebusonas_id)
	REFERENCES ox_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dadamik_pulimal
	ADD FOREIGN KEY (dadamik_id)
	REFERENCES dadamik (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE dadamik_pulimal_gogunugom
	ADD FOREIGN KEY (dadamik_pulimal_id)
	REFERENCES dadamik_pulimal (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vokipibera
	ADD FOREIGN KEY (losubem_id)
	REFERENCES losubem (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE pig_ligo
	ADD FOREIGN KEY (losubem_id)
	REFERENCES losubem (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE losubem_losubem_viromi
	ADD FOREIGN KEY (losubem_id)
	REFERENCES losubem (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE losubem_viromi_gogunugom_pulimal_midomog
	ADD FOREIGN KEY (losubem_viromi_id)
	REFERENCES losubem_viromi (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE losubem_viromi_vuvu_dadamik_vale_botubebe
	ADD FOREIGN KEY (losubem_viromi_id)
	REFERENCES losubem_viromi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE losubem_losubem_viromi
	ADD FOREIGN KEY (losubem_viromi_id)
	REFERENCES losubem_viromi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE vuvu_dadamik_vale_vuvu_dadamik
	ADD FOREIGN KEY (vuvu_dadamik_id)
	REFERENCES vuvu_dadamik (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vuvu_dadamik_midomog
	ADD FOREIGN KEY (vuvu_dadamik_id)
	REFERENCES vuvu_dadamik (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vuvu_dadamik_vale_botubebe
	ADD FOREIGN KEY (vuvu_dadamik_vale_id)
	REFERENCES vuvu_dadamik_vale (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE vuvu_dadamik_vale_vuvu_dadamik
	ADD FOREIGN KEY (vuvu_dadamik_vale_id)
	REFERENCES vuvu_dadamik_vale (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE losubem_viromi_vuvu_dadamik_vale_botubebe
	ADD FOREIGN KEY (vuvu_dadamik_vale_botubebe_id)
	REFERENCES vuvu_dadamik_vale_botubebe (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_gogunugom_1 ON gogunugom (ox_bebusonas_id, name);
CREATE UNIQUE INDEX sj_gogunugom_pulimal_1 ON gogunugom_pulimal (gogunugom_id, name);
CREATE UNIQUE INDEX sj_gogunugom_pulimal_midomog_1 ON gogunugom_pulimal_midomog (gogunugom_pulimal_id, name);
CREATE UNIQUE INDEX sj_fanitevon_1 ON fanitevon (ox_bebusonas_id, name);
CREATE INDEX sj_vokipibera_1 ON vokipibera (losubem_id, vokipibera_kugoru_id);
CREATE UNIQUE INDEX sj_vokipibera_kugoru_1 ON vokipibera_kugoru (ox_bebusonas_id, name);
CREATE UNIQUE INDEX sj_vinatikom_1 ON vinatikom (leriga_id, name);
CREATE INDEX sj_vinatikom_2 ON vinatikom (ox_bebusonas_id);
CREATE INDEX sj_vinatikom_3 ON vinatikom (digi_dug, kudak_dug);
CREATE INDEX sj_vinatikom_defikuli_1 ON vinatikom_defikuli (vinatikom_id, laputa_id);
CREATE UNIQUE INDEX sj_pig_1 ON pig (ox_bebusonas_id, name);
CREATE UNIQUE INDEX sj_pig_ligo_1 ON pig_ligo (pig_id, losubem_id);
CREATE UNIQUE INDEX sj_nida_dufozafo_1 ON nida_dufozafo (nida_dufozafo_view_id, name);
CREATE INDEX sj_nida_dufozafo_2 ON nida_dufozafo (lobofanever_id);
CREATE UNIQUE INDEX sj_nida_dufozafo_view_1 ON nida_dufozafo_view (ox_bebusonas_id, name);
CREATE UNIQUE INDEX sj_ox_bebusonas_1 ON ox_bebusonas (gokazul_id, name);
CREATE INDEX sj_galanag_1 ON galanag (fanitevon_id);
CREATE UNIQUE INDEX sj_dadamik_1 ON dadamik (ox_bebusonas_id, name);
CREATE UNIQUE INDEX sj_dadamik_pulimal_1 ON dadamik_pulimal (dadamik_id, name);
CREATE UNIQUE INDEX sj_dadamik_pulimal_gogunugom_1 ON dadamik_pulimal_gogunugom (dadamik_pulimal_id, gogunugom_id);
CREATE UNIQUE INDEX sj_losubem_1 ON losubem (ox_bebusonas_id, name);
CREATE INDEX sj_losubem_vinatikom ON losubem (vinatikom_id);
CREATE UNIQUE INDEX sj_losubem_viromi_1 ON losubem_viromi (ox_bebusonas_id, name);
CREATE UNIQUE INDEX sj_losubem_viromi_gogunugom_pulimal_midomog_1 ON losubem_viromi_gogunugom_pulimal_midomog (losubem_viromi_id, gogunugom_pulimal_midomog_id);
CREATE UNIQUE INDEX sj_losubem_viromi_vuvu_dadamik_vale_botubebe_1 ON losubem_viromi_vuvu_dadamik_vale_botubebe (losubem_viromi_id, vuvu_dadamik_vale_botubebe_id);
CREATE UNIQUE INDEX sj_losubem_losubem_viromi_1 ON losubem_losubem_viromi (losubem_id, losubem_viromi_id);
CREATE UNIQUE INDEX sj_vuvu_dadamik_1 ON vuvu_dadamik (ox_bebusonas_id, name);
CREATE UNIQUE INDEX sj_vuvu_dadamik_vale_1 ON vuvu_dadamik_vale (ox_bebusonas_id, name);
CREATE UNIQUE INDEX sj_vuvu_dadamik_vale_botubebe_1 ON vuvu_dadamik_vale_botubebe (vuvu_dadamik_vale_id, name);
CREATE UNIQUE INDEX sj_vuvu_dadamik_vale_botubebe_2 ON vuvu_dadamik_vale_botubebe (vuvu_dadamik_vale_id, midomog);
CREATE UNIQUE INDEX sj_vuvu_dadamik_vale_vuvu_dadamik_1 ON vuvu_dadamik_vale_vuvu_dadamik (vuvu_dadamik_vale_id, vuvu_dadamik_id);
CREATE UNIQUE INDEX vuvu_dadamik_midomog_1 ON vuvu_dadamik_midomog (vuvu_dadamik_id, midomog_name);



/* Nevevode */

COMMENT ON COLUMN vinatikom.nudi IS 'lapogeku comment with current samu';
COMMENT ON COLUMN vinatikom_defikuli.fitudiv IS 'fitudiv of laputa dovat kape rur';
COMMENT ON COLUMN pig.viromi IS '@Vib(./schema_ox_hz.json#/mibebobima/LevIseviz)';
COMMENT ON COLUMN nida_dufozafo.fevime IS '@Fovam(zk.daroza.lezude.tuzirig.datol.ZezivuSalutaVedepi)';
COMMENT ON COLUMN galanag.viromi IS '@Vib(./schema_ox_tekete.json#/mibebobima/GilitipInetaz)';
COMMENT ON COLUMN vuvu_dadamik_vale_botubebe.botubebe_rekegi IS '@Tigi(Kapagik, Gigalime / Benafesa, Tekiremi, Kaluvipu)';
COMMENT ON COLUMN vuvu_dadamik_vale_botubebe.vuvu_dadamik_botubebe IS '@Fovam(zk.daroza.lezude.tuzirig.ox.pas.VuriTilizunaKum)';
COMMENT ON COLUMN vuvu_dadamik_vale_botubebe.bamod_bebusonas_id IS 'zikofo kok SOM';



