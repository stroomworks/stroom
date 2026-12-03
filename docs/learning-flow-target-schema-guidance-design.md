# Learning Flow: guidance carried by the target schema

*Design note, 3 December 2026, branch `ai_translations_server_mapping_language`. Status: **proposed, not built**.
Written after the 1.8 runs LF18D, LF18E and LF18F; see
[the mapping language plan](learning-flow-mapping-language-implementation-plan.md#18-on-the-development-instance-3-december-2026).*

## The problem

A Learning Flow writes events in a target schema. To write them well, the model needs more than the schema's
structure. It needs to know what the elements *mean* (`Device` is the host that wrote the record, `Client` the
device that connected to it), where things go (a free-text description belongs on a branch's element), and what a
good event looks like.

Today that knowledge exists for event-logging only, and it is written into the code:

| What | Where | Other schemas get |
|---|---|---|
| What the elements mean and where things go | `Templates.TARGET_STRUCTURE`, hand-written | A summary generated from the XSD's content models: structure only, level by level, within a size budget (`TargetStructure`). The XSD's own `xs:documentation` is not read |
| A worked example | `Templates.MAPPING_EXAMPLE`, and the `remainingExample`, `chosenExample` and `kindsExample` slots in `QuestionText` | None |
| The root element's required attributes (`Version`, `xsi:schemaLocation`) | `MappingCompiler`, `if (profile.schema().isEventLogging())` | None, so a target whose root needs an attribute fails conformance (the sightings schema's `Version`, already noted as open) |
| The record element | Inferred by `TargetProfile`: the root's first child that may repeat | The same inference. Getting it wrong (event-logging 4's `SharingData`) cost the whole of LF18C |
| The time element | `EventTime/TimeCreated` by default; any `xs:dateTime` with `"to"` | The same |
| Where leftover fields go | `EventDetail/Description`, in the mapping rules' example | Nothing said |
| The fallback for a record the model cannot translate (the marked Unknown) | Event-logging's `Unknown` branch; `SupervisorActions` refuses "Finish with Unknowns" for any other target | No fallback |

The runs show how much the meaning matters. LF18D's mappings put the client's IP address on the server's
`Device` in two feeds. The sentence that fixed it in LF18E then made a stylesheet invent a `Device` called
"Unknown" where the log named no host, until LF18F's wording said what to do then. Each of those sentences is
event-logging knowledge, and none of them reaches a Learning Flow that targets another schema.

## What the learner needs from a schema

1. **Guidance**: a few sentences on what the main elements mean and where things go, as `TARGET_STRUCTURE` says
   for event-logging. Some of it belongs to the schema as a whole; some to one element (`Device`, `Client`).
2. **One or two example records**: valid instances, shown as the worked example.
3. **The record element and the time element**, stated rather than inferred.
4. **The root's required attributes**, with the values to write.
5. **Where leftover fields go**: the element that `{"remaining": "*"}` writes to.
6. **For a large schema, the paths worth showing**: event-logging has hundreds; the model needs a few dozen.
7. **Optionally, a fallback element** for a record that cannot be translated, as event-logging's marked
   `Unknown` is.

## Where it lives

| | For | Against |
|---|---|---|
| **A. `xs:annotation/xs:appinfo` in the XSD**, in a Learning Flow namespace | The standard XSD extension point; validators ignore it; it travels with the schema and is versioned with it; no change to Stroom's documents or UI | Needs the schema's owner to edit it |
| B. New fields on Stroom's `XmlSchemaDoc` | Visible and editable in the UI | Changes core Stroom: the shared document class, the GWT editor, import and export; and the guidance is kept apart from the schema it describes |
| C. An overlay on the Learning Flow side, keyed by namespace and version | Works for a schema nobody can edit | A second place to keep in step with the schema |

**Recommended: A.** Since we can change the event-logging content pack, the guidance goes into its XSD, and
event-logging's hand-written text moves out of the code into the schema. The reading falls back in this order:

1. the XSD's Learning Flow `appinfo`, where present;
2. its `xs:documentation` on the elements the question shows (event-logging 4.1.0 has 623 of them), trimmed
   to the size budget;
3. the structure alone, as `TargetStructure` writes today.

C is left for later, for a schema that cannot be edited. B is not recommended unless the guidance proves useful
outside Learning Flow.

## The vocabulary

One namespace, for example `urn:stroom:learning-flow:target:1`, prefix `lft`. All of it optional; a schema
with none of it is read as today.

On the schema as a whole, in `xs:schema/xs:annotation/xs:appinfo`:

```xml
<lft:target record="Event"
            time="EventTime/TimeCreated"
            remainder="EventDetail/Description"
            fallback="EventDetail/Unknown">
  <lft:rootAttribute name="Version" value="4.1.0"/>
  <lft:guidance>
    Every Event needs EventTime/TimeCreated, EventSource and EventDetail, in that order. EventDetail holds TypeId
    and then exactly one branch describing what happened. A Description is a child of the branch's element,
    never the branch.
  </lft:guidance>
  <lft:example><![CDATA[
    <Event> … one complete, valid event … </Event>
  ]]></lft:example>
</lft:target>
```

On an element, in its own `xs:annotation/xs:appinfo`:

```xml
<lft:guidance>
  The device the event's generator runs on: the host that wrote the record, or where the record names no such
  host, the terminal or workstation it was recorded at. Never a placeholder such as Unknown.
</lft:guidance>
<lft:common/>   <!-- list this element's path in the question -->
```

`record`, `time`, `remainder` and `fallback` are paths below the root. `lft:common` marks the paths the question
lists; where no element is marked, a path list is generated from the XSD within the size budget.

## How it is used

| Reader | Uses |
|---|---|
| `TargetProfile` | `record` instead of the repeating-child inference (which stays as the fallback); `time` as the default for `"to"`; `remainder` |
| `TargetStructure` / `QuestionText` | The schema's guidance, each listed element's guidance, the path list (`lft:common`, required children and whether each path holds text, from `TargetProfile`), and the example, in place of `TARGET_STRUCTURE` and `MAPPING_EXAMPLE` |
| `MappingCompiler` | `rootAttribute`s, in place of the `isEventLogging()` branch |
| `MappingValidator` | `remainder` in its hints, and for the repair of a stray `…/Description` (option 2 of the learning-performance options) where the schema names one |
| `SupervisorActions`, `SupervisorService` | `fallback`: "Finish with Unknowns" is offered for any schema that names one |

Each `isEventLogging()` branch then reads the schema instead, and event-logging becomes one schema among others.

## Checking the annotations

When a schema is resolved as a target, its `appinfo` is checked, and a fault is reported where the schema is
chosen (the Setup tab) rather than in the middle of a session:

- every path (`record`, `time`, `remainder`, `fallback`, each `lft:common`) exists in the schema, and `time` is a
  date and time;
- each `rootAttribute` is an attribute of the root;
- each example validates against the schema.

## The event-logging content pack

- Add the annotations to the event-logging XSD: the text of `TARGET_STRUCTURE`, the `Device`/`Client` guidance
  from LF18E and LF18F, `MAPPING_EXAMPLE` as the example, `record`, `time`, `remainder`, `fallback`, the root's
  `Version`, and `lft:common` on the paths the question needs.
- `appinfo` does not change what validates, so this could be a patch release of the schema. **To decide**:
  release it as a new version (for example 4.1.1, with a new `systemId`), or change 4.1.0 in place. Stroom
  treats a schema version as fixed, so a new version is the safer choice.
- Keep the built-in text as the fallback for an instance whose event-logging has no annotations, so that an
  older pack still learns as it does today. Remove it once the annotated pack is the one Stroom ships.

## Size

The question already has a budget for the schema passage. Guidance and the example come first, then the path
list, trimmed to fit. Element guidance is shown only for elements on the path list.

## Tests

- `TargetProfile` reads `record`, `time` and `remainder` from `appinfo` and falls back to inference without it;
  the LF18C case (event-logging 4's `SharingData`) with and without the annotation.
- The question for an annotated non-event-logging schema (the sightings schema, annotated in a test resource)
  carries its guidance, path list and example.
- `MappingCompiler` writes an annotated root attribute for a non-event-logging schema; the sightings schema
  passes conformance with `Version` written.
- The annotation checks refuse a path that does not exist, a `time` that is not a date and time, and an example
  that does not validate.
- Event-logging, annotated, produces the same question text as today's built-ins; this is the check that moving
  the text out of the code lost nothing.

## Measuring it

- **Offline**: rerun the recorded LF18D to LF18F answers through the validator with the annotated schema, as in
  the replays, to see which refusals the path list and guidance would have prevented.
- **Live**: run the LF18F feeds again (LF18G), and a second schema with the same feeds, to compare a
  non-event-logging target with and without annotations.

## Decisions needed

1. The namespace URI and prefix.
2. A new event-logging schema version, or 4.1.0 changed in place.
3. Whether the Setup tab shows the schema's guidance, so that a person can see what the model is told.
4. Whether the overlay (C) is needed now, for any schema already in use that cannot be edited.
