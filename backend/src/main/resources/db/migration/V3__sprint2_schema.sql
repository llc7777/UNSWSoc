CREATE TABLE society_links (
    society_id UUID NOT NULL REFERENCES societies(id),
    position INTEGER NOT NULL CHECK (position >= 0 AND position < 5),
    label VARCHAR(80) NOT NULL CHECK (btrim(label) <> ''),
    url VARCHAR(2048) NOT NULL,
    PRIMARY KEY (society_id, position)
);
