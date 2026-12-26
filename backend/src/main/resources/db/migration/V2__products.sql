CREATE SEQUENCE product_seq INCREMENT 50;
CREATE SEQUENCE stock_movement_seq INCREMENT 50;
CREATE SEQUENCE catalog_change_seq INCREMENT 50;

CREATE TABLE product (
  id         bigint PRIMARY KEY DEFAULT nextval('product_seq'),
  company_id bigint        NOT NULL REFERENCES company,
  code       varchar(40)   NOT NULL,
  name       varchar(160)  NOT NULL,
  barcode    varchar(14)   CHECK (barcode ~ '^([0-9]{8}|[0-9]{12,14})$'),
  stock      int           NOT NULL DEFAULT 0 CHECK (stock >= 0),
  reserved   int           NOT NULL DEFAULT 0,           -- available = stock - reserved
  price      numeric(12,2) CHECK (price > 0),
  published  boolean       NOT NULL DEFAULT false,
  version    bigint        NOT NULL DEFAULT 0,
  created_at timestamptz   NOT NULL DEFAULT now(),
  UNIQUE (company_id, code),
  UNIQUE (company_id, barcode),
  UNIQUE (id, company_id),
  CONSTRAINT published_with_price CHECK (NOT published OR price IS NOT NULL),
  CONSTRAINT reserved_valid CHECK (reserved BETWEEN 0 AND stock)
);
CREATE INDEX product_list ON product (company_id, name, id);
CREATE INDEX product_catalog ON product (company_id, name, id) WHERE published;

-- shipment_id is added in V3, once the shipment table exists
CREATE TABLE stock_movement (
  id              bigint PRIMARY KEY DEFAULT nextval('stock_movement_seq'),
  product_id      bigint      NOT NULL,
  company_id      bigint      NOT NULL,
  type            varchar(20) NOT NULL CHECK (type IN ('INITIAL_STOCK','INBOUND','OUTBOUND','CORRECTION')),
  quantity        int         NOT NULL CHECK (quantity <> 0),
  resulting_stock int         NOT NULL CHECK (resulting_stock >= 0),
  reason          varchar(500),
  request_key     uuid,
  request_hash    char(64),
  user_id         bigint      NOT NULL REFERENCES app_user,
  created_at      timestamptz NOT NULL DEFAULT now(),
  FOREIGN KEY (product_id, company_id) REFERENCES product (id, company_id),
  CONSTRAINT movement_sign CHECK (type = 'CORRECTION' OR (quantity < 0) = (type = 'OUTBOUND')),
  CONSTRAINT correction_with_reason CHECK (type <> 'CORRECTION' OR length(trim(coalesce(reason,''))) > 0),
  CONSTRAINT movement_key_with_hash CHECK ((request_key IS NULL) = (request_hash IS NULL)),
  CONSTRAINT manual_movement_with_key CHECK (type NOT IN ('INBOUND','OUTBOUND','CORRECTION') OR request_key IS NOT NULL)
);
CREATE INDEX stock_movement_history ON stock_movement (product_id, id DESC);
CREATE INDEX stock_movement_activity ON stock_movement (company_id, created_at DESC);
CREATE UNIQUE INDEX stock_movement_key ON stock_movement (company_id, request_key) WHERE request_key IS NOT NULL;

CREATE FUNCTION forbid_changes() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'stock_movement is immutable'; END $$;
CREATE TRIGGER stock_movement_immutable BEFORE UPDATE OR DELETE ON stock_movement
  FOR EACH ROW EXECUTE FUNCTION forbid_changes();

CREATE TABLE catalog_change (
  id         bigint PRIMARY KEY DEFAULT nextval('catalog_change_seq'),
  company_id bigint        NOT NULL,
  product_id bigint        NOT NULL,
  type       varchar(15)   NOT NULL CHECK (type IN ('PUBLISHED','PRICE','WITHDRAWN')),
  name       varchar(160)  NOT NULL,                     -- a copy: an old notice never changes
  old_price  numeric(12,2),
  new_price  numeric(12,2),
  visible    boolean       NOT NULL,                     -- false if it was not published
  user_id    bigint        NOT NULL,
  created_at timestamptz   NOT NULL DEFAULT now(),
  FOREIGN KEY (product_id, company_id) REFERENCES product (id, company_id),
  FOREIGN KEY (user_id, company_id)    REFERENCES app_user (id, company_id),
  CONSTRAINT price_really_changed CHECK (type <> 'PRICE' OR (new_price IS NOT NULL AND new_price IS DISTINCT FROM old_price))
);
CREATE INDEX catalog_change_inbox ON catalog_change (company_id, id DESC) WHERE visible;
CREATE INDEX catalog_change_history ON catalog_change (product_id, id DESC);
CREATE INDEX catalog_change_activity ON catalog_change (company_id, created_at DESC);
