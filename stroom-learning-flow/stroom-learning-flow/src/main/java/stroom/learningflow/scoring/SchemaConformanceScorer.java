/*
 * Copyright 2016-2026 Crown Copyright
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

package stroom.learningflow.scoring;

import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.ScorerParameters;
import stroom.pipeline.errorhandler.ErrorReceiver;
import stroom.pipeline.errorhandler.ErrorReceiverProxy;
import stroom.pipeline.filter.AbstractXMLFilter;
import stroom.pipeline.filter.SchemaFilter;
import stroom.pipeline.filter.SplitFilter;
import stroom.pipeline.xmlschema.FindXMLSchemaCriteria;
import stroom.pipeline.xmlschema.XmlSchemaStore;
import stroom.security.api.SecurityContext;
import stroom.util.shared.ElementId;
import stroom.util.shared.ErrorType;
import stroom.util.shared.Location;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;
import stroom.xmlschema.shared.XmlSchemaDoc;

import jakarta.inject.Inject;
import jakarta.inject.Provider;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/// The schema conformance scorer, a gate in every preset: the proportion of records that validate against
/// the document's target schema (or, where it names none, the `EVENTS` schema group). Records are judged
/// individually, as `SchemaFilterSplit` judges them: the output is split one top-level element at a time
/// into Stroom's own `SchemaFilter`.
///
/// The feedback is every fault the validator found, as Stroom formats them for people, e.g. "Invalid
/// content was found starting with element 'EventDetail'. One of '{EventSource}' is expected.", each said
/// once with the records it was found in. It is preceded by what the schema says the elements in question
/// may contain ([ContentModels]), because a validator names one missing child at a time, and a model told
/// only that would fix the content one child per candidate. Each record's faults are all given, not only its
/// first: run LF12-14-D's first stylesheets had four to six faults a record, and a model shown one a turn
/// fixed one a turn. It applies to a step that transformed records into records; a parser's records
/// follow the input's structure and are judged by the stream-level scorers.
///
/// The schema filter is pipeline-scoped on a node and reports through the pipeline's error receiver,
/// which is swapped for a recording one for the length of the run. Both are resolved when a score is
/// taken, inside the pipeline scope the scoring runs in, so an instance can be built outside a pipeline
/// scope. This is the same arrangement as `DataSplitterCompiler`, with the same consequence: an instance
/// must only be used by one thread.
public final class SchemaConformanceScorer implements Scorer {

    /// The schema group of the event-logging schemas in Stroom's content packs, which is what a document
    /// naming no target schema is judged against.
    static final String EVENTS_GROUP = "EVENTS";
    private static final ElementId CONFORMANCE = new ElementId("SchemaConformance");
    /// How many different faults are listed; the rest are counted.
    private static final int FAULTS_SHOWN = 8;
    /// How many of a fault's records are named; the rest are counted.
    private static final int RECORDS_NAMED = 3;
    /// How long a fault's message may be: a pattern facet's message quotes the whole pattern.
    private static final int LONGEST_MESSAGE = 300;
    // A value a message quotes, which differs from record to record where the fault does not
    private static final Pattern QUOTED_VALUE = Pattern.compile("(?i)(value )'[^']*'|'[^']*'( is not a valid value)");
    private static final Pattern SIMPLE = Pattern.compile("Element '([^']+)' is a simple type");

    private static final Pattern INCOMPLETE = Pattern.compile("The content of element '([^']+)' is not complete");
    private static final Pattern UNEXPECTED = Pattern.compile(
            "Invalid content was found starting with element '\\{?([^'}]+)\\}?'\\. "
            + "One of '\\{([^}]*)\\}' is expected");
    private static final int HINTS_SHOWN = 3;

    private final Provider<SchemaFilter> schemaFilters;
    private final Provider<ErrorReceiverProxy> errorReceiverProxyProvider;
    private final XmlSchemaStore schemaStore;
    private final SecurityContext securityContext;
    private final Map<String, ContentModels> contentModels = new HashMap<>();

    @Inject
    public SchemaConformanceScorer(final Provider<SchemaFilter> schemaFilters,
                                   final Provider<ErrorReceiverProxy> errorReceiverProxyProvider,
                                   final XmlSchemaStore schemaStore,
                                   final SecurityContext securityContext) {
        this.schemaFilters = schemaFilters;
        this.errorReceiverProxyProvider = errorReceiverProxyProvider;
        this.schemaStore = schemaStore;
        this.securityContext = securityContext;
    }

    @Override
    public Check type() {
        return Check.CONFORMANCE;
    }

    @Override
    public Optional<Score> score(final ScorerParameters parameters,
                                 final Attempted step,
                                 final TargetSchema target) {
        final String output = step.result().output();
        final Optional<OutputRecords> parsed = OutputRecords.ofTransformed(step)
                .filter(records -> !records.records().isEmpty());
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        final int total = parsed.get().records().size();
        final RecordErrors errors = new RecordErrors();
        final RecordCounter counter = new RecordCounter(errors);
        final ErrorReceiverProxy errorReceiverProxy = errorReceiverProxyProvider.get();
        final ErrorReceiver previous = errorReceiverProxy.getErrorReceiver();
        errorReceiverProxy.setErrorReceiver(errors);
        try {
            final SchemaFilter schemaFilter = schemaFilters.get();
            schemaFilter.setElementId(CONFORMANCE);
            schemaFilter.setSchemaConstraint(constraint(target));
            counter.setTarget(schemaFilter);
            final SplitFilter split = new SplitFilter();
            split.setSplitCount(1);
            split.setTarget(counter);

            split.startProcessing();
            try {
                split.startStream();
                final XMLReader reader = ConfinedXml.reader();
                // A declared skip is this module's own marker, not an event, and no schema allows it, so
                // validating it would fail every feed that has header lines.
                reader.setContentHandler(DeclaredSkips.stripping(split));
                reader.parse(new InputSource(new StringReader(output)));
                split.endStream();
            } finally {
                split.endProcessing();
            }
        } catch (final SAXException | IOException | RuntimeException e) {
            // The output has already parsed once, when it was counted, so a failure here is the
            // validator's, and every record it did not get to judge counts as not conforming.
            errors.log(Severity.FATAL_ERROR, null, CONFORMANCE, e.getMessage(), ErrorType.GENERIC, e);
        } finally {
            errorReceiverProxy.setErrorReceiver(previous);
        }

        // Records the validator never reached count as failing, not as conforming.
        final int passing = Math.max(0, counter.records - errors.failing.size());
        final int failing = total - passing;
        final List<StoredError> diagnostics = new ArrayList<>();
        final List<Fault> faults = faults(errors.failing);
        // The schema's description goes first, because it lets the model fix all the missing children in
        // one attempt instead of one per candidate.
        if (!faults.isEmpty()) {
            diagnostics.addAll(hints(constraint(target), faults.stream().map(Fault::message).toList()));
            diagnostics.add(new StoredError(Severity.WARNING, null, CONFORMANCE, failing + " of " + total
                    + " record(s) do not validate, with " + faults.size() + " different fault(s). Fix them all at "
                    + "once: each is listed with the records it is in."));
        }
        faults.stream().limit(FAULTS_SHOWN).forEach(fault -> diagnostics.add(new StoredError(Severity.WARNING,
                null, CONFORMANCE, fault.where() + ": " + fault.message())));
        if (faults.size() > FAULTS_SHOWN) {
            diagnostics.add(new StoredError(Severity.WARNING, null, CONFORMANCE,
                    (faults.size() - FAULTS_SHOWN) + " more different fault(s) are not shown"));
        }
        // The validator counts records from one; the output's records are indexed from zero. An error
        // raised before any record began (e.g. the validator failing to start) is keyed zero and names no
        // record. Records the validator never reached also fail: every index after the last one it reached.
        final Set<Integer> failingRecords = new TreeSet<>();
        for (final int record : errors.failing.keySet()) {
            if (record >= 1) {
                failingRecords.add(record - 1);
            }
        }
        for (int record = counter.records; record < total; record++) {
            failingRecords.add(record);
        }
        return Optional.of(new Score(type(), (double) passing / total, diagnostics, failingRecords));
    }

    /// Chooses which schemas the output is validated against: the single schema version the document
    /// names as its target or, where it names none, every schema in the `EVENTS` group. The latter keeps
    /// documents saved before the target schema setting existed behaving as they did, since the check's
    /// old schema group setting defaulted to `EVENTS`.
    ///
    /// @param target The document's target schema, or null.
    /// @return The criteria.
    private static FindXMLSchemaCriteria constraint(final TargetSchema target) {
        if (target == null) {
            final FindXMLSchemaCriteria criteria = new FindXMLSchemaCriteria();
            criteria.setSchemaGroup(EVENTS_GROUP);
            return criteria;
        }
        return target.criteria();
    }

    /// Builds hints from what the schema says about the elements the messages complain of: the whole
    /// content model of an element reported as incomplete, and of the parents that could hold an
    /// unexpected child as well as what was expected instead. Only a few distinct hints are given, so the
    /// feedback stays readable.
    private List<StoredError> hints(final FindXMLSchemaCriteria constraint, final Collection<String> messages) {
        final Set<String> texts = new LinkedHashSet<>();
        final Set<String> misplaced = new LinkedHashSet<>();
        final Set<String> simple = new LinkedHashSet<>();
        try {
            final ContentModels models = contentModels.computeIfAbsent(key(constraint), ignored -> load(constraint));
            for (final String message : messages) {
                final Matcher holdsText = SIMPLE.matcher(message);
                if (holdsText.find()) {
                    simple.add(local(holdsText.group(1)) + " holds a value only: write the value directly inside "
                               + "it, with no elements of its own");
                }
                final Matcher incomplete = INCOMPLETE.matcher(message);
                if (incomplete.find()) {
                    texts.addAll(models.describe(local(incomplete.group(1))));
                }
                final Matcher unexpected = UNEXPECTED.matcher(message);
                if (unexpected.find()) {
                    final String found = local(unexpected.group(1));
                    final List<String> expected = Arrays.stream(unexpected.group(2).split(","))
                            .map(SchemaConformanceScorer::local)
                            .filter(name -> !name.isEmpty())
                            .toList();
                    if (expected.contains(found)) {
                        // The right name in the wrong namespace, most often a literal result element
                        // outside the stylesheet's default namespace.
                        misplaced.add(found + " was found where " + found + " is expected, so it is in the wrong "
                                      + "namespace or none" + models.namespace()
                                              .map(ns -> ": declare xmlns=\"" + ns + "\" on the xsl:stylesheet "
                                                         + "element so every literal result element is in it")
                                              .orElse(""));
                    } else {
                        texts.addAll(models.describeParentsOf(found, expected));
                    }
                }
                if (texts.size() >= HINTS_SHOWN) {
                    break;
                }
            }
        } catch (final RuntimeException e) {
            // The hints are best effort; the score and the validator's own messages stand without them.
            return List.of();
        }
        final List<StoredError> hints = new ArrayList<>();
        misplaced.forEach(text -> hints.add(new StoredError(Severity.WARNING, null, CONFORMANCE, text)));
        simple.forEach(text -> hints.add(new StoredError(Severity.WARNING, null, CONFORMANCE, text)));
        for (final String text : texts.stream().limit(HINTS_SHOWN).toList()) {
            hints.add(new StoredError(Severity.WARNING, null, CONFORMANCE, "The schema says: " + text
                                                                            + ". Add every required child at once, "
                                                                            + "not one per attempt."));
        }
        if (!texts.isEmpty()) {
            hints.add(new StoredError(Severity.INFO, null, CONFORMANCE, "Notation: " + ContentModels.legend()));
        }
        return hints;
    }

    /// Gathers the records' faults: each different message once, in the order first found, with the records it
    /// was found in. Messages that differ only in the value they quote are one fault.
    ///
    /// @param failing Each failing record's messages, by the validator's one-based record number.
    /// @return The faults, those found in most records first.
    static List<Fault> faults(final Map<Integer, List<String>> failing) {
        final Map<String, Fault> faults = new LinkedHashMap<>();
        failing.forEach((record, messages) -> messages.forEach(message -> faults
                .computeIfAbsent(QUOTED_VALUE.matcher(message).replaceAll("$1'…'$2"),
                        ignored -> new Fault(shortened(message), new ArrayList<>()))
                .records().add(record)));
        return faults.values().stream()
                .sorted(Comparator.comparingInt((Fault fault) -> fault.records().size()).reversed())
                .toList();
    }

    private static String shortened(final String message) {
        return message.length() <= LONGEST_MESSAGE
                ? message
                : message.substring(0, LONGEST_MESSAGE) + "…";
    }

    /// The key the content models are cached under: a group, or one schema version's namespace and system
    /// id.
    private static String key(final FindXMLSchemaCriteria criteria) {
        return criteria.getSchemaGroup() + "\u0000" + criteria.getNamespaceURI() + "\u0000"
               + criteria.getSystemId();
    }

    /// Loads the schemas the validator uses, as the processing user, since the stream's user need not be
    /// able to read schema documents to have their output judged against them.
    private ContentModels load(final FindXMLSchemaCriteria criteria) {
        return securityContext.asProcessingUserResult(() -> new ContentModels(
                schemaStore.find(criteria).getValues().stream()
                        .map(XmlSchemaDoc::getData)
                        .filter(Objects::nonNull)
                        .toList()));
    }

    /// Converts a name as Xerces writes it in a message (possibly quoted, prefixed or in braces) to a local
    /// name.
    private static String local(final String written) {
        final String bare = written.trim().replace("\"", "").replace("{", "").replace("}", "");
        return bare.substring(bare.lastIndexOf(':') + 1);
    }

    /// Sits between the split and the schema filter and counts the records, so that every error the
    /// validator raises can be attributed to the record currently passing through.
    private static final class RecordCounter extends AbstractXMLFilter {

        private final RecordErrors errors;
        private int records;

        private RecordCounter(final RecordErrors errors) {
            this.errors = errors;
        }

        @Override
        public void startDocument() throws SAXException {
            records++;
            errors.current = records;
            super.startDocument();
        }
    }

    /// Records the first error at or above `ERROR` for each record that raised one, by record number.
    private static final class RecordErrors implements ErrorReceiver {

        private final Map<Integer, List<String>> failing = new LinkedHashMap<>();
        private int current;

        @Override
        public void log(final Severity severity,
                        final Location location,
                        final ElementId elementId,
                        final String message,
                        final ErrorType errorType,
                        final Throwable e) {
            if (severity.greaterThanOrEqual(Severity.ERROR)) {
                final List<String> messages = failing.computeIfAbsent(current, ignored -> new ArrayList<>());
                if (!messages.contains(message)) {
                    messages.add(message);
                }
            }
        }
    }


    // --------------------------------------------------------------------------------


    /// One fault the validator found, and the records it was found in.
    ///
    /// @param message The message, as the first record that has it gave it.
    /// @param records The records, by the validator's one-based number.
    record Fault(String message, List<Integer> records) {

        /// Names the records the fault is in: the first few, and how many more.
        ///
        /// @return E.g. "Record 4" or "Records 1, 2, 3 and 39 more".
        String where() {
            final String named = records.stream().limit(RECORDS_NAMED).map(String::valueOf)
                    .collect(Collectors.joining(", "));
            if (records.size() == 1) {
                return "Record " + named;
            }
            return "Records " + named + (records.size() > RECORDS_NAMED
                    ? " and " + (records.size() - RECORDS_NAMED) + " more"
                    : "");
        }
    }
}
