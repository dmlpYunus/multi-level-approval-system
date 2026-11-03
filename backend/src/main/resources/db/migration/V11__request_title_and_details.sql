-- Every request has a title and, optionally, labelled details, as its sender wrote them. Requests from before get
-- their subject as a title.
ALTER TABLE approval_request ADD COLUMN title TEXT;
UPDATE approval_request SET title = subject_type || ' ' || subject_id;
ALTER TABLE approval_request ALTER COLUMN title SET NOT NULL;

CREATE TABLE approval_detail (
    request_id   UUID    NOT NULL REFERENCES approval_request (id) ON DELETE CASCADE,
    position     INTEGER NOT NULL CHECK (position >= 0),
    detail_label TEXT    NOT NULL,
    detail_value TEXT    NOT NULL,
    PRIMARY KEY (request_id, position)
);
