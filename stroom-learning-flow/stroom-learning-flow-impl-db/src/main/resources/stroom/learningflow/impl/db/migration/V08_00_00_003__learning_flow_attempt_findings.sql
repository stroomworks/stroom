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
-- What each check said about the candidate a session learned, when it was judged: one row per session
-- that judged one. It is shown to the person deciding whether to approve the candidate, so that they read
-- what the checks said about it then, rather than what today's checks say about it now. What a check says
-- can quote the stream's records, so it is kept apart from learning_flow_attempt, which is listed in bulk
-- to anyone who may view the pipeline, and shown only to someone who may view data. It is deleted with
-- its session.
--
CREATE TABLE IF NOT EXISTS learning_flow_attempt_findings (
    fk_attempt_id         bigint NOT NULL,
    -- One finding per check that ran, as JSON
    findings              longtext NOT NULL,
    PRIMARY KEY           (fk_attempt_id),
    CONSTRAINT            learning_flow_attempt_findings_attempt_fk FOREIGN KEY (fk_attempt_id)
                              REFERENCES learning_flow_attempt (id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

SET SQL_NOTES=@OLD_SQL_NOTES;

-- vim: set shiftwidth=4 tabstop=4 expandtab:
