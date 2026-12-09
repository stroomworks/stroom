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

package stroom.learningflow.learning;

import stroom.learningflow.extraction.DataSplitterStep;
import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.shared.Template;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests finding a parser's records that are only the lines separating records.
class TestSeparatorRecords {

    private static final NodeFixture NODE = new NodeFixture();

    @Test
    void separatorsWithBlocksBetweenThemAreRefused() {
        // LF18I's AUDITD_AUSEARCH parser: a record per line, so a command's three lines are three records
        final String output = records(separator(), line("USER_LOGIN"), separator(), line("SYSCALL"),
                line("PATH"), line("PATH"), separator(), line("USER_LOGOUT"));

        assertThat(SeparatorRecords.find(output)).hasValueSatisfying(error -> assertThat(error.getMessage())
                .startsWith("3 of the 8 records hold only \"----\", a line that separates records rather than "
                            + "being one, and 1 time(s) more than one record lies between two of them")
                .contains("<split delimiter=\"----\\n\">"));
    }

    @Test
    void separatorsBetweenSingleRecordsAreLeftAlone() {
        // Each line is its own record either way, so the separators say nothing the line breaks do not
        assertThat(SeparatorRecords.find(records(separator(), line("A"), separator(), line("B"), separator(),
                line("C")))).isEmpty();
    }

    @Test
    void oneSeparatorIsLeftAlone() {
        assertThat(SeparatorRecords.find(records(line("A"), line("B"), separator(), line("C"), line("D"))))
                .isEmpty();
    }

    @Test
    void aRuleUnderEachOfSeveralTablesIsLeftAlone() {
        // Periodic tasklist output: a header, its rule split into columns, then rows, table after table. The
        // rule holds a value per column, so it is not a separator, however often it comes
        final String rule = "<record><data name=\"a\" value=\"=====\"/><data name=\"b\" value=\"====\"/>"
                            + "</record>";

        assertThat(SeparatorRecords.find(records(line("Image PID"), rule, line("a 1"), line("b 2"),
                line("Image PID"), rule, line("c 3"), line("d 4")))).isEmpty();
    }

    @Test
    void aBannerBetweenLongBatchesIsLeftAlone() {
        // Two separators among twenty records: a tenth of them, not a fifth
        final List<String> log = new ArrayList<>();
        for (int batch = 0; batch < 2; batch++) {
            log.add(separator());
            for (int i = 0; i < 9; i++) {
                log.add(line("event " + batch + "." + i));
            }
        }

        assertThat(SeparatorRecords.find(records(log.toArray(String[]::new)))).isEmpty();
    }

    @Test
    void separatorsWhoseRunsAreMostlyLongAreLeftAlone() {
        // Five separators among twenty records, but one run of thirteen in four: what they separate is not
        // a few lines of one event
        final List<String> log = new ArrayList<>(List.of(separator(), line("A"), line("B"), separator(),
                separator(), separator()));
        for (int i = 0; i < 13; i++) {
            log.add(line("row " + i));
        }
        log.add(separator());

        assertThat(SeparatorRecords.find(records(log.toArray(String[]::new)))).isEmpty();
        // The same share with every run short is refused
        final List<String> blocks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            blocks.addAll(List.of(separator(), line("SYSCALL " + i), line("PATH " + i), line("CWD " + i)));
        }
        assertThat(SeparatorRecords.find(records(blocks.toArray(String[]::new)))).isPresent();
    }

    @Test
    void aRecordThatHoldsMoreThanTheSeparatorIsNotOne() {
        final String dashesAndMore = "<record><data name=\"rule\" value=\"----\"/><data name=\"n\" value=\"1\"/>"
                                     + "</record>";

        assertThat(SeparatorRecords.find(records(dashesAndMore, line("A"), line("B"), dashesAndMore, line("C"),
                line("D"), dashesAndMore))).isEmpty();
        assertThat(SeparatorRecords.find(records(line("--"), line("A"), line("B"), line("--"), line("C"))))
                .describedAs("two dashes are too few to be a separator")
                .isEmpty();
    }

    @Test
    void outputThatIsNotRecordsIsLeftAlone() {
        assertThat(SeparatorRecords.find(null)).isEmpty();
        assertThat(SeparatorRecords.find("")).isEmpty();
        assertThat(SeparatorRecords.find("not xml")).isEmpty();
        assertThat(SeparatorRecords.find("<records xmlns=\"records:2\"/>")).isEmpty();
    }

    @Test
    void theExtractionRulesBlockExampleMakesEachBlockOneRecord() {
        // The worked example the parser question shows must do what it says, and pass this check
        final Matcher examples = Pattern.compile("```xml\n(.*?)```", Pattern.DOTALL)
                .matcher(Templates.builtIn(Template.EXTRACTION_RULES));
        String block = null;
        while (examples.find()) {
            if (examples.group(1).contains("----")) {
                block = examples.group(1);
            }
        }
        assertThat(block).isNotNull();
        final String input = """
                ----
                type=LOGIN user=alice res=yes
                ----
                type=SYSCALL exe=/usr/bin/cat pid=42
                type=PATH name=/etc/hosts
                type=PATH name=/usr/bin/cat
                ----
                type=LOGOUT user=alice
                """;

        final StepResult result = new DataSplitterStep(NODE.compiler()).run(block, input);

        assertThat(result.diagnostics()).isEmpty();
        assertThat(result.output().split("<record>", -1)).hasSize(4);
        assertThat(result.output().replaceAll("\\s+", " "))
                .contains("<data name=\"SYSCALL\"> <data name=\"exe\" value=\"/usr/bin/cat\"/> "
                          + "<data name=\"pid\" value=\"42\"/> </data> <data name=\"PATH\"> "
                          + "<data name=\"name\" value=\"/etc/hosts\"/> </data>");
        assertThat(SeparatorRecords.find(result.output())).isEmpty();
    }

    private static String records(final String... records) {
        return "<records xmlns=\"records:2\">" + String.join("", List.of(records)) + "</records>";
    }

    private static String separator() {
        return line("----");
    }

    private static String line(final String value) {
        return "<record><data name=\"line\" value=\"" + value + "\"/></record>";
    }
}
