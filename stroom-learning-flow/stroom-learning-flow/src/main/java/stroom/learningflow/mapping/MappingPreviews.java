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

package stroom.learningflow.mapping;

import stroom.learningflow.extraction.DataSplitterStep;
import stroom.learningflow.extraction.JsonStep;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.StepRunner;
import stroom.learningflow.mapping.Mapping.Kind;
import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.scoring.ConfinedXml;
import stroom.learningflow.scoring.DeclaredSkips;
import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingPreview;
import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewLeaf;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;
import stroom.learningflow.shared.MappingTried;
import stroom.learningflow.shared.MappingTryRequest;
import stroom.learningflow.shared.MappingView;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.StoredError;

import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmValue;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

/// Builds the review screen's preview of a learned mapping: the stream it learned from, run through it, with
/// each record linked to the parts of the mapping that read it and the parts of the output they wrote.
///
/// What the screen shows as output is what the translation's stylesheet wrote, run as it would serve (the
/// caller runs the translation's fragment over the stream). The mapping is only read alongside it, with a
/// [MappingProbe], to explain it: which value read what, which row a code matched, which kind a record is.
/// Where the two disagree for a record, the record is marked unexplained and the screen shows the output
/// without links rather than links that might be wrong. They should never disagree; if they do, the fault is
/// in the probe, not the translation.
///
/// The compiled stylesheet writes exactly one element for each record (an event, a `Skipped` marker or an
/// `Unexpected` one), so the output's elements are matched to the records in order.
///
/// The point of a review is what the translation does with records the sample didn't hold, so the preview also
/// suggests some: for each table, a record of the sample with a field changed to [#UNSEEN], so that the table
/// reads a code it has no row for; and where there are kinds, one that no kind matches. A person can change a
/// record's values too ([#tried]). Each is run through the stylesheet as the stream's records are.
public final class MappingPreviews {

    /// The most records shown. The stream may hold more: the first record of each kind and outcome is shown,
    /// then every record held for being unexpected, then the rest in order, up to this many.
    public static final int MAX_PREVIEW_RECORDS = 200;
    /// What a suggested record holds in place of one of the sample's values: plainly not a code any feed uses.
    public static final String UNSEEN = "UNSEEN_CODE";
    /// The longest record a person may send to try, in characters, the most the stream itself may hold.
    static final int MOST_TRIED_LENGTH = 64 * 1024;
    /// How many of the records shown are looked through for one to copy for each suggestion.
    private static final int MOST_SUGGESTION_RECORDS = 30;

    /// The parsers whose input is text a person would recognise as the record, worth showing as received.
    private static final Set<String> TEXT_PARSERS = Set.of(DataSplitterStep.ELEMENT_TYPE, JsonStep.ELEMENT_TYPE);
    private static final Pattern DECLARATION = Pattern.compile("<\\?xml[^>]*\\?>");
    private static final String WRAPPER = "learningflow-preview";
    /// What the stylesheet writes for a record whose time it can't read: the record is held, which the
    /// probe can't foresee because it doesn't read times.
    private static final String TIME_REASON = "time";
    private static final String LEARNED_AS_XSLT = "This translation was learned as a stylesheet rather than as a "
                                                  + "mapping, so it has no mapping to show. Its stylesheet can be "
                                                  + "opened instead.";

    private MappingPreviews() {
    }

    /// Builds the preview from a run of the translation's fragment over the stream.
    ///
    /// @param steps      What each element of the fragment was given and wrote.
    /// @param stylesheet The stylesheet the fragment's XSLT element runs.
    /// @param transform  The stylesheet, ready to run over one record at a time, to run the suggested records
    ///                   through; null suggests none.
    /// @return The preview, or why it can't be shown.
    public static MappingPreview of(final List<Attempted> steps,
                                    final String stylesheet,
                                    final StepRunner.Prepared transform) {
        final Optional<Attempted> xslt = steps.stream()
                .filter(step -> !step.parser() && XsltStep.ELEMENT_TYPE.equals(step.elementType()))
                .findFirst();
        if (xslt.isEmpty() || xslt.get().input() == null || xslt.get().result().output() == null) {
            return MappingPreview.refused("The translation wrote nothing for this stream this time, so there is "
                                          + "nothing to show. Its findings may say why.");
        }
        final String raw = steps.stream()
                .filter(Attempted::parser)
                .findFirst()
                .filter(parser -> TEXT_PARSERS.contains(parser.elementType()))
                .map(Attempted::input)
                .orElse(null);
        return of(raw, xslt.get().input(), stylesheet, xslt.get().result().output(), transform);
    }

    /// Builds the preview from what the stylesheet was given and wrote.
    ///
    /// @param raw        The text the stream was parsed from; null where it wasn't parsed from text.
    /// @param parsed     The parsed records, as the stylesheet was given them.
    /// @param stylesheet The stylesheet, holding its mapping.
    /// @param output     What the stylesheet wrote.
    /// @param transform  The stylesheet, ready to run over one record at a time, to run the suggested records
    ///                   through; null suggests none.
    /// @return The preview, or why it can't be shown.
    static MappingPreview of(final String raw,
                             final String parsed,
                             final String stylesheet,
                             final String output,
                             final StepRunner.Prepared transform) {
        final Optional<String> json = EmbeddedMapping.json(stylesheet);
        if (json.isEmpty()) {
            return MappingPreview.refused(LEARNED_AS_XSLT);
        }
        final MappingReader.Read read = MappingReader.read(json.get());
        if (!read.isMapping()) {
            return MappingPreview.refused("The mapping this translation holds can't be read: "
                                          + read.problems().getFirst().message());
        }
        final Mapping mapping = read.mapping();
        final MappingProbe probe = new MappingProbe(mapping);
        final List<XdmNode> records = probe.records(parsed);
        if (records.isEmpty()) {
            return MappingPreview.refused("The parser read no records from this stream, so there is nothing to "
                                          + "show.");
        }
        final List<Element> units = units(output);
        if (units.size() != records.size()) {
            return MappingPreview.refused("The stylesheet wrote " + units.size() + " result(s) for "
                                          + records.size() + " record(s), so what it wrote can't be matched to "
                                          + "the records. This happens when the stylesheet has been changed by "
                                          + "hand.");
        }
        final RawSpans spans = raw == null
                ? null
                : new RawSpans(raw);
        final List<Run> runs = new ArrayList<>();
        final Map<String, Integer> uses = new LinkedHashMap<>();
        for (int i = 0; i < records.size(); i++) {
            final Run run = run(mapping, probe, records.get(i), units.get(i), spans);
            count(mapping, probe, run.read(), uses);
            runs.add(run);
        }
        final List<Integer> shown = shown(runs);
        final List<MappingPreviewRecord> previews = new ArrayList<>(shown.stream()
                .sorted()
                .map(i -> record(mapping, probe, i + 1, runs.get(i), null, List.of()))
                .toList());
        if (transform != null) {
            previews.addAll(suggestions(mapping, probe, runs, shown, transform));
        }
        // The lineage experiments on the records shown, the first of each kind first, so that its bounded
        // number of records covers every kind
        final MappingLineage lineage = MappingLineage.of(mapping, probe, shown.stream()
                .map(i -> runs.get(i).read().record())
                .toList());
        final MappingView view = MappingViews.of(mapping, json.get(), EmbeddedMapping.editedByHand(stylesheet));
        return new MappingPreview(view, lineage.edges(), previews, records.size(), uses, null);
    }

    /// Runs a record of a preview with some of its values changed through the translation, as [#of] runs the
    /// stream's records.
    ///
    /// @param stylesheet The stylesheet the fragment's XSLT element runs.
    /// @param request    The record, as the preview gave it, and the values to change.
    /// @param transform  The stylesheet, ready to run over one record at a time.
    /// @return What the record became, or why it couldn't be run.
    public static MappingTried tried(final String stylesheet,
                                     final MappingTryRequest request,
                                     final StepRunner.Prepared transform) {
        final Optional<String> json = EmbeddedMapping.json(stylesheet);
        if (json.isEmpty()) {
            return MappingTried.refused(LEARNED_AS_XSLT);
        }
        final MappingReader.Read read = MappingReader.read(json.get());
        if (!read.isMapping()) {
            return MappingTried.refused("The mapping this translation holds can't be read: "
                                        + read.problems().getFirst().message());
        }
        final Mapping mapping = read.mapping();
        final String parsed = request.getParsed();
        if (parsed == null || parsed.length() > MOST_TRIED_LENGTH) {
            return MappingTried.refused("No record was sent to try, or what was sent is too long to be one.");
        }
        final MappingProbe probe = new MappingProbe(mapping);
        final List<XdmNode> records = probe.records(parsed);
        if (records.size() != 1) {
            return MappingTried.refused("What was sent can't be read as one record of this translation's "
                                        + "input.");
        }
        final RecordCopy copy = RecordCopy.of(records.getFirst());
        final Map<String, FieldPaths.Field> fields = new LinkedHashMap<>();
        FieldPaths.of(copy.record(), mapping.input().kind()).forEach(field -> fields.put(field.name(), field));
        final List<String> changed = new ArrayList<>();
        for (final MappingPreviewField wanted : request.getFields()) {
            final FieldPaths.Field field = fields.get(wanted.getName());
            if (field == null) {
                return MappingTried.refused("The record has no field called " + wanted.getName() + ".");
            }
            final String value = wanted.getValue() == null
                    ? ""
                    : wanted.getValue();
            if (!value.equals(field.value())) {
                field.set(value);
                changed.add(field.name());
            }
        }
        return ran(mapping, probe, copy, request.getNumber(), null, changed, transform);
    }

    // Runs a changed copy of a record through the stylesheet, and reads it as a record of the preview
    private static MappingTried ran(final Mapping mapping,
                                    final MappingProbe probe,
                                    final RecordCopy copy,
                                    final Integer number,
                                    final String suggestion,
                                    final List<String> changed,
                                    final StepRunner.Prepared transform) {
        final String document = serialise(copy.document());
        if (document == null) {
            return MappingTried.refused("The record couldn't be written out to run.");
        }
        final StepResult result = transform.run(document);
        if (!result.passed()) {
            return MappingTried.refused("The stylesheet failed on this record: " + result.diagnostics().stream()
                    .map(StoredError::getMessage)
                    .findFirst()
                    .orElse("it wrote nothing") + ".");
        }
        final List<Element> units = units(result.output());
        if (units.size() != 1) {
            return MappingTried.refused("The stylesheet wrote " + units.size() + " results for one record, so "
                                        + "what it wrote can't be matched to it. This happens when the "
                                        + "stylesheet has been changed by hand.");
        }
        final Run run = run(mapping, probe, copy.read(probe), units.getFirst(), null);
        return new MappingTried(record(mapping, probe, number, run, suggestion, changed), null);
    }

    // The records suggested to show what the translation does with values the sample didn't hold: for each
    // table, one whose event reads a code the table has no row for, and where there are kinds, one no kind
    // matches. Each is a record shown that became an event, with one field changed
    private static List<MappingPreviewRecord> suggestions(final Mapping mapping,
                                                          final MappingProbe probe,
                                                          final List<Run> runs,
                                                          final List<Integer> shown,
                                                          final StepRunner.Prepared transform) {
        final List<Integer> copied = shown.subList(0, Math.min(MOST_SUGGESTION_RECORDS, shown.size()));
        final List<MappingPreviewRecord> suggested = new ArrayList<>();
        mapping.tables().forEach((name, table) -> suggest(mapping, probe, runs, copied, transform,
                name + ": not in the sample",
                (before, after) -> unseenCode(probe, name, table, before, after))
                .ifPresent(suggested::add));
        if (!mapping.kinds().isEmpty()) {
            suggest(mapping, probe, runs, copied, transform, "kind: none matches",
                    (before, after) -> before.kind() >= 0 && after.kind() == MappingProbe.Read.UNMATCHED)
                    .ifPresent(suggested::add);
        }
        return suggested;
    }

    // The first record that changes as wanted when one of its fields is set to UNSEEN, run through the
    // stylesheet
    private static Optional<MappingPreviewRecord> suggest(final Mapping mapping,
                                                          final MappingProbe probe,
                                                          final List<Run> runs,
                                                          final List<Integer> copied,
                                                          final StepRunner.Prepared transform,
                                                          final String suggestion,
                                                          final BiPredicate<MappingProbe.Read,
                                                                  MappingProbe.Read> wanted) {
        for (final int index : copied) {
            final Run run = runs.get(index);
            if (outcome(run.unit()) != Outcome.EVENT) {
                continue;
            }
            final RecordCopy copy = RecordCopy.of(run.read().record());
            for (final FieldPaths.Field field : FieldPaths.of(copy.record(), mapping.input().kind())) {
                final String was = field.value();
                field.set(UNSEEN);
                if (wanted.test(run.read(), probe.read(copy.read(probe)))) {
                    return Optional.ofNullable(ran(mapping, probe, copy, index + 1, suggestion,
                            List.of(field.name()), transform).getRecord());
                }
                field.set(was);
            }
        }
        return Optional.empty();
    }

    // Whether a change leaves a record's kind as it was but has a table its event uses read a code it has no
    // row for
    private static boolean unseenCode(final MappingProbe probe,
                                      final String name,
                                      final Mapping.Table table,
                                      final MappingProbe.Read before,
                                      final MappingProbe.Read after) {
        if (before.kind() == MappingProbe.Read.UNKNOWN || after.kind() != before.kind()
            || !probe.tablesUsedBy(probe.eventOf(before.kind())).contains(name)) {
            return false;
        }
        final String input = after.inputs().get(name);
        return input != null && !input.equals(before.inputs().get(name)) && MappingProbe.row(table, input).isEmpty();
    }

    // Reads one record and what was written for it
    private static Run run(final Mapping mapping,
                           final MappingProbe probe,
                           final XdmNode record,
                           final Element unit,
                           final RawSpans spans) {
        final MappingProbe.Read read = probe.read(record);
        final List<FieldPaths.Field> fields = FieldPaths.of(RecordCopy.of(record).record(), mapping.input().kind());
        final RawSpans.Found found = spans == null
                ? RawSpans.Found.NONE
                : spans.next(fields.stream().map(FieldPaths.Field::value).toList());
        return new Run(read, fields, found, unit);
    }

    // Counts the kind a record took and the rows its event read
    private static void count(final Mapping mapping,
                              final MappingProbe probe,
                              final MappingProbe.Read read,
                              final Map<String, Integer> uses) {
        if (!mapping.kinds().isEmpty() && read.kind() >= 0) {
            uses.merge(MappingKeys.kind(mapping.kinds().get(read.kind()).name()), 1, Integer::sum);
        }
        for (final String table : probe.tablesUsedBy(probe.eventOf(read.kind()))) {
            final String input = read.inputs().get(table);
            if (input != null) {
                MappingProbe.row(mapping.tables().get(table), input)
                        .ifPresent(code -> uses.merge(MappingKeys.row(table, code), 1, Integer::sum));
            }
        }
    }

    // Which records to show: the first of each kind, those held, then the rest in order, up to the limit.
    // The first of each kind come first in the list, for the lineage
    private static List<Integer> shown(final List<Run> runs) {
        final Set<Integer> chosen = new LinkedHashSet<>();
        final Set<String> groups = new HashSet<>();
        for (int i = 0; i < runs.size() && chosen.size() < MAX_PREVIEW_RECORDS; i++) {
            if (groups.add(group(runs.get(i)))) {
                chosen.add(i);
            }
        }
        for (int i = 0; i < runs.size() && chosen.size() < MAX_PREVIEW_RECORDS; i++) {
            if (outcome(runs.get(i).unit()) == Outcome.HELD) {
                chosen.add(i);
            }
        }
        for (int i = 0; i < runs.size() && chosen.size() < MAX_PREVIEW_RECORDS; i++) {
            chosen.add(i);
        }
        return new ArrayList<>(chosen);
    }

    private static String group(final Run run) {
        return run.read().kind() + "|" + outcome(run.unit());
    }

    private static MappingPreviewRecord record(final Mapping mapping,
                                               final MappingProbe probe,
                                               final Integer number,
                                               final Run run,
                                               final String suggestion,
                                               final List<String> changed) {
        final MappingProbe.Read read = run.read();
        final Kind kind = kindOf(mapping, read);
        final Outcome outcome = outcome(run.unit());
        final List<MappingPreviewLeaf> leaves = outcome == Outcome.EVENT
                ? leaves(run.unit(), slotsOf(mapping, kind, read))
                : List.of();
        final List<MappingPreviewField> fields = new ArrayList<>();
        for (int i = 0; i < run.fields().size(); i++) {
            final FieldPaths.Field field = run.fields().get(i);
            final int[] span = run.found().span(i);
            fields.add(new MappingPreviewField(field.name(), field.value(),
                    span == null
                            ? null
                            : span[0],
                    span == null
                            ? null
                            : span[1]));
        }
        return new MappingPreviewRecord(
                number,
                run.found().text(),
                fields,
                serialise(RecordCopy.of(read.record()).document()),
                readings(mapping, probe, read),
                kind == null
                        ? null
                        : kind.name(),
                outcome,
                reason(run.unit()),
                serialise(run.unit()),
                leaves,
                explained(mapping, probe, read, kind, outcome, reason(run.unit()), leaves),
                suggestion,
                changed);
    }

    private static List<MappingPreviewReading> readings(final Mapping mapping,
                                                        final MappingProbe probe,
                                                        final MappingProbe.Read read) {
        final List<MappingPreviewReading> readings = new ArrayList<>();
        mapping.values().forEach((name, expression) -> readings.add(new MappingPreviewReading(
                MappingKeys.value(name),
                read.values().getOrDefault(name, Optional.empty()).map(MappingProbe::string).orElse(null),
                null,
                null)));
        mapping.tables().forEach((name, table) -> {
            final String input = read.inputs().get(name);
            final Optional<String> row = input == null
                    ? Optional.empty()
                    : MappingProbe.row(table, input);
            readings.add(new MappingPreviewReading(
                    MappingKeys.table(name),
                    row.map(code -> table.rows().get(code)).orElse(null),
                    input,
                    row.map(code -> MappingKeys.row(name, code)).orElse(null)));
        });
        if (mapping.time() != null) {
            readings.add(new MappingPreviewReading(
                    MappingKeys.TIME,
                    probe.evaluate(mapping.time().from(), read.record(), read.bound())
                            .map(MappingProbe::string)
                            .orElse(null),
                    null,
                    null));
        }
        return readings;
    }

    // The record's kind; null where the mapping has none, or none matched
    private static Kind kindOf(final Mapping mapping, final MappingProbe.Read read) {
        return mapping.kinds().isEmpty() || read.kind() < 0
                ? null
                : mapping.kinds().get(read.kind());
    }

    // The event paths a record's output can hold, as written for this record (a step chosen by a table
    // resolved to the table's meaning), each with the key of the slot that writes it
    private static Map<String, String> slotsOf(final Mapping mapping, final Kind kind, final MappingProbe.Read read) {
        final Map<String, String> slots = new LinkedHashMap<>();
        if (!mapping.kinds().isEmpty() && (kind == null || kind.skips())) {
            return slots;
        }
        mapping.eventOf(kind).keySet().forEach(path -> resolve(path, read).ifPresent(written ->
                slots.put(written, kind != null && kind.event().containsKey(path)
                        ? MappingKeys.slot(kind.name(), path)
                        : MappingKeys.slot(null, path))));
        if (mapping.time() != null) {
            slots.put(Mapping.TIME_PATH, MappingKeys.TIME);
        }
        return slots;
    }

    // A slot's path as written for one record: each {$table} step replaced by what the table gave
    private static Optional<String> resolve(final String path, final MappingProbe.Read read) {
        final StringBuilder written = new StringBuilder();
        for (final String step : path.split("/")) {
            String name = step;
            if (step.startsWith("{$") && step.endsWith("}")) {
                final XdmValue chosen = read.bound().get(step.substring(2, step.length() - 1));
                if (chosen == null || chosen.size() == 0) {
                    return Optional.empty();
                }
                name = MappingProbe.string(chosen);
            }
            if (!written.isEmpty()) {
                written.append('/');
            }
            written.append(name);
        }
        return Optional.of(written.toString());
    }

    // Whether the probe's reading of the record agrees with what the stylesheet wrote
    private static boolean explained(final Mapping mapping,
                                     final MappingProbe probe,
                                     final MappingProbe.Read read,
                                     final Kind kind,
                                     final Outcome outcome,
                                     final String reason,
                                     final List<MappingPreviewLeaf> leaves) {
        if (!mapping.kinds().isEmpty() && read.kind() == MappingProbe.Read.UNKNOWN) {
            return false;
        }
        final Outcome expected = expected(mapping, probe, read, kind);
        if (outcome != expected) {
            // A time the stylesheet can't read holds the record, which the probe, reading no times, can't see
            return expected == Outcome.EVENT && outcome == Outcome.HELD && mapping.time() != null
                   && reason != null && reason.contains(TIME_REASON);
        }
        if (outcome != Outcome.EVENT) {
            return true;
        }
        if (leaves.stream().anyMatch(leaf -> leaf.getSlot() == null)) {
            return false;
        }
        for (final Map.Entry<String, Slot> entry : mapping.eventOf(kind).entrySet()) {
            final Slot slot = entry.getValue();
            // A remaining slot, a Stroom function and a step chosen by a table are not compared: the probe
            // stands in for the functions, and a chosen step's path is checked by the leaf having a slot
            if (slot.isRemaining() || slot.expression().contains("stroom:") || entry.getKey().contains("{$")) {
                continue;
            }
            final Optional<String> value = probe.evaluate(slot.expression(), read.record(), read.bound())
                    .map(MappingProbe::string)
                    .map(String::strip);
            if (value.isEmpty()) {
                continue;
            }
            final String key = kind != null && kind.event().containsKey(entry.getKey())
                    ? MappingKeys.slot(kind.name(), entry.getKey())
                    : MappingKeys.slot(null, entry.getKey());
            final List<String> written = leaves.stream()
                    .filter(leaf -> key.equals(leaf.getSlot()))
                    .map(MappingPreviewLeaf::getValue)
                    .toList();
            final boolean agrees = value.get().isEmpty()
                    ? written.isEmpty()
                    : written.contains(value.get());
            if (!agrees) {
                return false;
            }
        }
        return true;
    }

    // What the probe says the record becomes
    private static Outcome expected(final Mapping mapping,
                                    final MappingProbe probe,
                                    final MappingProbe.Read read,
                                    final Kind kind) {
        if (!mapping.kinds().isEmpty() && kind == null) {
            return Outcome.HELD;
        }
        if (kind != null && kind.skips()) {
            return Outcome.SKIPPED;
        }
        for (final String table : probe.tablesUsedBy(mapping.eventOf(kind))) {
            final XdmValue meaning = read.bound().get(table);
            if (meaning == null || meaning.size() == 0) {
                return Outcome.HELD;
            }
        }
        return Outcome.EVENT;
    }

    // The elements the stylesheet wrote, one for each record: the children of the root, or of each root
    // where the output is several documents one after another
    private static List<Element> units(final String output) {
        final List<Element> units = new ArrayList<>();
        final Optional<Document> document = parse(output)
                .or(() -> parse("<" + WRAPPER + ">" + DECLARATION.matcher(output).replaceAll("") + "</" + WRAPPER
                                + ">"));
        if (document.isEmpty()) {
            return units;
        }
        final Element root = document.get().getDocumentElement();
        final List<Element> containers = WRAPPER.equals(root.getLocalName())
                ? children(root)
                : List.of(root);
        containers.forEach(container -> units.addAll(children(container)));
        return units;
    }

    private static Outcome outcome(final Element unit) {
        if (DeclaredSkips.NAMESPACE.equals(unit.getNamespaceURI())) {
            return DeclaredSkips.UNEXPECTED.equals(unit.getLocalName())
                    ? Outcome.HELD
                    : Outcome.SKIPPED;
        }
        return unit.getElementsByTagNameNS(DeclaredSkips.NAMESPACE, DeclaredSkips.UNEXPECTED).getLength() > 0
                ? Outcome.HELD
                : Outcome.EVENT;
    }

    private static String reason(final Element unit) {
        if (DeclaredSkips.NAMESPACE.equals(unit.getNamespaceURI())) {
            return unit.getAttribute(DeclaredSkips.REASON);
        }
        final NodeList unexpected = unit.getElementsByTagNameNS(DeclaredSkips.NAMESPACE, DeclaredSkips.UNEXPECTED);
        return unexpected.getLength() > 0
                ? ((Element) unexpected.item(0)).getAttribute(DeclaredSkips.REASON)
                : null;
    }

    // Every value in an event, below the event element, each with the slot that wrote it
    private static List<MappingPreviewLeaf> leaves(final Element event, final Map<String, String> slots) {
        final List<MappingPreviewLeaf> leaves = new ArrayList<>();
        for (final Element child : children(event)) {
            leaves(child, child.getLocalName(), slots, leaves);
        }
        return leaves;
    }

    private static void leaves(final Element element,
                               final String path,
                               final Map<String, String> slots,
                               final List<MappingPreviewLeaf> leaves) {
        final NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            final Attr attribute = (Attr) attributes.item(i);
            if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())) {
                final String attributePath = path + "/@" + attribute.getLocalName();
                leaves.add(new MappingPreviewLeaf(attributePath, attribute.getValue(), slots.get(attributePath)));
            }
        }
        final String text = ownText(element);
        if (!text.isEmpty()) {
            leaves.add(new MappingPreviewLeaf(path, text, slots.get(path)));
        }
        for (final Element child : children(element)) {
            leaves(child, path + "/" + child.getLocalName(), slots, leaves);
        }
    }

    private static String ownText(final Element element) {
        final StringBuilder text = new StringBuilder();
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE) {
                text.append(child.getNodeValue());
            }
        }
        return text.toString().strip();
    }

    private static List<Element> children(final Element element) {
        final List<Element> children = new ArrayList<>();
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof final Element inner) {
                children.add(inner);
            }
        }
        return children;
    }

    private static Optional<Document> parse(final String xml) {
        try {
            return Optional.of(ConfinedXml.document(xml));
        } catch (final Exception e) {
            return Optional.empty();
        }
    }

    private static String serialise(final Node node) {
        try {
            final TransformerFactory factory = TransformerFactory.newDefaultInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            final Transformer transformer = factory.newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            final StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(node), new StreamResult(writer));
            return writer.toString();
        } catch (final TransformerException e) {
            return null;
        }
    }


    // --------------------------------------------------------------------------------


    // One record: the probe's reading, its fields, where it is in the text, and what the stylesheet wrote
    private record Run(MappingProbe.Read read,
                       List<FieldPaths.Field> fields,
                       RawSpans.Found found,
                       Element unit) {

    }
}
