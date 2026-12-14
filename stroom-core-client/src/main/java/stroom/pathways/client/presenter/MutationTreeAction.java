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

import stroom.pathways.shared.ChangeSet;
import stroom.util.shared.TreeAction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which sets are open in the Changes list: every set or none, and the sets that differ from that.
 *
 * <p>Held as a rule and its exceptions rather than as the open sets, because opening everything has
 * to open sets that have not been fetched yet. Change sets are held by id and days by day, which is
 * what the server is sent to lay the list out.
 */
class MutationTreeAction implements TreeAction<MutationRow> {

    private boolean openAll;
    private final Set<Long> sets = new HashSet<>();
    private final Set<Integer> days = new HashSet<>();

    boolean isOpenAll() {
        return openAll;
    }

    boolean hasExceptions() {
        return !sets.isEmpty() || !days.isEmpty();
    }

    List<Long> getOpenSets() {
        return new ArrayList<>(sets);
    }

    List<Integer> getOpenDays() {
        return new ArrayList<>(days);
    }

    boolean isOpen(final ChangeSet set) {
        return openAll ^ (set.getKind() == ChangeSet.Kind.DAY
                ? days.contains(set.getDay())
                : sets.contains(set.getFirstSequence()));
    }

    void setOpen(final ChangeSet set, final boolean open) {
        final boolean exception = open != openAll;
        if (set.getKind() == ChangeSet.Kind.DAY) {
            toggle(days, set.getDay(), exception);
        } else {
            toggle(sets, set.getFirstSequence(), exception);
        }
    }

    /** Opens or closes every set, forgetting any opened or closed one at a time. */
    void setAll(final boolean open) {
        openAll = open;
        sets.clear();
        days.clear();
    }

    private static <T> void toggle(final Set<T> exceptions, final T key, final boolean exception) {
        if (exception) {
            exceptions.add(key);
        } else {
            exceptions.remove(key);
        }
    }

    @Override
    public void setRowExpanded(final MutationRow row, final boolean isExpanded) {
        if (row.isParent()) {
            setOpen(row.getSet(), isExpanded);
        }
    }

    @Override
    public boolean isRowExpanded(final MutationRow row) {
        return row.isParent() && isOpen(row.getSet());
    }

    /**
     * Unused: what is open is tracked by set, and nothing asks for the rows themselves.
     */
    @Override
    public Set<MutationRow> getExpandedRows() {
        return new HashSet<>();
    }
}
