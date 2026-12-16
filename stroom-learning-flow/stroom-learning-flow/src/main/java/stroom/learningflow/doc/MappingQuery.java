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

package stroom.learningflow.doc;

import stroom.learningflow.shared.ReviewedMapping;
import stroom.query.api.DateTimeSettings;
import stroom.query.api.datasource.QuickFilterFields;
import stroom.query.api.token.TokenException;
import stroom.query.common.v2.ExpressionPredicateFactory;
import stroom.query.common.v2.ValueFunctionFactoriesImpl;
import stroom.query.language.filter.FieldProviderImpl;
import stroom.query.language.filter.SimpleStringExpressionParser.FieldProvider;
import stroom.util.shared.CriteriaFieldSort;
import stroom.util.shared.NullSafe;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/// Filters and sorts the mappings a person reviewing a translation is shown ([ReviewedMapping]), with Stroom's
/// quick filter over [ReviewedMapping#FIELD_DEFINITIONS] and a sort by any of its columns.
///
/// With no sort asked for, the riskiest come first: mappings the AI was shown none of, as those are where a
/// translation that fits its sample goes wrong; then those that fell short of a check; then the largest.
final class MappingQuery {

    private static final FieldProvider FIELD_PROVIDER = new FieldProviderImpl(
            QuickFilterFields.uiTextDefaults(ReviewedMapping.FIELD_DEFINITIONS),
            QuickFilterFields.uiText(ReviewedMapping.FIELD_DEFINITIONS));
    private static final ValueFunctionFactoriesImpl<ReviewedMapping> VALUE_FUNCTION_FACTORIES =
            new ValueFunctionFactoriesImpl<ReviewedMapping>()
                    .put(ReviewedMapping.FIELD_DEF_TYPE_ID, ReviewedMapping::getTypeId)
                    .put(ReviewedMapping.FIELD_DEF_ACTION, ReviewedMapping::action)
                    .put(ReviewedMapping.FIELD_DEF_OUTCOME, ReviewedMapping::getEventOutcome)
                    .put(ReviewedMapping.FIELD_DEF_SEEN, ReviewedMapping::seen)
                    .put(ReviewedMapping.FIELD_DEF_CHECKS, ReviewedMapping::checks);

    /// The riskiest first, then by key so that the order is the same on every request.
    static final Comparator<ReviewedMapping> RISKIEST_FIRST = Comparator
            .comparing((ReviewedMapping mapping) -> !ReviewedMapping.SEEN_NONE.equals(mapping.seen()))
            .thenComparing(mapping -> mapping.getFellShort() == 0)
            .thenComparing(Comparator.comparingInt(ReviewedMapping::getRecords).reversed())
            .thenComparing(ReviewedMapping::getKey, Comparator.nullsLast(Comparator.naturalOrder()));

    private static final Map<String, Comparator<ReviewedMapping>> BY_FIELD = Map.of(
            ReviewedMapping.FIELD_TYPE_ID, Comparator.comparing(ReviewedMapping::getTypeId,
                    Comparator.nullsLast(MappingQuery::compareNaturally)),
            ReviewedMapping.FIELD_ACTION, Comparator.comparing(ReviewedMapping::action,
                    String.CASE_INSENSITIVE_ORDER),
            ReviewedMapping.FIELD_OUTCOME, Comparator.comparing(ReviewedMapping::getEventOutcome,
                    Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)),
            ReviewedMapping.FIELD_RECORDS, Comparator.comparingInt(ReviewedMapping::getRecords),
            ReviewedMapping.FIELD_SEEN, Comparator.comparingDouble(MappingQuery::seenShare),
            ReviewedMapping.FIELD_CHECKS, Comparator.comparingInt(ReviewedMapping::getFellShort));

    private MappingQuery() {
        // Static utility
    }

    /// Keeps the mappings the quick filter admits, sorted as asked.
    ///
    /// @param mappings    The stream's mappings.
    /// @param quickFilter The quick filter; null or blank for all of them.
    /// @param sortList    The sort; empty for the riskiest first.
    /// @return The mappings, or no mappings and why the filter couldn't be read.
    static Result query(final List<ReviewedMapping> mappings,
                        final String quickFilter,
                        final List<CriteriaFieldSort> sortList) {
        final Predicate<ReviewedMapping> admits;
        if (NullSafe.isBlankString(quickFilter)) {
            admits = mapping -> true;
        } else {
            // The factory matches nothing for a filter it can't read, so the reason is kept to say why
            final AtomicReference<TokenException> error = new AtomicReference<>();
            admits = new ExpressionPredicateFactory().create(quickFilter.trim(), FIELD_PROVIDER,
                    VALUE_FUNCTION_FACTORIES, DateTimeSettings.builder().build(), error::set);
            if (error.get() != null) {
                return new Result(List.of(), error.get().getMessage());
            }
        }
        return new Result(mappings.stream()
                .filter(admits)
                .sorted(comparator(NullSafe.list(sortList)))
                .toList(), null);
    }

    // Sorts by each field asked for in turn, then the riskiest first among those that tie
    private static Comparator<ReviewedMapping> comparator(final List<CriteriaFieldSort> sortList) {
        Comparator<ReviewedMapping> comparator = null;
        for (final CriteriaFieldSort sort : sortList) {
            final Comparator<ReviewedMapping> byField = BY_FIELD.get(sort.getId());
            if (byField == null) {
                continue;
            }
            final Comparator<ReviewedMapping> directed = sort.isDesc()
                    ? byField.reversed()
                    : byField;
            comparator = comparator == null
                    ? directed
                    : comparator.thenComparing(directed);
        }
        return comparator == null
                ? RISKIEST_FIRST
                : comparator.thenComparing(RISKIEST_FIRST);
    }

    // How much of the mapping the AI was shown; none where that isn't known
    private static double seenShare(final ReviewedMapping mapping) {
        if (mapping.getSeenByAi() == null || mapping.getRecords() == 0) {
            return 0;
        }
        return (double) mapping.getSeenByAi() / mapping.getRecords();
    }

    // Compares as numbers where both are whole numbers, as a TypeId such as 4624 often is; otherwise as words
    private static int compareNaturally(final String first, final String second) {
        if (isWholeNumber(first) && isWholeNumber(second)) {
            final int byLength = Integer.compare(first.length(), second.length());
            return byLength != 0
                    ? byLength
                    : first.compareTo(second);
        }
        return String.CASE_INSENSITIVE_ORDER.compare(first, second);
    }

    private static boolean isWholeNumber(final String text) {
        return !text.isEmpty() && !text.startsWith("0") && text.chars().allMatch(Character::isDigit);
    }


    // --------------------------------------------------------------------------------


    /// The mappings a filter admits, sorted.
    ///
    /// @param mappings    The mappings.
    /// @param filterError Why the filter couldn't be read, where it couldn't; otherwise null.
    record Result(List<ReviewedMapping> mappings, String filterError) {

    }
}
