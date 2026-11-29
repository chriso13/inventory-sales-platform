-- Head office users choose a working branch (null = All branches). It is kept across refresh-token rotation.
ALTER TABLE refresh_tokens ADD COLUMN working_branch_id UUID;
