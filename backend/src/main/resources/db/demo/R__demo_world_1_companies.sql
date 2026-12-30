-- The demo world, part 1: nine more companies and thirty-four more people, over the three companies and six
-- people of R__demo_data.sql (Flyway orders the files by name). Everyone has the password of the other demo
-- accounts. A second run adds nothing.

WITH created AS (
INSERT INTO company (name, cuit, type, sells_to_companies, delivers, suspended_at, suspension_reason, created_at)
SELECT name, cuit, type, sells, delivers,
       CASE WHEN reason IS NOT NULL THEN now() - interval '2 days' END, reason, now() - interval '65 days'
FROM (VALUES
  ('Distribuidora del Sur',  '30710000049', 'DISTRIBUTOR',    true,  true,  NULL),
  ('Mayorista La Cañada',    '30710000057', 'SUBDISTRIBUTOR', true,  true,  NULL),
  ('Fábrica Sierra Alta',    '30710000065', 'MANUFACTURER',   true,  false, NULL),
  ('Almacén del Sur',        '30710000073', 'RETAILER',       false, false, NULL),
  ('Minimercado Los Robles', '30710000081', 'RETAILER',       false, false, NULL),
  ('Despensa Doña Clara',    '30710000103', 'RETAILER',       false, false, NULL),
  ('Autoservicio El Faro',   '30710000111', 'RETAILER',       false, false, NULL),
  ('Kiosco Plaza Norte',     '30710000138', 'RETAILER',       false, false, NULL),
  ('Almacén La Tranquera',   '30710000146', 'RETAILER',       false, false, 'Cuenta suspendida de ejemplo')
) AS demo (name, cuit, type, sells, delivers, reason)
ON CONFLICT (cuit) DO NOTHING
RETURNING id, cuit
),
-- Accounts with the public password go only into companies of the demo: the ones created now, and the three of
-- R__demo_data.sql. A CUIT that a person registered gets nobody.
company_of_the_demo AS (
  SELECT id, cuit FROM created
  UNION ALL
  SELECT c.id, c.cuit FROM company c JOIN app_user u ON u.company_id = c.id
  WHERE (c.cuit, u.email) IN (('30710000014', 'admin@distribuidora.example'),
                              ('30710000022', 'admin@kiosco.example'), ('30710000030', 'admin@almacen.example'))
)

-- The email is <account>@<domain>.example. The last column says if the person still works there.
INSERT INTO app_user (company_id, name, email, phone, role, password_hash, email_confirmed_at, active, created_at)
SELECT c.id, demo.name, demo.account || '@' || demo.domain || '.example', '3510000100', demo.role,
       '{bcrypt}$2a$10$qSPdVFW0TLQb/5i/HKJ89OqqUo/4Rorq.7S9AinNc0a55p//ae/wG',
       now() - interval '65 days', demo.active, now() - interval '65 days'
FROM (VALUES
  ('30710000014', 'distribuidora', 'operador2',  'Nicolás Ejemplo',  'OPERATOR',   true),
  ('30710000022', 'kiosco',        'supervisor', 'Sofía Prueba',     'SUPERVISOR', true),
  ('30710000022', 'kiosco',        'operador',   'Tomás Prueba',     'OPERATOR',   true),
  ('30710000030', 'almacen',       'operador',   'Julia Inventada',  'OPERATOR',   true),
  ('30710000049', 'sur',           'admin',      'Andrés Ficticio',  'ADMIN',      true),
  ('30710000049', 'sur',           'supervisor', 'Belén Muestra',    'SUPERVISOR', true),
  ('30710000049', 'sur',           'operador',   'Cristian Ejemplo', 'OPERATOR',   true),
  ('30710000049', 'sur',           'operador2',  'Daniela Prueba',   'OPERATOR',   true),
  ('30710000057', 'canada',        'admin',      'Esteban Muestra',  'ADMIN',      true),
  ('30710000057', 'canada',        'supervisor', 'Florencia Demo',   'SUPERVISOR', true),
  ('30710000057', 'canada',        'operador',   'Gastón Ficticio',  'OPERATOR',   true),
  ('30710000057', 'canada',        'operador2',  'Helena Ejemplo',   'OPERATOR',   false),
  ('30710000065', 'sierra',        'admin',      'Ignacio Demo',     'ADMIN',      true),
  ('30710000065', 'sierra',        'supervisor', 'Jimena Prueba',    'SUPERVISOR', true),
  ('30710000065', 'sierra',        'operador',   'Kevin Muestra',    'OPERATOR',   true),
  ('30710000065', 'sierra',        'operador2',  'Laura Inventada',  'OPERATOR',   true),
  ('30710000073', 'almacen-sur',   'admin',      'Mariano Ejemplo',  'ADMIN',      true),
  ('30710000073', 'almacen-sur',   'supervisor', 'Natalia Ficticia', 'SUPERVISOR', true),
  ('30710000073', 'almacen-sur',   'operador',   'Omar Prueba',      'OPERATOR',   true),
  ('30710000081', 'robles',        'admin',      'Paula Muestra',    'ADMIN',      true),
  ('30710000081', 'robles',        'supervisor', 'Ramiro Demo',      'SUPERVISOR', true),
  ('30710000081', 'robles',        'operador',   'Silvia Ejemplo',   'OPERATOR',   true),
  ('30710000103', 'dona-clara',    'admin',      'Clara Ficticia',   'ADMIN',      true),
  ('30710000103', 'dona-clara',    'supervisor', 'Ulises Prueba',    'SUPERVISOR', true),
  ('30710000103', 'dona-clara',    'operador',   'Valeria Muestra',  'OPERATOR',   true),
  ('30710000111', 'faro',          'admin',      'Walter Demo',      'ADMIN',      true),
  ('30710000111', 'faro',          'supervisor', 'Ximena Ejemplo',   'SUPERVISOR', true),
  ('30710000111', 'faro',          'operador',   'Yamila Ficticia',  'OPERATOR',   false),
  ('30710000138', 'plaza',         'admin',      'Zoe Prueba',       'ADMIN',      true),
  ('30710000138', 'plaza',         'supervisor', 'Bruno Muestra',    'SUPERVISOR', true),
  ('30710000138', 'plaza',         'operador',   'Camila Demo',      'OPERATOR',   true),
  ('30710000146', 'tranquera',     'admin',      'Diego Ejemplo',    'ADMIN',      true),
  ('30710000146', 'tranquera',     'supervisor', 'Elena Ficticia',   'SUPERVISOR', true),
  ('30710000146', 'tranquera',     'operador',   'Fabián Prueba',    'OPERATOR',   true)
) AS demo (cuit, domain, account, name, role, active)
JOIN company_of_the_demo c ON c.cuit = demo.cuit
ON CONFLICT (email) DO NOTHING;

-- One invitation that nobody has accepted yet. The hash is of a random value: no link opens it, and no code in
-- this repository can. To try accepting one, invite somebody again from the screen.
INSERT INTO user_invitation (company_id, email, role, token_hash, invited_by, expires_at)
SELECT u.company_id, 'nuevo@sur.example', 'OPERATOR',
       encode(sha256(convert_to(gen_random_uuid()::text || gen_random_uuid()::text, 'UTF8')), 'hex'),
       u.id, now() + interval '48 hours'
FROM app_user u JOIN company c ON c.id = u.company_id AND c.cuit = '30710000049'
WHERE u.email = 'admin@sur.example'
ON CONFLICT DO NOTHING;
