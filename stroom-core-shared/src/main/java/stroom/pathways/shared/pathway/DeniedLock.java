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

package stroom.pathways.shared.pathway;

import stroom.docref.HasDisplayValue;
import stroom.util.shared.HasPrimitiveValue;
import stroom.util.shared.PrimitiveValueConverter;

/**
 * Which lock refused a change, so a {@link PathwayViolation} can say why the attempt was voided rather
 * than applied. One value for each of the three locks in {@link PathwayLocks}.
 */
public enum DeniedLock implements HasDisplayValue, HasPrimitiveValue {
    /** A new node or root was refused because node discovery is not allowed. */
    NODE_DISCOVERY("Node Discovery", 0),
    /** A constraint the model had not held before was refused because constraint discovery is not allowed. */
    CONSTRAINT_DISCOVERY("Constraint Discovery", 1),
    /** An existing constraint was stopped from moving because constraint mutation is not allowed. */
    CONSTRAINT_MUTATION("Constraint Mutation", 2);

    public static final PrimitiveValueConverter<DeniedLock> PRIMITIVE_VALUE_CONVERTER =
            PrimitiveValueConverter.create(DeniedLock.class, DeniedLock.values());

    private final String displayValue;
    private final byte primitiveValue;

    DeniedLock(final String displayValue, final int primitiveValue) {
        this.displayValue = displayValue;
        this.primitiveValue = (byte) primitiveValue;
    }

    @Override
    public String getDisplayValue() {
        return displayValue;
    }

    @Override
    public byte getPrimitiveValue() {
        return primitiveValue;
    }
}
