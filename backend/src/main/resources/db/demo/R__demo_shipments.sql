-- A demo shipment on its way: 10 waters from the distributor to the kiosk, loaded after the demo products.
-- Its key is fixed, so a second run adds nothing. A database already used may have fewer than 10 left:
-- then there is no shipment, because a failure here would not let the application start.

WITH demo AS (
  SELECT product.id AS product_id, product.name, product.barcode, product.price, 10 AS quantity,
         origin.id AS origin_id, destination.id AS destination_id, app_user.id AS user_id
  FROM company AS origin
  JOIN company AS destination ON destination.cuit = '30710000022'
  JOIN app_user ON app_user.company_id = origin.id AND app_user.email = 'operador@distribuidora.example'
  -- Only to the kiosk of the demo, not to a person who registered its CUIT.
  JOIN app_user AS receiver ON receiver.company_id = destination.id AND receiver.email = 'admin@kiosco.example'
  JOIN product ON product.company_id = origin.id AND product.code = 'A-100'
  WHERE origin.cuit = '30710000014' AND product.stock - product.reserved >= 10
), created AS (
  INSERT INTO shipment (origin_id, destination_id, status, request_key, request_hash)
  SELECT origin_id, destination_id, 'IN_TRANSIT', '00000000-0000-4000-8000-000000000001', repeat('0', 64) FROM demo
  ON CONFLICT (origin_id, request_key) DO NOTHING
  RETURNING id
), lines AS (
  INSERT INTO shipment_line (shipment_id, origin_id, destination_id, origin_product_id, name, barcode, unit_price, sent_quantity)
  SELECT created.id, origin_id, destination_id, product_id, name, barcode, price, quantity FROM created CROSS JOIN demo
), events AS (
  INSERT INTO shipment_event (shipment_id, type, user_id)
  SELECT created.id, 'DISPATCHED', user_id FROM created CROSS JOIN demo
), discounted AS (
  UPDATE product SET stock = product.stock - demo.quantity
  FROM created CROSS JOIN demo WHERE product.id = demo.product_id
  RETURNING product.id, product.company_id, product.stock
)
INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, user_id, shipment_id)
SELECT discounted.id, discounted.company_id, 'SHIPMENT_DISPATCHED', -demo.quantity, discounted.stock, demo.user_id, created.id
FROM discounted CROSS JOIN demo CROSS JOIN created;
