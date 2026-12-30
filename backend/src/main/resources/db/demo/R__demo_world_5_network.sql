-- The demo world, part 5: a second notice network, of the wholesaler, and more companies in the one of the
-- distributor. Between the two there are members in every status. Some members have seen part of the notices, so
-- there are old ones and new ones. Members are added only when the second network is created now, so a company
-- that was taken out does not come back.

WITH created AS (
  INSERT INTO network (company_id, name, created_at)
  SELECT company_id, 'Red La Cañada', now() - interval '50 days'
  FROM app_user WHERE email = 'admin@canada.example'
  ON CONFLICT (company_id) DO NOTHING
  RETURNING id, company_id
),
networks AS (
  SELECT id, company_id, 'canada' AS owner FROM created
  UNION ALL
  SELECT n.id, n.company_id, 'distribuidora'
  FROM created, network n JOIN app_user u ON u.company_id = n.company_id AND u.email = 'admin@distribuidora.example'
),
-- seen: how many of the oldest notices of the owner the member has already seen.
member (owner, domain, status, days_ago, seen) AS (VALUES
  ('canada',        'kiosco',      'ACTIVE',   40, 8),
  ('canada',        'almacen-sur', 'ACTIVE',   40, 1000),
  ('canada',        'robles',      'ACTIVE',   30, 0),
  ('canada',        'dona-clara',  'INVITED',   3, 0),
  ('canada',        'faro',        'REJECTED', 35, 0),
  ('canada',        'plaza',       'LEFT',     45, 0),
  ('distribuidora', 'almacen-sur', 'ACTIVE',    0, 5),
  ('distribuidora', 'robles',      'INVITED',   0, 0),
  ('distribuidora', 'faro',        'LEFT',      0, 0),
  ('distribuidora', 'plaza',       'REJECTED',  0, 0)
)
INSERT INTO network_member (network_id, company_id, status, invited_at, since, last_seen_id)
SELECT networks.id, u.company_id, member.status, now() - make_interval(days => member.days_ago),
       CASE WHEN member.status = 'ACTIVE' THEN now() - make_interval(days => member.days_ago) END,
       coalesce((SELECT max(id) FROM (SELECT id FROM catalog_change WHERE company_id = networks.company_id
                                      ORDER BY id LIMIT member.seen) AS oldest), 0)
FROM member
JOIN networks ON networks.owner = member.owner
JOIN app_user u ON u.email = 'admin@' || member.domain || '.example'
ON CONFLICT DO NOTHING;
