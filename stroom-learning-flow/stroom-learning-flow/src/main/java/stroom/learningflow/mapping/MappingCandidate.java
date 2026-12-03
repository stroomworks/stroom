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

import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.transformation.AiXsltAllowList;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Turns a model's reply to a mapping question into the stylesheet a learning session judges, or into the
/// problems the model is told about.
///
/// It is the one call the learning conversation makes: the reply is read ([MappingReader]), checked against
/// the target schema and the records the transform is given ([MappingValidator]), compiled
/// ([MappingCompiler]) and the mapping embedded in what it compiled to ([EmbeddedMapping]). From there on
/// the session judges, drafts and serves a stylesheet, exactly as it would one the model wrote.
///
/// @param json       The mapping as the model wrote it, or the reply itself where no mapping could be found
///                   in it, so that the next question shows the model what it wrote.
/// @param stylesheet The compiled stylesheet, with the mapping embedded; null where there are problems.
/// @param problems   What is wrong, each as one line for the model; empty where the mapping compiled.
public record MappingCandidate(String json, String stylesheet, List<String> problems) {

    /// One fenced block, of any language, holding the mapping.
    private static final Pattern FENCED = Pattern.compile("```[\\w-]*[ \\t]*\\R(.*?)\\R[ \\t]*```",
            Pattern.DOTALL);
    private static final String FENCE = "```";

    /// Creates a candidate, copying its problems so that they cannot change after.
    ///
    /// @param json       The mapping as the model wrote it.
    /// @param stylesheet The compiled stylesheet, or null.
    /// @param problems   What is wrong.
    public MappingCandidate {
        problems = List.copyOf(problems);
    }

    /// Reads, checks and compiles a reply, not knowing when the sample's stream was received.
    ///
    /// @param reply     The model's reply.
    /// @param target    The schema the translation must produce, or null where the document names none.
    /// @param allowList The functions a learned translation may call.
    /// @param records   The records the transform is given, one XML document each, for the check that every
    ///                  path finds something in the sample.
    /// @return The candidate.
    public static MappingCandidate of(final String reply,
                                      final TargetSchema target,
                                      final AiXsltAllowList allowList,
                                      final List<String> records) {
        return of(reply, target, allowList, records, null);
    }

    /// Reads, checks and compiles a reply.
    ///
    /// @param reply      The model's reply.
    /// @param target     The schema the translation must produce, or null where the document names none.
    /// @param allowList  The functions a learned translation may call.
    /// @param records    The records the transform is given, one XML document each, for the check that every
    ///                   path finds something in the sample, and to settle how its times are written.
    /// @param receivedMs When the sample's stream was received, which narrows how its times may be read;
    ///                   null where that is not known.
    /// @return The candidate.
    public static MappingCandidate of(final String reply,
                                      final TargetSchema target,
                                      final AiXsltAllowList allowList,
                                      final List<String> records,
                                      final Long receivedMs) {
        return of(reply, target, allowList, records, receivedMs, null);
    }

    /// Reads, checks and compiles a reply that replaces a mapping, keeping the kinds that mapping learned.
    ///
    /// @param reply      The model's reply.
    /// @param target     The schema the translation must produce, or null where the document names none.
    /// @param allowList  The functions a learned translation may call.
    /// @param records    The records the transform is given, one XML document each.
    /// @param receivedMs When the sample's stream was received; null where that is not known.
    /// @param replacing  The mapping the reply replaces, as JSON, or null where it replaces none. Its kinds
    ///                   need no record in this sample ([MappingValidator#validate]).
    /// @return The candidate.
    public static MappingCandidate of(final String reply,
                                      final TargetSchema target,
                                      final AiXsltAllowList allowList,
                                      final List<String> records,
                                      final Long receivedMs,
                                      final String replacing) {
        final Optional<String> json = json(reply);
        if (json.isEmpty()) {
            return new MappingCandidate(reply == null
                    ? ""
                    : reply, null, List.of("The reply was not a single mapping: reply with one JSON object, in "
                                           + "one fenced block or on its own."));
        }
        if (target == null || target.text() == null) {
            return new MappingCandidate(json.get(), null, List.of("A mapping is checked against the target "
                    + "schema, and this Learning Flow names none that can be read. Set its target schema, or "
                    + "have the model write XSLT."));
        }
        final Optional<TargetProfile> profile = TargetProfile.of(target);
        if (profile.isEmpty()) {
            return new MappingCandidate(json.get(), null, List.of("The target schema " + target.name()
                    + " declares no element its root holds, so a mapping has nothing to describe."));
        }
        final MappingReader.Read read = MappingReader.read(json.get());
        final List<String> problems = new ArrayList<>();
        read.problems().forEach(problem -> problems.add(problem.toString()));
        if (read.isMapping()) {
            final MappingReader.Read replaced = replacing == null
                    ? null
                    : MappingReader.read(replacing);
            final Set<String> carried = replaced != null && replaced.isMapping()
                    ? MappingValidator.kindTests(replaced.mapping())
                    : Set.of();
            MappingValidator.validate(read.mapping(), profile.get(), allowList, records, receivedMs, carried)
                    .forEach(problem -> problems.add(problem.toString()));
        }
        if (!problems.isEmpty()) {
            return new MappingCandidate(json.get(), null, problems);
        }
        final Mapping settled;
        try {
            settled = MappingValidator.settled(read.mapping(), records, receivedMs);
        } catch (final IllegalStateException e) {
            // The validator refuses whatever cannot be settled; this keeps a gap there from ending the session
            return new MappingCandidate(json.get(), null, List.of(e.getMessage()));
        }
        final String stylesheet = EmbeddedMapping.embed(MappingCompiler.compile(settled, profile.get()),
                json.get());
        return new MappingCandidate(json.get(), stylesheet, List.of());
    }

    /// @return Whether the mapping compiled, so that [#stylesheet] may be judged.
    public boolean compiled() {
        return stylesheet != null;
    }

    /// Finds the mapping in a reply: exactly one fenced block, or a bare reply that is a JSON object.
    ///
    /// @param reply The model's reply.
    /// @return The mapping's JSON, or empty where the reply holds none, or more than one block.
    static Optional<String> json(final String reply) {
        if (reply == null) {
            return Optional.empty();
        }
        final Matcher matcher = FENCED.matcher(reply);
        if (matcher.find()) {
            final String block = matcher.group(1);
            return matcher.find()
                    ? Optional.empty()
                    : Optional.of(block);
        }
        if (reply.contains(FENCE)) {
            return Optional.empty();
        }
        final String bare = reply.strip();
        return bare.startsWith("{")
                ? Optional.of(bare)
                : Optional.empty();
    }
}
