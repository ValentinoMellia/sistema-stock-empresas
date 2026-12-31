-- A demo purchase that waits for an answer: 10 waters that the kiosk asks the distributor for, loaded after
-- the demo products. It reserves nothing. Its key is fixed, so a second run adds nothing. In a database
-- already used the water may not be for sale: then there is no purchase, as in the application.

WITH demo AS (
  SELECT product.id AS product_id, product.name, product.barcode, product.price, 10 AS quantity,
         buyer.id AS buyer_id, supplier.id AS supplier_id, app_user.id AS user_id
  FROM company AS supplier
  JOIN company AS buyer ON buyer.cuit = '30710000022'
  JOIN app_user ON app_user.company_id = buyer.id AND app_user.email = 'admin@kiosco.example'
  JOIN product ON product.company_id = supplier.id AND product.code = 'A-100' AND product.published
  WHERE supplier.cuit = '30710000014'
), created AS (
  INSERT INTO purchase (buyer_id, supplier_id, status, request_key, request_hash)
  SELECT buyer_id, supplier_id, 'SENT', '00000000-0000-4000-8000-000000000001', repeat('0', 64) FROM demo
  ON CONFLICT (buyer_id, request_key) DO NOTHING
  RETURNING id
), lines AS (
  INSERT INTO purchase_line (purchase_id, supplier_id, product_id, name, barcode, unit_price, requested_quantity)
  SELECT created.id, supplier_id, product_id, name, barcode, price, quantity FROM created CROSS JOIN demo
)
INSERT INTO purchase_event (purchase_id, type, user_id)
SELECT created.id, 'SENT', user_id FROM created CROSS JOIN demo;
