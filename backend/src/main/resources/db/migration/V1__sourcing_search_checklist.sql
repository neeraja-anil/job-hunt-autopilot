-- Daily search-link checklist (AD-21), owned by sourcing. One day per IST date; its links never change after
-- creation, only opened_at does.
create table sourcing_checklist_day (
    id         uuid        primary key,
    ist_date   date        not null unique,
    created_at timestamptz not null
);

create table sourcing_search_link (
    id        uuid        primary key,
    day_id    uuid        not null references sourcing_checklist_day (id),
    position  int         not null,
    site      text        not null,
    label     text        not null,
    url       text        not null,
    opened_at timestamptz null,
    unique (day_id, position)
);
