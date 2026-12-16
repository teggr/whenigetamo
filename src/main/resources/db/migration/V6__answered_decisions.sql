ALTER TABLE item ADD COLUMN answer_evidence INTEGER REFERENCES evidence(id) ON DELETE SET NULL;

-- Recover earlier answers only when both the question and its recorded decision
-- identify a single match. Repeated identical questions remain ambiguous.
UPDATE item AS i SET answer_evidence = (
  SELECT min(e.id) FROM evidence e
  WHERE e.task = i.task AND substr(e.text, 1, length(i.text) + 3) = i.text || ' — '
    AND EXISTS (SELECT 1 FROM history h WHERE h.task=i.task AND h.event='Decision · ' || e.text)
  HAVING count(*) = 1
)
WHERE i.done=1 AND i.owner='' AND (i.text LIKE '%?' OR i.answers<>'')
  AND (SELECT count(*) FROM item j WHERE j.task=i.task AND j.text=i.text AND j.done=1)=1;
