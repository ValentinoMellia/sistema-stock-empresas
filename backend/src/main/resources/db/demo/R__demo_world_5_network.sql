-- The demo world, part 5: a second notice network, of the wholesaler, and more companies in the one of the
-- distributor. Between the two there are members in every status. Some members have seen part of the notices, so
-- there are old ones and new ones. Members are added only when the second network is created now, so a company
-- that was taken out does not come back.

WITH created AS (
  INSERT INTO network (company_id, name, created_at)
  SELECT company_id, 'Red La Cañada', now() - interval '50 days'
  FROM app_user u JOIN company c ON c.id = u.company_id AND c.cuit = '30710000057'
  WHERE u.email = 'admin@canada.example'
  ON CONFLICT (company_id) DO NOTHING
  RETURNING id, company_id
),
networks AS (
  SELECT id, company_id, 'canada' AS owner FROM created
  UNION ALL
  SELECT n.id, n.company_id, 'distribuidora'
  FROM created, network n
  JOIN company c ON c.id = n.company_id AND c.cuit = '30710000014'
),
-- As when accepting in the application, a member has seen the notices that were there when it joined.
member (owner, domain, cuit, status, days_ago) AS (VALUES
  ('canada',        'kiosco',      '30710000022', 'ACTIVE',   40),
  ('canada',        'almacen-sur', '30710000073', 'ACTIVE',   40),
  ('canada',        'robles',      '30710000081', 'ACTIVE',   30),
  ('canada',        'dona-clara',  '30710000103', 'INVITED',   3),
  ('canada',        'faro',        '30710000111', 'REJECTED', 35),
  ('canada',        'plaza',       '30710000138', 'LEFT',     45),
  ('distribuidora', 'almacen-sur', '30710000073', 'ACTIVE',    0),
  ('distribuidora', 'robles',      '30710000081', 'INVITED',   0),
  ('distribuidora', 'faro',        '30710000111', 'LEFT',      0),
  ('distribuidora', 'plaza',       '30710000138', 'REJECTED',  0)
)
INSERT INTO network_member (network_id, company_id, status, invited_at, since, last_seen_id)
SELECT networks.id, u.company_id, member.status, now() - make_interval(days => member.days_ago),
       CASE WHEN member.status = 'ACTIVE' THEN now() - make_interval(days => member.days_ago) END,
       coalesce((SELECT max(id) FROM catalog_change
                 WHERE member.status IN ('ACTIVE', 'LEFT') AND company_id = networks.company_id
                   AND created_at <= now() - make_interval(days => member.days_ago)), 0)
FROM member
JOIN networks ON networks.owner = member.owner
JOIN company joined ON joined.cuit = member.cuit
JOIN app_user u ON u.company_id = joined.id AND u.email = 'admin@' || member.domain || '.example'
ON CONFLICT DO NOTHING;
