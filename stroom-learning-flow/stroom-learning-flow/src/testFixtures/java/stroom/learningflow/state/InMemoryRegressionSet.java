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

package stroom.learningflow.state;

import stroom.learningflow.stage.RegressionSet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/// An in-memory [RegressionSet] (the corpus of records each binding must not do worse on), held as a map
/// of lists, for scenarios. It is local to one node and lost on restart. Every method is synchronised,
/// because one node's tasks share it.
public final class InMemoryRegressionSet implements RegressionSet {

    private final Map<String, List<Accepted>> accepted = new HashMap<>();
    /// The feed each binding's newest entries came from.
    private final Map<String, String> feeds = new HashMap<>();
    /// Every feed each binding's entries came from.
    private final Map<String, Set<String>> allFeeds = new HashMap<>();

    @Override
    public synchronized List<Accepted> accepted(final String bindingUuid) {
        return List.copyOf(accepted.getOrDefault(bindingUuid, List.of()));
    }

    @Override
    public synchronized void accept(final String docUuid,
                                    final String bindingUuid,
                                    final String feed,
                                    final String type,
                                    final List<Accepted> entries,
                                    final int cap) {
        // As in a node's store, where the corpus is kept as a stream on a feed: without a feed, it could
        // not be kept at all.
        Objects.requireNonNull(feed, "The feed to keep binding " + bindingUuid + "'s records on");
        append(bindingUuid, entries, cap);
        feeds.put(bindingUuid, feed);
        allFeeds.computeIfAbsent(bindingUuid, k -> new HashSet<>()).add(feed);
    }

    @Override
    public synchronized Optional<String> feedOf(final String bindingUuid) {
        return accepted.containsKey(bindingUuid)
                ? Optional.ofNullable(feeds.get(bindingUuid))
                : Optional.empty();
    }

    @Override
    public synchronized Optional<Set<String>> feedsOf(final String bindingUuid) {
        return accepted.containsKey(bindingUuid)
                ? Optional.of(Set.copyOf(allFeeds.getOrDefault(bindingUuid, Set.of())))
                : Optional.empty();
    }

    @Override
    public synchronized void discard(final String bindingUuid) {
        accepted.remove(bindingUuid);
        feeds.remove(bindingUuid);
        allFeeds.remove(bindingUuid);
    }

    @Override
    public synchronized void move(final String fromBindingUuid, final String toBindingUuid, final int cap) {
        final List<Accepted> moving = accepted.remove(fromBindingUuid);
        final String movingFeed = feeds.remove(fromBindingUuid);
        final Set<String> movingFeeds = allFeeds.remove(fromBindingUuid);
        if (moving != null) {
            append(toBindingUuid, moving, cap);
            // The moved entries are appended after what the binding held, so they are its newest, and the
            // feed they came from becomes the binding's.
            if (movingFeed != null) {
                feeds.put(toBindingUuid, movingFeed);
            }
            if (movingFeeds != null) {
                allFeeds.computeIfAbsent(toBindingUuid, k -> new HashSet<>()).addAll(movingFeeds);
            }
        }
    }

    private void append(final String bindingUuid, final List<Accepted> entries, final int cap) {
        final List<Accepted> kept = accepted.computeIfAbsent(bindingUuid, k -> new ArrayList<>());
        kept.addAll(entries);
        // The cap keeps the most recent entries; the oldest accepted records are removed first.
        while (kept.size() > cap) {
            kept.remove(0);
        }
    }
}
