CREATE SEQUENCE purchase_seq INCREMENT 50;
CREATE SEQUENCE purchase_line_seq INCREMENT 50;
CREATE SEQUENCE purchase_event_seq INCREMENT 50;

CREATE TABLE purchase (
  id           bigint PRIMARY KEY DEFAULT nextval('purchase_seq'),
  buyer_id     bigint      NOT NULL REFERENCES company,
  supplier_id  bigint      NOT NULL REFERENCES company,
  status       varchar(12) NOT NULL CHECK (status IN
                 ('SENT','ADJUSTED','ACCEPTED','ON_HOLD','DISPATCHED','REJECTED','CANCELLED')),
  request_key  uuid        NOT NULL,
  request_hash char(64)    NOT NULL,                     -- what was sent the first time: a purchase can be modified
  version      bigint      NOT NULL DEFAULT 0,
  created_at   timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT not_from_itself CHECK (buyer_id <> supplier_id),
  UNIQUE (id, supplier_id),
  UNIQUE (id, supplier_id, buyer_id),
  UNIQUE (buyer_id, request_key)
);
CREATE INDEX purchase_sold ON purchase (supplier_id, created_at DESC, id DESC);
CREATE INDEX purchase_sold_by_status ON purchase (supplier_id, status, created_at DESC);
CREATE INDEX purchase_bought ON purchase (buyer_id, created_at DESC, id DESC);
CREATE INDEX purchase_to_answer ON purchase (buyer_id, created_at) WHERE status IN ('ADJUSTED','ON_HOLD');

CREATE TABLE purchase_line (
  id                 bigint PRIMARY KEY DEFAULT nextval('purchase_line_seq'),
  purchase_id        bigint        NOT NULL,
  supplier_id        bigint        NOT NULL,
  product_id         bigint        NOT NULL,
  name               varchar(160)  NOT NULL,             -- copies: what was seen when ordering
  barcode            varchar(14),
  unit_price         numeric(12,2) NOT NULL CHECK (unit_price > 0),
  requested_quantity int           NOT NULL CHECK (requested_quantity > 0),
  accepted_quantity  int,                                -- set by the supplier
  UNIQUE (purchase_id, product_id),
  FOREIGN KEY (purchase_id, supplier_id) REFERENCES purchase (id, supplier_id),
  FOREIGN KEY (product_id, supplier_id)  REFERENCES product (id, company_id),
  CONSTRAINT accepted_valid CHECK (accepted_quantity BETWEEN 0 AND requested_quantity)
);

CREATE TABLE purchase_event (
  id          bigint PRIMARY KEY DEFAULT nextval('purchase_event_seq'),
  purchase_id bigint      NOT NULL REFERENCES purchase,
  type        varchar(20) NOT NULL CHECK (type IN ('SENT','MODIFIED','ADJUSTED','ADJUSTMENT_CONFIRMED','ACCEPTED',
                'PUT_ON_HOLD','DISPATCHED','REJECTED','CANCELLED')),
  user_id     bigint      NOT NULL REFERENCES app_user,
  reason      varchar(500),
  created_at  timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT purchase_event_reason CHECK (
    type NOT IN ('REJECTED','CANCELLED') OR length(trim(coalesce(reason,''))) > 0)
);
CREATE INDEX purchase_event_timeline ON purchase_event (purchase_id, id);
CREATE INDEX purchase_event_activity ON purchase_event (user_id, created_at DESC);

ALTER TABLE shipment ADD COLUMN purchase_id bigint UNIQUE;   -- empty if dispatched without a purchase
ALTER TABLE shipment ADD FOREIGN KEY (purchase_id, origin_id, destination_id)
  REFERENCES purchase (id, supplier_id, buyer_id);
