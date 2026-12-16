ALTER TABLE proposal ADD COLUMN research_query TEXT NOT NULL DEFAULT '';
ALTER TABLE item ADD COLUMN research_query TEXT NOT NULL DEFAULT '';
ALTER TABLE garage_search RENAME TO step_search;
ALTER TABLE step_search RENAME COLUMN area TO query;
ALTER TABLE step_search ADD COLUMN item_id INTEGER REFERENCES item ON DELETE SET NULL;
ALTER TABLE garage_option RENAME TO research_result;
ALTER TABLE research_result DROP COLUMN location;
ALTER TABLE research_result RENAME COLUMN service TO summary;
-- Older searches had no owning step. Preserve history and let the worker cancel remote work.
UPDATE step_search SET status='cancelled', checked=0 WHERE status IN ('waiting','review');
