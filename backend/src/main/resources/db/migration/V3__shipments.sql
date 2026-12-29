CREATE SEQUENCE shipment_seq INCREMENT 50;
CREATE SEQUENCE shipment_line_seq INCREMENT 50;
CREATE SEQUENCE shipment_event_seq INCREMENT 50;

CREATE TABLE product_match (
  company_id          bigint NOT NULL,
  supplier_product_id bigint NOT NULL REFERENCES product,
  product_id          bigint NOT NULL,
  PRIMARY KEY (company_id, supplier_product_id),
  FOREIGN KEY (product_id, company_id) REFERENCES product (id, company_id),
  CHECK (product_id <> supplier_product_id)
);

CREATE TABLE shipment (
  id             bigint PRIMARY KEY DEFAULT nextval('shipment_seq'),
  origin_id      bigint      NOT NULL REFERENCES company,
  destination_id bigint      NOT NULL REFERENCES company,
  status         varchar(20) NOT NULL CHECK (status IN ('IN_TRANSIT','WITH_DIFFERENCES','RECEIVED','REJECTED','CANCELLED')),
  request_key    uuid        NOT NULL,
  request_hash   char(64)    NOT NULL,
  version        bigint      NOT NULL DEFAULT 0,
  created_at     timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT not_to_itself CHECK (origin_id <> destination_id),
  UNIQUE (id, origin_id, destination_id),
  UNIQUE (origin_id, request_key)
);
CREATE INDEX shipment_sent ON shipment (origin_id, created_at DESC, id DESC);
CREATE INDEX shipment_received ON shipment (destination_id, created_at DESC, id DESC);
CREATE INDEX shipment_to_receive ON shipment (destination_id, created_at) WHERE status = 'IN_TRANSIT';
CREATE INDEX shipment_to_resolve ON shipment (origin_id, created_at) WHERE status = 'WITH_DIFFERENCES';

CREATE TABLE shipment_line (
  id                     bigint PRIMARY KEY DEFAULT nextval('shipment_line_seq'),
  shipment_id            bigint        NOT NULL,
  origin_id              bigint        NOT NULL,
  destination_id         bigint        NOT NULL,
  origin_product_id      bigint        NOT NULL,
  destination_product_id bigint,
  name                   varchar(160)  NOT NULL,         -- copies: an old delivery note never changes
  barcode                varchar(14),
  unit_price             numeric(12,2) CHECK (unit_price > 0),
  sent_quantity          int           NOT NULL CHECK (sent_quantity > 0),
  received_quantity      int,                            -- the latest count
  difference_reason      varchar(10)   CHECK (difference_reason IN ('MISSING','DAMAGED')),
  UNIQUE (shipment_id, origin_product_id),
  UNIQUE (id, shipment_id),
  FOREIGN KEY (shipment_id, origin_id, destination_id)  REFERENCES shipment (id, origin_id, destination_id),
  FOREIGN KEY (origin_product_id, origin_id)            REFERENCES product (id, company_id),
  FOREIGN KEY (destination_product_id, destination_id)  REFERENCES product (id, company_id),
  CONSTRAINT received_valid CHECK (received_quantity BETWEEN 0 AND sent_quantity),
  CONSTRAINT difference_with_reason CHECK (
    (coalesce(received_quantity, sent_quantity) < sent_quantity) = (difference_reason IS NOT NULL))
);

CREATE TABLE shipment_event (
  id          bigint PRIMARY KEY DEFAULT nextval('shipment_event_seq'),
  shipment_id bigint      NOT NULL REFERENCES shipment,
  type        varchar(25) NOT NULL CHECK (type IN ('DISPATCHED','COUNTED_WITH_DIFFERENCES','RECEIVED',
                'DIFFERENCE_ACCEPTED','DIFFERENCE_REJECTED','REJECTED','CANCELLED')),
  user_id     bigint      NOT NULL REFERENCES app_user,
  reason      varchar(500),
  created_at  timestamptz NOT NULL DEFAULT now(),
  UNIQUE (id, shipment_id),
  CONSTRAINT shipment_event_reason CHECK (
    type NOT IN ('REJECTED','DIFFERENCE_REJECTED') OR length(trim(coalesce(reason,''))) > 0)
);
CREATE INDEX shipment_event_timeline ON shipment_event (shipment_id, id);
CREATE INDEX shipment_event_activity ON shipment_event (user_id, created_at DESC);

-- What was counted each time it did not match, so a second count does not erase the first one
CREATE TABLE shipment_count (
  event_id    bigint NOT NULL,
  line_id     bigint NOT NULL,
  shipment_id bigint NOT NULL,
  quantity    int    NOT NULL CHECK (quantity >= 0),
  reason      varchar(10) CHECK (reason IN ('MISSING','DAMAGED')),
  PRIMARY KEY (event_id, line_id),
  FOREIGN KEY (event_id, shipment_id) REFERENCES shipment_event (id, shipment_id),
  FOREIGN KEY (line_id, shipment_id)  REFERENCES shipment_line (id, shipment_id)
);

ALTER TABLE stock_movement ADD COLUMN shipment_id bigint REFERENCES shipment;
ALTER TABLE stock_movement DROP CONSTRAINT stock_movement_type_check;
ALTER TABLE stock_movement ADD CONSTRAINT stock_movement_type_check CHECK (type IN
  ('INITIAL_STOCK','INBOUND','OUTBOUND','CORRECTION','SHIPMENT_DISPATCHED','SHIPMENT_RECEIVED','SHIPMENT_RETURNED'));
ALTER TABLE stock_movement DROP CONSTRAINT movement_sign;
ALTER TABLE stock_movement ADD CONSTRAINT movement_sign CHECK (
  type = 'CORRECTION' OR (quantity < 0) = (type IN ('OUTBOUND','SHIPMENT_DISPATCHED')));
ALTER TABLE stock_movement ADD CONSTRAINT shipment_movement_with_shipment CHECK (
  (type IN ('SHIPMENT_DISPATCHED','SHIPMENT_RECEIVED','SHIPMENT_RETURNED')) = (shipment_id IS NOT NULL));
CREATE UNIQUE INDEX stock_movement_once_per_shipment ON stock_movement (shipment_id, product_id, type)
  WHERE shipment_id IS NOT NULL;
