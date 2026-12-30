-- The demo world, part 3: purchases and their path. Each row below is one purchase: who asks whom for what,
-- and what happened next, one action every five hours. The block does in the database what the application does
-- on each action: the status, the event, and the units the supplier keeps apart while the purchase is accepted or
-- adjusted. Part 4 sends some of the accepted ones. The request key comes from the number of the row, so a
-- second run adds nothing. A row that cannot happen any more (a product not for sale, not enough stock) is left out.
-- It only uses the products of part 2, dated 58 days back: the application never dates a product in the past, so
-- one that a person created is newer, and its row is left out.

DO $$
DECLARE
  demo record;
  action text;
  key uuid;
  buyer app_user;
  supplier app_user;
  new_id bigint;
  moment timestamptz;
  old_status text;
  new_status text;
  events int;
BEGIN
  -- Each row is done by an operator of each company or, where the operator was deactivated, by the supervisor.
  FOR demo IN
    WITH company_of (domain, company_id) AS (
      SELECT map.domain, c.id FROM (VALUES
        ('distribuidora', '30710000014'),
        ('kiosco', '30710000022'),
        ('almacen', '30710000030'),
        ('sur', '30710000049'),
        ('canada', '30710000057'),
        ('sierra', '30710000065'),
        ('almacen-sur', '30710000073'),
        ('robles', '30710000081'),
        ('dona-clara', '30710000103'),
        ('faro', '30710000111'),
        ('plaza', '30710000138'),
        ('tranquera', '30710000146')
      ) AS map (domain, cuit) JOIN company c ON c.cuit = map.cuit
    )
    SELECT rows.*, a.company_id AS buyer_id, b.company_id AS supplier_id FROM (VALUES
      ( 1, 'almacen-sur',   'sur',           '{S-02,S-04}'::text[], 10, '{}'::text[],                     3),
      ( 2, 'robles',        'canada',        '{C-07,C-09}',          8, '{}',                             2),
      ( 3, 'faro',          'sierra',        '{F-14,F-16}',         12, '{adjust}',                       4),
      ( 4, 'plaza',         'distribuidora', '{D-02,D-04}',          6, '{adjust}',                       6),
      ( 5, 'dona-clara',    'sur',           '{S-02,S-07}',         10, '{accept}',                       5),
      ( 6, 'almacen',       'canada',        '{C-09,C-14}',          5, '{accept}',                       7),
      ( 7, 'robles',        'sur',           '{S-04}',              15, '{accept,hold}',                  9),
      ( 8, 'kiosco',        'distribuidora', '{D-07}',              12, '{accept,hold}',                 11),
      ( 9, 'faro',          'canada',        '{C-07}',               4, '{reject}',                      15),
      (10, 'almacen-sur',   'sierra',        '{F-19}',               5, '{reject}',                      34),
      (11, 'plaza',         'sur',           '{S-07}',               3, '{cancel}',                      21),
      (12, 'dona-clara',    'distribuidora', '{D-02}',               8, '{accept,supplier-cancel}',      44),
      -- The buyer is suspended: the purchase stays accepted and nobody can move it.
      (13, 'tranquera',     'distribuidora', '{D-02,D-07}',          6, '{accept}',                      10),
      -- Sent in part 4.
      (14, 'almacen-sur',   'sur',           '{S-02,S-04,S-07}',    10, '{accept}',                      50),
      (15, 'robles',        'canada',        '{C-07,C-09}',          8, '{adjust,confirm}',              45),
      (16, 'kiosco',        'distribuidora', '{D-02,D-04}',         10, '{modify,accept}',               38),
      (17, 'dona-clara',    'sierra',        '{F-14}',               9, '{accept,hold,modify,accept}',   33),
      (18, 'almacen',       'sur',           '{S-02}',               6, '{accept}',                       8)
    ) AS rows (number, buyer, supplier, codes, quantity, actions, days_ago)
    JOIN company_of a ON a.domain = rows.buyer
    JOIN company_of b ON b.domain = rows.supplier
    ORDER BY days_ago DESC
  LOOP
    key := ('00000000-0000-4000-9000-' || lpad(demo.number::text, 12, '0'))::uuid;
    SELECT * INTO buyer FROM app_user
      WHERE company_id = demo.buyer_id AND active
        AND email IN ('operador@' || demo.buyer || '.example', 'operador2@' || demo.buyer || '.example',
                    'supervisor@' || demo.buyer || '.example')
      ORDER BY role = 'OPERATOR' DESC, (email LIKE 'operador2@%') = (demo.number % 2 = 0) DESC LIMIT 1;
    SELECT * INTO supplier FROM app_user
      WHERE company_id = demo.supplier_id AND active
        AND email IN ('operador@' || demo.supplier || '.example', 'operador2@' || demo.supplier || '.example',
                    'supervisor@' || demo.supplier || '.example')
      ORDER BY role = 'OPERATOR' DESC, (email LIKE 'operador2@%') = (demo.number % 2 = 0) DESC LIMIT 1;
    CONTINUE WHEN buyer.id IS NULL OR supplier.id IS NULL
      OR EXISTS (SELECT 1 FROM purchase WHERE buyer_id = buyer.company_id AND request_key = key)
      OR (SELECT count(*) FROM product WHERE company_id = supplier.company_id AND code = ANY (demo.codes)
            AND created_at < now() - interval '57 days' AND published
            -- A modification asks for two units more.
            AND stock - reserved >= demo.quantity + CASE WHEN 'modify' = ANY (demo.actions) THEN 2 ELSE 0 END)
          < cardinality(demo.codes);

    moment := now() - make_interval(days => demo.days_ago);
    INSERT INTO purchase (buyer_id, supplier_id, status, request_key, request_hash, created_at)
    VALUES (buyer.company_id, supplier.company_id, 'SENT', key, repeat('0', 64), moment)
    RETURNING id INTO new_id;
    INSERT INTO purchase_line (purchase_id, supplier_id, product_id, name, barcode, unit_price, requested_quantity)
    SELECT new_id, supplier.company_id, id, name, barcode, price, demo.quantity
    FROM product WHERE company_id = supplier.company_id AND code = ANY (demo.codes) ORDER BY code;
    INSERT INTO purchase_event (purchase_id, type, user_id, created_at) VALUES (new_id, 'SENT', buyer.id, moment);

    FOREACH action IN ARRAY demo.actions LOOP
      moment := moment + interval '5 hours';
      SELECT status INTO old_status FROM purchase WHERE id = new_id;
      new_status := CASE action
        WHEN 'accept' THEN 'ACCEPTED' WHEN 'confirm' THEN 'ACCEPTED' WHEN 'adjust' THEN 'ADJUSTED'
        WHEN 'reject' THEN 'REJECTED' WHEN 'hold' THEN 'ON_HOLD' WHEN 'modify' THEN 'SENT'
        ELSE 'CANCELLED' END;

      -- What was accepted goes back to available before the lines change.
      IF old_status IN ('ACCEPTED', 'ADJUSTED') AND new_status NOT IN ('ACCEPTED', 'ADJUSTED') THEN
        UPDATE product p SET reserved = p.reserved - l.accepted_quantity
        FROM purchase_line l WHERE l.purchase_id = new_id AND l.product_id = p.id;
      END IF;
      UPDATE purchase_line l SET
        accepted_quantity = CASE action WHEN 'accept' THEN requested_quantity
                                        WHEN 'adjust' THEN (requested_quantity + 1) / 2
                                        WHEN 'hold' THEN NULL
                                        WHEN 'modify' THEN NULL
                                        ELSE accepted_quantity END,
        requested_quantity = requested_quantity + CASE action WHEN 'modify' THEN 2 ELSE 0 END
      WHERE l.purchase_id = new_id;
      IF new_status IN ('ACCEPTED', 'ADJUSTED') AND old_status NOT IN ('ACCEPTED', 'ADJUSTED') THEN
        UPDATE product p SET reserved = p.reserved + l.accepted_quantity
        FROM purchase_line l WHERE l.purchase_id = new_id AND l.product_id = p.id;
      END IF;

      UPDATE purchase SET status = new_status WHERE id = new_id;
      INSERT INTO purchase_event (purchase_id, type, user_id, reason, created_at)
      VALUES (new_id,
        CASE action WHEN 'accept' THEN 'ACCEPTED' WHEN 'confirm' THEN 'ADJUSTMENT_CONFIRMED'
                    WHEN 'adjust' THEN 'ADJUSTED' WHEN 'reject' THEN 'REJECTED' WHEN 'hold' THEN 'PUT_ON_HOLD'
                    WHEN 'modify' THEN 'MODIFIED' ELSE 'CANCELLED' END,
        CASE WHEN action IN ('confirm', 'modify', 'cancel') THEN buyer.id ELSE supplier.id END,
        CASE action WHEN 'reject' THEN 'No llegamos con ese pedido' WHEN 'hold' THEN 'Falta mercadería, ¿lo cambiás?'
                    WHEN 'cancel' THEN 'Ya no lo necesitamos' WHEN 'supplier-cancel' THEN 'No podemos entregarlo' END,
        moment);
    END LOOP;

    -- One version for each change after the first one, as the application counts them.
    SELECT count(*) INTO events FROM purchase_event e WHERE e.purchase_id = new_id;
    UPDATE purchase SET version = events - 1 WHERE id = new_id;
  END LOOP;
END $$;
