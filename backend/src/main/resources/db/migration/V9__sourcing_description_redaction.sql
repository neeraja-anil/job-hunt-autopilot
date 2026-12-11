-- sourcing: when the contacts retention job last redacted the contact details (emails, phones) in the description
-- (the user's 90-day DPDP decision). null: never. The job redacts each old posting's description once.
alter table sourcing_posting add column description_redacted_at timestamptz null;
