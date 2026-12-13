ALTER TABLE conflicts DROP CONSTRAINT IF EXISTS conflicts_status_check;
--;;

UPDATE conflicts
SET status = 'escalated_to_human'
WHERE status = 'unresolved';
--;;

ALTER TABLE conflicts
ADD CONSTRAINT conflicts_status_check
CHECK (status IN ('escalated_to_human', 'resolved_by_bot', 'resolved_by_human'));
