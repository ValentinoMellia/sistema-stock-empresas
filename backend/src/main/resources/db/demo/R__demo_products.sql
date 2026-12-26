-- Demo products, loaded after the demo companies. Both companies have the water: same barcode, different code and name.

WITH demo AS (
  SELECT app_user.company_id, app_user.id AS user_id, product.code, product.name, product.barcode, product.stock
  FROM (VALUES
    ('operador@distribuidora.example', 'A-100', 'Agua mineral 500 ml', '2000000000015', 480),
    ('operador@distribuidora.example', 'J-200', 'Jugo de naranja 1 L', '2000000000022', 120),
    ('operador@distribuidora.example', 'P-300', 'Papas fritas 150 g',  '2000000000039', 0),
    ('admin@kiosco.example',           '001',   'Agua chica',          '2000000000015', 24),
    ('admin@kiosco.example',           '002',   'Caramelos sueltos',   NULL,            200)
  ) AS product (email, code, name, barcode, stock)
  JOIN app_user ON app_user.email = product.email
), created AS (
  INSERT INTO product (company_id, code, name, barcode, stock)
  SELECT company_id, code, name, barcode, stock FROM demo
  ON CONFLICT DO NOTHING
  RETURNING id, company_id, code, stock
)
-- Only for the products created now, so a second run adds no movement.
INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, user_id)
SELECT created.id, created.company_id, 'INITIAL_STOCK', created.stock, created.stock, demo.user_id
FROM created JOIN demo ON demo.company_id = created.company_id AND demo.code = created.code
WHERE created.stock > 0;
