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

package stroom.pathways.impl;

import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.otel.trace.AnyValue;
import stroom.pathways.shared.otel.trace.KeyValue;
import stroom.pathways.shared.otel.trace.NanoDuration;
import stroom.pathways.shared.otel.trace.Span;
import stroom.pathways.shared.otel.trace.SpanKind;
import stroom.pathways.shared.otel.trace.Trace;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.DeniedLock;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.NamePathKey;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.pathways.shared.pathway.StringSet;
import stroom.pathways.shared.pathway.StringValue;
import stroom.util.shared.Severity;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How {@link PathwayLocks} decide what a trace may teach the model, as enforced by {@link NodeMutatorImpl}.
 *
 * <p>A lock hangs off each level of the document &rarr; pathway &rarr; node &rarr; constraint chain, and
 * each carries three permissions: <em>node discovery</em> (may a new node appear), <em>constraint
 * discovery</em> (may a new constraint appear) and <em>constraint mutation</em> (may a constraint
 * already there be loosened). These tests cover three things:
 *
 * <ol>
 *   <li><b>Direct locks</b> — a lock set false at one level stops exactly the operation it names and
 *       nothing else: a blocked change is neither applied to the returned model nor recorded as a
 *       mutation, and an error is reported instead.</li>
 *   <li><b>Cascading down</b> — a lock set high in the chain (the document, the pathway, or an ancestor
 *       node) reaches the operations lower down, even where the lower level sets no lock of its own.</li>
 *   <li><b>Agreement of locks</b> — the locks along the chain are anded, so a level cannot re-open what
 *       a level above it has shut (an unlocked node under a locked pathway stays locked), a lock left at
 *       its default of allow restricts nothing, and a lock on one constraint leaves its siblings free.</li>
 * </ol>
 */
class TestPathwayLocks {

    private static final String OPERATION = "ProcessorTaskCreatorJob.run";
    private static final String METHOD = "attribute.http.method";
    private static final String TRACE_ID = "0a0b0c0d0e0f00010203040506070809";
    private static final long BASE = 1_700_000_000_000_000_000L;


    // --------------------------------------------------------------------------------
    // Direct locks: each permission, set false at the document or the pathway, stops just its own
    // operation.
    // --------------------------------------------------------------------------------


    @Test
    void nodeDiscoveryLockStopsANewPathwayComingIntoBeing() {
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();

        final PathNode result = mutator.process(
                trace("GET", "A"), key(), null, rec, doc(locks(false, true, true)), null);

        assertThat(result)
                .as("no node may be discovered, so the root the pathway needs is never made")
                .isNull();
        assertThat(mutator.getMutations()).isEmpty();
        assertThat(rec.errors()).anyMatch(m -> m.contains("Invalid path"));
    }

    @Test
    void nodeDiscoveryLockStopsANewChildBeingAdded() {
        final PathNode root = learn(trace("GET", "A"));

        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                trace("GET", "A", "B"), key(), root, rec, doc(locks(false, true, true)), null);

        assertThat(childNames(result))
                .as("the known child stays, the new one is refused")
                .contains("A")
                .doesNotContain("B");
        assertThat(types(mutator)).doesNotContain(MutationType.NODE_ADDED);
        assertThat(rec.errors()).anyMatch(m -> m.contains("Invalid path"));
    }

    @Test
    void constraintDiscoveryLockStopsConstraintsBeingLearnt() {
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();

        // Nodes may be discovered but constraints may not, so the pathway and its node appear with
        // nothing learnt about them. Set on the pathway, because the document's discovery lock lets a
        // node the trace has just brought in learn its constraints.
        final PathNode result = mutator.process(
                trace("GET", "A"), key(), null, rec, doc(), locks(true, false, true));

        assertThat(result).isNotNull();
        assertThat(result.getConstraints())
                .as("the root node exists but learnt no constraints")
                .isNullOrEmpty();
        assertThat(types(mutator))
                .contains(MutationType.PATHWAY_ADDED, MutationType.NODE_ADDED)
                .doesNotContain(MutationType.CONSTRAINT_ADDED);
        assertThat(rec.errors()).anyMatch(m -> m.contains("Constraint not found"));
    }

    @Test
    void allowingNodeDiscoveryButBlockingBothConstraintLocksLearnsNodesWithNoConstraints() {
        // A pathway that lets nodes be discovered but refuses both to discover a constraint and to
        // mutate one. The nodes should appear carrying nothing.
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();

        final PathNode result = mutator.process(
                trace("GET", "A"), key(), null, rec, doc(), locks(true, false, false));

        assertThat(result)
                .as("node discovery is allowed, so the root is made")
                .isNotNull();
        assertThat(result.getConstraints())
                .as("but the root learns no constraints")
                .isNullOrEmpty();
        assertThat(childNames(result))
                .as("the child is discovered too")
                .contains("A");
        assertThat(child(result, "A").getConstraints())
                .as("and it likewise learns no constraints")
                .isNullOrEmpty();
        assertThat(types(mutator))
                .contains(MutationType.PATHWAY_ADDED, MutationType.NODE_ADDED)
                .doesNotContain(MutationType.CONSTRAINT_ADDED);
    }

    @Test
    void constraintMutationLockStopsAConstraintWidening() {
        final PathNode root = learn(trace("GET", "A"));

        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                trace("POST", "A"), key(), root, rec, doc(locks(true, true, false)), null);

        assertThat(constraintValue(result, METHOD))
                .as("the value the model already held is kept, not widened to admit POST")
                .isEqualTo(new StringValue("GET"));
        assertThat(mutationsFor(mutator, METHOD)).isEmpty();
        assertThat(rec.errors()).anyMatch(m -> m.contains("Unexpected string"));
    }

    @Test
    void constraintMutationLockStopsARequiredConstraintBecomingOptional() {
        final PathNode root = learn(trace("GET", "A"));

        // The second trace carries no http.method, which would normally loosen that required
        // constraint to optional. Constraint mutation is locked, so the loosening is refused and
        // reported rather than recorded as a change, and the constraint is kept as it was.
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                trace(null, "A"), key(), root, rec, doc(locks(true, true, false)), null);

        assertThat(types(mutator))
                .as("the required -> optional change is a mutation, so a locked model refuses it")
                .doesNotContain(MutationType.CONSTRAINT_OPTIONAL);
        assertThat(rec.errors()).anyMatch(m -> m.contains("Constraint required"));
        assertThat(constraint(result, METHOD))
                .as("the refused constraint stays as it was")
                .isEqualTo(constraint(root, METHOD));
    }


    // --------------------------------------------------------------------------------
    // Cascading: a lock set high in the chain reaches operations lower down.
    // --------------------------------------------------------------------------------


    @Test
    void aDocumentLockReachesADeepNode() {
        final PathNode root = learn(deepTrace("B"));

        // The document forbids node discovery; the node two levels down answers to it even though no
        // lock is set anywhere between them.
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                deepTrace("B", "C"), key(), root, rec, doc(locks(false, true, true)), null);

        assertThat(childNames(child(result, "A")))
                .as("the grandchild under A is refused by the document-wide lock")
                .contains("B")
                .doesNotContain("C");
        assertThat(types(mutator)).doesNotContain(MutationType.NODE_ADDED);
    }

    @Test
    void anAncestorNodeLockReachesItsDescendant() {
        final PathNode learnt = learn(deepTrace("B"));
        // Lock the root node only; the intermediate node A carries no lock of its own.
        final PathNode root = withNodeLocks(learnt, OPERATION, locks(false, true, true));

        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                deepTrace("B", "C"), key(), root, rec, doc(), null);

        assertThat(childNames(child(result, "A")))
                .as("a lock on the root node holds for a child of A, two levels below it")
                .doesNotContain("C");
    }


    // --------------------------------------------------------------------------------
    // Agreement: the locks along the chain are anded together.
    // --------------------------------------------------------------------------------


    @Test
    void anUnlockedNodeUnderALockedPathwayIsLocked() {
        final PathNode learnt = learn(trace("GET", "A"));
        // The node explicitly allows node discovery.
        final PathNode root = withNodeLocks(learnt, OPERATION, locks(true, true, true));

        // The pathway forbids it. Anded together, forbidden wins.
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                trace("GET", "A", "B"), key(), root, rec, doc(), locks(false, true, true));

        assertThat(childNames(result))
                .as("the node saying yes cannot overrule the pathway saying no")
                .doesNotContain("B");
    }

    @Test
    void aNodesOwnLockHoldsEvenWhenEverythingAboveAllows() {
        final PathNode learnt = learn(trace("GET", "A"));
        final PathNode root = withNodeLocks(learnt, OPERATION, locks(false, true, true));

        // Document and pathway both say nothing, so only the node's own lock applies.
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                trace("GET", "A", "B"), key(), root, rec, doc(), null);

        assertThat(childNames(result))
                .as("a node locked against discovery refuses a new child on its own say-so")
                .doesNotContain("B");
    }

    @Test
    void theThreeLocksAreIndependentSoSettingOneLeavesTheOthersOpen() {
        final PathNode root = learn(trace("GET", "A"));

        // Only node discovery is locked. The trace both adds a new child (refused) and widens an
        // existing constraint (allowed, because that lock is left unset).
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                trace("POST", "A", "B"), key(), root, rec, doc(locks(false, true, true)), null);

        assertThat(childNames(result))
                .as("node discovery is locked")
                .doesNotContain("B");
        assertThat(constraintValue(result, METHOD))
                .as("constraint mutation is not locked, so the widening still happens")
                .isEqualTo(new StringSet(Set.of("GET", "POST")));
        assertThat(mutationsFor(mutator, METHOD))
                .extracting(PathwayMutation::getType)
                .contains(MutationType.CONSTRAINT_SET_EXPANDED);
    }

    @Test
    void aLockOnOneConstraintLeavesItsSiblingsFree() {
        final PathNode learnt = learn(trace("GET", 1, "A"));
        // Lock only the http.method constraint against mutation.
        final PathNode root = withConstraintLock(learnt, OPERATION, METHOD, false);

        // This trace would widen both http.method (GET -> {GET,POST}) and duration (1ms -> a range).
        final Recorder rec = new Recorder();
        final NodeMutatorImpl mutator = mutator();
        final PathNode result = mutator.process(
                trace("POST", 999, "A"), key(), root, rec, doc(), null);

        assertThat(constraintValue(result, METHOD))
                .as("the locked constraint keeps the single value it held")
                .isEqualTo(new StringValue("GET"));
        assertThat(mutationsFor(mutator, METHOD)).isEmpty();

        assertThat(mutationsFor(mutator, "duration"))
                .as("a sibling constraint, carrying no lock, still widens")
                .isNotEmpty();
        assertThat(rec.errors()).anyMatch(m -> m.contains("Unexpected string"));
    }


    // --------------------------------------------------------------------------------
    // Violations: a refused change is recorded as a violation, the counterpart to the mutation it
    // would have been. The lock that refused it and the change it would have made are both kept.
    // --------------------------------------------------------------------------------


    @Test
    void aRefusedWideningIsRecordedAsAViolation() {
        final PathNode root = learn(trace("GET", "A"));

        final NodeMutatorImpl mutator = mutator();
        mutator.process(trace("POST", "A"), key(), root, quiet(), doc(locks(true, true, false)), null);

        assertThat(violationsFor(mutator, METHOD))
                .hasSize(1)
                .first()
                .satisfies(v -> {
                    assertThat(v.getDeniedLock()).isEqualTo(DeniedLock.CONSTRAINT_MUTATION);
                    assertThat(v.getAttemptedType()).isEqualTo(MutationType.CONSTRAINT_SET_EXPANDED);
                    assertThat(v.getCurrentValue()).isEqualTo(new StringValue("GET"));
                    assertThat(v.getAttemptedValue()).isEqualTo(new StringValue("POST"));
                    assertThat(v.getNodePath()).containsExactly(OPERATION);
                });
    }

    @Test
    void aRefusedChildIsRecordedAsANodeDiscoveryViolation() {
        final PathNode root = learn(trace("GET", "A"));

        final NodeMutatorImpl mutator = mutator();
        mutator.process(trace("GET", "A", "B"), key(), root, quiet(), doc(locks(false, true, true)), null);

        assertThat(mutator.getViolations())
                .anySatisfy(v -> {
                    assertThat(v.getDeniedLock()).isEqualTo(DeniedLock.NODE_DISCOVERY);
                    assertThat(v.getAttemptedType()).isEqualTo(MutationType.NODE_ADDED);
                    assertThat(v.getNodePath()).containsExactly(OPERATION, "B");
                });
    }

    @Test
    void aRefusedPathwayRootRecordsNoViolation() {
        final NodeMutatorImpl mutator = mutator();
        mutator.process(trace("GET", "A"), key(), null, quiet(), doc(locks(false, true, true)), null);

        assertThat(mutator.getViolations()).isEmpty();
    }

    @Test
    void aRefusedConstraintIsRecordedAsADiscoveryViolation() {
        final NodeMutatorImpl mutator = mutator();
        mutator.process(trace("GET", "A"), key(), null, quiet(), doc(), locks(true, false, true));

        assertThat(violationsFor(mutator, METHOD))
                .anySatisfy(v -> {
                    assertThat(v.getDeniedLock()).isEqualTo(DeniedLock.CONSTRAINT_DISCOVERY);
                    assertThat(v.getAttemptedType()).isEqualTo(MutationType.CONSTRAINT_ADDED);
                    assertThat(v.getAttemptedValue()).isEqualTo(new StringValue("GET"));
                });
    }

    @Test
    void aRefusedRequiredToOptionalIsRecordedAsAViolation() {
        final PathNode root = learn(trace("GET", "A"));

        final NodeMutatorImpl mutator = mutator();
        mutator.process(trace(null, "A"), key(), root, quiet(), doc(locks(true, true, false)), null);

        assertThat(violationsFor(mutator, METHOD))
                .anySatisfy(v -> {
                    assertThat(v.getDeniedLock()).isEqualTo(DeniedLock.CONSTRAINT_MUTATION);
                    assertThat(v.getAttemptedType()).isEqualTo(MutationType.CONSTRAINT_OPTIONAL);
                });
    }

    @Test
    void aLockOnOneConstraintRecordsAViolationOnlyForIt() {
        final PathNode learnt = learn(trace("GET", 1, "A"));
        final PathNode root = withConstraintLock(learnt, OPERATION, METHOD, false);

        final NodeMutatorImpl mutator = mutator();
        mutator.process(trace("POST", 999, "A"), key(), root, quiet(), doc(), null);

        assertThat(violationsFor(mutator, METHOD))
                .as("the locked constraint's refused widening is recorded")
                .hasSize(1);
        assertThat(violationsFor(mutator, "duration"))
                .as("the sibling widened, so it has no violation")
                .isEmpty();
    }

    @Test
    void anAllowedChangeRecordsNoViolation() {
        final PathNode root = learn(trace("GET", "A"));

        // Node discovery is locked but constraint mutation is not, so the new child is refused while the
        // widening succeeds. Only the refusal is a violation.
        final NodeMutatorImpl mutator = mutator();
        mutator.process(trace("POST", "A", "B"), key(), root, quiet(), doc(locks(false, true, true)), null);

        assertThat(violationsFor(mutator, METHOD))
                .as("constraint mutation was allowed, so the widening is a mutation, not a violation")
                .isEmpty();
        assertThat(mutator.getViolations())
                .as("only the refused child is a violation")
                .allSatisfy(v -> assertThat(v.getDeniedLock()).isEqualTo(DeniedLock.NODE_DISCOVERY));
    }


    // --------------------------------------------------------------------------------
    // Arriving nodes: a node the trace has just brought in may learn its constraints where only the
    // document forbids constraint discovery, but not where the pathway or a node above it does.
    // --------------------------------------------------------------------------------


    @Test
    void aDocumentConstraintDiscoveryLockLetsAnArrivingNodeLearn() {
        final PathNode result = mutator().process(
                trace("GET", "A"), key(), null, quiet(), doc(locks(true, false, true)), null);

        assertThat(constraintValue(result, METHOD))
                .as("the root came in with this trace, so it learns what the trace carried")
                .isEqualTo(new StringValue("GET"));
    }

    @Test
    void aDocumentConstraintDiscoveryLockStopsAKnownNodeLearning() {
        final PathNode root = learn(trace(null, "A"));

        final Recorder rec = new Recorder();
        final PathNode result = mutator().process(
                trace("GET", "A"), key(), root, rec, doc(locks(true, false, true)), null);

        assertThat(result.getConstraints()).doesNotContainKey(METHOD);
        assertThat(rec.errors()).anyMatch(m -> m.contains("Constraint not found"));
    }

    @Test
    void aNodeConstraintDiscoveryLockStopsAnArrivingChildLearning() {
        final PathNode learnt = learn(trace("GET", "A"));
        final PathNode root = withNodeLocks(learnt, OPERATION, locks(true, false, true));

        final PathNode result = mutator().process(
                trace("GET", "A", "B"), key(), root, quiet(), doc(), null);

        assertThat(childNames(result))
                .as("node discovery is allowed, so the child arrives")
                .contains("B");
        assertThat(child(result, "B").getConstraints())
                .as("but the lock on the node above it holds, arriving or not")
                .isNullOrEmpty();
    }

    @Test
    void aConstraintKeepsItsLockThroughATrace() {
        final PathNode learnt = learn(trace("GET", 1, "A"));
        final PathNode root = withConstraintLock(learnt, OPERATION, METHOD, false);

        final PathNode result = mutator().process(
                trace("GET", 999, "A"), key(), root, quiet(), doc(), null);

        assertThat(constraint(result, METHOD).getLocks())
                .isEqualTo(PathwayLocks.builder().allowConstraintMutation(false).build());
    }

    @Test
    void aLockedRequiredConstraintMissingFromATraceKeepsItsLock() {
        final PathNode learnt = learn(trace("GET", "A"));
        final PathNode root = withConstraintLock(learnt, OPERATION, METHOD, false);

        final PathNode result = mutator().process(
                trace(null, "A"), key(), root, quiet(), doc(), null);

        final Constraint constraint = constraint(result, METHOD);
        assertThat(constraint.isOptional()).isFalse();
        assertThat(constraint.getLocks())
                .isEqualTo(PathwayLocks.builder().allowConstraintMutation(false).build());
    }


    // --------------------------------------------------------------------------------
    // Helpers
    // --------------------------------------------------------------------------------


    private static PathNode learn(final Trace trace) {
        return mutator().process(trace, key(), null, quiet(), doc(), null);
    }

    private static PathwayLocks locks(final boolean nodeDiscovery,
                                      final boolean constraintDiscovery,
                                      final boolean constraintMutation) {
        return PathwayLocks.builder()
                .allowNodeDiscovery(nodeDiscovery)
                .allowConstraintDiscovery(constraintDiscovery)
                .allowConstraintMutation(constraintMutation)
                .build();
    }

    // The node of the given name, rebuilt to carry the given locks, wherever it sits in the tree.
    private static PathNode withNodeLocks(final PathNode node,
                                          final String name,
                                          final PathwayLocks locks) {
        if (name.equals(node.getName())) {
            return node.copy().locks(locks).build();
        }
        final List<PathNode> children = new ArrayList<>();
        for (final PathNode child : node.getChildren()) {
            children.add(withNodeLocks(child, name, locks));
        }
        return node.copy().children(children).build();
    }

    // The named constraint on the named node, rebuilt to carry a constraint-mutation lock.
    private static PathNode withConstraintLock(final PathNode node,
                                               final String nodeName,
                                               final String constraintName,
                                               final boolean allowConstraintMutation) {
        if (nodeName.equals(node.getName())) {
            final Map<String, Constraint> constraints = new HashMap<>(node.getConstraints());
            constraints.computeIfPresent(constraintName, (k, c) ->
                    c.copy().locks(PathwayLocks.builder()
                            .allowConstraintMutation(allowConstraintMutation)
                            .build()).build());
            return node.copy().constraints(constraints).build();
        }
        final List<PathNode> children = new ArrayList<>();
        for (final PathNode child : node.getChildren()) {
            children.add(withConstraintLock(child, nodeName, constraintName, allowConstraintMutation));
        }
        return node.copy().children(children).build();
    }

    private static List<String> childNames(final PathNode node) {
        return node.getChildren().stream().map(PathNode::getName).toList();
    }

    private static PathNode child(final PathNode node, final String name) {
        return node.getChildren().stream()
                .filter(c -> name.equals(c.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No child named " + name));
    }

    private static Constraint constraint(final PathNode node, final String name) {
        final Constraint constraint = node.getConstraints().get(name);
        assertThat(constraint).as("constraint " + name).isNotNull();
        return constraint;
    }

    private static Object constraintValue(final PathNode node, final String name) {
        return constraint(node, name).getValue();
    }

    private static List<MutationType> types(final NodeMutatorImpl mutator) {
        return mutator.getMutations().stream().map(PathwayMutation::getType).toList();
    }

    private static List<PathwayMutation> mutationsFor(final NodeMutatorImpl mutator, final String constraint) {
        return mutator.getMutations().stream()
                .filter(m -> constraint.equals(m.getConstraint()))
                .toList();
    }

    private static List<PathwayViolation> violationsFor(final NodeMutatorImpl mutator, final String constraint) {
        return mutator.getViolations().stream()
                .filter(v -> constraint.equals(v.getConstraint()))
                .toList();
    }

    private static NodeMutatorImpl mutator() {
        return new NodeMutatorImpl(
                new CanonicalSpanOrder(doc()),
                new IgnoredAttributes(List.of()),
                new IgnoredSpans(List.of()));
    }

    private static NamePathKey key() {
        return new NamePathKey(OPERATION);
    }

    private static MessageReceiver quiet() {
        return (severity, message) -> {
        };
    }

    private static PathwaysDoc doc() {
        return doc(null);
    }

    private static PathwaysDoc doc(final PathwayLocks locks) {
        return PathwaysDoc.builder()
                .uuid(UUID.randomUUID().toString())
                .name("Test Pathways")
                .locks(locks)
                .build();
    }

    // OPERATION with the given direct children, the root carrying the given http.method.
    private static Trace trace(final String method, final String... childNames) {
        return trace(method, 1, childNames);
    }

    private static Trace trace(final String method, final int rootMillis, final String... childNames) {
        final Span root = span(OPERATION, "r0", "", 0, rootMillis, method);
        final List<Span> children = new ArrayList<>(childNames.length);
        for (int i = 0; i < childNames.length; i++) {
            children.add(span(childNames[i], "c" + i, "r0", i + 1, 1, null));
        }

        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(root));
        if (!children.isEmpty()) {
            byParent.put("r0", children);
        }
        return new Trace(TRACE_ID, byParent);
    }

    // OPERATION -> A -> the given grandchildren, so a lock can be tested two levels down.
    private static Trace deepTrace(final String... grandChildren) {
        final Span root = span(OPERATION, "r0", "", 0, 1, "GET");
        final Span a = span("A", "a0", "r0", 1, 1, null);
        final List<Span> grandchildren = new ArrayList<>(grandChildren.length);
        for (int i = 0; i < grandChildren.length; i++) {
            grandchildren.add(span(grandChildren[i], "g" + i, "a0", 2 + i, 1, null));
        }

        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(root));
        byParent.put("r0", List.of(a));
        if (!grandchildren.isEmpty()) {
            byParent.put("a0", grandchildren);
        }
        return new Trace(TRACE_ID, byParent);
    }

    private static Span span(final String name,
                             final String spanId,
                             final String parentSpanId,
                             final int startMillis,
                             final int durationMillis,
                             final String method) {
        final long start = BASE + NanoDuration.ofMillis(startMillis).getNanos();
        final Span.Builder builder = Span.builder()
                .name(name)
                .spanId(spanId)
                .parentSpanId(parentSpanId)
                .kind(SpanKind.SPAN_KIND_INTERNAL)
                .startTimeUnixNano(Long.toString(start))
                .endTimeUnixNano(Long.toString(start + NanoDuration.ofMillis(durationMillis).getNanos()));
        if (method != null) {
            builder.attributes(List.of(KeyValue.builder()
                    .key("http.method")
                    .value(new AnyValue(method, null, null, null, null, null, null))
                    .build()));
        }
        return builder.build();
    }


    // --------------------------------------------------------------------------------


    // Keeps the errors a locked run reports, so a test can show the change was refused rather than
    // quietly skipped.
    private static final class Recorder implements MessageReceiver {

        private final List<String> errors = new ArrayList<>();

        @Override
        public void log(final Severity severity, final Supplier<String> message) {
            if (Severity.ERROR.equals(severity)) {
                errors.add(message.get());
            }
        }

        private List<String> errors() {
            return errors;
        }
    }
}
