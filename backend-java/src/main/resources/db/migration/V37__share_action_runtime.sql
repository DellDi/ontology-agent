ALTER TABLE platform.easyv_block_actions
    ADD COLUMN IF NOT EXISTS action_type text NOT NULL DEFAULT 'easyv-block-improvement',
    ADD COLUMN IF NOT EXISTS proposal_key text,
    ALTER COLUMN invocation_id DROP NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'platform.easyv_block_actions'::regclass AND conname = 'action_has_one_proposal_key'
    ) THEN
        ALTER TABLE platform.easyv_block_actions
            ADD CONSTRAINT action_has_one_proposal_key CHECK (num_nonnulls(invocation_id, proposal_key) = 1);
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS easyv_actions_user_proposal_uidx
    ON platform.easyv_block_actions (session_id, action_type, proposal_key)
    WHERE proposal_key IS NOT NULL;
