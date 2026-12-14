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

package stroom.learningflow.shared;

import stroom.docref.HasDisplayValue;

import java.util.ArrayList;
import java.util.List;

/// The ready-made sets of check settings a Learning Flow document can choose from. *Standard* is what a new
/// document has: the objective checks as gates, the literals and time plausibility checks as advice, and the
/// heuristic checks (yield, extraction quality, business rules) off.
public enum CheckPreset implements HasDisplayValue {
    LENIENT("Lenient",
            "The events must compile, be valid against the event schema, account for every record read, keep what "
            + "the agreed targets need, say a failure where a record does and do no worse on records accepted "
            + "before. Reading all the input and "
            + "matching the targets are only advice."),
    STANDARD("Standard",
            "As Lenient, and the parser must read nearly all the input and the events must match the agreed "
            + "targets. Record counts, content and business rules aren't checked."),
    STRICT("Strict",
            "As Standard, with higher bars for reading the input and keeping records whole, and the business rules "
            + "and record counts as gates: nearly every record must become an event. Content is only advice.");

    private final String displayValue;
    private final String description;

    CheckPreset(final String displayValue, final String description) {
        this.displayValue = displayValue;
        this.description = description;
    }

    @Override
    public String getDisplayValue() {
        return displayValue;
    }

    /// @return What it asks of a translation, in a sentence or two.
    public String getDescription() {
        return description;
    }

    /// @return One setting for every check, in the order of [Check].
    public List<CheckSetting> settings() {
        final List<CheckSetting> settings = new ArrayList<>();
        for (final Check check : Check.values()) {
            settings.add(setting(check));
        }
        return settings;
    }

    /// @param settings A Learning Flow's settings.
    /// @return The preset they are, or null for a set of the Learning Flow's own.
    public static CheckPreset of(final List<CheckSetting> settings) {
        final List<CheckSetting> complete = CheckSettings.complete(settings);
        for (final CheckPreset preset : values()) {
            if (preset.settings().equals(complete)) {
                return preset;
            }
        }
        return null;
    }

    private CheckSetting setting(final Check check) {
        return switch (check) {
            // Completeness is a gate in every preset: a record that silently never became an event is exactly
            // the fault it exists to catch, and a translation that legitimately makes fewer events says so
            // with a declared skip
            case COMPILE, PERMITTED, CONFORMANCE, COMPLETENESS, PRESERVATION, REGRESSION -> CheckSetting.of(
                    check, CheckState.GATE);
            case COVERAGE -> new CheckSetting(check, this == LENIENT
                    ? CheckState.ADVICE
                    : CheckState.GATE, threshold(0.8, 0.9, 0.95), null);
            case WHOLENESS -> new CheckSetting(check, CheckState.GATE, threshold(0.8, 0.9, 0.95), null);
            case FIDELITY -> CheckSetting.of(check, this == LENIENT
                    ? CheckState.ADVICE
                    : CheckState.GATE);
            // A gate under Strict, set high: a translation that declares most of a stream skipped, or every
            // record of it, makes few or no events, and every check that judges events then has nothing to
            // judge. A feed that really has fewer events per record than one needs its expected ratio or
            // threshold lowered, which a person does once they have seen that it cannot learn otherwise
            case YIELD -> new CheckSetting(check, this == STRICT
                    ? CheckState.GATE
                    : CheckState.OFF, threshold(0.5, 0.5, 0.9), null);
            case QUALITY -> new CheckSetting(check, this == STRICT
                    ? CheckState.ADVICE
                    : CheckState.OFF, threshold(0.7, 0.7, 0.9), null);
            case RULES -> CheckSetting.of(check, this == STRICT
                    ? CheckState.GATE
                    : CheckState.OFF);
            // Advice in every preset. It reports only an event dated after its stream arrived, which is always
            // wrong, but its causes are gross faults the model review also sees, and when Strict gated the
            // check's earlier form it refused correct translations of old data and taught the model to drop
            // the year from timestamps that had one (runs LF12-10-A and LF12-10-B)
            case TIMES -> CheckSetting.of(check, CheckState.ADVICE);
            // Advice except under Strict: a translation that writes this stream's year or environment into
            // itself is wrong for the next stream, but the check is new and has not yet proved it gives no
            // false failures
            case LITERALS -> CheckSetting.of(check, this == STRICT
                    ? CheckState.GATE
                    : CheckState.ADVICE);
            // Advice in every preset until it has been measured on real feeds: it is the first check that
            // judges what a translation does with values its sample did not hold, and a translation may
            // rightly generalise (a new HTTP status is still a failure if it is 400 or more)
            case MARKERS -> CheckSetting.of(check, CheckState.ADVICE);
            // Off under Lenient, advice under Standard and a gate under Strict, as measured on the LF18N
            // translations: it failed every one graded poor and named most of their faults without a false
            // blocking objection, for about a fifth of a session's tokens. It is not consistent about what
            // blocks, so only Strict lets an objection open another round
            // The state is chosen by a method rather than a switch written in the call: GWT's production
            // compiler fails to inline a switch expression passed as an argument
            case MODEL_REVIEW -> CheckSetting.of(check, state(CheckState.OFF, CheckState.ADVICE, CheckState.GATE));
            // A gate except under Lenient: it holds a mapping to what its own tables declare, so a
            // stylesheet that does something else with a value the sample did not hold is wrong by
            // definition. It measures nothing for a translation learned as XSLT
            // Advice in every preset: it lists what a translation leaves out or empty, which the approver and
            // the model's review read, and scores only the share of records written as marked Unknowns, so that
            // a draft with placeholders never shows 1.0 (runs LF12-10-A and LF12-10-B). Its other findings are
            // heuristics, which must never refuse a translation
            case GAPS -> CheckSetting.of(check, CheckState.ADVICE);
            // A gate in every preset: a failure written as a success is a false event, not a less complete
            // one, and it was the commonest serious fault of runs LF12-11-A, B and C (at least 16 of 98
            // drafts), which scored 1.0 on every other check
            case OUTCOMES -> CheckSetting.of(check, CheckState.GATE);
            case UNSEEN -> CheckSetting.of(check, this == LENIENT
                    ? CheckState.ADVICE
                    : CheckState.GATE);
        };
    }

    private CheckState state(final CheckState lenient, final CheckState standard, final CheckState strict) {
        if (this == LENIENT) {
            return lenient;
        }
        return this == STANDARD
                ? standard
                : strict;
    }

    private double threshold(final double lenient, final double standard, final double strict) {
        return switch (this) {
            case LENIENT -> lenient;
            case STANDARD -> standard;
            case STRICT -> strict;
        };
    }
}
