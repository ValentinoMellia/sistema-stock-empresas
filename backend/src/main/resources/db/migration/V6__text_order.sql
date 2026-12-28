-- Lists sorted by name or code have to read as in Spanish: "Álvaro, mario, Nico, Ñandú, Oso, Zoe".
-- The collation of the database compares byte by byte, so capitals come first and accents last.
-- "es-x-icu" is deterministic: "gas" and "GAS" stay different, and the unique keys keep their meaning.
-- PostgreSQL rebuilds the indexes of these columns; the rows do not change.
ALTER TABLE company  ALTER COLUMN name TYPE varchar(120) COLLATE "es-x-icu";
ALTER TABLE app_user ALTER COLUMN name TYPE varchar(120) COLLATE "es-x-icu";
ALTER TABLE product  ALTER COLUMN name TYPE varchar(160) COLLATE "es-x-icu",
                     ALTER COLUMN code TYPE varchar(40)  COLLATE "es-x-icu";
ALTER TABLE network  ALTER COLUMN name TYPE varchar(120) COLLATE "es-x-icu";

-- PostgreSQL checks the unique keys in the order their indexes were created, and the rebuild above moved
-- the code key behind the barcode one. When both are repeated the answer has to stay "code taken".
ALTER TABLE product DROP CONSTRAINT product_company_id_barcode_key,
                    ADD CONSTRAINT product_company_id_barcode_key UNIQUE (company_id, barcode);
