-- A system's request type has a Turkish and an English name, at least one of them. Every system so far was named in
-- Turkish, so the name it has becomes the Turkish one, and an English reader still sees it through the fallback. The two
-- demo systems keep their shipped values: they get their English names here, as the seeder only creates missing systems.
ALTER TABLE connected_system RENAME COLUMN request_type TO request_type_tr;
ALTER TABLE connected_system ALTER COLUMN request_type_tr DROP NOT NULL;
ALTER TABLE connected_system ADD COLUMN request_type_en TEXT;
ALTER TABLE connected_system ADD CONSTRAINT connected_system_request_type_named
    CHECK (request_type_tr IS NOT NULL OR request_type_en IS NOT NULL);

UPDATE connected_system SET request_type_en = 'Mass announcement' WHERE id = '00000000-0000-0000-0000-0000000000a1';
UPDATE connected_system SET request_type_en = 'Price change' WHERE id = '00000000-0000-0000-0000-0000000000a2';
