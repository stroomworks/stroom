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

package stroom.learningflow.learning;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/// Parses the model's reply to the chain question, the first question of a learning session, which asks
/// which pipeline elements the stream should pass through.
///
/// The reply must be element type names, in chain order, separated by whitespace, commas, hyphens or arrows,
/// and drawn only from the allowed set. Anything else (prose, an element the document does not allow, an
/// empty chain) is refused rather than guessed at, as [ConfigurationReply] refuses an ambiguous document.
public final class ChainReply {

    private static final String SEPARATORS = "[\\s,>\\u2192-]+";

    private ChainReply() {
    }

    public static Optional<List<String>> chain(final String reply, final Set<String> allowedElements) {
        if (reply == null) {
            return Optional.empty();
        }
        final List<String> chain = new ArrayList<>();
        for (final String token : reply.strip().split(SEPARATORS)) {
            if (token.isEmpty()) {
                continue;
            }
            if (!allowedElements.contains(token)) {
                return Optional.empty();
            }
            chain.add(token);
        }
        return chain.isEmpty()
                ? Optional.empty()
                : Optional.of(List.copyOf(chain));
    }

    /// Says what is wrong with where a chain puts its parsers. A chain holds at most one parser, and only as its
    /// first element: a parser reads the stream and writes XML, so a parser after it would be given XML to
    /// read, which it cannot.
    ///
    /// @param chain    The chain, in order.
    /// @param isParser Whether an element type is a parser.
    /// @return Why the chain is refused, said to the model; empty where its parsers are where they may be.
    public static Optional<String> misplacedParser(final List<String> chain, final Predicate<String> isParser) {
        for (int i = 1; i < chain.size(); i++) {
            if (isParser.test(chain.get(i))) {
                return Optional.of("The chain " + String.join(" -> ", chain) + " puts " + chain.get(i)
                                   + " after " + chain.get(i - 1) + ". A chain has at most one parser, and it "
                                   + "comes first: it reads the stream and writes XML, so a parser after it "
                                   + "would be given XML. JSON, whether one document or one object per line, "
                                   + "is read by JSONParser alone");
            }
        }
        return Optional.empty();
    }
}
