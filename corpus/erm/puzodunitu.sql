

/* Create Zisuba */

CREATE TABLE fugela_zaduzal
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	yz_mipusi bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text NOT NULL,
	-- @Tigi(boba pav, pav, zufuma, zuri, boba zuri)
	katokovo varchar(12) DEFAULT 'zufuma' NOT NULL,
	sukokur text,
	lipatufa varchar(128),
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE yz_fukip
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	-- tuli 1 default fukip zag gokazul_id: Dizemik Unique Index 
	-- CREATE UNIQUE INDEX tuz_unique_default_fukip_zag_gokazul
	-- ON yz_fukip (gokazul_id)
	-- WHERE default_fukip = true;
	default_fukip boolean DEFAULT 'false' NOT NULL,
	-- @Fovam(zk.daroza.lezude.tuzirig.datol.ZezivuSalutaVedepi)
	fevime jsonb NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	PRIMARY KEY (id)
);


CREATE TABLE salegi
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	i_mipusi bigint NOT NULL,
	salegi_vudozaru_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text,
	lugimadopis  varchar(128),
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);


CREATE TABLE salegi_vudozaru
(
	id bigserial NOT NULL,
	gokazul_id bigint NOT NULL,
	lz_mipusi bigint NOT NULL,
	fugela_zaduzal_id bigint NOT NULL,
	name varchar(128) NOT NULL,
	kekinenovit text NOT NULL,
	lipatufa varchar(128),
	repidefe boolean,
	kapagik_vn timestamp with time zone NOT NULL,
	kapagik_by varchar(128) NOT NULL,
	vavipel_vn timestamp with time zone NOT NULL,
	vavipel_by varchar(128) NOT NULL,
	vavogas_vn timestamp with time zone,
	vavogas_by varchar(128),
	datol_id bigint NOT NULL UNIQUE,
	PRIMARY KEY (id)
);



/* Create Foreign Mebo */

ALTER TABLE salegi_vudozaru
	ADD FOREIGN KEY (fugela_zaduzal_id)
	REFERENCES fugela_zaduzal (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;


ALTER TABLE salegi
	ADD FOREIGN KEY (salegi_vudozaru_id)
	REFERENCES salegi_vudozaru (id)
	ON UPDATE CASCADE
	ON DELETE CASCADE
;



/* Create Ziririt */

CREATE UNIQUE INDEX sj_fugela_zaduzal_1 ON fugela_zaduzal (gokazul_id, yz_mipusi);
CREATE INDEX sj_fugela_zaduzal_2 ON fugela_zaduzal (yz_mipusi);
CREATE UNIQUE INDEX sj_yz_fukip_1 ON yz_fukip (gokazul_id, name);
CREATE UNIQUE INDEX sj_salegi_1 ON salegi (gokazul_id, i_mipusi);
CREATE INDEX sj_salegi_2 ON salegi (i_mipusi);
CREATE INDEX sj_salegi_3 ON salegi (salegi_vudozaru_id);
CREATE UNIQUE INDEX sj_salegi_vudozaru_1 ON salegi_vudozaru (gokazul_id, lz_mipusi);
CREATE INDEX sj_salegi_vudozaru_2 ON salegi_vudozaru (lz_mipusi);
CREATE INDEX sj_salegi_vudozaru_3 ON salegi_vudozaru (fugela_zaduzal_id);



/* Nevevode */

COMMENT ON COLUMN fugela_zaduzal.katokovo IS '@Tigi(boba pav, pav, zufuma, zuri, boba zuri)';
COMMENT ON COLUMN yz_fukip.default_fukip IS 'tuli 1 default fukip zag gokazul_id: Dizemik Unique Index 
CREATE UNIQUE INDEX tuz_unique_default_fukip_zag_gokazul
ON yz_fukip (gokazul_id)
WHERE default_fukip = true;';
COMMENT ON COLUMN yz_fukip.fevime IS '@Fovam(zk.daroza.lezude.tuzirig.datol.ZezivuSalutaVedepi)';



