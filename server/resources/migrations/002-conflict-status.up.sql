ALTER TABLE conflicts DROP CONSTRAINT IF EXISTS conflicts_status_check;
--;;

UPDATE conflicts
SET status = 'unresolved'
WHERE status = 'escalated_to_human';
--;;

ALTER TABLE conflicts
ADD CONSTRAINT conflicts_status_check
CHECK (status IN ('unresolved', 'resolved_by_bot', 'resolved_by_human'));
