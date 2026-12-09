/*
 * Copyright 2026 Crown Copyright
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package stroom.learningflow.impl.db;

import stroom.db.util.JooqUtil;
import stroom.learningflow.learning.FlaggedRecord;
import stroom.learningflow.stage.FlaggedRecords;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.util.List;

import static stroom.learningflow.impl.db.jooq.tables.LearningFlowFlaggedRecord.LEARNING_FLOW_FLAGGED_RECORD;

/// The database implementation of [FlaggedRecords]: one row per record a person marked as translated wrongly,
/// per session, so that whichever node resumes a revision holds its candidates to the same records.
@Singleton
public class FlaggedRecordsDao implements FlaggedRecords {

    private final LearningFlowDbConnProvider connProvider;

    @Inject
    FlaggedRecordsDao(final LearningFlowDbConnProvider connProvider) {
        this.connProvider = connProvider;
    }

    @Override
    public void flag(final long attemptId, final List<FlaggedRecord> records) {
        JooqUtil.transaction(connProvider, context -> {
            for (int position = 0; position < records.size(); position++) {
                final FlaggedRecord record = records.get(position);
                context.insertInto(LEARNING_FLOW_FLAGGED_RECORD)
                        .set(LEARNING_FLOW_FLAGGED_RECORD.FK_ATTEMPT_ID, attemptId)
                        .set(LEARNING_FLOW_FLAGGED_RECORD.POSITION, position)
                        .set(LEARNING_FLOW_FLAGGED_RECORD.RECORD_NUMBER, record.number())
                        .set(LEARNING_FLOW_FLAGGED_RECORD.RECORD, record.record())
                        .set(LEARNING_FLOW_FLAGGED_RECORD.OUTPUT, record.output())
                        .execute();
            }
        });
    }

    @Override
    public List<FlaggedRecord> of(final long attemptId) {
        return JooqUtil.contextResult(connProvider, context -> context
                .select(LEARNING_FLOW_FLAGGED_RECORD.RECORD_NUMBER,
                        LEARNING_FLOW_FLAGGED_RECORD.RECORD,
                        LEARNING_FLOW_FLAGGED_RECORD.OUTPUT)
                .from(LEARNING_FLOW_FLAGGED_RECORD)
                .where(LEARNING_FLOW_FLAGGED_RECORD.FK_ATTEMPT_ID.eq(attemptId))
                .orderBy(LEARNING_FLOW_FLAGGED_RECORD.POSITION)
                .fetch(row -> new FlaggedRecord(
                        row.get(LEARNING_FLOW_FLAGGED_RECORD.RECORD_NUMBER),
                        row.get(LEARNING_FLOW_FLAGGED_RECORD.RECORD),
                        row.get(LEARNING_FLOW_FLAGGED_RECORD.OUTPUT))));
    }
}
