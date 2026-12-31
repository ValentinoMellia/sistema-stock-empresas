-- Demo products, loaded after the demo companies. Both companies have the water: same barcode, different code and name.

WITH demo AS (
  SELECT app_user.company_id, app_user.id AS user_id, product.code, product.name, product.barcode, product.stock,
         product.price, product.published
  FROM (VALUES
    ('operador@distribuidora.example', 'A-100', 'Agua mineral 500 ml', '2000000000015', 480, 850.00,  true),
    ('operador@distribuidora.example', 'J-200', 'Jugo de naranja 1 L', '2000000000022', 120, 1900.00, true),
    ('operador@distribuidora.example', 'P-300', 'Papas fritas 150 g',  '2000000000039', 0,   2300.00, false),
    ('admin@kiosco.example',           '001',   'Agua chica',          '2000000000015', 24,  NULL,    false),
    ('admin@kiosco.example',           '002',   'Caramelos sueltos',   '2000000000046', 200, NULL,    false)
  ) AS product (email, code, name, barcode, stock, price, published)
  JOIN app_user ON app_user.email = product.email
), created AS (
  INSERT INTO product (company_id, code, name, barcode, stock, price, published)
  SELECT company_id, code, name, barcode, stock, price, published FROM demo
  ON CONFLICT DO NOTHING
  RETURNING id, company_id, code, name, stock, price, published
), movements AS (
  -- Only for the products created now, so a second run adds no movement and no notice.
  INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, user_id)
  SELECT created.id, created.company_id, 'INITIAL_STOCK', created.stock, created.stock, demo.user_id
  FROM created JOIN demo ON demo.company_id = created.company_id AND demo.code = created.code
  WHERE created.stock > 0
)
-- As in the application: first the price, which nobody else sees yet, and then the publication.
INSERT INTO catalog_change (company_id, product_id, type, name, new_price, visible, user_id)
SELECT created.company_id, created.id, notice.type, created.name, created.price, notice.type = 'PUBLISHED', demo.user_id
FROM created JOIN demo ON demo.company_id = created.company_id AND demo.code = created.code
CROSS JOIN (VALUES (1, 'PRICE'), (2, 'PUBLISHED')) AS notice (step, type)
WHERE created.price IS NOT NULL AND (notice.type = 'PRICE' OR created.published)
ORDER BY notice.step, created.code;
