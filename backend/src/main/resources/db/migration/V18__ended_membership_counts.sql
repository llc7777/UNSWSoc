-- H18CBANANA-71: what is kept once an ended membership has been removed. Only a count per society and the year
-- the membership ended, as the client asked ("only counts"). Nothing here identifies a person.
CREATE TABLE ended_membership_counts (
    society_id UUID NOT NULL REFERENCES societies(id),
    ended_year INTEGER NOT NULL CHECK (ended_year BETWEEN 2000 AND 9999),
    ended_count BIGINT NOT NULL CHECK (ended_count > 0),
    PRIMARY KEY (society_id, ended_year)
);
