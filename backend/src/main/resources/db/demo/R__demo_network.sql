-- Demo data: the notice network of the distributor, with the kiosk as a member. The grocery stays
-- out, so there is someone to invite. Runs after R__demo_data.sql (Flyway orders them by name).

INSERT INTO network (company_id, name)
SELECT id, 'Avisos del Centro' FROM company WHERE cuit = '30710000014'
ON CONFLICT (company_id) DO NOTHING;

INSERT INTO network_member (network_id, company_id, status, since)
SELECT network.id, member.id, 'ACTIVE', now()
FROM network
JOIN company owner ON owner.id = network.company_id AND owner.cuit = '30710000014'
JOIN company member ON member.cuit = '30710000022'
ON CONFLICT (network_id, company_id) DO NOTHING;
