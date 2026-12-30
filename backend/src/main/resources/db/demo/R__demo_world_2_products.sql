-- The demo world, part 2: products, their price changes and their manual stock movements, spread over the
-- last sixty days. Every company gets a slice of the same list, so the same barcode shows up in many of them.
-- Only the products created now get a history: a second run adds nothing, and a code or a barcode that is
-- already taken is left as it is.

DO $$
DECLARE
  demo record;
  new_id bigint;
  -- What was created now, one position for each product: the later steps only touch these.
  ids bigint[] := '{}';
  items int[] := '{}';
  operators bigint[] := '{}';
  supervisors bigint[] := '{}';
BEGIN
  -- The list every company takes from. Item 1 has the barcode of the water of the first demo products.
  FOR demo IN
  WITH item (item, barcode, name, price) AS (VALUES
    ( 1, '2000000000015', 'Agua mineral 500 ml',      850),
    ( 2, '2100000000027', 'Gaseosa cola 2,25 L',     2600),
    ( 3, '2100000000034', 'Yerba mate 1 kg',         4800),
    ( 4, '2100000000041', 'Azúcar 1 kg',             1300),
    ( 5, '2100000000058', 'Harina 000 1 kg',          950),
    ( 6, '2100000000065', 'Aceite de girasol 900 ml', 2900),
    ( 7, '2100000000072', 'Fideos tallarín 500 g',   1100),
    ( 8, '2100000000089', 'Arroz largo fino 1 kg',   1700),
    ( 9, '2100000000096', 'Galletitas dulces 300 g', 1500),
    (10, '2100000000102', 'Leche larga vida 1 L',    1400),
    (11, '2100000000119', 'Café molido 250 g',       5200),
    (12, '2100000000126', 'Sal fina 500 g',           600),
    (13, '2100000000133', 'Puré de tomate 520 g',     900),
    (14, '2100000000140', 'Atún en lata 170 g',      2100),
    (15, '2100000000157', 'Dulce de leche 400 g',    2400),
    (16, '2100000000164', 'Mermelada 454 g',         2200),
    (17, '2100000000171', 'Lavandina 1 L',            800),
    (18, '2100000000188', 'Detergente 750 ml',       1600),
    (19, '2100000000195', 'Jabón en polvo 800 g',    3400),
    (20, '2100000000201', 'Papel higiénico x4',      2000),
    (21, '2100000000218', 'Shampoo 400 ml',          3100),
    (22, '2100000000225', 'Pasta dental 90 g',       1800),
    (23, '2100000000232', 'Alfajor triple 70 g',      700),
    (24, '2100000000249', 'Chocolate 100 g',         2500)
  ),
  -- Which part of the list each company has, and the prefix of its codes.
  catalog (cuit, domain, prefix, first_item, last_item) AS (VALUES
    ('30710000014', 'distribuidora', 'D',  2, 13),
    ('30710000022', 'kiosco',        'K',  2,  7),
    ('30710000030', 'almacen',       'AL', 1,  8),
    ('30710000049', 'sur',           'S',  1, 15),
    ('30710000057', 'canada',        'C',  5, 19),
    ('30710000065', 'sierra',        'F', 10, 24),
    ('30710000073', 'almacen-sur',   'AS', 1,  8),
    ('30710000081', 'robles',        'R',  1,  8),
    ('30710000103', 'dona-clara',    'DC', 1,  8),
    ('30710000111', 'faro',          'EF', 1,  8),
    ('30710000138', 'plaza',         'PN', 1,  8),
    ('30710000146', 'tranquera',     'T',  1,  8)
  )
  SELECT c.id AS company_id, c.sells_to_companies AS sells, op.id AS operator_id, sup.id AS supervisor_id,
         item.item, item.barcode, item.name, catalog.prefix || '-' || lpad(item.item::text, 2, '0') AS code,
         -- One item of each eleven has no stock, one of each twelve no price, one of each six is not published.
         CASE WHEN item.item % 11 = 0 THEN 0 WHEN c.sells_to_companies THEN 500 ELSE 20 + item.item END AS stock,
         CASE WHEN item.item % 12 <> 0 THEN item.price END AS price,
         c.sells_to_companies AND item.item % 6 <> 0 AS published
  FROM catalog
  -- Only the accounts of the demo, in the company of the demo: a person may have taken one of those emails.
  JOIN company c ON c.cuit = catalog.cuit
  -- A small shop may have nobody but its administrator: they can do what a supervisor does.
  JOIN LATERAL (SELECT id FROM app_user
                WHERE company_id = c.id AND active
                  AND email IN ('supervisor@' || catalog.domain || '.example', 'admin@' || catalog.domain || '.example')
                ORDER BY role DESC LIMIT 1) AS sup ON true
  JOIN item ON item.item BETWEEN catalog.first_item AND catalog.last_item
  -- Where there are two active operators, they take turns. With none, the supervisor does it.
  JOIN LATERAL (SELECT id FROM app_user
                WHERE company_id = c.id AND active
                  AND email IN ('operador@' || catalog.domain || '.example', 'operador2@' || catalog.domain || '.example',
                                'supervisor@' || catalog.domain || '.example')
                ORDER BY role = 'OPERATOR' DESC, (email LIKE 'operador2@%') = (item.item % 2 = 0) DESC LIMIT 1) AS op ON true
  ORDER BY company_id, code
  LOOP
    INSERT INTO product (company_id, code, name, barcode, stock, price, published, version, created_at)
    VALUES (demo.company_id, demo.code, demo.name, demo.barcode, demo.stock, demo.price, demo.published,
            CASE WHEN demo.published THEN 1 ELSE 0 END, now() - interval '58 days')
    ON CONFLICT DO NOTHING
    RETURNING id INTO new_id;
    CONTINUE WHEN new_id IS NULL;
    ids := ids || new_id;
    items := items || demo.item;
    operators := operators || demo.operator_id;
    supervisors := supervisors || demo.supervisor_id;
    INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, user_id, created_at)
    SELECT id, company_id, 'INITIAL_STOCK', stock, stock, demo.operator_id, created_at
    FROM product WHERE id = new_id AND stock > 0;
  END LOOP;

  -- As in the application: first the price, which nobody else sees yet, and then the publication.
  INSERT INTO catalog_change (company_id, product_id, type, name, new_price, visible, user_id, created_at)
  SELECT p.company_id, p.id, step.type, p.name, p.price, step.type = 'PUBLISHED', n.operator_id,
         p.created_at + step.delay
  FROM unnest(ids, items, operators, supervisors) AS n (id, item, operator_id, supervisor_id) JOIN product p ON p.id = n.id
  CROSS JOIN (VALUES ('PRICE', interval '1 minute'), ('PUBLISHED', interval '1 hour')) AS step (type, delay)
  WHERE p.price IS NOT NULL AND (step.type = 'PRICE' OR p.published)
  ORDER BY step.delay, p.id;

  -- Manual movements: an entry, a sale over the counter and a correction of a count. Not on the items that part 4
  -- ships: its movements are written later, and what was left after each one has to follow the order of time.
  WITH move (remainder, type, quantity, days, reason) AS (VALUES
    (1, 'INBOUND',    50, 40, NULL),
    (2, 'OUTBOUND',   -7, 25, NULL),
    (3, 'CORRECTION', -3, 12, 'Conteo de estantes')
  ),
  done AS (
    UPDATE product p
    SET stock = p.stock + move.quantity, version = p.version + CASE WHEN move.type = 'CORRECTION' THEN 1 ELSE 0 END
    FROM unnest(ids, items, operators, supervisors) AS n (id, item, operator_id, supervisor_id) JOIN move ON move.remainder = n.item % 5
    WHERE p.id = n.id AND p.stock + move.quantity >= 0 AND p.stock > 0 AND n.item NOT IN (2, 4, 7, 9, 14, 16)
    RETURNING p.id, p.company_id, p.stock, move.type, move.quantity, move.reason,
              now() - make_interval(days => move.days) AS moved_at,
              CASE WHEN move.type = 'CORRECTION' THEN n.supervisor_id ELSE n.operator_id END AS user_id
  )
  INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, reason, request_key,
                              request_hash, user_id, created_at)
  SELECT id, company_id, type, quantity, stock, reason, gen_random_uuid(), repeat('0', 64), user_id, moved_at
  FROM done;

  -- Later price changes of the sellers: up, down, and a product taken out of the catalog.
  WITH step (remainder, days, factor) AS (VALUES (0, 20, 1.10), (3, 9, 0.95)),
  old AS (
    SELECT p.id, p.price, step.days, step.factor, n.operator_id
    FROM unnest(ids, items, operators, supervisors) AS n (id, item, operator_id, supervisor_id) JOIN product p ON p.id = n.id JOIN step ON step.remainder = n.item % 5
    JOIN company c ON c.id = p.company_id AND c.sells_to_companies
    WHERE p.price IS NOT NULL
  ),
  changed AS (
    UPDATE product p SET price = round(old.price * old.factor, 2), version = p.version + 1
    FROM old WHERE p.id = old.id
    RETURNING p.id, p.company_id, p.name, p.price, p.published, old.price AS old_price, old.days, old.operator_id
  )
  INSERT INTO catalog_change (company_id, product_id, type, name, old_price, new_price, visible, user_id, created_at)
  SELECT company_id, id, 'PRICE', name, old_price, price, published, operator_id, now() - make_interval(days => days)
  FROM changed ORDER BY days DESC, id;

  WITH withdrawn AS (
    UPDATE product p SET published = false, version = p.version + 1
    FROM unnest(ids, items, operators, supervisors) AS n (id, item, operator_id, supervisor_id) WHERE p.id = n.id AND n.item = 13 AND p.published
    RETURNING p.id, p.company_id, p.name, n.operator_id
  )
  INSERT INTO catalog_change (company_id, product_id, type, name, visible, user_id, created_at)
  SELECT company_id, id, 'WITHDRAWN', name, true, operator_id, now() - interval '5 days' FROM withdrawn ORDER BY id;
END $$;
