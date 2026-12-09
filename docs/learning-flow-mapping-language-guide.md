# The Learning Flow mapping language: a guide

*Written 3 December 2026 against branch `ai_translations_server_mapping_language`. Where this guide and the older design note (`learning-flow-mapping-language.html`) disagree, this guide follows the code.*

This guide is for people who read, review or edit a mapping that a Smart Pipeline has learned, and for anyone tuning the prompts that ask a model to write one. Every example below that is not copied from a test fixture was run through the reader, the validator and the compiler while the guide was written. The event XML shown is what the compiled stylesheet actually produced, trimmed only of the `<Events>` wrapper.

## Contents

1. [What a mapping is, and why](#1-what-a-mapping-is-and-why)
2. [The parts of a mapping](#2-the-parts-of-a-mapping)
   - [input](#21-input)
   - [record](#22-record)
   - [values](#23-values)
   - [tables](#24-tables)
   - [output](#25-output)
   - [time](#26-time)
   - [kinds](#27-kinds)
3. [What the validator refuses, and how to fix it](#3-what-the-validator-refuses-and-how-to-fix-it)
4. [Unseen values when the translation serves](#4-unseen-values-when-the-translation-serves)
5. [Three complete examples](#5-three-complete-examples)
6. [Reference and common mistakes](#6-reference-and-common-mistakes)

---

## 1. What a mapping is, and why

A Smart Pipeline turns a feed's raw data into events. The last step of the pipeline is an XSLT filter. A Learning Flow document can ask the model for that step in one of two languages, chosen on its Setup tab (`transformLanguage`):

- **XSLT**: the model writes the stylesheet itself.
- **Mapping**: the model writes a small JSON document, the *mapping*, and Stroom checks it and compiles it into the stylesheet.

### The problem the mapping solves

A stylesheet can hide decisions anywhere: an `xsl:choose` with an `otherwise`, an `if … then … else`, a comparison buried in a predicate. Each one is a place where a value the model never saw can be given the meaning of one it did. The classic case is an unknown result code read as a failure, or an unknown action read as a logon. The event that comes out is valid, looks plausible, and is wrong, and nothing notices.

A mapping takes decisions out of expressions and puts them in **tables**. A table lists each code the sample holds and what it means, and nothing else. There is no "otherwise". When a code arrives that no row covers, the compiled stylesheet does not guess. It marks the record *unexpected*, Stroom holds the stream, and the translation is learned again with that record in view (section 4).

Expressions in a mapping are plain XPath, but they may only *select and reshape* values, never *decide* between them. The validator enforces this (section 3), both by reading the expression and by experiment.

### What Stroom does with a mapping

1. **Reads** it (`MappingReader`): is it JSON, with only the parts the language has?
2. **Validates** it (`MappingValidator`): does every path exist in the target schema, does every expression keep to the rules, and does it work on the sample? That last check means every field it reads is found, every code the sample holds has a row, every record has a kind and a time, and no value decides anything.
3. **Settles the time form** from the sample (`TimeForms`): how the record's time is written.
4. **Compiles** it to XSLT (`MappingCompiler`).
5. **Embeds** the mapping in the stylesheet (`EmbeddedMapping`), as a top-level element the XSLT processor ignores:

   ```xml
   <xsl:stylesheet ...>
     <lfm:mapping digest="3f1c…">{ "input": "records:2", … }</lfm:mapping>
     ...
   ```

   The mapping travels with the stylesheet wherever it goes: drafts, snapshots, the corpus, export and import. The `digest` is a hash of the rest of the stylesheet. If someone edits the stylesheet by hand, the digest no longer matches, and Stroom knows the embedded mapping no longer describes what runs. A relearning then treats that stylesheet as hand-edited rather than as a mapping to build on.

Everything after compilation (scoring, the gates, serving, relearning) judges the compiled stylesheet, just as it judges one the model wrote directly.

### A first look

A fixed-width sign-on log, after the Data Splitter has parsed one line:

```xml
<record>
  <data name="time" value="20260921091500"/>
  <data name="user" value="ALICE"/>
  <data name="terminal" value="TSO01"/>
  <data name="action" value="LOGON"/>
  <data name="result" value="GRANTED"/>
  <data name="reason" value="PASSWORD OK"/>
</record>
```

The mapping (`fixed-width.mapping.json`):

```json
{
  "input": "records:2",
  "record": "record",
  "values": {
    "time": "data[@name='time']/@value",
    "user": "normalize-space(data[@name='user']/@value)",
    "terminal": "normalize-space(data[@name='terminal']/@value)",
    "action": "normalize-space(data[@name='action']/@value)",
    "result": "normalize-space(data[@name='result']/@value)",
    "reason": "normalize-space(data[@name='reason']/@value)"
  },
  "tables": {
    "authAction": { "from": "$action", "rows": { "LOGON": "Logon", "LOGOFF": "Logoff" } },
    "granted":    { "from": "$result", "rows": { "GRANTED": "true", "DENIED": "false" } }
  },
  "time": { "from": "$time" },
  "output": {
    "EventSource/System/Name": "'Mainframe security'",
    "EventSource/System/Environment": "'Test'",
    "EventSource/Generator": "'Sign-on log'",
    "EventSource/Device/Name": "$terminal",
    "EventSource/User/Id": "$user",
    "EventDetail/TypeId": "$action",
    "EventDetail/Authenticate/Action": "$authAction",
    "EventDetail/Authenticate/User/Id": "$user",
    "EventDetail/Authenticate/Outcome/Success": "$granted",
    "EventDetail/Authenticate/Outcome/Description": "$reason"
  }
}
```

The event it produces:

```xml
<Event>
  <EventTime>
    <TimeCreated>2026-09-21T09:15:00.000Z</TimeCreated>
  </EventTime>
  <EventSource>
    <System>
      <Name>Mainframe security</Name>
      <Environment>Test</Environment>
    </System>
    <Generator>Sign-on log</Generator>
    <Device>
      <Name>TSO01</Name>
    </Device>
    <User>
      <Id>ALICE</Id>
    </User>
  </EventSource>
  <EventDetail>
    <TypeId>LOGON</TypeId>
    <Authenticate>
      <Action>Logon</Action>
      <User>
        <Id>ALICE</Id>
      </User>
      <Outcome>
        <Success>true</Success>
        <Description>PASSWORD OK</Description>
      </Outcome>
    </Authenticate>
  </EventDetail>
</Event>
```

Every decision is visible at a glance: `LOGON` means `Logon`, `GRANTED` means `true`. A reviewer can read the two tables and know exactly what the translation will do with every code, including one it has never seen: hold the stream rather than guess.

---

## 2. The parts of a mapping

A mapping is one JSON object. Its parts are `input`, `record`, `values`, `tables`, `output`, `time` and `kinds` (`unmatched` is accepted only as `"relearn"`, which is also what leaving it out means). Any other key is refused. `patterns` and `noValue` are planned and refused as "not yet part of the language".

### 2.1 input

**What it says:** what the records look like, so that the compiled stylesheet reads them in the right namespace.

| Value | Use it for | Namespace the expressions read |
|---|---|---|
| `"records:2"` | Records from a Data Splitter (CSV, fixed-width, syslog …) | `records:2` |
| `"json"` | Stroom's JSON parser output | `http://www.w3.org/2013/XSL/json` |
| `"xml urn:example:audit:1"` | XML in its own namespace | the namespace after `xml ` |
| `"xml"` | XML in no namespace | none |

Expressions never write a namespace prefix. The compiler sets `xpath-default-namespace` from `input`, so `data[@name='user']/@value`, `string[@key='user']` and `System/EventID` all work as written.

**Example.** Windows security events are in the Microsoft events namespace:

```json
"input": "xml http://schemas.microsoft.com/win/2004/08/events/event"
```

Anything else is refused with:

> "syslog" is not a kind of input. Write "records:2" for Data Splitter records, "json" for JSON, or "xml" followed by the records' namespace, e.g. "xml urn:example:audit:1".

### 2.2 record

**What it says:** which element is one record, the thing that becomes one event (or a skip, or an unexpected record).

It is a *plain path of element names*: names, `*`, and `/`, with no predicates or functions. Which records become which events is the job of kinds (section 2.7), not of the record path.

| Form | Matches |
|---|---|
| `"record"` | every `record` element anywhere |
| `"Event"` | every `Event` element anywhere |
| `"/map/map"` | only a `map` directly inside the top-level `map` |
| `"batch/*"` | every child of a `batch` |

A path that does not start with `/` matches at any depth. A path that does is anchored at the top of the document.

#### JSON: the outer map

Stroom's JSON parser wraps a whole document in one outer `map`. A JSON lines stream, one object per line, therefore looks like this:

```xml
<map xmlns="http://www.w3.org/2013/XSL/json">
  <map>
    <string key="time">2026-09-21T09:20:00.000Z</string>
    <string key="host">api01</string>
    <string key="user">alice</string>
    <map key="client">
      <string key="ip">10.0.2.10</string>
      <number key="port">40000</number>
    </map>
    <string key="kind">login</string>
    <string key="outcome">success</string>
  </map>
</map>
```

The record is the inner `map`, so the path is `/map/map`. For a single JSON document whose records are in an array (`{"source": …, "events": [ {…}, {…} ]}`), the path is `/map/map/array/map`. Array and object keys never appear in the record path, because predicates are not allowed there.

#### Why anchoring matters: the nested-record refusal

`map/map` without the leading `/` also matches the `client` object *inside* each record, since that is a `map` inside a `map`. Every record would then contain a second "record". The validator refuses any record path that matches elements inside another record, and says where the first real record is:

> "map/map" also matches 15 element(s) inside a record, which would each be taken for a record of their own. Name the path from the top of the document down to the record, starting with /: the first record here is at "/map/map".

The same happens with `"*"` on Data Splitter output:

> "*" also matches 210 element(s) inside a record, which would each be taken for a record of their own. Name the path from the top of the document down to the record, starting with /: the first record here is at "/records".

### 2.3 values

**What it says:** named XPath expressions over one record, evaluated with the record as the context item.

```json
"values": {
  "user":   "normalize-space(data[@name='user']/@value)",
  "action": "upper-case(normalize-space(data[@name='action']/@value))",
  "ip":     "map[@key='client']/string[@key='ip']"
}
```

- A value called `user` is used everywhere else as `$user`.
- Values are evaluated **in order**. A value may use only the values written before it, not later ones and not tables.
- A value's name may not also be a table's name.
- A value that selects nothing is the empty string. In a slot, an empty string leaves the element out (section 2.5).

**What a value may do:** select, trim, join, change case, unquote, scale numbers, read the stream's metadata with `stroom:meta('System')`, and generally *reshape* what the record holds.

**What a value may not do: decide.** Any of these is refused as "A value may not hold a decision":

| Construct | Example | Refused as |
|---|---|---|
| `if … then … else` | `if ($action = 'LOGON') then 'Logon' else 'Logoff'` | `"if … then … else"` |
| `some` / `every` | `some $x in … satisfies …` | `"some" or "every"` |
| comparing with a string | `string($result = 'GRANTED')` | `a comparison with a string` |
| `contains`, `starts-with`, `ends-with`, `matches` with a string | `contains($rule, 'DROP')` | `contains() with a string` |
| `replace` or `translate` that writes letters of its own | `replace($r, 'OK', 'Success')` | `replace() that writes a word of its own` |
| `index-of` with a string | `index-of(('A','B'), $x)` | `index-of() with a string` |
| a predicate that chooses between literals | `('Logon'[$e = 'IN'], 'Logoff')[1]` | `a comparison with a string` |

The message always ends with "Put the decision in a table, with "rows" for the codes the sample holds, and use the table as $name."

A predicate that says *which node* to read is fine: `data[@name='user']/@value`, `(data[@name='a'], data[@name='b'])[@value != ''][1]/@value`. So is comparing with a **number**, because that is how a range is written: `number($bytes) > 0`.

Also refused:

- reading a record's neighbours (`preceding-sibling::`, `following::` …). Each record is translated on its own;
- declaring functions, `function($x) {…}`, `?` placeholders, or referring to a function by name and arity;
- functions not on the allow-list of functions a learned translation may call;
- casting to a date or time type, or `format-date` and the like. The time is Stroom's job (section 2.6).

### 2.4 tables

**What it says:** every decision about a code: each code the sample holds, and what it means.

```json
"tables": {
  "authAction": { "from": "$action", "rows": { "LOGON": "Logon", "LOGOFF": "Logoff" } },
  "granted":    { "from": "$result", "rows": { "GRANTED": "true", "DENIED": "false" } }
}
```

| Key | Meaning |
|---|---|
| `from` | the value the table reads, usually a `$value`, but any expression is allowed |
| `rows` | an object of code → meaning. A meaning is plain text such as `"Logon"` or `"true"`, never an object |
| `match` | `"equals"` (the default, may be left out) or `"contains"` |

A table called `authAction` is used as `$authAction`, in a slot or in a path step (`{$authAction}`, section 2.5). A table nobody uses is refused: "The table is not used. Use it in the event as $authAction, or leave it out."

#### No "otherwise"

There is deliberately no default row. Writing one is refused at read time:

> What becomes of a value no row matches is not yours to decide: the sample did not show it, so Stroom holds the stream and relearns with it. Leave this out, or write "relearn". Describe every value and record the sample holds.

So, against the fixed-width mapping above, a record whose result is `LOCKED` produces no event at all:

```xml
<Unexpected xmlns="learningflow:skips" reason="table granted has no row for &#34;LOCKED&#34;"/>
```

And a record whose action is `CHGPASS`:

```xml
<Unexpected xmlns="learningflow:skips" reason="table authAction has no row for &#34;CHGPASS&#34;"/>
```

Section 4 explains what Stroom then does.

#### Every code in the sample needs a row

The validator runs the mapping over the sample. If a code in the sample has no row, the mapping is refused, because those very records would be held as unexpected:

> The sample holds "LOGOFF", which no row covers, so those records would be held as unexpected. Add a row for each value the sample holds.

#### `match: "contains"`

Some codes are embedded in longer text, such as netfilter rule prefixes. With `"match": "contains"`, a row matches when the value *contains* its code. **Rows are tried in order, and the first match wins.**

Records:

```xml
<record><data name="time" value="2026-09-21T09:00:00Z"/><data name="rule" value="FW-IN-DROP"/>
        <data name="src" value="198.51.100.23"/><data name="port" value="22"/></record>
<record><data name="time" value="2026-09-21T09:00:05Z"/><data name="rule" value="FW-IN-ACCEPT"/>
        <data name="src" value="198.51.100.24"/><data name="port" value="443"/></record>
<record><data name="time" value="2026-09-21T09:00:09Z"/><data name="rule" value=""/>
        <data name="src" value="198.51.100.25"/><data name="port" value="80"/></record>
```

Mapping (verified):

```json
{
  "input": "records:2",
  "record": "record",
  "values": { "rule": "data[@name='rule']/@value" },
  "tables": {
    "verdict": { "from": "$rule", "match": "contains",
                 "rows": { "DROP": "Deny", "ACCEPT": "Permit", "": "Permit" } }
  },
  "time": { "from": "data[@name='time']/@value" },
  "output": {
    "EventSource/System/Name": "'Firewall'",
    "EventSource/System/Environment": "'Test'",
    "EventSource/Generator": "'netfilter'",
    "EventSource/Device/HostName": "'fw01'",
    "EventDetail/TypeId": "$rule",
    "EventDetail/Network/{$verdict}/Source/Device/IPAddress": "data[@name='src']/@value",
    "EventDetail/Network/{$verdict}/Destination/Port": "data[@name='port']/@value"
  }
}
```

`FW-IN-DROP` becomes:

```xml
<EventDetail>
  <TypeId>FW-IN-DROP</TypeId>
  <Network>
    <Deny>
      <Source><Device><IPAddress>198.51.100.23</IPAddress></Device></Source>
      <Destination><Port>22</Port></Destination>
    </Deny>
  </Network>
</EventDetail>
```

Two rules specific to `contains`:

- **An empty code matches an empty value only.** Every string contains the empty string, so a `""` row would otherwise match everything and act as a hidden "otherwise". In the example, the record with an empty rule becomes a `Permit` (its empty `TypeId` is simply left out), while `FW-OUT-REJECT`, which no row covers, still gives `<Unexpected … reason="table verdict has no row for "FW-OUT-REJECT""/>`.
- **Order matters.** Put the more specific code first. When a relearning keeps a `contains` table, its old rows must stay first, in their order (section 4).

#### A table is for codes, not free text

A table whose `from` is different in every record (a user name, a message, an identifier) is not translating codes. It is listing the sample, and any new value would hold the stream. With at least ten records all different, the validator refuses it:

> Every one of the 12 records of the sample gives this table a different value, so it reads a value to copy, such as a name, a message or an identifier, not a code to translate. Copy it into the event with a value instead, and keep tables for codes that repeat.

### 2.5 output

**What it says:** what one record becomes: paths in the target schema below the element one record becomes, each holding an expression. For event-logging that element is `Event`, and the paths are event-logging's (`EventDetail/Authenticate/Action`).

**Any target schema.** The paths, child order, required children and required choices all come from the XSD the Learning Flow document names as its target, not from event-logging. The element one record becomes is the first child the root may hold more than one of: `Event` in event-logging 4, whose `Events` holds an optional `SharingData` before its `Event`s. Only where no child of the root may repeat is it the root's first child. For a schema whose root `Sightings` holds a `Sighting` per record, the paths are below `Sighting`:

```json
"output": {
  "Where/Grid": "data[@name='grid']/@value",
  "Where/Habitat": "$habitat",
  "Bird/Species": "data[@name='species']/@value",
  "Observer": "$observer"
}
```

The compiled stylesheet writes that schema's own root and namespace. A choice the record element must make is checked too: leaving out both `Bird` and `Mammal` is refused with "Sighting must hold one of Bird, Mammal. Add a path for one of them, e.g. Bird/...". The root's own required attributes are not the mapping's to write: event-logging's `Version` is written by the compiler, but another schema's are not yet.

**The older name.** `output` was once called `event`, at the top level and in each kind. `event` is still read, since a mapping stored with a translation keeps the name it was written with, but a mapping that gives both is refused: "\"event\" is the older name of \"output\". Give only \"output\"."

```json
"output": {
  "EventSource/System/Name": "'Mainframe security'",
  "EventSource/User/Id": "$user",
  "EventDetail/Authenticate/Action": "$authAction"
}
```

**Paths.** Steps are element names from the target schema, separated by `/`. Every path is checked against the schema the document names. One that does not exist is refused with what is possible there:

> "EventDetail/Authenticate/Reason" is not in the target schema: Authenticate has no "Reason". It may hold Action, User, Device, Data, Outcome, LogonType.

A path must end where text may be written. `EventDetail/Process` holds elements, not text, so is refused. Write `EventDetail/Process/Command`.

**Values in slots.** A slot holds an XPath expression. A constant is a quoted string, `"'Logon'"`, with the single quotes inside the JSON string. Several items are joined with spaces.

**Order is Stroom's job.** Write the paths in any order. The compiler writes elements in the order the schema requires.

**Empty leaves are left out.** A slot whose value is empty writes nothing. In the compiled stylesheet every leaf is wrapped in `<xsl:if test="$slot != ''">`.

**Parents.** A parent the schema *requires* is always written, even if everything under it is empty, because an empty element whose children are all optional is valid and leaving it out is not. An *optional* parent is written only when something under it has a value. From the compiled fixed-width stylesheet:

```xml
<Device>   <!-- EventSource must hold Device or Door: always written -->
  <xsl:if test="$lfm:slot.3 != ''"><Name><xsl:value-of select="$lfm:slot.3"/></Name></xsl:if>
</Device>
<xsl:if test="$lfm:slot.4 != ''">   <!-- User is optional: written only with an Id -->
  <User>
    <xsl:if test="$lfm:slot.4 != ''"><Id><xsl:value-of select="$lfm:slot.4"/></Id></xsl:if>
  </User>
</xsl:if>
```

**What the schema requires.** The event must have what the schema demands, and the validator says what is missing:

> EventSource must hold Generator. Add a path for EventSource/Generator.

> EventSource must hold one of Device, Door. Add a path for one of them, e.g. EventSource/Device/...

**Don't write the time path.** `EventTime/TimeCreated` is filled by `time` (section 2.6). Writing it is refused: ""time" fills EventTime/TimeCreated. Leave this path out."

#### Elements chosen by a table: `{$table}`

A path step written `{$name}` is an element whose *name* comes from table `name`. The netfilter example above writes `EventDetail/Network/{$verdict}/…`, so `Deny` or `Permit` is chosen per record. The validator checks every element the table can give against the schema (a value the parent may not hold is refused with "The table gives "…", which … may not hold. It may hold …") and checks the steps below it for each. The compiler puts the chosen element in its schema position.

The fixture `csv-multiline.mapping.json` uses the same idea to choose between `View` and `Delete`:

```json
"tables": { "detail": { "from": "$action", "rows": { "VIEW": "View", "DELETE": "Delete" } } },
"output": {
  "EventDetail/{$detail}/Document/Name": "data[@name='document']/@value",
  "EventDetail/{$detail}/Outcome/Description": "$note"
}
```

#### Attributes: `@name`

A last step written `@Name` is an attribute of the element before it. Event-logging's `Data` element has a `Name` and a `Value`, and the validator insists on both:

```json
"EventDetail/Authenticate/Data/@Name": "'session'",
"EventDetail/Authenticate/Data/@Value": "data[@name='session']/@value"
```

gives `<Data Name="session" Value="s-1"/>` (verified).

#### The rest of the record: `{"remaining": "data"}`

A slot written `{"remaining": "data"}` collects the record's fields that **the event its kind writes does not read**, as `name=value` pairs, into one text. A field counts as read where a slot of that event, its time or its kind's test reads it, directly or through a value or table they refer to; a value that no slot of the event refers to reads nothing, so its field is still listed. A plain XML element named by a `Name`, `name` or `key` attribute, as Windows writes `<Data Name="IpPort">`, is listed under that name (`EventData.IpPort=…`). `"data"` names the record's *own* elements that hold the fields (`data` for Data Splitter records). It is not an event element. The slot's path must be a text element such as `EventDetail/Description`.

Record:

```xml
<record><data name="time" value="2026-09-21T09:15:00Z"/><data name="user" value="alice"/>
        <data name="host" value="ws01"/><data name="action" value="LOGON"/>
        <data name="session" value="s-1"/><data name="agent" value="kiosk"/></record>
```

Mapping fragment (verified):

```json
"values": { "user": "data[@name='user']/@value", "action": "data[@name='action']/@value" },
"time": { "from": "data[@name='time']/@value" },
"output": {
  "EventSource/Device/HostName": "data[@name='host']/@value",
  "EventDetail/Description": { "remaining": "data" },
  "EventDetail/Authenticate/Data/@Name": "'session'",
  "EventDetail/Authenticate/Data/@Value": "data[@name='session']/@value",
  ...
}
```

Output:

```xml
<EventDetail>
  <TypeId>LOGON</TypeId>
  <Description>agent=kiosk</Description>
  <Authenticate>
    <Action>Logon</Action>
    <User><Id>alice</Id></User>
    <Data Name="session" Value="s-1"/>
  </Authenticate>
</EventDetail>
```

Only `agent` was left over: `time`, `user`, `host`, `action` and `session` are all read somewhere.

Writing `remaining` into `Data` is refused. `Data` holds elements, and the remaining fields are one text:

> "EventDetail/Authenticate/Data" ends at Data, which holds elements, not text. … {"remaining": …} joins the fields its event does not write into one text, as name=value pairs; write it into an element that holds text, e.g. "EventDetail/Description". Its value names the record's elements that hold the fields, not an element of the event.

### 2.6 time

**What it says:** which field holds the record's time, *exactly as written*. Stroom works out how it is written, settles its year and zone, and fills `EventTime/TimeCreated`, or the element `to` names.

```json
"time": { "from": "data[@name='time']/@value" }
```

**Where the time goes.** For event-logging it goes in `EventTime/TimeCreated`, and `to` is left out. For another schema, `to` names the element, a path below the record element that the schema types as a date and time (`xs:dateTime`, or a named type restricting it):

```json
"time": { "from": "data[@name='time']/@value", "to": "When" }
```

Leaving `to` out where the schema has no `EventTime/TimeCreated` is refused, naming where it may go: "The target schema has no EventTime/TimeCreated. Say which element the time goes in with "to": a path below the record element that the schema types as a date and time, e.g. "When"." Naming an element that is not a date and time is refused too ("…which the target schema does not type as a date and time, so the time Stroom writes there would not be valid."). Where the schema has no date-and-time element at all, leave `time` out.

Where the date and the time are in separate fields, select both. They are joined with a space:

```json
"time": { "from": "(data[@name='date']/@value, data[@name='time']/@value)" }
```

**Don't change the time.** `from` may select, but not rewrite. (A digit in a field's name, as in `data[@name='c1']/@value`, is naming the field, not writing the time, and is allowed.) `substring`, `replace`, `translate`, digits of its own, arithmetic, casts and date functions are all refused:

> substring() could change the time. Give the time exactly as the record writes it, joining parts held in separate fields with concat() if need be.

> "time" may not write digits of its own ("20"). Give the time exactly as the record writes it: Stroom reads a two-digit year itself, and takes what the time leaves out from when the stream was received.

**Don't drop an offset.** If the record writes an offset or zone straight after the time and `from` leaves it out (with `substring-before`, `tokenize`, or by cutting at the fraction of a second), every time would be read in the stream's zone instead. That is refused (verified):

> The record writes "2026-09-21 10:00:00 +05:00", but "from" gives only "2026-09-21 10:00:00", leaving out the offset +05:00, so every time would be read in the stream's time zone instead. Select the time with its offset, exactly as the record writes it.

#### How Stroom settles the form

`TimeForms` tries every form it knows against every time in the sample:

1. Forms that cannot read every time are dropped.
2. Where several are left, those that read a time as more than a day after the stream was received, or more than 400 days before it, are dropped. This only breaks ties: a backlog years old is still read by the one form that reads it.
3. Forms that read every time to the same instant are the same form for this sample, and the first is kept. Day-first and month-first are the exception, below.
4. One form left is the answer.

The forms include ISO 8601 with `T` or a space, `yyyyMMddHHmmss`, `d/M/yyyy H:mm:ss` and `M/d/yyyy H:mm:ss` (with two-digit years and AM/PM variants), `d.M.yyyy`, `d-MMM-yyyy`, Apache's `dd/MMM/yyyy:HH:mm:ss Z`, syslog's `MMM d HH:mm:ss` (the year comes from when the stream was received), RFC 822 dates, and epoch seconds or milliseconds.

#### Offsets, written any way

An offset may be written `+05:00`, `+0500`, `+05` or `Z`, with or without a space before it. No single Java pattern reads both `+05:00` and `+0500`, so the form for each layout takes the offset's colon out before reading, in the compiled stylesheet and in the validator alike. A stream that mixes the styles therefore has one form (verified):

| Record's time | Event's `TimeCreated` |
|---|---|
| `2026-09-21 10:00:00 +05:00` | `2026-09-21T05:00:00.000Z` |
| `2026-09-21 10:05:00+0500` | `2026-09-21T05:05:00.000Z` |
| `2026-09-21 10:10:00 Z` | `2026-09-21T10:10:00.000Z` |

Settled form: `yyyy-MM-dd HH:mm:ss[.SSS][ ]XX`.

#### Zone names

`UTC`, `GMT`, `EST`, `EDT`, `MST`, `MDT`, `PST` and `PDT` after a time (any case) are read as the **fixed** offset they stand for, all year: `EST` is UTC-5 in July too, as a system writing a fixed name means it. `2026-07-04 10:00:00 EST` becomes `2026-07-04T15:00:00.000Z` (verified). Names that mean more than one zone, such as `CST` (also China Standard Time), `BST` and `IST`, are not read. A sample holding them gets no form.

#### Times with no offset

These are read in the stream's resolved zone: the feed's or pipeline's setting, `stroom:meta('ResolvedTimeZone')`, or UTC when there is none.

#### Day first or month first

`01/09/2026` reads as 1 September (day-first) or 9 January (month-first). In order:

1. **A date with a day above 12** settles it.
2. **When the stream was received**: the reading nearer to the receipt time wins if it is nearer by more than a day on average. A live log's times lie close to when it arrives, and swapping day and month moves a date by weeks. Received on 21 September 2026, `01/09/2026` and `02/09/2026` settle `d/M/yyyy H:mm:ss`, while `09/01/2026` and `09/02/2026` settle `M/d/yyyy H:mm:ss` (both verified).
3. **Otherwise, day-first** is assumed. That covers dates whose day equals their month, a stream with no receipt time, or a backlog weeks old. `03/03/2024` settles `d/M/yyyy H:mm:ss` (verified).

#### `pattern`

`"pattern"` is only for when Stroom asks the model to choose between forms it offered, for example where several remain for reasons other than day and month. A pattern that is not one of the forms that read every time is refused.

```json
"time": { "from": "(data[@name='Date']/@value, data[@name='Time']/@value)", "pattern": "d/M/yyyy H:mm:ss" }
```

(`corpus/demo-csv-records.mapping.json`, whose dates are all `01/01/2010`, states the pattern Stroom's own demo translation uses.)

#### Records with no time

A record that becomes an event must have a time. A record whose time is empty, or not in the settled form, is marked unexpected when served (`the record has no time`, or `the time "…" is not written as …`). In the sample it is refused:

> 1 record(s) of the sample that become events have no time here. Point "from" at a field every one of them holds, e.g. (data[@name='a']/@value, data[@name='b']/@value)[normalize-space()][1], or give records that are deliberately not events a kind that skips them.

### 2.7 kinds

**What it says:** where records become different *shapes* of event (some an `Authenticate`, others a `Process`), or where some records are deliberately not events, which kind each record is.

```json
"kinds": [
  { "name": "header", "when": "$what = 'what'", "skip": "the column header line" },
  { "name": "access", "when": "$what = 'logon' or $what = 'logoff'",
    "output": { "EventDetail/Authenticate/Action": "$authAction",
               "EventDetail/Authenticate/User/Id": "$who" } }
]
```

- Kinds are tried **in order**. A record becomes the first kind whose `when` it passes.
- With kinds, the top-level `output` holds only what *every* kind shares. Each kind's `output` adds its own paths.
- A kind with `"skip": "why"` makes no event. It writes a `Skipped` marker, which is counted and shown to the reviewer.
- `when` is the **only** place that may compare with a string. It is a test, so deciding is its purpose.
- Each kind name must be unique.

**Verified example.** CSV with a header line:

```xml
<record><data name="dt" value="dt"/><data name="who" value="who"/><data name="what" value="what"/></record>
<record><data name="dt" value="2020-06-17T08:00:00.000Z"/><data name="who" value="jim"/><data name="what" value="logon"/></record>
<record><data name="dt" value="2020-06-17T08:11:00.000Z"/><data name="who" value="pete"/><data name="what" value="logoff"/></record>
```

```json
{
  "input": "records:2",
  "record": "record",
  "values": { "who": "data[@name='who']/@value", "what": "data[@name='what']/@value" },
  "tables": { "authAction": { "from": "$what", "rows": { "logon": "Logon", "logoff": "Logoff" } } },
  "time": { "from": "data[@name='dt']/@value" },
  "output": {
    "EventSource/System/Name": "'Door Access'",
    "EventSource/System/Environment": "'Test'",
    "EventSource/Generator": "'CSV'",
    "EventSource/Device/Name": "'door'",
    "EventSource/User/Id": "$who",
    "EventDetail/TypeId": "$what"
  },
  "kinds": [
    { "name": "header", "when": "$what = 'what'", "skip": "the column header line" },
    { "name": "access", "when": "$what = 'logon' or $what = 'logoff'",
      "output": { "EventDetail/Authenticate/Action": "$authAction",
                 "EventDetail/Authenticate/User/Id": "$who" } }
  ]
}
```

| Record | Output |
|---|---|
| the header | `<Skipped xmlns="learningflow:skips" reason="kind header: the column header line"/>` |
| `jim … logon` | an `Event` with `<Action>Logon</Action>` |
| `sam … badge` (not in the sample) | `<Unexpected xmlns="learningflow:skips" reason="no kind matches the record"/>` |

A skipped record needs no time. That is why the header is fine here.

**Unmatched records relearn.** A record no kind matches is held, exactly like an unseen code. Writing an `unmatched` rule other than `"relearn"` is refused.

**Every record of the sample needs a kind:**

> 2 record(s) of the sample match no kind, so they would be held as unexpected. Add a kind for each kind of record the sample holds; a kind may skip records that are deliberately not events.

**Every kind needs a record of the sample**, except a kind kept unchanged by a relearning (section 4):

> No record of the sample is of this kind. Describe only the kinds of record the sample holds; Stroom relearns when a record no kind matches arrives. …

**Shadowing.** If an earlier kind's test is too broad, it takes records a later kind was written for. The validator notices when a record passes a kind's own test but an earlier kind takes it. Changing the header's test above to `$what != ''` gives (verified):

> Records of the sample pass this test, but kind "header" comes before it and takes them, so no record is ever of this kind. Narrow "header"'s test, or put this kind before it.

Specific before general is the normal way to write overlapping kinds. A `failed` kind for `$result = 'DENIED'` placed before a general `logon` kind is fine, and it is not reported when both are kept from the replaced mapping in the order they had.

---

## 3. What the validator refuses, and how to fix it

The validator speaks to the model, so its messages say what to do. Each problem carries a JSON pointer to the part it is about (`/output/EventDetail~1Authenticate~1Action`, where `~1` stands for `/`). All messages below were produced by running the examples. They are grouped by what they protect against.

### Decisions outside tables

| Problem | Example | Fix |
|---|---|---|
| A decision written in a value or slot | `string($result = 'GRANTED')` | A table: `"granted": {"from": "$result", "rows": {"GRANTED": "true", "DENIED": "false"}}` |
| A decision the syntax rules miss | `string(exists(data[@name='result'][normalize-space(@value) = 'GRANTED']))` | The same table |
| An outcome left undecided | `Outcome/Description` = `$result`, with no `Success` | Read `$result` through a table into `Outcome/Success` |

**The hidden-decision experiment.** XPath has many ways to decide that do not look like a comparison: a predicate on a node's value, `compare()`, `string-length()`, comparing with a value that holds a string. So, as well as reading expressions, the validator runs an experiment (`HiddenDecisions`). Each field whose values look like codes (words starting with a letter, up to 12 distinct values, at least one repeated) is changed to a marker string, and every slot that reads no table is evaluated again. A slot whose value changes, but not to something that came from the field, has decided on it:

> This value changes when the field result changes, but not to a copy of it: it decides what result means without a table, so a code the sample did not hold would be given the meaning of one it did, and nothing would relearn. Read result through a table, with a row for each value the sample holds, and use the table here.

A copy, a case change, `concat` with a constant, or part of the code (`substring`, `substring-after`, digits taken out) all count as copies, not decisions. Numbers are left out, since comparing a number is how a range is written.

**Undecided outcomes.** Event-logging reads an absent `Success` as *true*. A mapping that copies a code field like `outcome` as text and never writes `Success` serves every record as a success, and nothing relearns, because no table reads the field. `UndecidedOutcomes` finds this by the same experiment:

> The field result holds codes, and the mapping copies it as text into EventDetail/Authenticate/Outcome/Description while the event leaves EventDetail/Authenticate/Outcome/Success empty. An empty Success is read as true, so a record whose result says otherwise would be served as if it said yes, and nothing would relearn, because no table reads result. If result says how the event went, read it through a table into EventDetail/Authenticate/Outcome/Success, with a row for each value the sample holds; a value the sample did not hold then holds the stream for relearning.

### The schema

| Problem | Message (abridged) |
|---|---|
| Path not in the schema | "…/Reason" is not in the target schema: Authenticate has no "Reason". It may hold Action, User, … |
| Path ends where text may not go | "… ends at Process, which holds elements, not text. Write a path to the child that holds the value…" |
| Required child missing | EventSource must hold Generator. Add a path for EventSource/Generator. |
| Required choice missing | EventSource must hold one of Device, Door. … |
| `Data` with only a `Name` or `Value` | "… needs "…/@Value" too: a Data element has both a Name and a Value…" |
| A chosen element the parent may not hold | The table gives "…", which … may not hold. It may hold … |

### The sample

The validator runs the mapping over the records it was learned from.

| Problem | Message (abridged) | Usual cause |
|---|---|---|
| A value or slot finds nothing | This finds nothing in any record of the sample. Check the field's name against the sample… | A misspelt field name, or the wrong record path |
| An expression fails on every record | This cannot be evaluated on any record of the sample: Cannot convert string "BATCH1" to an integer | A cast or a function call that can never work on these records |
| A code with no row | The sample holds "LOGOFF", which no row covers… | A row left out |
| A table reading free text | Every one of the 12 records of the sample gives this table a different value… | A table over a name or identifier |
| Records matching no kind | N record(s) of the sample match no kind… | A missing kind, or a test too narrow |
| A kind with no records | No record of the sample is of this kind… | A kind for something the sample does not hold |
| A kind shadowed | Records of the sample pass this test, but kind "…" comes before it… | An earlier kind's test too broad |
| No record matches `record` | No element in the sample matches "…". Name the element that is one record. | The wrong record path (often the JSON outer `map`) |
| Record path matches inside records | "…" also matches N element(s) inside a record… | An unanchored path (section 2.2) |
| Records with no time | N record(s) of the sample that become events have no time here… | `from` pointing at a field only some records hold |
| Offset left out | The record writes "…+05:00", but "from" gives only "…" | `substring-before`, `tokenize` or similar in `from` |
| No time form | None of the time forms Stroom knows reads every time in the sample, such as "…" | A layout Stroom does not know, or `from` selecting more than the time |
| Mixed time layouts | The sample's times are written in more than one way, such as "…" and "…" | Records from two sources. Give each its own kind, or point `from` at the time alone |

**`stroom:` functions.** Stroom's own functions (`stroom:meta` and the others on the allow-list) are stood in for while the validator runs, and a stand-in may not do everything the real function does. So an expression that calls one is not refused for failing on every record, and neither is a value built on such a value. Nor is a slot that reads such a value refused for finding nothing: with `"no": "stroom:record-no()"`, `"n": "$no + 1"` and `"EventDetail/TypeId": "string($n)"`, the stand-in's result leaves `$n` empty here, but it will not be when served.

---

## 4. Unseen values when the translation serves

### What the compiled stylesheet does

For each record, the compiled stylesheet first works out every value, table and the time, and then chooses, in this order:

1. The record has no time → `<Unexpected reason="the record has no time"/>`.
2. The time is not in the settled form → `<Unexpected reason="the time "…" is not written as …"/>`.
3. A table the record's event uses has no row → `<Unexpected reason="table T has no row for "V""/>`.
4. No kind matches → `<Unexpected reason="no kind matches the record"/>`.
5. A skipping kind → `<Skipped reason="kind K: why"/>`.
6. Otherwise, the `Event`.

From the compiled fixed-width stylesheet:

```xml
<xsl:choose>
  <xsl:when test="$lfm:time.in = ''">
    <Unexpected xmlns="learningflow:skips" reason="the record has no time"/>
  </xsl:when>
  <xsl:when test="$lfm:time = ''">
    <Unexpected xmlns="learningflow:skips" reason="the time &quot;{$lfm:time.in}&quot; is not written as yyyyMMddHHmmss"/>
  </xsl:when>
  <xsl:when test="empty($authAction)">
    <Unexpected xmlns="learningflow:skips" reason="table authAction has no row for &quot;{$lfm:from.authAction}&quot;"/>
  </xsl:when>
  <xsl:when test="empty($granted)">
    <Unexpected xmlns="learningflow:skips" reason="table granted has no row for &quot;{$lfm:from.granted}&quot;"/>
  </xsl:when>
  <xsl:otherwise>
    <Event> … </Event>
  </xsl:otherwise>
</xsl:choose>
```

A table compiles to an `if … else if … else ()` chain (`if ($lfm:from.granted = 'GRANTED') then 'true' else if (… = 'DENIED') then 'false' else ()`). It ends in the empty sequence, never a guess, and the empty sequence is what the `when` tests look for.

### What Stroom does with an unexpected record

The markers are in Stroom's own namespace (`learningflow:skips`) and are never written to the output.

- **When served**, the record gate sees the `Unexpected` marker, wherever it is (even inside an event), and the record falls short of the bar whatever the document's checks say. Serving stops: the stream is **held** (deferred) at that record, the learner is marked for relearning, and a relearning session is opened.
- **The relearning session** is shown why: for example "The record holds something the translation was not learned for: table granted has no row for "LOCKED"". It also gets the records that fell short, and the mapping it replaces. The new candidate must pass on the held records as well as the sample, and the held records count as part of the sample for the validator, so a new kind or a new time form for them can be written.
- **Once promoted**, the new translation serves the held stream from the start.

A `Skipped` marker, by contrast, is a quiet skip. It is counted and shown to the reviewer, but it holds nothing.

### What a relearning may keep

A relearning usually needs one small change, typically a row for the new code. The rest should stay as it was, even if the stream it is learning from holds none of the records that earlier parts were written for.

- **Table rows** the sample does not hold are always allowed, so old rows can stay.
- **Kinds** the sample has no record of are allowed only where the kind is **kept unchanged** from the mapping being replaced. That means its test, its event, and every value and table they read, directly or through one another. White space outside quotes does not count as a change.
- **Tables a kept kind reads may gain rows** (that is the usual fix), but every row they had must still be there with the same meaning. In a `contains` table, whose rows are tried in order, the old rows must still come first, in their order. A row added before them could give an old value another row's meaning.
- **Values only kept kinds read** need no record in the sample either.

When a kind has the test of one in the replaced mapping but something about it changed, the refusal says what. For example: "This kind has the test of one in the translation being replaced, but table granted (its rows may be added to, after those it had, but not taken away, changed or reordered) differs: put back what it was to keep it."

---

## 5. Three complete examples

These are the hand-written fixtures in `stroom-learning-flow/src/test/resources/stroom/learningflow/mapping/`. Each is checked by `TestMappingsAgainstReferenceEvents` against reference events, and the outputs below were produced while writing this guide.

### 5.1 Fixed-width sign-on log (`records:2`)

The mapping is shown in full in section 1. Points worth noticing:

- **Every field is trimmed** with `normalize-space`, since fixed-width columns are padded (`"LOGON   "`).
- **Two tables, no decisions elsewhere.** `TypeId` copies the raw action, which is a copy, not a decision. `Action` and `Success` come from tables.
- **`time` points at a value.** `"from": "$time"` reads `20260921091500`. The settled form is `yyyyMMddHHmmss`, and with no offset in the record it is read in the stream's zone.
- **`Outcome/Description` copies `$reason`.** That is free text, so it is fine as a copy. The outcome itself is decided by `$granted`.

The third record of the sample (`CAROL … DENIED BAD PASSWORD`) becomes `<Success>false</Success>` with `<Description>BAD PASSWORD</Description>`. A `LOCKED` result is held (section 2.4).

### 5.2 JSON lines (`json`)

`records-jsonl.mapping.json`:

```json
{
  "input": "json",
  "record": "/map/map",
  "values": {
    "user": "string[@key='user']",
    "kind": "string[@key='kind']"
  },
  "tables": {
    "success": {
      "from": "string[@key='outcome']",
      "rows": { "success": "true", "failure": "false" }
    }
  },
  "time": { "from": "string[@key='time']" },
  "output": {
    "EventSource/System/Name": "'API Gateway'",
    "EventSource/System/Environment": "'Test'",
    "EventSource/Generator": "'JSON'",
    "EventSource/Device/Name": "string[@key='host']",
    "EventSource/Client/IPAddress": "map[@key='client']/string[@key='ip']",
    "EventSource/Client/Port": "map[@key='client']/number[@key='port']",
    "EventSource/User/Id": "$user",
    "EventDetail/TypeId": "$kind",
    "EventDetail/Authenticate/User/Id": "$user"
  },
  "kinds": [
    {
      "name": "login",
      "when": "$kind = 'login'",
      "output": {
        "EventDetail/Authenticate/Action": "'Logon'",
        "EventDetail/Authenticate/Outcome/Success": "$success"
      }
    },
    {
      "name": "logout",
      "when": "$kind = 'logout'",
      "output": {
        "EventDetail/Authenticate/Action": "'Logoff'"
      }
    }
  ]
}
```

Points worth noticing:

- **`"record": "/map/map"`**: anchored past the parser's outer `map`, and not matching each record's `client` map (section 2.2).
- **JSON fields are elements keyed by `@key`**: `string[@key='user']`, `map[@key='client']/number[@key='port']`.
- **Kinds, not a table, choose the shape.** A logout has no outcome, so the two shapes differ, and the logout kind writes no `Outcome` at all. The `success` table is used only by the login kind. A logout record, which has no `outcome` field, never reaches the table and so is never held for it.
- **`Action` is a constant in each kind.** The kind's test has already decided which action it is.

The fourth record, a logout, becomes:

```xml
<Event>
  <EventTime><TimeCreated>2026-09-21T09:23:00.000Z</TimeCreated></EventTime>
  <EventSource>
    <System><Name>API Gateway</Name><Environment>Test</Environment></System>
    <Generator>JSON</Generator>
    <Device><Name>api01</Name></Device>
    <Client><IPAddress>10.0.2.13</IPAddress><Port>40003</Port></Client>
    <User><Id>dave</Id></User>
  </EventSource>
  <EventDetail>
    <TypeId>logout</TypeId>
    <Authenticate>
      <Action>Logoff</Action>
      <User><Id>dave</Id></User>
    </Authenticate>
  </EventDetail>
</Event>
```

The fifth record, a failed login, carries `<Outcome><Success>false</Success></Outcome>`. A record with `"outcome": "locked"` would be held by the `success` table, and one with `"kind": "refresh"` by the kinds.

For the single-document form (`records.json`, records in an `events` array), the only change is `"record": "/map/map/array/map"` (`records-json.mapping.json`).

### 5.3 Windows security events (XML with kinds)

`windows-security.mapping.json`:

```json
{
  "input": "xml http://schemas.microsoft.com/win/2004/08/events/event",
  "record": "Event",
  "values": {
    "id": "string(System/EventID)",
    "target": "EventData/Data[@Name='TargetUserName']",
    "subject": "EventData/Data[@Name='SubjectUserName']"
  },
  "tables": {
    "logonType": {
      "from": "EventData/Data[@Name='LogonType']",
      "rows": { "2": "Interactive", "3": "Network" }
    }
  },
  "time": { "from": "System/TimeCreated/@SystemTime" },
  "output": {
    "EventSource/System/Name": "'Windows Security'",
    "EventSource/System/Environment": "'Test'",
    "EventSource/Generator": "'Microsoft-Windows-Security-Auditing'",
    "EventSource/Device/Name": "System/Computer",
    "EventDetail/TypeId": "$id"
  },
  "kinds": [
    {
      "name": "logon",
      "when": "$id = '4624'",
      "output": {
        "EventSource/Client/IPAddress": "EventData/Data[@Name='IpAddress']",
        "EventSource/Client/Port": "EventData/Data[@Name='IpPort']",
        "EventSource/User/Id": "$target",
        "EventDetail/Authenticate/Action": "'Logon'",
        "EventDetail/Authenticate/LogonType": "$logonType",
        "EventDetail/Authenticate/User/Id": "$target",
        "EventDetail/Authenticate/Outcome/Success": "'true'"
      }
    },
    {
      "name": "logoff",
      "when": "$id = '4634'",
      "output": {
        "EventSource/User/Id": "$target",
        "EventDetail/Authenticate/Action": "'Logoff'",
        "EventDetail/Authenticate/User/Id": "$target"
      }
    },
    {
      "name": "process",
      "when": "$id = '4688'",
      "output": {
        "EventSource/User/Id": "$subject",
        "EventDetail/Process/Action": "'Execute'",
        "EventDetail/Process/Type": "'OS'",
        "EventDetail/Process/Command": "EventData/Data[@Name='NewProcessName']",
        "EventDetail/Process/Arguments": "EventData/Data[@Name='CommandLine']",
        "EventDetail/Process/ProcessId": "EventData/Data[@Name='NewProcessId']"
      }
    }
  ]
}
```

Points worth noticing:

- **`input` names the Windows namespace**, so the expressions read `System/EventID` with no prefix.
- **`"record": "Event"` matches at any depth.** The stream wraps the events in a namespace-less `<Events>`, which the path does not need to mention. Each Windows `Event` holds no other `Event`, so nothing nests.
- **One kind per event ID.** Logon, logoff and process creation are different shapes of event (`Authenticate` against `Process`), and the user is in a different field for each (`TargetUserName` against `SubjectUserName`).
- **`Success` is the constant `'true'`.** Event 4624 *is* a successful logon. A failed one is event 4625, which has no kind here, so it is held (`no kind matches the record`) rather than served as a success.
- **The time `2026-09-21T09:15:00.1234567Z`** has seven fractional digits, read to `2026-09-21T09:15:00.123Z`.

Event 4688 (process creation) becomes:

```xml
<Event>
  <EventTime><TimeCreated>2026-09-21T09:15:13.123Z</TimeCreated></EventTime>
  <EventSource>
    <System><Name>Windows Security</Name><Environment>Test</Environment></System>
    <Generator>Microsoft-Windows-Security-Auditing</Generator>
    <Device><Name>WS02.corp.example.org</Name></Device>
    <User><Id>bob</Id></User>
  </EventSource>
  <EventDetail>
    <TypeId>4688</TypeId>
    <Process>
      <Action>Execute</Action>
      <Type>OS</Type>
      <Command>C:\Windows\System32\notepad.exe</Command>
      <Arguments>notepad.exe C:\Users\Public\notes.txt</Arguments>
      <ProcessId>0x1a01</ProcessId>
    </Process>
  </EventDetail>
</Event>
```

Event 4624 (logon) carries `<Client><IPAddress>10.0.1.20</IPAddress><Port>49152</Port></Client>`, `<LogonType>Interactive</LogonType>` and `<Outcome><Success>true</Success></Outcome>`. Event 4625 gives `<Unexpected xmlns="learningflow:skips" reason="no kind matches the record"/>`.

---

## 6. Reference and common mistakes

### Every key

| Key | Type | Required | Notes |
|---|---|---|---|
| `input` | string | yes | `"records:2"`, `"json"`, `"xml"` or `"xml <namespace>"` |
| `record` | string | yes | Plain path of names or `*`; a leading `/` anchors it |
| `values` | object name → XPath | no | In order; a value may use earlier values only; no decisions |
| `tables` | object name → table | no | Each must be used |
| `tables.*.from` | XPath | yes | What the table reads |
| `tables.*.rows` | object code → text | yes | Every code the sample holds |
| `tables.*.match` | `"equals"` or `"contains"` | no | Default `equals`; `contains` rows are tried in order; `""` matches only an empty value |
| `tables.*.otherwise` | — | — | Refused unless `"relearn"`: an unseen code always relearns |
| `output` | object path → XPath or `{"remaining": "<element>"}` | yes, unless every kind has its own | Shared by every kind |
| `time` | object | where the schema has an element typed as a date and time | |
| `time.from` | XPath | yes | The time exactly as written; separate date and time as a sequence |
| `time.pattern` | string | no | Only when Stroom asks the model to choose |
| `time.to` | path | for a schema without `EventTime/TimeCreated` | The element the time goes in; typed as a date and time |
| `kinds` | list | no | Tried in order |
| `kinds[].name` | string | yes | Unique |
| `kinds[].when` | XPath test | yes | The only place a comparison with a string is allowed |
| `kinds[].output` | object | one of `output` or `skip` | Added to the shared `output` |
| `kinds[].skip` | string | one of `output` or `skip` | Why these records are not events |
| `unmatched` | — | — | Refused unless `"relearn"` |

Path syntax inside `output`:

| Step | Meaning |
|---|---|
| `Name` | a schema element |
| `{$table}` | an element named by a table, per record |
| `@Attr` (last step only) | an attribute of the element before it |

### Common mistakes

| Mistake | What happens | Instead |
|---|---|---|
| `"Success": "string($result = 'GRANTED')"` | Refused: a decision in a value | A table from `$result` |
| `"Success": "string(exists(…[@value='GRANTED']))"` | Refused by the hidden-decision experiment | A table |
| Copying `outcome` into `Description` with no `Success` | Refused: an empty `Success` reads as true | A table into `Outcome/Success` |
| `"otherwise": "Logon"` | Refused at read time | Nothing: an unseen code relearns |
| `"record": "map"` or `"map/map"` for JSON | Refused: matches nested maps | `"/map/map"` (JSON lines) or `"/map/map/array/map"` |
| `"record": "record[@type='x']"` | Refused: predicates are not allowed | `"record"`, plus kinds |
| Writing `EventTime/TimeCreated` | Refused | `"time": {"from": …}` |
| `format-date`, `substring`, or digits in `time.from` | Refused | The field exactly as written |
| `substring-before($t, ' +')` to "clean" a time | Refused: the offset would be lost | The whole time, offset included |
| `{"remaining": "data"}` on `…/Data` | Refused: `Data` holds elements | `EventDetail/Description` |
| A table over user names | Refused as free text (ten or more records, all different) | Copy the value |
| A `contains` table with a short row first | Later, longer codes never match | Specific rows first |
| A broad first kind (`$x != ''`) | Refused: shadows later kinds | Narrow it, or order specific first |
| A kind for a code the sample does not hold | Refused: no record of that kind | Leave it out; Stroom relearns when one arrives |
| A field name misspelt | Refused: "This finds nothing in any record of the sample" | Check the sample |
| Reading the previous record (`preceding-sibling::`) | Refused | Each record stands alone; split at the parser |
