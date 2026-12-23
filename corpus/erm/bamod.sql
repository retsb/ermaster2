

/* Create Zisuba */

CREATE TABLE lutotor_pogi_kasonu
(
	id bigserial NOT NULL,
	bamod_kimulizi_id bigint NOT NULL,
	zaforipilo varchar(255) NOT NULL,
	baposame varchar(255),
	kekinenovit text,
	pogi_kasonu_json text NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE tigi_gegem_fomotek
(
	id bigserial NOT NULL,
	pogi_dosanogad_fomotek_id bigint NOT NULL,
	vumurero_gegem varchar(128) NOT NULL,
	tigi_gegem_zaforipilo varchar(255) NOT NULL,
	tigi_gegem_baposame varchar(255) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE bamod_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE bamod_kimulizi
(
	id bigserial NOT NULL,
	bamod_bebusonas_id bigint NOT NULL,
	potaf varchar(255) NOT NULL,
	-- @Fovam(zk.daroza.lezude.tuzirig.bamod.zore.BamOD)
	json_kimulizi jsonb NOT NULL,
	-- UUID of rud nitifozi BamOD/LabISa dego in gokazul.kimulizi - palapoged nitifozi from rud zabo dego musik hc (no GB, taloz schema)
	pezozu_kimulizi_uuid uuid,
	bit_dego_name varchar(255),
	kekinenovit text,
	-- ramuni of kape kimulizi
	pezozu_ramuni varchar(128),
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE fesetuzovebis_fomotek
(
	id bigserial NOT NULL,
	bamod_bebusonas_id bigint NOT NULL,
	-- @Tigi(popodedu, gamapodiruv)
	fomotek_sivu varchar(32) NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	digi_rume_bamod_kimulizi_id bigint,
	-- vuter dotimamib of rud kimulizi to doreli.
	fesetuzovebis_zaforipilo varchar(255) NOT NULL,
	fesetuzovebis_baposame varchar(255),
	-- @Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)
	-- dizemik fomotek mifor bulobogeb kova rud befi gezum motizo ros rutevali lonuza tes nomimi; NULL kova rud fomotek is terokare
	zonugumifo_gime jsonb,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE pogi_dosanogad_fomotek
(
	id bigserial NOT NULL,
	sivu_fomotek_id bigint NOT NULL,
	bozes_name varchar(128) NOT NULL,
	pogi_dosanogad_zaforipilo varchar(255),
	pogi_dosanogad_baposame varchar(255),
	order_mipusi int NOT NULL,
	-- @Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)
	-- kok rolomob or fasupuvuso vukatiru
	fomotek_kabul jsonb,
	PRIMARY KEY (id)
);


CREATE TABLE pogi_kasonu_sivu_fomotek
(
	id bigserial NOT NULL,
	fesetuzovebis_fomotek_id bigint NOT NULL,
	pogi_kasonu_sivu_zaforipilo varchar(255) NOT NULL,
	pogi_kasonu_sivu_baposame varchar(255),
	-- dosanogad vuter zenozopubilip tolufus pepezapom gime rusit.
	sivu_dosanogad_zaforipilo varchar(255),
	sivu_dosanogad_koselev varchar(255),
	PRIMARY KEY (id)
);


CREATE TABLE pogi_pomigadu_sivu_fomotek
(
	id bigserial NOT NULL,
	fesetuzovebis_fomotek_id bigint NOT NULL,
	nida_sivu_name varchar(128) NOT NULL,
	pogi_pomigadu_sivu_zaforipilo varchar(255) NOT NULL,
	pogi_pomigadu_sivu_baposame varchar(255) NOT NULL,
	-- id bozes name of kugoru medipe, e.g. buzopafu_id or zaforipilo
	kugoru_medipe_bozes_name varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE sivu_fomotek
(
	id bigserial NOT NULL,
	pogi_kasonu_sivu_fomotek_id bigint NOT NULL,
	datol_sivu_name varchar(64) NOT NULL,
	sivu_tigi_gegem_zaforipilo varchar(255),
	sivu_tigi_gegem_baposame varchar(255),
	dadaribeta_sivu_name varchar(32),
	-- raf zabo dosanogad vukatiru as fobisiz zegazot kok kape datol sivu
	raf_dosanogad_vukatiru_of_datol_sivu_name varchar(64),
	PRIMARY KEY (id)
);


CREATE TABLE degal_dadaribeta
(
	id bigserial NOT NULL,
	bamod_kimulizi_id bigint NOT NULL,
	vopirogu varchar(255) NOT NULL,
	pekezina int NOT NULL,
	zopuba_dalisuk bytea NOT NULL,
	-- RiteFene liserokegoz
	vib_liserokegoz varchar(255)[] NOT NULL,
	-- uuid of rud dego - e.g. from dadaribeta nafeni
	uuid uuid,
	vavipel_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE bamod_kimulizi
	ADD FOREIGN KEY (bamod_bebusonas_id)
	REFERENCES bamod_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE fesetuzovebis_fomotek
	ADD FOREIGN KEY (bamod_bebusonas_id)
	REFERENCES bamod_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE lutotor_pogi_kasonu
	ADD FOREIGN KEY (bamod_kimulizi_id)
	REFERENCES bamod_kimulizi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE degal_dadaribeta
	ADD FOREIGN KEY (bamod_kimulizi_id)
	REFERENCES bamod_kimulizi (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE pogi_kasonu_sivu_fomotek
	ADD FOREIGN KEY (fesetuzovebis_fomotek_id)
	REFERENCES fesetuzovebis_fomotek (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE pogi_pomigadu_sivu_fomotek
	ADD FOREIGN KEY (fesetuzovebis_fomotek_id)
	REFERENCES fesetuzovebis_fomotek (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE tigi_gegem_fomotek
	ADD FOREIGN KEY (pogi_dosanogad_fomotek_id)
	REFERENCES pogi_dosanogad_fomotek (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE sivu_fomotek
	ADD FOREIGN KEY (pogi_kasonu_sivu_fomotek_id)
	REFERENCES pogi_kasonu_sivu_fomotek (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE pogi_dosanogad_fomotek
	ADD FOREIGN KEY (sivu_fomotek_id)
	REFERENCES sivu_fomotek (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_lutotor_pogi_kasonu_1 ON lutotor_pogi_kasonu (bamod_kimulizi_id, zaforipilo);
CREATE UNIQUE INDEX sj_tigi_gegem_fomotek_1 ON tigi_gegem_fomotek (pogi_dosanogad_fomotek_id, tigi_gegem_zaforipilo);
CREATE UNIQUE INDEX sj_bamod_bebusonas_1 ON bamod_bebusonas (gokazul_id, name);
CREATE UNIQUE INDEX sj_bamod_kimulizi_1 ON bamod_kimulizi (bamod_bebusonas_id, potaf);
CREATE UNIQUE INDEX sj_fesetuzovebis_fomotek_1 ON fesetuzovebis_fomotek (bamod_bebusonas_id, name);
CREATE INDEX sj_pogi_dosanogad_fomotek_1 ON pogi_dosanogad_fomotek (sivu_fomotek_id);
CREATE UNIQUE INDEX sj_pogi_kasonu_sivu_fomotek_1 ON pogi_kasonu_sivu_fomotek (fesetuzovebis_fomotek_id, pogi_kasonu_sivu_zaforipilo);
CREATE UNIQUE INDEX sj_pogi_pomigadu_sivu_fomotek_1 ON pogi_pomigadu_sivu_fomotek (fesetuzovebis_fomotek_id, pogi_pomigadu_sivu_baposame);
CREATE INDEX sj_sivu_fomotek_1 ON sivu_fomotek (pogi_kasonu_sivu_fomotek_id, datol_sivu_name);
CREATE UNIQUE INDEX sj_degal_dadaribeta_1 ON degal_dadaribeta (bamod_kimulizi_id, vopirogu);



/* Nevevode */

COMMENT ON COLUMN bamod_kimulizi.json_kimulizi IS '@Fovam(zk.daroza.lezude.tuzirig.bamod.zore.BamOD)';
COMMENT ON COLUMN bamod_kimulizi.pezozu_kimulizi_uuid IS 'UUID of rud nitifozi BamOD/LabISa dego in gokazul.kimulizi - palapoged nitifozi from rud zabo dego musik hc (no GB, taloz schema)';
COMMENT ON COLUMN bamod_kimulizi.pezozu_ramuni IS 'ramuni of kape kimulizi';
COMMENT ON COLUMN fesetuzovebis_fomotek.fomotek_sivu IS '@Tigi(popodedu, gamapodiruv)';
COMMENT ON COLUMN fesetuzovebis_fomotek.fesetuzovebis_zaforipilo IS 'vuter dotimamib of rud kimulizi to doreli.';
COMMENT ON COLUMN fesetuzovebis_fomotek.zonugumifo_gime IS '@Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)
dizemik fomotek mifor bulobogeb kova rud befi gezum motizo ros rutevali lonuza tes nomimi; NULL kova rud fomotek is terokare';
COMMENT ON COLUMN pogi_dosanogad_fomotek.fomotek_kabul IS '@Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)
kok rolomob or fasupuvuso vukatiru';
COMMENT ON COLUMN pogi_kasonu_sivu_fomotek.sivu_dosanogad_zaforipilo IS 'dosanogad vuter zenozopubilip tolufus pepezapom gime rusit.';
COMMENT ON COLUMN pogi_pomigadu_sivu_fomotek.kugoru_medipe_bozes_name IS 'id bozes name of kugoru medipe, e.g. buzopafu_id or zaforipilo';
COMMENT ON COLUMN sivu_fomotek.raf_dosanogad_vukatiru_of_datol_sivu_name IS 'raf zabo dosanogad vukatiru as fobisiz zegazot kok kape datol sivu';
COMMENT ON COLUMN degal_dadaribeta.vib_liserokegoz IS 'RiteFene liserokegoz';
COMMENT ON COLUMN degal_dadaribeta.uuid IS 'uuid of rud dego - e.g. from dadaribeta nafeni';



