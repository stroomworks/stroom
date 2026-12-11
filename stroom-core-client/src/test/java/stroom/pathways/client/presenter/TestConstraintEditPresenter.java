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

package stroom.pathways.client.presenter;

import stroom.pathways.client.presenter.ConstraintEditPresenter.ConstraintEditView;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.AnyBoolean;
import stroom.pathways.shared.pathway.AnyTypeValue;
import stroom.pathways.shared.pathway.BooleanValue;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.ConstraintValue;
import stroom.pathways.shared.pathway.ConstraintValueType;
import stroom.pathways.shared.pathway.DoubleRange;
import stroom.pathways.shared.pathway.DoubleSet;
import stroom.pathways.shared.pathway.DoubleValue;
import stroom.pathways.shared.pathway.IntegerRange;
import stroom.pathways.shared.pathway.IntegerSet;
import stroom.pathways.shared.pathway.IntegerValue;
import stroom.pathways.shared.pathway.LongRange;
import stroom.pathways.shared.pathway.LongSet;
import stroom.pathways.shared.pathway.LongValue;
import stroom.pathways.shared.pathway.NanoTimeRange;
import stroom.pathways.shared.pathway.NanoTimeValue;
import stroom.pathways.shared.pathway.Regex;
import stroom.pathways.shared.pathway.StringSet;
import stroom.pathways.shared.pathway.StringValue;

import com.google.gwt.user.client.ui.Widget;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.ViewImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class TestConstraintEditPresenter {

    private static final String NOT_A_NUMBER = " is not a number of this type";
    private static final String MIN_OVER_MAX = "The minimum is greater than the maximum";

    private FakeView view;
    private ConstraintEditPresenter presenter;

    @BeforeEach
    void setUp() {
        view = new FakeView();
        presenter = new ConstraintEditPresenter(Mockito.mock(EventBus.class), view);
        presenter.read(null);
        view.setName("c");
    }

    @ParameterizedTest
    @MethodSource("badNumbers")
    void badNumberIsRefused(final ConstraintValueType type, final String text, final String error) {
        view.setType(type);
        view.setText(text);

        assertRefused(error);
    }

    static Stream<Arguments> badNumbers() {
        return Stream.of(
                Arguments.of(ConstraintValueType.INTEGER, "abc", "'abc'" + NOT_A_NUMBER),
                Arguments.of(ConstraintValueType.INTEGER, "3000000000", "'3000000000'" + NOT_A_NUMBER),
                Arguments.of(ConstraintValueType.LONG, "abc", "'abc'" + NOT_A_NUMBER),
                Arguments.of(ConstraintValueType.DOUBLE, "abc", "'abc'" + NOT_A_NUMBER),
                Arguments.of(ConstraintValueType.INTEGER, "", "A number is needed"),
                Arguments.of(ConstraintValueType.LONG, "  ", "A number is needed"),
                Arguments.of(ConstraintValueType.DOUBLE, null, "A number is needed"));
    }

    @Test
    void badSetItemIsRefused() {
        view.setType(ConstraintValueType.INTEGER_SET);
        view.setSet(List.of("1", "x"));

        assertRefused("'x'" + NOT_A_NUMBER);
    }

    @Test
    void badRangeMinIsRefused() {
        view.setType(ConstraintValueType.INTEGER_RANGE);
        view.setRange("x", "5");

        assertRefused("'x'" + NOT_A_NUMBER);
    }

    @ParameterizedTest
    @EnumSource(value = ConstraintValueType.class, names = {"INTEGER_RANGE", "LONG_RANGE", "DOUBLE_RANGE"})
    void numberRangeWithMinOverMaxIsRefused(final ConstraintValueType type) {
        view.setType(type);
        view.setRange("5", "4");

        assertRefused(MIN_OVER_MAX);
    }

    @Test
    void durationRangeWithMinOverMaxIsRefused() {
        view.setType(ConstraintValueType.DURATION_RANGE);
        view.setDurationRange(5L, 4L);

        assertRefused(MIN_OVER_MAX);
    }

    @Test
    void rangeWithMinEqualToMaxIsAccepted() {
        view.setType(ConstraintValueType.INTEGER_RANGE);
        view.setRange("5", "5");
        assertThat(presenter.write().getValue()).isEqualTo(new IntegerRange(5, 5));

        view.setType(ConstraintValueType.DURATION_RANGE);
        view.setDurationRange(5L, 5L);
        assertThat(presenter.write().getValue())
                .isEqualTo(new NanoTimeRange(NanoTime.ofNanos(5), NanoTime.ofNanos(5)));
    }

    @Test
    void durationRangeOpenAtBothEndsIsRefused() {
        view.setType(ConstraintValueType.DURATION_RANGE);
        view.setDurationRange(null, null);

        assertRefused("A duration range needs a minimum or a maximum");
    }

    @Test
    void durationRangeOpenAtOneEndIsAccepted() {
        view.setType(ConstraintValueType.DURATION_RANGE);
        view.setDurationRange(null, 7L);
        assertThat(presenter.write().getValue()).isEqualTo(new NanoTimeRange(null, NanoTime.ofNanos(7)));

        view.setDurationRange(7L, null);
        assertThat(presenter.write().getValue()).isEqualTo(new NanoTimeRange(NanoTime.ofNanos(7), null));
    }

    @ParameterizedTest
    @EnumSource(value = ConstraintValueType.class, names = {"STRING_SET", "INTEGER_SET"})
    void emptySetIsRefused(final ConstraintValueType type) {
        view.setType(type);
        view.setSet(List.of());

        assertRefused("A set needs at least one value");
    }

    @ParameterizedTest
    @NullAndEmptySource
    void emptyPatternIsRefused(final String pattern) {
        view.setType(ConstraintValueType.REGEX);
        view.setPattern(pattern);

        assertRefused("A pattern cannot be empty");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void emptyNameIsRefused(final String name) {
        view.setType(ConstraintValueType.ANY);
        view.setName(name);

        assertRefused("A constraint must have a name");
    }

    @Test
    void goodWriteClearsError() {
        view.setType(ConstraintValueType.INTEGER);
        view.setText("abc");
        assertRefused("'abc'" + NOT_A_NUMBER);

        view.setText("12");

        assertThat(presenter.write().getValue()).isEqualTo(new IntegerValue(12));
        assertThat(view.error).isNull();
    }

    @ParameterizedTest
    @MethodSource("values")
    void readThenWriteGivesSameConstraint(final ConstraintValue value, final boolean optional) {
        final Constraint constraint = new Constraint("name", value, optional);

        presenter.read(constraint);

        assertThat(view.nameEditable).isFalse();
        assertThat(presenter.write()).isEqualTo(constraint);
        assertThat(view.error).isNull();
    }

    static Stream<Arguments> values() {
        return Stream.of(
                Arguments.of(new AnyTypeValue(), false),
                Arguments.of(new AnyBoolean(), true),
                Arguments.of(new StringValue("text"), false),
                Arguments.of(new IntegerValue(-12), true),
                Arguments.of(new LongValue(3_000_000_000L), false),
                Arguments.of(new DoubleValue(1.5), true),
                Arguments.of(new BooleanValue(true), false),
                Arguments.of(new Regex("a.*b"), true),
                Arguments.of(new NanoTimeValue(NanoTime.ofNanos(1_500_000_001L)), false),
                Arguments.of(new NanoTimeRange(NanoTime.ofNanos(10), NanoTime.ofSeconds(2)), true),
                Arguments.of(new NanoTimeRange(NanoTime.ofNanos(10), null), false),
                Arguments.of(new NanoTimeRange(null, NanoTime.ofSeconds(2)), true),
                Arguments.of(new StringSet(Set.of("b", "a")), false),
                Arguments.of(new IntegerSet(Set.of(10, 9)), true),
                Arguments.of(new LongSet(Set.of(3_000_000_000L, 1L)), false),
                Arguments.of(new DoubleSet(Set.of(2.25, 1.0)), true),
                Arguments.of(new IntegerRange(-1, 4), false),
                Arguments.of(new LongRange(1L, 3_000_000_000L), true),
                Arguments.of(new DoubleRange(0.5, 2.5), false));
    }

    @Test
    void roundTripCoversEveryType() {
        final Set<ConstraintValueType> covered = values()
                .map(arguments -> ((ConstraintValue) arguments.get()[0]).valueType())
                .collect(Collectors.toSet());

        assertThat(covered).containsExactlyInAnyOrder(ConstraintValueType.values());
    }

    @ParameterizedTest
    @EnumSource(value = ConstraintValueType.class, names = {"DURATION_AT_LEAST", "DURATION_AT_MOST"})
    void openDurationRangeReadsAsDurationRange(final ConstraintValueType type) {
        final NanoTimeRange range = type == ConstraintValueType.DURATION_AT_LEAST
                ? new NanoTimeRange(NanoTime.ofNanos(1), null)
                : new NanoTimeRange(null, NanoTime.ofNanos(1));
        assertThat(range.valueType()).isEqualTo(type);

        presenter.read(new Constraint("name", range, false));

        assertThat(view.type).isEqualTo(ConstraintValueType.DURATION_RANGE);
    }

    @Test
    void readNullAddsNewConstraint() {
        presenter.read(null);

        assertThat(view.nameEditable).isTrue();
        assertThat(view.type).isEqualTo(ConstraintValueType.STRING);

        view.setName("  added  ");
        view.setText("x");

        assertThat(presenter.write()).isEqualTo(new Constraint("added", new StringValue("x"), false));
    }

    private void assertRefused(final String error) {
        assertThat(presenter.write()).isNull();
        assertThat(view.error).isEqualTo(error);
    }

    private static class FakeView extends ViewImpl implements ConstraintEditView {

        private String name;
        private boolean nameEditable;
        private ConstraintValueType type;
        private boolean optional;
        private String text;
        private Long duration;
        private List<String> set;
        private String min;
        private String max;
        private Long minDuration;
        private Long maxDuration;
        private String pattern;
        private boolean bool;
        private String error;

        @Override
        public void clear() {
            text = null;
            duration = null;
            set = new ArrayList<>();
            min = null;
            max = null;
            minDuration = null;
            maxDuration = null;
            pattern = null;
            bool = false;
            error = null;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public void setName(final String name) {
            this.name = name;
        }

        @Override
        public void setNameEditable(final boolean editable) {
            nameEditable = editable;
        }

        @Override
        public ConstraintValueType getType() {
            return type;
        }

        @Override
        public void setType(final ConstraintValueType type) {
            this.type = type;
        }

        @Override
        public boolean isOptional() {
            return optional;
        }

        @Override
        public void setOptional(final boolean optional) {
            this.optional = optional;
        }

        @Override
        public String getText() {
            return text;
        }

        @Override
        public void setText(final String text) {
            this.text = text;
        }

        @Override
        public Long getDuration() {
            return duration;
        }

        @Override
        public void setDuration(final Long nanos) {
            duration = nanos;
        }

        @Override
        public List<String> getSet() {
            return set;
        }

        @Override
        public void setSet(final List<String> items) {
            set = items;
        }

        @Override
        public String getMin() {
            return min;
        }

        @Override
        public String getMax() {
            return max;
        }

        @Override
        public void setRange(final String min, final String max) {
            this.min = min;
            this.max = max;
        }

        @Override
        public Long getMinDuration() {
            return minDuration;
        }

        @Override
        public Long getMaxDuration() {
            return maxDuration;
        }

        @Override
        public boolean isNoMin() {
            return minDuration == null;
        }

        @Override
        public boolean isNoMax() {
            return maxDuration == null;
        }

        @Override
        public void setDurationRange(final Long min, final Long max) {
            minDuration = min;
            maxDuration = max;
        }

        @Override
        public String getPattern() {
            return pattern;
        }

        @Override
        public void setPattern(final String pattern) {
            this.pattern = pattern;
        }

        @Override
        public boolean getBoolean() {
            return bool;
        }

        @Override
        public void setBoolean(final boolean value) {
            bool = value;
        }

        @Override
        public void setError(final String message) {
            error = message;
        }

        @Override
        public Widget asWidget() {
            return null;
        }

        @Override
        public void focus() {
        }
    }
}
