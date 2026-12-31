-- Demo data, loaded only with the "demo" profile. Passwords are public demo values: "demo-password-2026".

-- Accounts with the public password go only into a company that this run created. A CUIT that a person
-- registered gets nobody.
WITH created AS (
  INSERT INTO company (name, cuit, type, sells_to_companies, delivers) VALUES
    ('Distribuidora del Centro', '30710000014', 'DISTRIBUTOR', true,  true),
    ('Kiosco La Esquina',        '30710000022', 'RETAILER',    false, false),
    ('Almacén Don Pepe',         '30710000030', 'RETAILER',    false, false)
  ON CONFLICT (cuit) DO NOTHING
  RETURNING id, cuit
)
INSERT INTO app_user (company_id, name, email, phone, role, password_hash, email_confirmed_at, two_factor)
SELECT created.id, demo.name, demo.email, demo.phone, demo.role, demo.password_hash, now(), demo.two_factor
FROM (VALUES
  ('30710000014', 'Lucía Ejemplo', 'admin@distribuidora.example', '3510000001', 'ADMIN',
   '{bcrypt}$2a$10$qSPdVFW0TLQb/5i/HKJ89OqqUo/4Rorq.7S9AinNc0a55p//ae/wG', false),
  ('30710000014', 'Martín Ficticio', 'supervisor@distribuidora.example', '3510000002', 'SUPERVISOR',
   '{bcrypt}$2a$10$ZqrUI9sGPaZQ7553R49M7eQwOomyG0Y6BzdWAifQ63EkL6tSQO3Zu', false),
  ('30710000014', 'Carla Muestra', 'operador@distribuidora.example', '3510000003', 'OPERATOR',
   '{bcrypt}$2a$10$1RiNWHQ3iGVFZst73OlR0elE1TsnzaDdhf0geCGMK/vCcIq8DlvY6', false),
  ('30710000022', 'Pedro Prueba', 'admin@kiosco.example', '3510000004', 'ADMIN',
   '{bcrypt}$2a$10$uu0AeRDu.KM25Ts5wRRGdecu1XDXzkwiyRKFhHV8Ity07uMXkUSL.', false),
  ('30710000030', 'Rosa Inventada', 'admin@almacen.example', '3510000005', 'ADMIN',
   '{bcrypt}$2a$10$ZLQhwEQ6S8GV1zjaLd9Sr.WRMl69vltuWAPPTQQDfd.E0eMll9MKS', false),
  -- The only one with two factor on: the code arrives at the demo mailbox.
  ('30710000014', 'Dora Demo', 'codigo@distribuidora.example', '3510000006', 'OPERATOR',
   '{bcrypt}$2a$10$Jqmld1A0eD/bRst1Q9ZTxeaJB3d7AsHg5aT2GeQp6WxM586CjpqEK', true)
) AS demo (cuit, name, email, phone, role, password_hash, two_factor)
JOIN created ON created.cuit = demo.cuit
ON CONFLICT (email) DO NOTHING;
