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
import stroom.pathways.shared.otel.trace.SpanEvent;
import stroom.pathways.shared.otel.trace.SpanKind;
import stroom.pathways.shared.otel.trace.Trace;
import stroom.pathways.shared.pathway.AnyTypeValue;
import stroom.pathways.shared.pathway.LongValue;
import stroom.pathways.shared.pathway.NamePathKey;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.StringValue;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Span events learnt as constraints: how many times each event happened in a span, and the values
 * of the attributes it gave, named {@code event.<name>.count} and {@code event.<name>.<key>}.
 */
class TestSpanEventConstraints {

    private static final String OPERATION = "GET /orders";
    private static final long BASE = 1_700_000_000_000_000_000L;

    @Test
    void anEventGivesACountAndItsAttributes() {
        final PathNode root = learn(null, List.of(),
                trace(List.of(event("exception", attribute("exception.type", "IOException")))));

        assertThat(root.getConstraints().get("event.exception.count").getValue())
                .isEqualTo(new LongValue(1L));
        assertThat(root.getConstraints().get("event.exception.exception.type").getValue())
                .isEqualTo(new StringValue("IOException"));
    }

    @Test
    void aRepeatedEventIsCountedAndItsLastValueKept() {
        final PathNode root = learn(null, List.of(), trace(List.of(
                event("exception", attribute("exception.type", "IOException")),
                event("exception", attribute("exception.type", "TimeoutException")))));

        assertThat(root.getConstraints().get("event.exception.count").getValue())
                .isEqualTo(new LongValue(2L));
        assertThat(root.getConstraints().get("event.exception.exception.type").getValue())
                .as("the last occurrence's value wins")
                .isEqualTo(new StringValue("TimeoutException"));
    }

    @Test
    void anEventMissingFromALaterSpanBecomesOptional() {
        PathNode root = learn(null, List.of(),
                trace(List.of(event("exception", attribute("exception.type", "IOException")))));
        assertThat(root.getConstraints().get("event.exception.count").isOptional()).isFalse();

        root = learn(root, List.of(), trace(null));

        assertThat(root.getConstraints().get("event.exception.count").isOptional()).isTrue();
        assertThat(root.getConstraints().get("event.exception.exception.type").isOptional()).isTrue();
    }

    @Test
    void anEventAttributeCanBeIgnored() {
        final PathNode root = learn(null, List.of("*stacktrace"), trace(List.of(event("exception",
                attribute("exception.type", "IOException"),
                attribute("exception.stacktrace", "at Foo.bar(Foo.java:1)")))));

        assertThat(root.getConstraints().get("event.exception.exception.stacktrace").getValue())
                .isInstanceOf(AnyTypeValue.class);
        assertThat(root.getConstraints().get("event.exception.exception.type").getValue())
                .isEqualTo(new StringValue("IOException"));
    }

    @Test
    void oddEventsDoNotThrow() {
        final SpanEvent noAttributes = SpanEvent.builder().name("retry").attributes(null).build();
        final SpanEvent noName = SpanEvent.builder().name(null).attributes(null).build();
        final SpanEvent blankName = SpanEvent.builder().name(" ").build();

        final PathNode[] root = new PathNode[1];
        assertThatCode(() -> root[0] = learn(null, List.of(), trace(null)))
                .doesNotThrowAnyException();
        assertThatCode(() -> root[0] = learn(root[0], List.of(),
                trace(Arrays.asList(noAttributes, noName, blankName, null))))
                .doesNotThrowAnyException();

        assertThat(root[0].getConstraints().get("event.retry.count").getValue())
                .isEqualTo(new LongValue(1L));
        assertThat(root[0].getConstraints().keySet())
                .filteredOn(name -> name.startsWith("event."))
                .containsExactly("event.retry.count");
    }

    private static PathNode learn(final PathNode current,
                                  final List<String> ignored,
                                  final Trace trace) {
        final PathwaysDoc doc = doc();
        return new NodeMutatorImpl(
                new CanonicalSpanOrder(doc),
                new IgnoredAttributes(ignored),
                new IgnoredSpans(List.of()))
                .process(trace, new NamePathKey(OPERATION), current, (severity, message) -> {
                }, doc);
    }

    private static PathwaysDoc doc() {
        return PathwaysDoc.builder()
                .uuid(UUID.randomUUID().toString())
                .name("Test Pathways")
                .allowPathwayCreation(true)
                .allowPathwayMutation(true)
                .allowConstraintCreation(true)
                .allowConstraintMutation(true)
                .build();
    }

    private static Trace trace(final List<SpanEvent> events) {
        final Span root = Span.builder()
                .name(OPERATION)
                .spanId("r0")
                .parentSpanId("")
                .kind(SpanKind.SPAN_KIND_SERVER)
                .startTimeUnixNano(Long.toString(BASE))
                .endTimeUnixNano(Long.toString(BASE + NanoDuration.ofMillis(5).getNanos()))
                .events(events)
                .build();
        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(root));
        return new Trace("0a0b0c0d0e0f00010203040506070809", byParent);
    }

    private static SpanEvent event(final String name, final KeyValue... attributes) {
        return SpanEvent.builder()
                .timeUnixNano(Long.toString(BASE))
                .name(name)
                .attributes(List.of(attributes))
                .build();
    }

    private static KeyValue attribute(final String key, final String value) {
        return KeyValue.builder()
                .key(key)
                .value(new AnyValue(value, null, null, null, null, null, null))
                .build();
    }
}
