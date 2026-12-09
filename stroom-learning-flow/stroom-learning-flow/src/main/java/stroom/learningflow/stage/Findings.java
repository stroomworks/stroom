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

package stroom.learningflow.stage;

import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckFinding;
import stroom.learningflow.shared.CheckSetting;
import stroom.util.shared.NullSafe;
import stroom.util.shared.StoredError;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Gathers what each check said about a translation, from its verdicts, for a person deciding whether to
/// approve it.
///
/// A translation is judged one verdict per step, and a check may judge several steps, so a check's findings
/// are gathered across them: it is met only if it was met on every step, and each different thing it said
/// is listed once. A check that fails on many records can say a great deal, so only the first
/// [#MOST_FINDINGS] are listed, with a count of the rest, and each is cut to [#LONGEST] characters, since it
/// can quote a long record. The findings are stored with the session that judged the translation, so these
/// limits bound what a session keeps.
public final class Findings {

    /// The most findings listed for one check; the rest are counted.
    public static final int MOST_FINDINGS = 20;
    /// The most characters of one finding listed; a longer one is cut, ending in [#CUT].
    public static final int LONGEST = 400;
    /// What a finding that was cut ends with.
    public static final String CUT = "…";

    private Findings() {
        // Static utility
    }

    /// Gathers what each check said.
    ///
    /// @param verdicts One per step judged.
    /// @return One finding per check that ran, in the order the checks are declared.
    public static List<CheckFinding> of(final List<Verdict> verdicts) {
        final Map<Check, Gathered> gathered = new EnumMap<>(Check.class);
        for (final Verdict verdict : NullSafe.list(verdicts)) {
            for (final Judgement judgement : verdict.judgements()) {
                final CheckSetting setting = judgement.setting();
                final Gathered check = gathered.computeIfAbsent(setting.getCheck(),
                        ignored -> new Gathered(setting));
                check.met = check.met && judgement.metThreshold();
                for (final StoredError diagnostic : judgement.score().diagnostics()) {
                    if (NullSafe.isNonBlankString(diagnostic.getMessage())) {
                        check.said.add(diagnostic.getMessage().strip());
                    }
                }
            }
        }
        final List<CheckFinding> findings = new ArrayList<>();
        for (final Gathered check : gathered.values()) {
            final List<String> said = new ArrayList<>(check.said);
            // Each different thing said is counted before it is cut, so that two long findings that start the
            // same way are still counted as two
            final List<String> listed = said.subList(0, Math.min(said.size(), MOST_FINDINGS)).stream()
                    .map(Findings::cut)
                    .toList();
            findings.add(new CheckFinding(check.setting.getCheck(), check.setting.getState(), check.met,
                    listed, said.size() - listed.size()));
        }
        return findings;
    }

    /// Counts the different things a finding's check said, listed or not.
    ///
    /// @param finding What one check found.
    /// @return How many different things it said.
    public static int said(final CheckFinding finding) {
        return finding.getFindings().size() + Math.max(0, finding.getMore());
    }

    // Cuts a finding to the most characters listed
    private static String cut(final String finding) {
        if (finding.length() <= LONGEST) {
            return finding;
        }
        int end = LONGEST - CUT.length();
        // A character outside the Basic Multilingual Plane, such as an emoji, is two chars: it is kept whole
        // or left out, never cut in half
        if (Character.isHighSurrogate(finding.charAt(end - 1))) {
            end--;
        }
        return finding.substring(0, end) + CUT;
    }


    // --------------------------------------------------------------------------------


    // What one check said across the steps it judged
    private static final class Gathered {

        private final CheckSetting setting;
        private final Set<String> said = new LinkedHashSet<>();
        private boolean met = true;

        private Gathered(final CheckSetting setting) {
            this.setting = setting;
        }
    }
}
