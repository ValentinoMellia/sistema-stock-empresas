-- What was prepared and never used: matching products by hand, and cancelling a shipment.
DROP TABLE product_match;

-- If something was cancelled, these fail and nothing changes. The rows are for somebody to look at.
ALTER TABLE shipment DROP CONSTRAINT shipment_status_check;
ALTER TABLE shipment ADD CONSTRAINT shipment_status_check CHECK (status IN
  ('IN_TRANSIT','WITH_DIFFERENCES','RECEIVED','REJECTED'));
ALTER TABLE shipment_event DROP CONSTRAINT shipment_event_type_check;
ALTER TABLE shipment_event ADD CONSTRAINT shipment_event_type_check CHECK (type IN
  ('DISPATCHED','COUNTED_WITH_DIFFERENCES','RECEIVED','DIFFERENCE_ACCEPTED','DIFFERENCE_REJECTED','REJECTED'));
