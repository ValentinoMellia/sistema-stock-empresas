-- The demo world, part 4: shipments and their path, some of them of the purchases of part 3. Each row below is
-- one shipment and what happened next, one step a day. The block does in the database what the application does:
-- the stock that leaves and enters with its movements, the events and what was counted. The request key comes
-- from the number of the row, so a second run adds nothing.

DO $$
DECLARE
  demo record;
  line record;
  step text;
  key uuid;
  sender app_user;
  receiver app_user;
  bought bigint;
  new_id bigint;
  event_id bigint;
  target bigint;
  moment timestamptz;
  new_status text;
  free_code text;
  number int;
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
    SELECT rows.*, a.company_id AS sender_id, b.company_id AS receiver_id FROM (VALUES
      -- number, sender, receiver, purchase of part 3, products, quantity (both only without purchase), steps
      ( 1, 'sur',           'almacen-sur', 14,   NULL::text[],   NULL::int, '{receive}'::text[],          48),
      ( 2, 'sur',           'plaza',       NULL, '{S-04,S-07,S-09}',    10, '{receive}',                  28),
      ( 3, 'canada',        'robles',      15,   NULL,                NULL, '{differ,accept}',            42),
      ( 4, 'canada',        'faro',        NULL, '{C-07,C-09}',         10, '{differ,accept}',            30),
      ( 5, 'distribuidora', 'kiosco',      16,   NULL,                NULL, '{differ}',                   36),
      ( 6, 'sierra',        'almacen',     NULL, '{F-14}',               7, '{differ}',                   10),
      ( 7, 'sur',           'faro',        NULL, '{S-02}',               8, '{differ,refuse}',            26),
      ( 8, 'distribuidora', 'robles',      NULL, '{D-02}',               5, '{differ,refuse}',            13),
      ( 9, 'sierra',        'dona-clara',  17,   NULL,                NULL, '{reject}',                   30),
      (10, 'canada',        'plaza',       NULL, '{C-09}',              12, '{reject}',                   18),
      (11, 'sur',           'almacen',     18,   NULL,                NULL, '{}',                          6),
      (12, 'sierra',        'kiosco',      NULL, '{F-16}',               4, '{}',                          4),
      (13, 'sur',           'almacen',     NULL, '{S-02,S-04}',         20, '{receive}',                  55)
    ) AS rows (number, sender, receiver, purchase, codes, quantity, steps, days_ago)
    JOIN company_of a ON a.domain = rows.sender
    JOIN company_of b ON b.domain = rows.receiver
    ORDER BY days_ago DESC
  LOOP
    key := ('00000000-0000-4000-9000-' || lpad(demo.number::text, 12, '0'))::uuid;
    SELECT * INTO sender FROM app_user
      WHERE company_id = demo.sender_id AND active
        AND email IN ('operador@' || demo.sender || '.example', 'operador2@' || demo.sender || '.example',
                    'supervisor@' || demo.sender || '.example')
      ORDER BY role = 'OPERATOR' DESC, (email LIKE 'operador2@%') = (demo.number % 2 = 0) DESC LIMIT 1;
    SELECT * INTO receiver FROM app_user
      WHERE company_id = demo.receiver_id AND active
        AND email IN ('operador@' || demo.receiver || '.example', 'operador2@' || demo.receiver || '.example',
                    'supervisor@' || demo.receiver || '.example')
      ORDER BY role = 'OPERATOR' DESC, (email LIKE 'operador2@%') = (demo.number % 2 = 0) DESC LIMIT 1;
    CONTINUE WHEN sender.id IS NULL OR receiver.id IS NULL
      OR EXISTS (SELECT 1 FROM shipment WHERE origin_id = sender.company_id AND request_key = key);

    bought := NULL;
    IF demo.purchase IS NOT NULL THEN
      SELECT id INTO bought FROM purchase WHERE buyer_id = receiver.company_id AND status = 'ACCEPTED'
        AND request_key = ('00000000-0000-4000-9000-' || lpad(demo.purchase::text, 12, '0'))::uuid;
      CONTINUE WHEN bought IS NULL;
    ELSE
      CONTINUE WHEN (SELECT count(*) FROM product WHERE company_id = sender.company_id AND code = ANY (demo.codes)
          AND created_at < now() - interval '57 days'
          AND barcode IS NOT NULL AND stock - reserved >= demo.quantity) < cardinality(demo.codes);
    END IF;
    -- What arrives would enter a product of a person with that barcode: then the row is left out.
    CONTINUE WHEN demo.steps && '{receive,accept}'::text[] AND EXISTS (
      SELECT 1 FROM product theirs JOIN product sent ON sent.barcode = theirs.barcode
      WHERE theirs.company_id = receiver.company_id AND theirs.created_at >= now() - interval '57 days'
        AND sent.company_id = sender.company_id
        AND (sent.code = ANY (demo.codes) OR sent.id IN (SELECT product_id FROM purchase_line WHERE purchase_id = bought)));

    moment := now() - make_interval(days => demo.days_ago);
    INSERT INTO shipment (origin_id, destination_id, status, request_key, request_hash, created_at, purchase_id)
    VALUES (sender.company_id, receiver.company_id, 'IN_TRANSIT', key, repeat('0', 64), moment, bought)
    RETURNING id INTO new_id;
    -- What leaves: the accepted lines of the purchase at their price, or the products of the row at today's.
    INSERT INTO shipment_line (shipment_id, origin_id, destination_id, origin_product_id, name, barcode, unit_price,
                               sent_quantity)
    SELECT new_id, sender.company_id, receiver.company_id, p.id, p.name, p.barcode,
           coalesce(l.unit_price, p.price), coalesce(l.accepted_quantity, demo.quantity)
    FROM product p LEFT JOIN purchase_line l ON l.purchase_id = bought AND l.product_id = p.id
    WHERE p.company_id = sender.company_id
      AND (l.accepted_quantity > 0 OR bought IS NULL AND p.code = ANY (demo.codes))
    ORDER BY p.code;
    FOR line IN SELECT * FROM shipment_line WHERE shipment_id = new_id ORDER BY id LOOP
      UPDATE product SET stock = stock - line.sent_quantity,
        reserved = reserved - CASE WHEN bought IS NULL THEN 0 ELSE line.sent_quantity END
      WHERE id = line.origin_product_id;
      INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, user_id, shipment_id,
                                  created_at)
      SELECT id, company_id, 'SHIPMENT_DISPATCHED', -line.sent_quantity, stock, sender.id, new_id, moment
      FROM product WHERE id = line.origin_product_id;
    END LOOP;
    INSERT INTO shipment_event (shipment_id, type, user_id, created_at) VALUES (new_id, 'DISPATCHED', sender.id, moment);
    IF bought IS NOT NULL THEN
      UPDATE purchase SET status = 'DISPATCHED', version = version + 1 WHERE id = bought;
      INSERT INTO purchase_event (purchase_id, type, user_id, created_at)
      VALUES (bought, 'DISPATCHED', sender.id, moment);
    END IF;

    FOREACH step IN ARRAY demo.steps LOOP
      moment := moment + interval '1 day';
      new_status := CASE step WHEN 'receive' THEN 'RECEIVED' WHEN 'accept' THEN 'RECEIVED'
        WHEN 'differ' THEN 'WITH_DIFFERENCES' WHEN 'reject' THEN 'REJECTED' ELSE 'IN_TRANSIT' END;

      -- Counting: with 'differ', two units of the first product are missing.
      IF step IN ('receive', 'differ') THEN
        UPDATE shipment_line SET received_quantity = sent_quantity, difference_reason = NULL WHERE shipment_id = new_id;
        IF step = 'differ' THEN
          UPDATE shipment_line SET received_quantity = sent_quantity - 2, difference_reason = 'MISSING'
          WHERE id = (SELECT min(id) FROM shipment_line WHERE shipment_id = new_id);
        END IF;
      END IF;

      INSERT INTO shipment_event (shipment_id, type, user_id, reason, created_at)
      VALUES (new_id,
        CASE step WHEN 'receive' THEN 'RECEIVED' WHEN 'differ' THEN 'COUNTED_WITH_DIFFERENCES'
          WHEN 'accept' THEN 'DIFFERENCE_ACCEPTED' WHEN 'refuse' THEN 'DIFFERENCE_REJECTED' ELSE 'REJECTED' END,
        CASE WHEN step IN ('accept', 'refuse') THEN sender.id ELSE receiver.id END,
        CASE step WHEN 'refuse' THEN 'Salió todo completo de acá' WHEN 'reject' THEN 'No era lo que pedimos' END,
        moment)
      RETURNING id INTO event_id;
      IF step IN ('receive', 'differ') THEN
        INSERT INTO shipment_count (event_id, line_id, shipment_id, quantity, reason)
        SELECT event_id, id, new_id, received_quantity, difference_reason FROM shipment_line WHERE shipment_id = new_id;
      END IF;

      -- What arrived enters the receiver: on their product with that barcode, or on a new one.
      IF step IN ('receive', 'accept') THEN
        FOR line IN SELECT * FROM shipment_line WHERE shipment_id = new_id AND received_quantity > 0
                    ORDER BY barcode LOOP
          SELECT id INTO target FROM product WHERE company_id = receiver.company_id AND barcode = line.barcode;
          IF target IS NULL THEN
            number := 1;
            LOOP
              free_code := 'AUTO-' || lpad(number::text, 4, '0');
              EXIT WHEN NOT EXISTS (SELECT 1 FROM product WHERE company_id = receiver.company_id AND code = free_code);
              number := number + 1;
            END LOOP;
            INSERT INTO product (company_id, code, name, barcode, created_at)
            VALUES (receiver.company_id, free_code, line.name, line.barcode, moment) RETURNING id INTO target;
          END IF;
          UPDATE product SET stock = stock + line.received_quantity WHERE id = target;
          UPDATE shipment_line SET destination_product_id = target WHERE id = line.id;
          INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, user_id, shipment_id,
                                      created_at)
          SELECT id, company_id, 'SHIPMENT_RECEIVED', line.received_quantity, stock,
                 CASE step WHEN 'accept' THEN sender.id ELSE receiver.id END, new_id, moment
          FROM product WHERE id = target;
        END LOOP;
      END IF;

      -- What goes back to the sender: all of it if rejected, what is missing if the difference is accepted.
      IF step IN ('reject', 'accept') THEN
        FOR line IN SELECT origin_product_id,
                      sent_quantity - CASE step WHEN 'accept' THEN received_quantity ELSE 0 END AS units
                    FROM shipment_line WHERE shipment_id = new_id LOOP
          CONTINUE WHEN line.units = 0;
          UPDATE product SET stock = stock + line.units WHERE id = line.origin_product_id;
          INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, user_id, shipment_id,
                                      created_at)
          SELECT id, company_id, 'SHIPMENT_RETURNED', line.units, stock,
                 CASE step WHEN 'accept' THEN sender.id ELSE receiver.id END, new_id, moment
          FROM product WHERE id = line.origin_product_id;
        END LOOP;
      END IF;

      UPDATE shipment SET status = new_status, version = version + 1 WHERE id = new_id;
    END LOOP;
  END LOOP;
END $$;
