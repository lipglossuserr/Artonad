-- DEV ONLY. Safe to run repeatedly. Passwords: coordinator123 / responder123.
-- Links are keyed by responder ID (responderN <-> responders.id = N), never by name.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

INSERT INTO app_user (name, username, password_hash, role)
VALUES ('Demo Coordinator', 'coordinator1', crypt('coordinator123', gen_salt('bf', 10)), 'COORDINATOR')
    ON CONFLICT (username) DO NOTHING;

INSERT INTO app_user (name, username, password_hash, role)
SELECT r.name, 'responder' || r.id, crypt('responder123', gen_salt('bf', 10)), 'RESPONDER'
FROM responders r
WHERE r.user_id IS NULL
    ON CONFLICT (username) DO NOTHING;

UPDATE responders r
SET user_id = u.user_id
    FROM app_user u
WHERE r.user_id IS NULL
  AND u.role = 'RESPONDER'
  AND u.username = 'responder' || r.id;

-- Responders seeded AFTER V6 ran have no capabilities yet: repeat the role-based backfill.
INSERT INTO responder_capability (responder_id, capability_code)
SELECT id, CASE role WHEN 'LIFEGUARD' THEN 'water_rescue' WHEN 'FIREFIGHTER' THEN 'firefighting' END
FROM responders
    ON CONFLICT DO NOTHING;

-- Check
SELECT r.id, r.name, r.role, r.available, u.username, string_agg(c.capability_code, ',') AS capabilities
FROM responders r
         LEFT JOIN app_user u ON u.user_id = r.user_id
         LEFT JOIN responder_capability c ON c.responder_id = r.id
GROUP BY r.id, u.username
ORDER BY r.id;