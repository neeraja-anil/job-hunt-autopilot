-- Runs once, when the Postgres volume is first initialised. The `dev` profile uses this separate database
-- so development never touches the daily (`local`) data.
CREATE DATABASE jobhunt_dev OWNER jobhunt;
