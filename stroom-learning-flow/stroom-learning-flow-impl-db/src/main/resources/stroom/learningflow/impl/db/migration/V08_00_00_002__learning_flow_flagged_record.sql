-- ------------------------------------------------------------------------
-- Copyright 2026 Crown Copyright
--
-- Licensed under the Apache License, Version 2.0 (the "License");
-- you may not use this file except in compliance with the License.
-- You may obtain a copy of the License at
--
--     http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing, software
-- distributed under the License is distributed on an "AS IS" BASIS,
-- WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
-- See the License for the specific language governing permissions and
-- limitations under the License.
-- ------------------------------------------------------------------------

-- Kept apart from V08_00_00_001 so that databases which have already applied it need no reset. Fold it
-- into V08_00_00_001 before 8.0 is first released if decision N5 is to hold to a single migration.

-- Stop NOTE level warnings about objects (not)? existing
SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0;

--
-- The records a person marked as translated wrongly when they asked for a translation to be revised: one
-- row per record per session. Every candidate the session is asked for is held to them, on whichever node
-- resumes it, so they are kept with the session. What was marked as wrong is kept beside the record,
-- because the translation that wrote it may be replaced while the session waits.
--
CREATE TABLE IF NOT EXISTS learning_flow_flagged_record (
    id                    bigint NOT NULL AUTO_INCREMENT,
    fk_attempt_id         bigint NOT NULL,
    -- Its place among the session's records, which is the order the person's review listed them in
    position              int NOT NULL,
    -- Where it sat in the stream the person reviewed, counting from 1, to name it by
    record_number         int NOT NULL,
    -- The record as the parser split it
    record                longtext NOT NULL,
    -- What the translation the person reviewed wrote for it; null where it wrote nothing
    output                longtext DEFAULT NULL,
    PRIMARY KEY           (id),
    UNIQUE KEY            learning_flow_flagged_record_attempt_position (fk_attempt_id, position),
    CONSTRAINT            learning_flow_flagged_record_attempt_fk FOREIGN KEY (fk_attempt_id)
                              REFERENCES learning_flow_attempt (id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

SET SQL_NOTES=@OLD_SQL_NOTES;

-- vim: set shiftwidth=4 tabstop=4 expandtab:
