-- Demo data: the notice network of the distributor, with the kiosk as a member. The grocery stays
-- out, so there is someone to invite. Runs after R__demo_data.sql (Flyway orders them by name).
-- On a new database it runs before R__demo_products.sql, so the example notices show as new.

WITH created AS (
  INSERT INTO network (company_id, name)
  SELECT id, 'Avisos del Centro' FROM company WHERE cuit = '30710000014'
  ON CONFLICT (company_id) DO NOTHING
  RETURNING id, company_id
)
-- Only in a network created now, so a kiosk that was taken out does not come back. As when
-- accepting, the notices that are already there count as seen.
INSERT INTO network_member (network_id, company_id, status, since, last_seen_id)
SELECT created.id, member.id, 'ACTIVE', now(),
       (SELECT coalesce(max(id), 0) FROM catalog_change WHERE company_id = created.company_id)
FROM created JOIN company member ON member.cuit = '30710000022';
