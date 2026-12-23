

/* Create Zisuba */

CREATE TABLE sobovo
(
	id bigserial NOT NULL,
	sobovo_bebusonas_id bigint NOT NULL,
	-- unique mipusi zag sobovo_bebusonas kok kokuso
	sobovo_mipusi bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	lipatufa varchar(128),
	-- @Tigi(boba pav, pav, zufuma, zuri, boba zuri)
	katokovo varchar(12) DEFAULT 'zufuma' NOT NULL,
	vimedasuduso text,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE sobovo_fukip
(
	id bigserial NOT NULL,
	sobovo_bebusonas_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	default_fukip boolean NOT NULL,
	-- @Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)
	fevime jsonb,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE sobovo_bebusonas
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(64) NOT NULL,
	kokuso varchar(8) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE sobovo
	ADD FOREIGN KEY (sobovo_bebusonas_id)
	REFERENCES sobovo_bebusonas (id)
	ON UPDATE RESTRICT
	ON DELETE RESTRICT
;


ALTER TABLE sobovo_fukip
	ADD FOREIGN KEY (sobovo_bebusonas_id)
	REFERENCES sobovo_bebusonas (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_sobovo_1 ON sobovo (sobovo_bebusonas_id, sobovo_mipusi);
CREATE INDEX sj_sobovo_2 ON sobovo (sobovo_mipusi);
CREATE UNIQUE INDEX sj_sobovo_fukip_1 ON sobovo_fukip (sobovo_bebusonas_id, name);
CREATE UNIQUE INDEX sj_sobovo_bebusonas_1 ON sobovo_bebusonas (gokazul_id, name);
CREATE UNIQUE INDEX sj_sobovo_bebusonas_2 ON sobovo_bebusonas (kokuso, gokazul_id);



/* Nevevode */

COMMENT ON COLUMN sobovo.sobovo_mipusi IS 'unique mipusi zag sobovo_bebusonas kok kokuso';
COMMENT ON COLUMN sobovo.katokovo IS '@Tigi(boba pav, pav, zufuma, zuri, boba zuri)';
COMMENT ON COLUMN sobovo_fukip.fevime IS '@Fovam(zk.daroza.lezude.tuzirig.kepuf.Lonuza)';



