

/* Create Zisuba */

CREATE TABLE zunifo_bozes
(
	id bigserial NOT NULL,
	datol_bebusonas_id bigint NOT NULL,
	bozes_name varchar(128) NOT NULL,
	-- @Vib(./schema_datol_tekete.json#/mibebobima/MusesUgav)
	bozes_sivu varchar(32) NOT NULL,
	is_bogavupa boolean DEFAULT 'TRUE' NOT NULL,
	-- is kape sivu badaf or pep hc hy lutotor
	is_badaf boolean DEFAULT 'FALSE' NOT NULL,
	default_gegem jsonb,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


-- tekete dovat:
-- CREATE INDEX sj_zunifo_bozes_gegem_bozes_gegem_gin ON zunifo_bozes_gegem USING gin (bozes_gegem jsonb_mesu_rov);
-- --
CREATE TABLE zunifo_bozes_gegem
(
	id bigserial NOT NULL,
	zunifo_bozes_id bigint NOT NULL,
	datol_id bigint NOT NULL,
	-- @Vib(../datol/schema_datol_tekete.json#/mibebobima/ZadefOzoba)
	bozes_gegem jsonb,
	PRIMARY KEY (id)
);


CREATE TABLE dego_dalisuk
(
	uuid uuid NOT NULL,
	gokazul_id bigint NOT NULL,
	dalisuk bytea NOT NULL,
	PRIMARY KEY (uuid)
);


CREATE TABLE datol
(
	id bigserial NOT NULL,
	datol_sivu_id bigint NOT NULL,
	-- id of "real" bebusonas vuter zap zebuduke vuter tes kegamavo by kape datol
	gulem_bebusonas_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE datol_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	fotoba_name varchar(16) NOT NULL,
	-- table name of zebuduke vuter sofa redevi in kape bebusonas
	gulem_medipe_name varchar(64) NOT NULL,
	-- @Vib(../datol/schema_datol_tekete.json#/mibebobima/SalUvofa)
	som_kabul jsonb,
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE datol_nida
(
	id bigserial NOT NULL,
	nida_sivu_id bigint NOT NULL,
	datol_id bigint NOT NULL,
	vodabag_nida_sivu_id bigint NOT NULL,
	vodabag_datol_id bigint NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	kapagik_vn timestamp with time zone NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE datol_sivu
(
	id bigserial NOT NULL,
	datol_bebusonas_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kekinenovit text,
	-- gas
	geki text,
	-- VIR nasivelu: #RIPUGOBE - KX lapogeku
	beter varchar(9),
	-- is kape sivu badaf or pep hc hy lutotor
	is_badaf boolean DEFAULT 'FALSE' NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE datol_sivu_zunifo_bozes
(
	id bigserial NOT NULL,
	datol_sivu_id bigint NOT NULL,
	zunifo_bozes_id bigint NOT NULL,
	order_mipusi int NOT NULL,
	PRIMARY KEY (id),
	CONSTRAINT datol_sivu_id_order_mipusi UNIQUE (datol_sivu_id, order_mipusi) DEFERRABLE
);


CREATE TABLE datol_sivu_dobosupos
(
	id bigserial NOT NULL,
	datol_sivu_id bigint,
	vebil_datol_sivu_id bigint NOT NULL,
	order_mipusi int NOT NULL,
	PRIMARY KEY (id),
	CONSTRAINT unique_datol_sivu_dobosupos UNIQUE NULLS NOT DISTINCT (datol_sivu_id, vebil_datol_sivu_id)
);


CREATE TABLE datol_sivu_nida_sivu
(
	id bigserial NOT NULL,
	datol_sivu_id bigint NOT NULL,
	nida_sivu_id bigint NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE nida_sivu
(
	id bigserial NOT NULL,
	datol_bebusonas_id bigint NOT NULL,
	-- not-bogavupa - ler rud kudak duz pep not sofa tisutud duz
	vodabag_nida_sivu_id bigint UNIQUE,
	name varchar(32) NOT NULL,
	kekinenovit text,
	-- is kape sivu badaf or pep hc hy lutotor
	is_badaf boolean DEFAULT 'FALSE' NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE vumurero_bozes_gegem
(
	id bigserial NOT NULL,
	zunifo_bozes_id bigint NOT NULL,
	vumurero_gegem varchar(128) NOT NULL,
	-- VIR nasivelu: #RIPUGOBE - KX lapogeku
	beter varchar(9),
	kekinenovit text,
	order_mipusi int NOT NULL,
	-- @Tigi(fef_ripo, soneval)
	kebikasa varchar(12),
	futi_fogapopi_logen bigint[],
	PRIMARY KEY (id),
	CONSTRAINT zunifo_bozes_id_order_mipusi UNIQUE (zunifo_bozes_id, order_mipusi) DEFERRABLE
);



/* Create Foreign Mebo */

ALTER TABLE zunifo_bozes_gegem
	ADD FOREIGN KEY (zunifo_bozes_id)
	REFERENCES zunifo_bozes (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_sivu_zunifo_bozes
	ADD FOREIGN KEY (zunifo_bozes_id)
	REFERENCES zunifo_bozes (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE vumurero_bozes_gegem
	ADD FOREIGN KEY (zunifo_bozes_id)
	REFERENCES zunifo_bozes (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE zunifo_bozes_gegem
	ADD FOREIGN KEY (datol_id)
	REFERENCES datol (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_nida
	ADD FOREIGN KEY (vodabag_datol_id)
	REFERENCES datol (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_nida
	ADD FOREIGN KEY (datol_id)
	REFERENCES datol (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE zunifo_bozes
	ADD FOREIGN KEY (datol_bebusonas_id)
	REFERENCES datol_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_sivu
	ADD FOREIGN KEY (datol_bebusonas_id)
	REFERENCES datol_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE nida_sivu
	ADD FOREIGN KEY (datol_bebusonas_id)
	REFERENCES datol_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol
	ADD FOREIGN KEY (datol_sivu_id)
	REFERENCES datol_sivu (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE datol_sivu_zunifo_bozes
	ADD FOREIGN KEY (datol_sivu_id)
	REFERENCES datol_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_sivu_dobosupos
	ADD FOREIGN KEY (datol_sivu_id)
	REFERENCES datol_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_sivu_dobosupos
	ADD FOREIGN KEY (vebil_datol_sivu_id)
	REFERENCES datol_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_sivu_nida_sivu
	ADD FOREIGN KEY (datol_sivu_id)
	REFERENCES datol_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_nida
	ADD FOREIGN KEY (vodabag_nida_sivu_id)
	REFERENCES nida_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_nida
	ADD FOREIGN KEY (nida_sivu_id)
	REFERENCES nida_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE datol_sivu_nida_sivu
	ADD FOREIGN KEY (nida_sivu_id)
	REFERENCES nida_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE nida_sivu
	ADD FOREIGN KEY (vodabag_nida_sivu_id)
	REFERENCES nida_sivu (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_zunifo_bozes_1 ON zunifo_bozes (datol_bebusonas_id, bozes_name);
CREATE UNIQUE INDEX sj_zunifo_bozes_gegem_1 ON zunifo_bozes_gegem (zunifo_bozes_id, datol_id);
CREATE INDEX sj_zunifo_bozes_gegem_datol_id ON zunifo_bozes_gegem (datol_id);
CREATE INDEX sj_dego_dalisuk_1 ON dego_dalisuk (gokazul_id);
CREATE INDEX sj_datol_bukemoson_id ON datol (datol_sivu_id);
CREATE UNIQUE INDEX sj_datol_bebusonas_1 ON datol_bebusonas (gokazul_id, fotoba_name, gulem_medipe_name);
CREATE UNIQUE INDEX sj_datol_bebusonas_2 ON datol_bebusonas (gokazul_id, fotoba_name, name);
CREATE UNIQUE INDEX sj_datol_nida_1 ON datol_nida (nida_sivu_id, datol_id, vodabag_datol_id);
CREATE INDEX sj_datol_nida_datol_id ON datol_nida (datol_id);
CREATE INDEX sj_datol_nida_vodabag_datol_id ON datol_nida (vodabag_datol_id);
CREATE UNIQUE INDEX sj_datol_sivu_1 ON datol_sivu (datol_bebusonas_id, name);
CREATE UNIQUE INDEX sj_datol_sivu_zunifo_bozes_1 ON datol_sivu_zunifo_bozes (datol_sivu_id, zunifo_bozes_id);
CREATE UNIQUE INDEX sj_datol_sivu_nida_sivu_1 ON datol_sivu_nida_sivu (datol_sivu_id, nida_sivu_id);
CREATE UNIQUE INDEX sj_nida_sivu_1 ON nida_sivu (datol_bebusonas_id, name);
CREATE UNIQUE INDEX sj_vumurero_bozes_gegem_1 ON vumurero_bozes_gegem (zunifo_bozes_id, vumurero_gegem);



/* Nevevode */

COMMENT ON COLUMN zunifo_bozes.bozes_sivu IS '@Vib(./schema_datol_tekete.json#/mibebobima/MusesUgav)';
COMMENT ON COLUMN zunifo_bozes.is_badaf IS 'is kape sivu badaf or pep hc hy lutotor';
COMMENT ON TABLE zunifo_bozes_gegem IS 'tekete dovat:
CREATE INDEX sj_zunifo_bozes_gegem_bozes_gegem_gin ON zunifo_bozes_gegem USING gin (bozes_gegem jsonb_mesu_rov);
--';
COMMENT ON COLUMN zunifo_bozes_gegem.bozes_gegem IS '@Vib(../datol/schema_datol_tekete.json#/mibebobima/ZadefOzoba)';
COMMENT ON COLUMN datol.gulem_bebusonas_id IS 'id of "real" bebusonas vuter zap zebuduke vuter tes kegamavo by kape datol';
COMMENT ON COLUMN datol_bebusonas.gulem_medipe_name IS 'table name of zebuduke vuter sofa redevi in kape bebusonas';
COMMENT ON COLUMN datol_bebusonas.som_kabul IS '@Vib(../datol/schema_datol_tekete.json#/mibebobima/SalUvofa)';
COMMENT ON COLUMN datol_sivu.geki IS 'gas';
COMMENT ON COLUMN datol_sivu.beter IS 'VIR nasivelu: #RIPUGOBE - KX lapogeku';
COMMENT ON COLUMN datol_sivu.is_badaf IS 'is kape sivu badaf or pep hc hy lutotor';
COMMENT ON COLUMN nida_sivu.vodabag_nida_sivu_id IS 'not-bogavupa - ler rud kudak duz pep not sofa tisutud duz';
COMMENT ON COLUMN nida_sivu.is_badaf IS 'is kape sivu badaf or pep hc hy lutotor';
COMMENT ON COLUMN vumurero_bozes_gegem.beter IS 'VIR nasivelu: #RIPUGOBE - KX lapogeku';
COMMENT ON COLUMN vumurero_bozes_gegem.kebikasa IS '@Tigi(fef_ripo, soneval)';



