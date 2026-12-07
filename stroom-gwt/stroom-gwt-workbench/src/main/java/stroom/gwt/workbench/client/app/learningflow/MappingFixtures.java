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

package stroom.gwt.workbench.client.app.learningflow;

/// Replies to `GET /learningFlowSupervisor/v1/attempts/7/mapping` for the Mapping tab's stories
/// ([PipelineMappingStories]), written by the server's own preview code (`MappingPreviews`) from the mapping
/// tests' fixtures, so that what the stories show is what the server sends.
final class MappingFixtures {

    /// A fixed-width sign-on log's mapping, with a skipped kind, over five records: three events, one held for a
    /// code no row matches and one skipped; then a record suggested for each table, the first record with its
    /// action, then its result, changed to a code the table has no row for.
    static final String FIXED_WIDTH = """
{
 "view": {
  "inputKind": "RECORDS",
  "inputNamespace": "records:2",
  "record": "record",
  "values": [
   {
    "name": "time",
    "expression": "data[@name='time']/@value"
   },
   {
    "name": "user",
    "expression": "normalize-space(data[@name='user']/@value)"
   },
   {
    "name": "terminal",
    "expression": "normalize-space(data[@name='terminal']/@value)"
   },
   {
    "name": "action",
    "expression": "upper-case(normalize-space(data[@name='action']/@value))"
   },
   {
    "name": "result",
    "expression": "upper-case(normalize-space(data[@name='result']/@value))"
   },
   {
    "name": "reason",
    "expression": "normalize-space(data[@name='reason']/@value)"
   }
  ],
  "tables": [
   {
    "name": "authAction",
    "from": "$action",
    "match": "EQUALS",
    "rows": [
     {
      "code": "LOGON",
      "meaning": "Logon"
     },
     {
      "code": "LOGOFF",
      "meaning": "Logoff"
     }
    ]
   },
   {
    "name": "granted",
    "from": "$result",
    "match": "EQUALS",
    "rows": [
     {
      "code": "GRANTED",
      "meaning": "true"
     },
     {
      "code": "DENIED",
      "meaning": "false"
     }
    ]
   }
  ],
  "time": {
   "from": "$time"
  },
  "event": [
   {
    "path": "EventDetail/Authenticate/Outcome/Description",
    "expression": "$reason"
   },
   {
    "path": "EventSource/System/Name",
    "expression": "stroom:meta('System')"
   },
   {
    "path": "EventSource/System/Environment",
    "expression": "'Production'"
   },
   {
    "path": "EventSource/Generator",
    "expression": "'Fixed width security log'"
   },
   {
    "path": "EventSource/Device/HostName",
    "expression": "$terminal"
   },
   {
    "path": "EventSource/User/Id",
    "expression": "$user"
   },
   {
    "path": "EventDetail/TypeId",
    "expression": "concat($action, '_', $result)"
   },
   {
    "path": "EventDetail/Authenticate/Action",
    "expression": "$authAction"
   },
   {
    "path": "EventDetail/Authenticate/User/Id",
    "expression": "$user"
   },
   {
    "path": "EventDetail/Authenticate/Outcome/Success",
    "expression": "$granted"
   }
  ],
  "kinds": [
   {
    "name": "heartbeat",
    "when": "$action = 'PING'",
    "skip": "Heartbeats are not events",
    "event": []
   },
   {
    "name": "session",
    "when": "true()",
    "event": [
     {
      "path": "EventDetail/Authenticate/Outcome/Reason",
      "expression": "'Other'"
     }
    ]
   }
  ],
  "json": "{\\n  \\"input\\": \\"records:2\\",\\n  \\"record\\": \\"record\\",\\n  \\"values\\": {\\n    \\"time\\":\
 \\"data[@name='time']/@value\\",\\n    \\"user\\": \\"normalize-space(data[@name='user']/@value)\\",\\n    \\"termina\
l\\": \\"normalize-space(data[@name='terminal']/@value)\\",\\n    \\"action\\": \\"upper-case(normalize-space(data[@na\
me='action']/@value))\\",\\n    \\"result\\": \\"upper-case(normalize-space(data[@name='result']/@value))\\",\\n    \\\
"reason\\": \\"normalize-space(data[@name='reason']/@value)\\"\\n  },\\n  \\"tables\\": {\\n    \\"authAction\\": {\\n\
      \\"from\\": \\"$action\\",\\n      \\"rows\\": { \\"LOGON\\": \\"Logon\\", \\"LOGOFF\\": \\"Logoff\\" }\\n    },\
\\n    \\"granted\\": {\\n      \\"from\\": \\"$result\\",\\n      \\"rows\\": { \\"GRANTED\\": \\"true\\", \\"DENIED\
\\": \\"false\\" }\\n    }\\n  },\\n  \\"time\\": { \\"from\\": \\"$time\\" },\\n  \\"event\\": {\\n    \\"EventDetail\
/Authenticate/Outcome/Description\\": \\"$reason\\",\\n    \\"EventSource/System/Name\\": \\"stroom:meta('System')\\",\
\\n    \\"EventSource/System/Environment\\": \\"'Production'\\",\\n    \\"EventSource/Generator\\": \\"'Fixed width se\
curity log'\\",\\n    \\"EventSource/Device/HostName\\": \\"$terminal\\",\\n    \\"EventSource/User/Id\\": \\"$user\\"\
,\\n    \\"EventDetail/TypeId\\": \\"concat($action, '_', $result)\\",\\n    \\"EventDetail/Authenticate/Action\\": \\\
"$authAction\\",\\n    \\"EventDetail/Authenticate/User/Id\\": \\"$user\\",\\n    \\"EventDetail/Authenticate/Outcome/\
Success\\": \\"$granted\\"\\n  }\\n,\\n  \\"kinds\\": [\\n    { \\"name\\": \\"heartbeat\\", \\"when\\": \\"$action =\
 'PING'\\", \\"skip\\": \\"Heartbeats are not events\\" },\\n    { \\"name\\": \\"session\\", \\"when\\": \\"true()\\"\
, \\"event\\": { \\"EventDetail/Authenticate/Outcome/Reason\\": \\"'Other'\\" } }\\n  ]\\n}\\n",
  "editedByHand": false,
  "jsonKeys": [
   "",
   "",
   "",
   "",
   "value:time",
   "value:user",
   "value:terminal",
   "value:action",
   "value:result",
   "value:reason",
   "",
   "",
   "table:authAction",
   "table:authAction",
   "table:authAction",
   "table:authAction",
   "table:granted",
   "table:granted",
   "table:granted",
   "table:granted",
   "",
   "time",
   "",
   "slot:*:EventDetail/Authenticate/Outcome/Description",
   "slot:*:EventSource/System/Name",
   "slot:*:EventSource/System/Environment",
   "slot:*:EventSource/Generator",
   "slot:*:EventSource/Device/HostName",
   "slot:*:EventSource/User/Id",
   "slot:*:EventDetail/TypeId",
   "slot:*:EventDetail/Authenticate/Action",
   "slot:*:EventDetail/Authenticate/User/Id",
   "slot:*:EventDetail/Authenticate/Outcome/Success",
   "",
   "",
   "",
   "kind:heartbeat",
   "kind:session",
   "",
   "",
   ""
  ]
 },
 "edges": [
  {
   "from": "value:action",
   "to": "table:authAction"
  },
  {
   "from": "value:result",
   "to": "table:granted"
  },
  {
   "from": "value:time",
   "to": "time"
  },
  {
   "from": "value:action",
   "to": "kind:heartbeat"
  },
  {
   "from": "value:reason",
   "to": "slot:*:EventDetail/Authenticate/Outcome/Description"
  },
  {
   "from": "value:terminal",
   "to": "slot:*:EventSource/Device/HostName"
  },
  {
   "from": "value:user",
   "to": "slot:*:EventSource/User/Id"
  },
  {
   "from": "value:action",
   "to": "slot:*:EventDetail/TypeId"
  },
  {
   "from": "value:result",
   "to": "slot:*:EventDetail/TypeId"
  },
  {
   "from": "table:authAction",
   "to": "row:authAction:LOGON"
  },
  {
   "from": "row:authAction:LOGON",
   "to": "slot:*:EventDetail/Authenticate/Action"
  },
  {
   "from": "table:authAction",
   "to": "row:authAction:LOGOFF"
  },
  {
   "from": "row:authAction:LOGOFF",
   "to": "slot:*:EventDetail/Authenticate/Action"
  },
  {
   "from": "value:user",
   "to": "slot:*:EventDetail/Authenticate/User/Id"
  },
  {
   "from": "table:granted",
   "to": "row:granted:GRANTED"
  },
  {
   "from": "row:granted:GRANTED",
   "to": "slot:*:EventDetail/Authenticate/Outcome/Success"
  },
  {
   "from": "table:granted",
   "to": "row:granted:DENIED"
  },
  {
   "from": "row:granted:DENIED",
   "to": "slot:*:EventDetail/Authenticate/Outcome/Success"
  },
  {
   "from": "kind:session",
   "to": "slot:session:EventDetail/Authenticate/Outcome/Reason"
  },
  {
   "from": "field:time",
   "to": "value:time"
  },
  {
   "from": "field:user",
   "to": "value:user"
  },
  {
   "from": "field:terminal",
   "to": "value:terminal"
  },
  {
   "from": "field:action",
   "to": "value:action"
  },
  {
   "from": "field:result",
   "to": "value:result"
  },
  {
   "from": "field:reason",
   "to": "value:reason"
  }
 ],
 "records": [
  {
   "number": 1,
   "raw": "20260921091500 ALICE TSO01 LOGON GRANTED PASSWORD OK",
   "fields": [
    {
     "name": "time",
     "value": "20260921091500",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "ALICE",
     "start": 15,
     "end": 20
    },
    {
     "name": "terminal",
     "value": "TSO01",
     "start": 21,
     "end": 26
    },
    {
     "name": "action",
     "value": "LOGON",
     "start": 27,
     "end": 32
    },
    {
     "name": "result",
     "value": "GRANTED",
     "start": 33,
     "end": 40
    },
    {
     "name": "reason",
     "value": "PASSWORD OK",
     "start": 41,
     "end": 52
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091500\\"/><data name=\\"u\
ser\\" value=\\"ALICE\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"LOGON\\"/><dat\
a name=\\"result\\" value=\\"GRANTED\\"/><data name=\\"reason\\" value=\\"PASSWORD OK\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921091500"
    },
    {
     "key": "value:user",
     "value": "ALICE"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "LOGON"
    },
    {
     "key": "value:result",
     "value": "GRANTED"
    },
    {
     "key": "value:reason",
     "value": "PASSWORD OK"
    },
    {
     "key": "table:authAction",
     "value": "Logon",
     "input": "LOGON",
     "row": "row:authAction:LOGON"
    },
    {
     "key": "table:granted",
     "value": "true",
     "input": "GRANTED",
     "row": "row:granted:GRANTED"
    },
    {
     "key": "time",
     "value": "20260921091500"
    }
   ],
   "kind": "session",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:15:00.000Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Mainframe</Name>\\n\
            <Environment>Production</Environment>\\n         </System>\\n         <Generator>Fixed width security log<\
/Generator>\\n         <Device>\\n            <HostName>TSO01</HostName>\\n         </Device>\\n         <User>\\n\
            <Id>ALICE</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n         <TypeId>LOGON_GR\
ANTED</TypeId>\\n         <Authenticate>\\n            <Action>Logon</Action>\\n            <User>\\n               <I\
d>ALICE</Id>\\n            </User>\\n            <Outcome>\\n               <Success>true</Success>\\n               <\
Description>PASSWORD OK</Description>\\n               <Reason>Other</Reason>\\n            </Outcome>\\n         </Au\
thenticate>\\n      </EventDetail>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:15:00.000Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Mainframe",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Production",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Fixed width security log",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/HostName",
     "value": "TSO01",
     "slot": "slot:*:EventSource/Device/HostName"
    },
    {
     "path": "EventSource/User/Id",
     "value": "ALICE",
     "slot": "slot:*:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "LOGON_GRANTED",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Authenticate/Action",
     "value": "Logon",
     "slot": "slot:*:EventDetail/Authenticate/Action"
    },
    {
     "path": "EventDetail/Authenticate/User/Id",
     "value": "ALICE",
     "slot": "slot:*:EventDetail/Authenticate/User/Id"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Success",
     "value": "true",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Success"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Description",
     "value": "PASSWORD OK",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Description"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Reason",
     "value": "Other",
     "slot": "slot:session:EventDetail/Authenticate/Outcome/Reason"
    }
   ],
   "explained": true,
   "changed": []
  },
  {
   "number": 2,
   "raw": "20260921091618 CAROL CICS1 LOGON DENIED BAD PASSWORD",
   "fields": [
    {
     "name": "time",
     "value": "20260921091618",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "CAROL",
     "start": 15,
     "end": 20
    },
    {
     "name": "terminal",
     "value": "CICS1",
     "start": 21,
     "end": 26
    },
    {
     "name": "action",
     "value": "LOGON",
     "start": 27,
     "end": 32
    },
    {
     "name": "result",
     "value": "DENIED",
     "start": 33,
     "end": 39
    },
    {
     "name": "reason",
     "value": "BAD PASSWORD",
     "start": 40,
     "end": 52
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091618\\"/><data name=\\"u\
ser\\" value=\\"CAROL\\"/><data name=\\"terminal\\" value=\\"CICS1\\"/><data name=\\"action\\" value=\\"LOGON\\"/><dat\
a name=\\"result\\" value=\\"DENIED\\"/><data name=\\"reason\\" value=\\"BAD PASSWORD\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921091618"
    },
    {
     "key": "value:user",
     "value": "CAROL"
    },
    {
     "key": "value:terminal",
     "value": "CICS1"
    },
    {
     "key": "value:action",
     "value": "LOGON"
    },
    {
     "key": "value:result",
     "value": "DENIED"
    },
    {
     "key": "value:reason",
     "value": "BAD PASSWORD"
    },
    {
     "key": "table:authAction",
     "value": "Logon",
     "input": "LOGON",
     "row": "row:authAction:LOGON"
    },
    {
     "key": "table:granted",
     "value": "false",
     "input": "DENIED",
     "row": "row:granted:DENIED"
    },
    {
     "key": "time",
     "value": "20260921091618"
    }
   ],
   "kind": "session",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:16:18.000Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Mainframe</Name>\\n\
            <Environment>Production</Environment>\\n         </System>\\n         <Generator>Fixed width security log<\
/Generator>\\n         <Device>\\n            <HostName>CICS1</HostName>\\n         </Device>\\n         <User>\\n\
            <Id>CAROL</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n         <TypeId>LOGON_DE\
NIED</TypeId>\\n         <Authenticate>\\n            <Action>Logon</Action>\\n            <User>\\n               <Id\
>CAROL</Id>\\n            </User>\\n            <Outcome>\\n               <Success>false</Success>\\n               <\
Description>BAD PASSWORD</Description>\\n               <Reason>Other</Reason>\\n            </Outcome>\\n         </A\
uthenticate>\\n      </EventDetail>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:16:18.000Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Mainframe",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Production",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Fixed width security log",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/HostName",
     "value": "CICS1",
     "slot": "slot:*:EventSource/Device/HostName"
    },
    {
     "path": "EventSource/User/Id",
     "value": "CAROL",
     "slot": "slot:*:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "LOGON_DENIED",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Authenticate/Action",
     "value": "Logon",
     "slot": "slot:*:EventDetail/Authenticate/Action"
    },
    {
     "path": "EventDetail/Authenticate/User/Id",
     "value": "CAROL",
     "slot": "slot:*:EventDetail/Authenticate/User/Id"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Success",
     "value": "false",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Success"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Description",
     "value": "BAD PASSWORD",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Description"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Reason",
     "value": "Other",
     "slot": "slot:session:EventDetail/Authenticate/Outcome/Reason"
    }
   ],
   "explained": true,
   "changed": []
  },
  {
   "number": 3,
   "raw": "20260921091744 ERIN TSO01 LOGOFF GRANTED NORMAL END",
   "fields": [
    {
     "name": "time",
     "value": "20260921091744",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "ERIN",
     "start": 15,
     "end": 19
    },
    {
     "name": "terminal",
     "value": "TSO01",
     "start": 20,
     "end": 25
    },
    {
     "name": "action",
     "value": "LOGOFF",
     "start": 26,
     "end": 32
    },
    {
     "name": "result",
     "value": "GRANTED",
     "start": 33,
     "end": 40
    },
    {
     "name": "reason",
     "value": "NORMAL END",
     "start": 41,
     "end": 51
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091744\\"/><data name=\\"u\
ser\\" value=\\"ERIN\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"LOGOFF\\"/><dat\
a name=\\"result\\" value=\\"GRANTED\\"/><data name=\\"reason\\" value=\\"NORMAL END\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921091744"
    },
    {
     "key": "value:user",
     "value": "ERIN"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "LOGOFF"
    },
    {
     "key": "value:result",
     "value": "GRANTED"
    },
    {
     "key": "value:reason",
     "value": "NORMAL END"
    },
    {
     "key": "table:authAction",
     "value": "Logoff",
     "input": "LOGOFF",
     "row": "row:authAction:LOGOFF"
    },
    {
     "key": "table:granted",
     "value": "true",
     "input": "GRANTED",
     "row": "row:granted:GRANTED"
    },
    {
     "key": "time",
     "value": "20260921091744"
    }
   ],
   "kind": "session",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:17:44.000Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Mainframe</Name>\\n\
            <Environment>Production</Environment>\\n         </System>\\n         <Generator>Fixed width security log<\
/Generator>\\n         <Device>\\n            <HostName>TSO01</HostName>\\n         </Device>\\n         <User>\\n\
            <Id>ERIN</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n         <TypeId>LOGOFF_GR\
ANTED</TypeId>\\n         <Authenticate>\\n            <Action>Logoff</Action>\\n            <User>\\n               <\
Id>ERIN</Id>\\n            </User>\\n            <Outcome>\\n               <Success>true</Success>\\n               <\
Description>NORMAL END</Description>\\n               <Reason>Other</Reason>\\n            </Outcome>\\n         </Aut\
henticate>\\n      </EventDetail>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:17:44.000Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Mainframe",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Production",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Fixed width security log",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/HostName",
     "value": "TSO01",
     "slot": "slot:*:EventSource/Device/HostName"
    },
    {
     "path": "EventSource/User/Id",
     "value": "ERIN",
     "slot": "slot:*:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "LOGOFF_GRANTED",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Authenticate/Action",
     "value": "Logoff",
     "slot": "slot:*:EventDetail/Authenticate/Action"
    },
    {
     "path": "EventDetail/Authenticate/User/Id",
     "value": "ERIN",
     "slot": "slot:*:EventDetail/Authenticate/User/Id"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Success",
     "value": "true",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Success"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Description",
     "value": "NORMAL END",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Description"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Reason",
     "value": "Other",
     "slot": "slot:session:EventDetail/Authenticate/Outcome/Reason"
    }
   ],
   "explained": true,
   "changed": []
  },
  {
   "number": 4,
   "raw": "20260921092000 HEIDI TSO01 LOGON MAYBE ?",
   "fields": [
    {
     "name": "time",
     "value": "20260921092000",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "HEIDI",
     "start": 15,
     "end": 20
    },
    {
     "name": "terminal",
     "value": "TSO01",
     "start": 21,
     "end": 26
    },
    {
     "name": "action",
     "value": "LOGON",
     "start": 27,
     "end": 32
    },
    {
     "name": "result",
     "value": "MAYBE",
     "start": 33,
     "end": 38
    },
    {
     "name": "reason",
     "value": "?",
     "start": 39,
     "end": 40
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921092000\\"/><data name=\\"u\
ser\\" value=\\"HEIDI\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"LOGON\\"/><dat\
a name=\\"result\\" value=\\"MAYBE\\"/><data name=\\"reason\\" value=\\"?\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921092000"
    },
    {
     "key": "value:user",
     "value": "HEIDI"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "LOGON"
    },
    {
     "key": "value:result",
     "value": "MAYBE"
    },
    {
     "key": "value:reason",
     "value": "?"
    },
    {
     "key": "table:authAction",
     "value": "Logon",
     "input": "LOGON",
     "row": "row:authAction:LOGON"
    },
    {
     "key": "table:granted",
     "input": "MAYBE"
    },
    {
     "key": "time",
     "value": "20260921092000"
    }
   ],
   "kind": "session",
   "outcome": "HELD",
   "reason": "table granted has no row for \\"MAYBE\\"",
   "output": "<Unexpected xmlns=\\"learningflow:skips\\" reason=\\"table granted has no row for &quot;MAYBE&quot;\\"/>\
",
   "leaves": [],
   "explained": true,
   "changed": []
  },
  {
   "number": 5,
   "raw": "20260921092100 SYSTEM TSO01 PING GRANTED -",
   "fields": [
    {
     "name": "time",
     "value": "20260921092100",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "SYSTEM",
     "start": 15,
     "end": 21
    },
    {
     "name": "terminal",
     "value": "TSO01",
     "start": 22,
     "end": 27
    },
    {
     "name": "action",
     "value": "PING",
     "start": 28,
     "end": 32
    },
    {
     "name": "result",
     "value": "GRANTED",
     "start": 33,
     "end": 40
    },
    {
     "name": "reason",
     "value": "-",
     "start": 41,
     "end": 42
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921092100\\"/><data name=\\"u\
ser\\" value=\\"SYSTEM\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"PING\\"/><dat\
a name=\\"result\\" value=\\"GRANTED\\"/><data name=\\"reason\\" value=\\"-\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921092100"
    },
    {
     "key": "value:user",
     "value": "SYSTEM"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "PING"
    },
    {
     "key": "value:result",
     "value": "GRANTED"
    },
    {
     "key": "value:reason",
     "value": "-"
    },
    {
     "key": "table:authAction",
     "input": "PING"
    },
    {
     "key": "table:granted",
     "value": "true",
     "input": "GRANTED",
     "row": "row:granted:GRANTED"
    },
    {
     "key": "time",
     "value": "20260921092100"
    }
   ],
   "kind": "heartbeat",
   "outcome": "SKIPPED",
   "reason": "kind heartbeat: Heartbeats are not events",
   "output": "<Skipped xmlns=\\"learningflow:skips\\" reason=\\"kind heartbeat: Heartbeats are not events\\"/>",
   "leaves": [],
   "explained": true,
   "changed": []
  },
  {
   "number": 1,
   "fields": [
    {
     "name": "time",
     "value": "20260921091500"
    },
    {
     "name": "user",
     "value": "ALICE"
    },
    {
     "name": "terminal",
     "value": "TSO01"
    },
    {
     "name": "action",
     "value": "UNSEEN_CODE"
    },
    {
     "name": "result",
     "value": "GRANTED"
    },
    {
     "name": "reason",
     "value": "PASSWORD OK"
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091500\\"/><data name=\\"u\
ser\\" value=\\"ALICE\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"UNSEEN_CODE\\"\
/><data name=\\"result\\" value=\\"GRANTED\\"/><data name=\\"reason\\" value=\\"PASSWORD OK\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921091500"
    },
    {
     "key": "value:user",
     "value": "ALICE"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "UNSEEN_CODE"
    },
    {
     "key": "value:result",
     "value": "GRANTED"
    },
    {
     "key": "value:reason",
     "value": "PASSWORD OK"
    },
    {
     "key": "table:authAction",
     "input": "UNSEEN_CODE"
    },
    {
     "key": "table:granted",
     "value": "true",
     "input": "GRANTED",
     "row": "row:granted:GRANTED"
    },
    {
     "key": "time",
     "value": "20260921091500"
    }
   ],
   "kind": "session",
   "outcome": "HELD",
   "reason": "table authAction has no row for \\"UNSEEN_CODE\\"",
   "output": "<Unexpected xmlns=\\"learningflow:skips\\" reason=\\"table authAction has no row for &quot;UNSEEN_CODE&q\
uot;\\"/>",
   "leaves": [],
   "explained": true,
   "suggestion": "authAction: not in the sample",
   "changed": [
    "action"
   ]
  },
  {
   "number": 1,
   "fields": [
    {
     "name": "time",
     "value": "20260921091500"
    },
    {
     "name": "user",
     "value": "ALICE"
    },
    {
     "name": "terminal",
     "value": "TSO01"
    },
    {
     "name": "action",
     "value": "LOGON"
    },
    {
     "name": "result",
     "value": "UNSEEN_CODE"
    },
    {
     "name": "reason",
     "value": "PASSWORD OK"
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091500\\"/><data name=\\"u\
ser\\" value=\\"ALICE\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"LOGON\\"/><dat\
a name=\\"result\\" value=\\"UNSEEN_CODE\\"/><data name=\\"reason\\" value=\\"PASSWORD OK\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921091500"
    },
    {
     "key": "value:user",
     "value": "ALICE"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "LOGON"
    },
    {
     "key": "value:result",
     "value": "UNSEEN_CODE"
    },
    {
     "key": "value:reason",
     "value": "PASSWORD OK"
    },
    {
     "key": "table:authAction",
     "value": "Logon",
     "input": "LOGON",
     "row": "row:authAction:LOGON"
    },
    {
     "key": "table:granted",
     "input": "UNSEEN_CODE"
    },
    {
     "key": "time",
     "value": "20260921091500"
    }
   ],
   "kind": "session",
   "outcome": "HELD",
   "reason": "table granted has no row for \\"UNSEEN_CODE\\"",
   "output": "<Unexpected xmlns=\\"learningflow:skips\\" reason=\\"table granted has no row for &quot;UNSEEN_CODE&quot\
;\\"/>",
   "leaves": [],
   "explained": true,
   "suggestion": "granted: not in the sample",
   "changed": [
    "result"
   ]
  }
 ],
 "total": 5,
 "uses": {
  "kind:session": 4,
  "row:authAction:LOGON": 3,
  "row:granted:GRANTED": 2,
  "row:granted:DENIED": 1,
  "row:authAction:LOGOFF": 1,
  "kind:heartbeat": 1
 }
}""";

    /// The Windows Security mapping, with three kinds, over the first three of its fifteen records: a logon, a
    /// process and a logoff; then the records it suggests, one with a logon type the table has no row for and one
    /// no kind matches.
    static final String WINDOWS = """
{
 "view": {
  "inputKind": "XML",
  "inputNamespace": "http://schemas.microsoft.com/win/2004/08/events/event",
  "record": "Event",
  "values": [
   {
    "name": "id",
    "expression": "string(System/EventID)"
   },
   {
    "name": "target",
    "expression": "EventData/Data[@Name='TargetUserName']"
   },
   {
    "name": "subject",
    "expression": "EventData/Data[@Name='SubjectUserName']"
   }
  ],
  "tables": [
   {
    "name": "logonType",
    "from": "EventData/Data[@Name='LogonType']",
    "match": "EQUALS",
    "rows": [
     {
      "code": "2",
      "meaning": "Interactive"
     },
     {
      "code": "3",
      "meaning": "Network"
     }
    ]
   }
  ],
  "time": {
   "from": "System/TimeCreated/@SystemTime"
  },
  "event": [
   {
    "path": "EventSource/System/Name",
    "expression": "'Windows Security'"
   },
   {
    "path": "EventSource/System/Environment",
    "expression": "'Test'"
   },
   {
    "path": "EventSource/Generator",
    "expression": "'Microsoft-Windows-Security-Auditing'"
   },
   {
    "path": "EventSource/Device/Name",
    "expression": "System/Computer"
   },
   {
    "path": "EventDetail/TypeId",
    "expression": "$id"
   }
  ],
  "kinds": [
   {
    "name": "logon",
    "when": "$id = '4624'",
    "event": [
     {
      "path": "EventSource/Client/IPAddress",
      "expression": "EventData/Data[@Name='IpAddress']"
     },
     {
      "path": "EventSource/Client/Port",
      "expression": "EventData/Data[@Name='IpPort']"
     },
     {
      "path": "EventSource/User/Id",
      "expression": "$target"
     },
     {
      "path": "EventDetail/Authenticate/Action",
      "expression": "'Logon'"
     },
     {
      "path": "EventDetail/Authenticate/LogonType",
      "expression": "$logonType"
     },
     {
      "path": "EventDetail/Authenticate/User/Id",
      "expression": "$target"
     },
     {
      "path": "EventDetail/Authenticate/Outcome/Success",
      "expression": "'true'"
     }
    ]
   },
   {
    "name": "logoff",
    "when": "$id = '4634'",
    "event": [
     {
      "path": "EventSource/User/Id",
      "expression": "$target"
     },
     {
      "path": "EventDetail/Authenticate/Action",
      "expression": "'Logoff'"
     },
     {
      "path": "EventDetail/Authenticate/User/Id",
      "expression": "$target"
     }
    ]
   },
   {
    "name": "process",
    "when": "$id = '4688'",
    "event": [
     {
      "path": "EventSource/User/Id",
      "expression": "$subject"
     },
     {
      "path": "EventDetail/Process/Action",
      "expression": "'Execute'"
     },
     {
      "path": "EventDetail/Process/Type",
      "expression": "'OS'"
     },
     {
      "path": "EventDetail/Process/Command",
      "expression": "EventData/Data[@Name='NewProcessName']"
     },
     {
      "path": "EventDetail/Process/Arguments",
      "expression": "EventData/Data[@Name='CommandLine']"
     },
     {
      "path": "EventDetail/Process/ProcessId",
      "expression": "EventData/Data[@Name='NewProcessId']"
     }
    ]
   }
  ],
  "json": "{\\n  \\"input\\": \\"xml http://schemas.microsoft.com/win/2004/08/events/event\\",\\n  \\"record\\": \\"Ev\
ent\\",\\n  \\"values\\": {\\n    \\"id\\": \\"string(System/EventID)\\",\\n    \\"target\\": \\"EventData/Data[@Name=\
'TargetUserName']\\",\\n    \\"subject\\": \\"EventData/Data[@Name='SubjectUserName']\\"\\n  },\\n  \\"tables\\": {\\n\
    \\"logonType\\": {\\n      \\"from\\": \\"EventData/Data[@Name='LogonType']\\",\\n      \\"rows\\": { \\"2\\": \\"\
Interactive\\", \\"3\\": \\"Network\\" }\\n    }\\n  },\\n  \\"time\\": { \\"from\\": \\"System/TimeCreated/@SystemTim\
e\\" },\\n  \\"event\\": {\\n    \\"EventSource/System/Name\\": \\"'Windows Security'\\",\\n    \\"EventSource/System/\
Environment\\": \\"'Test'\\",\\n    \\"EventSource/Generator\\": \\"'Microsoft-Windows-Security-Auditing'\\",\\n    \\\
"EventSource/Device/Name\\": \\"System/Computer\\",\\n    \\"EventDetail/TypeId\\": \\"$id\\"\\n  },\\n  \\"kinds\\":\
 [\\n    {\\n      \\"name\\": \\"logon\\",\\n      \\"when\\": \\"$id = '4624'\\",\\n      \\"event\\": {\\n\
        \\"EventSource/Client/IPAddress\\": \\"EventData/Data[@Name='IpAddress']\\",\\n        \\"EventSource/Client/P\
ort\\": \\"EventData/Data[@Name='IpPort']\\",\\n        \\"EventSource/User/Id\\": \\"$target\\",\\n        \\"EventDe\
tail/Authenticate/Action\\": \\"'Logon'\\",\\n        \\"EventDetail/Authenticate/LogonType\\": \\"$logonType\\",\\n\
        \\"EventDetail/Authenticate/User/Id\\": \\"$target\\",\\n        \\"EventDetail/Authenticate/Outcome/Success\\\
": \\"'true'\\"\\n      }\\n    },\\n    {\\n      \\"name\\": \\"logoff\\",\\n      \\"when\\": \\"$id = '4634'\\",\\\
n      \\"event\\": {\\n        \\"EventSource/User/Id\\": \\"$target\\",\\n        \\"EventDetail/Authenticate/Action\
\\": \\"'Logoff'\\",\\n        \\"EventDetail/Authenticate/User/Id\\": \\"$target\\"\\n      }\\n    },\\n    {\\n\
      \\"name\\": \\"process\\",\\n      \\"when\\": \\"$id = '4688'\\",\\n      \\"event\\": {\\n        \\"EventSour\
ce/User/Id\\": \\"$subject\\",\\n        \\"EventDetail/Process/Action\\": \\"'Execute'\\",\\n        \\"EventDetail/P\
rocess/Type\\": \\"'OS'\\",\\n        \\"EventDetail/Process/Command\\": \\"EventData/Data[@Name='NewProcessName']\\",\
\\n        \\"EventDetail/Process/Arguments\\": \\"EventData/Data[@Name='CommandLine']\\",\\n        \\"EventDetail/Pr\
ocess/ProcessId\\": \\"EventData/Data[@Name='NewProcessId']\\"\\n      }\\n    }\\n  ]\\n}\\n",
  "editedByHand": false,
  "jsonKeys": [
   "",
   "",
   "",
   "",
   "value:id",
   "value:target",
   "value:subject",
   "",
   "",
   "table:logonType",
   "table:logonType",
   "table:logonType",
   "table:logonType",
   "",
   "time",
   "",
   "slot:*:EventSource/System/Name",
   "slot:*:EventSource/System/Environment",
   "slot:*:EventSource/Generator",
   "slot:*:EventSource/Device/Name",
   "slot:*:EventDetail/TypeId",
   "",
   "",
   "kind:logon",
   "kind:logon",
   "kind:logon",
   "kind:logon",
   "slot:logon:EventSource/Client/IPAddress",
   "slot:logon:EventSource/Client/Port",
   "slot:logon:EventSource/User/Id",
   "slot:logon:EventDetail/Authenticate/Action",
   "slot:logon:EventDetail/Authenticate/LogonType",
   "slot:logon:EventDetail/Authenticate/User/Id",
   "slot:logon:EventDetail/Authenticate/Outcome/Success",
   "kind:logon",
   "kind:logon",
   "kind:logoff",
   "kind:logoff",
   "kind:logoff",
   "kind:logoff",
   "slot:logoff:EventSource/User/Id",
   "slot:logoff:EventDetail/Authenticate/Action",
   "slot:logoff:EventDetail/Authenticate/User/Id",
   "kind:logoff",
   "kind:logoff",
   "kind:process",
   "kind:process",
   "kind:process",
   "kind:process",
   "slot:process:EventSource/User/Id",
   "slot:process:EventDetail/Process/Action",
   "slot:process:EventDetail/Process/Type",
   "slot:process:EventDetail/Process/Command",
   "slot:process:EventDetail/Process/Arguments",
   "slot:process:EventDetail/Process/ProcessId",
   "kind:process",
   "kind:process",
   "",
   "",
   ""
  ]
 },
 "edges": [
  {
   "from": "value:id",
   "to": "kind:logon"
  },
  {
   "from": "value:id",
   "to": "kind:logoff"
  },
  {
   "from": "value:id",
   "to": "kind:process"
  },
  {
   "from": "value:id",
   "to": "slot:*:EventDetail/TypeId"
  },
  {
   "from": "value:target",
   "to": "slot:logon:EventSource/User/Id"
  },
  {
   "from": "table:logonType",
   "to": "row:logonType:2"
  },
  {
   "from": "row:logonType:2",
   "to": "slot:logon:EventDetail/Authenticate/LogonType"
  },
  {
   "from": "table:logonType",
   "to": "row:logonType:3"
  },
  {
   "from": "row:logonType:3",
   "to": "slot:logon:EventDetail/Authenticate/LogonType"
  },
  {
   "from": "value:target",
   "to": "slot:logon:EventDetail/Authenticate/User/Id"
  },
  {
   "from": "value:target",
   "to": "slot:logoff:EventSource/User/Id"
  },
  {
   "from": "value:target",
   "to": "slot:logoff:EventDetail/Authenticate/User/Id"
  },
  {
   "from": "value:subject",
   "to": "slot:process:EventSource/User/Id"
  },
  {
   "from": "kind:logon",
   "to": "slot:logon:EventSource/Client/IPAddress"
  },
  {
   "from": "kind:logon",
   "to": "slot:logon:EventSource/Client/Port"
  },
  {
   "from": "kind:logon",
   "to": "slot:logon:EventSource/User/Id"
  },
  {
   "from": "kind:logon",
   "to": "slot:logon:EventDetail/Authenticate/Action"
  },
  {
   "from": "kind:logon",
   "to": "slot:logon:EventDetail/Authenticate/LogonType"
  },
  {
   "from": "kind:logon",
   "to": "slot:logon:EventDetail/Authenticate/User/Id"
  },
  {
   "from": "kind:logon",
   "to": "slot:logon:EventDetail/Authenticate/Outcome/Success"
  },
  {
   "from": "kind:logoff",
   "to": "slot:logoff:EventSource/User/Id"
  },
  {
   "from": "kind:logoff",
   "to": "slot:logoff:EventDetail/Authenticate/Action"
  },
  {
   "from": "kind:logoff",
   "to": "slot:logoff:EventDetail/Authenticate/User/Id"
  },
  {
   "from": "kind:process",
   "to": "slot:process:EventSource/User/Id"
  },
  {
   "from": "kind:process",
   "to": "slot:process:EventDetail/Process/Action"
  },
  {
   "from": "kind:process",
   "to": "slot:process:EventDetail/Process/Type"
  },
  {
   "from": "kind:process",
   "to": "slot:process:EventDetail/Process/Command"
  },
  {
   "from": "kind:process",
   "to": "slot:process:EventDetail/Process/Arguments"
  },
  {
   "from": "kind:process",
   "to": "slot:process:EventDetail/Process/ProcessId"
  },
  {
   "from": "field:System/EventID",
   "to": "value:id"
  },
  {
   "from": "field:System/TimeCreated/@SystemTime",
   "to": "time"
  },
  {
   "from": "field:System/Computer",
   "to": "slot:*:EventSource/Device/Name"
  },
  {
   "from": "field:EventData/Data[@Name='SubjectUserName']",
   "to": "value:subject"
  },
  {
   "from": "field:EventData/Data[@Name='TargetUserName']",
   "to": "value:target"
  },
  {
   "from": "field:EventData/Data[@Name='LogonType']",
   "to": "table:logonType"
  },
  {
   "from": "field:EventData/Data[@Name='IpAddress']",
   "to": "slot:logon:EventSource/Client/IPAddress"
  },
  {
   "from": "field:EventData/Data[@Name='IpPort']",
   "to": "slot:logon:EventSource/Client/Port"
  },
  {
   "from": "field:EventData/Data[@Name='NewProcessId']",
   "to": "slot:process:EventDetail/Process/ProcessId"
  },
  {
   "from": "field:EventData/Data[@Name='NewProcessName']",
   "to": "slot:process:EventDetail/Process/Command"
  },
  {
   "from": "field:EventData/Data[@Name='CommandLine']",
   "to": "slot:process:EventDetail/Process/Arguments"
  }
 ],
 "records": [
  {
   "number": 1,
   "fields": [
    {
     "name": "System/Provider/@Guid",
     "value": "{54849625-5478-4994-a5ba-3e3b0328c30d}"
    },
    {
     "name": "System/Provider/@Name",
     "value": "Microsoft-Windows-Security-Auditing"
    },
    {
     "name": "System/EventID",
     "value": "4624"
    },
    {
     "name": "System/Version",
     "value": "2"
    },
    {
     "name": "System/Level",
     "value": "0"
    },
    {
     "name": "System/Task",
     "value": "12544"
    },
    {
     "name": "System/Opcode",
     "value": "0"
    },
    {
     "name": "System/Keywords",
     "value": "0x8020000000000000"
    },
    {
     "name": "System/TimeCreated/@SystemTime",
     "value": "2026-09-21T09:15:00.1234567Z"
    },
    {
     "name": "System/EventRecordID",
     "value": "1000"
    },
    {
     "name": "System/Channel",
     "value": "Security"
    },
    {
     "name": "System/Computer",
     "value": "WS01.corp.example.org"
    },
    {
     "name": "System/Security",
     "value": ""
    },
    {
     "name": "EventData/Data[@Name='SubjectUserName']",
     "value": "WS01$"
    },
    {
     "name": "EventData/Data[@Name='TargetUserName']",
     "value": "alice"
    },
    {
     "name": "EventData/Data[@Name='TargetDomainName']",
     "value": "CORP"
    },
    {
     "name": "EventData/Data[@Name='TargetLogonId']",
     "value": "0x3e7a0"
    },
    {
     "name": "EventData/Data[@Name='LogonType']",
     "value": "2"
    },
    {
     "name": "EventData/Data[@Name='WorkstationName']",
     "value": "WS01"
    },
    {
     "name": "EventData/Data[@Name='IpAddress']",
     "value": "10.0.1.20"
    },
    {
     "name": "EventData/Data[@Name='IpPort']",
     "value": "49152"
    },
    {
     "name": "EventData/Data[@Name='LogonProcessName']",
     "value": "User32"
    },
    {
     "name": "EventData/Data[@Name='AuthenticationPackageName']",
     "value": "Negotiate"
    }
   ],
   "parsed": "<Events><Event xmlns=\\"http://schemas.microsoft.com/win/2004/08/events/event\\">\\n    <System>\\n\
      <Provider Guid=\\"{54849625-5478-4994-a5ba-3e3b0328c30d}\\" Name=\\"Microsoft-Windows-Security-Auditing\\"/>\\n\
      <EventID>4624</EventID>\\n      <Version>2</Version>\\n      <Level>0</Level>\\n      <Task>12544</Task>\\n\
      <Opcode>0</Opcode>\\n      <Keywords>0x8020000000000000</Keywords>\\n      <TimeCreated SystemTime=\\"2026-09-21\
T09:15:00.1234567Z\\"/>\\n      <EventRecordID>1000</EventRecordID>\\n      <Channel>Security</Channel>\\n      <Compu\
ter>WS01.corp.example.org</Computer>\\n      <Security/>\\n    </System>\\n    <EventData>\\n      <Data Name=\\"Subje\
ctUserName\\">WS01$</Data>\\n      <Data Name=\\"TargetUserName\\">alice</Data>\\n      <Data Name=\\"TargetDomainName\
\\">CORP</Data>\\n      <Data Name=\\"TargetLogonId\\">0x3e7a0</Data>\\n      <Data Name=\\"LogonType\\">2</Data>\\n\
      <Data Name=\\"WorkstationName\\">WS01</Data>\\n      <Data Name=\\"IpAddress\\">10.0.1.20</Data>\\n      <Data N\
ame=\\"IpPort\\">49152</Data>\\n      <Data Name=\\"LogonProcessName\\">User32</Data>\\n      <Data Name=\\"Authentica\
tionPackageName\\">Negotiate</Data>\\n    </EventData>\\n  </Event></Events>",
   "readings": [
    {
     "key": "value:id",
     "value": "4624"
    },
    {
     "key": "value:target",
     "value": "alice"
    },
    {
     "key": "value:subject",
     "value": "WS01$"
    },
    {
     "key": "table:logonType",
     "value": "Interactive",
     "input": "2",
     "row": "row:logonType:2"
    },
    {
     "key": "time",
     "value": "2026-09-21T09:15:00.1234567Z"
    }
   ],
   "kind": "logon",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:15:00.123Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Windows Security</Na\
me>\\n            <Environment>Test</Environment>\\n         </System>\\n         <Generator>Microsoft-Windows-Securit\
y-Auditing</Generator>\\n         <Device>\\n            <Name>WS01.corp.example.org</Name>\\n         </Device>\\n\
         <Client>\\n            <IPAddress>10.0.1.20</IPAddress>\\n            <Port>49152</Port>\\n         </Client>\
\\n         <User>\\n            <Id>alice</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n\
         <TypeId>4624</TypeId>\\n         <Authenticate>\\n            <Action>Logon</Action>\\n            <LogonType\
>Interactive</LogonType>\\n            <User>\\n               <Id>alice</Id>\\n            </User>\\n            <Out\
come>\\n               <Success>true</Success>\\n            </Outcome>\\n         </Authenticate>\\n      </EventDeta\
il>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:15:00.123Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Windows Security",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Test",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Microsoft-Windows-Security-Auditing",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/Name",
     "value": "WS01.corp.example.org",
     "slot": "slot:*:EventSource/Device/Name"
    },
    {
     "path": "EventSource/Client/IPAddress",
     "value": "10.0.1.20",
     "slot": "slot:logon:EventSource/Client/IPAddress"
    },
    {
     "path": "EventSource/Client/Port",
     "value": "49152",
     "slot": "slot:logon:EventSource/Client/Port"
    },
    {
     "path": "EventSource/User/Id",
     "value": "alice",
     "slot": "slot:logon:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "4624",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Authenticate/Action",
     "value": "Logon",
     "slot": "slot:logon:EventDetail/Authenticate/Action"
    },
    {
     "path": "EventDetail/Authenticate/LogonType",
     "value": "Interactive",
     "slot": "slot:logon:EventDetail/Authenticate/LogonType"
    },
    {
     "path": "EventDetail/Authenticate/User/Id",
     "value": "alice",
     "slot": "slot:logon:EventDetail/Authenticate/User/Id"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Success",
     "value": "true",
     "slot": "slot:logon:EventDetail/Authenticate/Outcome/Success"
    }
   ],
   "explained": true,
   "changed": []
  },
  {
   "number": 2,
   "fields": [
    {
     "name": "System/Provider/@Guid",
     "value": "{54849625-5478-4994-a5ba-3e3b0328c30d}"
    },
    {
     "name": "System/Provider/@Name",
     "value": "Microsoft-Windows-Security-Auditing"
    },
    {
     "name": "System/EventID",
     "value": "4688"
    },
    {
     "name": "System/Version",
     "value": "2"
    },
    {
     "name": "System/Level",
     "value": "0"
    },
    {
     "name": "System/Task",
     "value": "13312"
    },
    {
     "name": "System/Opcode",
     "value": "0"
    },
    {
     "name": "System/Keywords",
     "value": "0x8020000000000000"
    },
    {
     "name": "System/TimeCreated/@SystemTime",
     "value": "2026-09-21T09:15:13.1234567Z"
    },
    {
     "name": "System/EventRecordID",
     "value": "1001"
    },
    {
     "name": "System/Channel",
     "value": "Security"
    },
    {
     "name": "System/Computer",
     "value": "WS02.corp.example.org"
    },
    {
     "name": "System/Security",
     "value": ""
    },
    {
     "name": "EventData/Data[@Name='SubjectUserName']",
     "value": "bob"
    },
    {
     "name": "EventData/Data[@Name='SubjectDomainName']",
     "value": "CORP"
    },
    {
     "name": "EventData/Data[@Name='SubjectLogonId']",
     "value": "0x3e7a1"
    },
    {
     "name": "EventData/Data[@Name='NewProcessId']",
     "value": "0x1a01"
    },
    {
     "name": "EventData/Data[@Name='NewProcessName']",
     "value": "C:\\\\Windows\\\\System32\\\\notepad.exe"
    },
    {
     "name": "EventData/Data[@Name='TokenElevationType']",
     "value": "%%1938"
    },
    {
     "name": "EventData/Data[@Name='ProcessId']",
     "value": "0x801"
    },
    {
     "name": "EventData/Data[@Name='CommandLine']",
     "value": "notepad.exe C:\\\\Users\\\\Public\\\\notes.txt"
    },
    {
     "name": "EventData/Data[@Name='ParentProcessName']",
     "value": "C:\\\\Windows\\\\explorer.exe"
    }
   ],
   "parsed": "<Events><Event xmlns=\\"http://schemas.microsoft.com/win/2004/08/events/event\\">\\n    <System>\\n\
      <Provider Guid=\\"{54849625-5478-4994-a5ba-3e3b0328c30d}\\" Name=\\"Microsoft-Windows-Security-Auditing\\"/>\\n\
      <EventID>4688</EventID>\\n      <Version>2</Version>\\n      <Level>0</Level>\\n      <Task>13312</Task>\\n\
      <Opcode>0</Opcode>\\n      <Keywords>0x8020000000000000</Keywords>\\n      <TimeCreated SystemTime=\\"2026-09-21\
T09:15:13.1234567Z\\"/>\\n      <EventRecordID>1001</EventRecordID>\\n      <Channel>Security</Channel>\\n      <Compu\
ter>WS02.corp.example.org</Computer>\\n      <Security/>\\n    </System>\\n    <EventData>\\n      <Data Name=\\"Subje\
ctUserName\\">bob</Data>\\n      <Data Name=\\"SubjectDomainName\\">CORP</Data>\\n      <Data Name=\\"SubjectLogonId\\\
">0x3e7a1</Data>\\n      <Data Name=\\"NewProcessId\\">0x1a01</Data>\\n      <Data Name=\\"NewProcessName\\">C:\\\\Win\
dows\\\\System32\\\\notepad.exe</Data>\\n      <Data Name=\\"TokenElevationType\\">%%1938</Data>\\n      <Data Name=\\\
"ProcessId\\">0x801</Data>\\n      <Data Name=\\"CommandLine\\">notepad.exe C:\\\\Users\\\\Public\\\\notes.txt</Data>\
\\n      <Data Name=\\"ParentProcessName\\">C:\\\\Windows\\\\explorer.exe</Data>\\n    </EventData>\\n  </Event></Even\
ts>",
   "readings": [
    {
     "key": "value:id",
     "value": "4688"
    },
    {
     "key": "value:target",
     "value": ""
    },
    {
     "key": "value:subject",
     "value": "bob"
    },
    {
     "key": "table:logonType",
     "input": ""
    },
    {
     "key": "time",
     "value": "2026-09-21T09:15:13.1234567Z"
    }
   ],
   "kind": "process",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:15:13.123Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Windows Security</Na\
me>\\n            <Environment>Test</Environment>\\n         </System>\\n         <Generator>Microsoft-Windows-Securit\
y-Auditing</Generator>\\n         <Device>\\n            <Name>WS02.corp.example.org</Name>\\n         </Device>\\n\
         <User>\\n            <Id>bob</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n\
         <TypeId>4688</TypeId>\\n         <Process>\\n            <Action>Execute</Action>\\n            <Type>OS</Typ\
e>\\n            <Command>C:\\\\Windows\\\\System32\\\\notepad.exe</Command>\\n            <Arguments>notepad.exe C:\\\
\\Users\\\\Public\\\\notes.txt</Arguments>\\n            <ProcessId>0x1a01</ProcessId>\\n         </Process>\\n      <\
/EventDetail>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:15:13.123Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Windows Security",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Test",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Microsoft-Windows-Security-Auditing",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/Name",
     "value": "WS02.corp.example.org",
     "slot": "slot:*:EventSource/Device/Name"
    },
    {
     "path": "EventSource/User/Id",
     "value": "bob",
     "slot": "slot:process:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "4688",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Process/Action",
     "value": "Execute",
     "slot": "slot:process:EventDetail/Process/Action"
    },
    {
     "path": "EventDetail/Process/Type",
     "value": "OS",
     "slot": "slot:process:EventDetail/Process/Type"
    },
    {
     "path": "EventDetail/Process/Command",
     "value": "C:\\\\Windows\\\\System32\\\\notepad.exe",
     "slot": "slot:process:EventDetail/Process/Command"
    },
    {
     "path": "EventDetail/Process/Arguments",
     "value": "notepad.exe C:\\\\Users\\\\Public\\\\notes.txt",
     "slot": "slot:process:EventDetail/Process/Arguments"
    },
    {
     "path": "EventDetail/Process/ProcessId",
     "value": "0x1a01",
     "slot": "slot:process:EventDetail/Process/ProcessId"
    }
   ],
   "explained": true,
   "changed": []
  },
  {
   "number": 3,
   "fields": [
    {
     "name": "System/Provider/@Guid",
     "value": "{54849625-5478-4994-a5ba-3e3b0328c30d}"
    },
    {
     "name": "System/Provider/@Name",
     "value": "Microsoft-Windows-Security-Auditing"
    },
    {
     "name": "System/EventID",
     "value": "4634"
    },
    {
     "name": "System/Version",
     "value": "2"
    },
    {
     "name": "System/Level",
     "value": "0"
    },
    {
     "name": "System/Task",
     "value": "12545"
    },
    {
     "name": "System/Opcode",
     "value": "0"
    },
    {
     "name": "System/Keywords",
     "value": "0x8020000000000000"
    },
    {
     "name": "System/TimeCreated/@SystemTime",
     "value": "2026-09-21T09:15:26.1234567Z"
    },
    {
     "name": "System/EventRecordID",
     "value": "1002"
    },
    {
     "name": "System/Channel",
     "value": "Security"
    },
    {
     "name": "System/Computer",
     "value": "WS03.corp.example.org"
    },
    {
     "name": "System/Security",
     "value": ""
    },
    {
     "name": "EventData/Data[@Name='TargetUserName']",
     "value": "carol"
    },
    {
     "name": "EventData/Data[@Name='TargetDomainName']",
     "value": "CORP"
    },
    {
     "name": "EventData/Data[@Name='TargetLogonId']",
     "value": "0x3e7a2"
    },
    {
     "name": "EventData/Data[@Name='LogonType']",
     "value": "3"
    }
   ],
   "parsed": "<Events><Event xmlns=\\"http://schemas.microsoft.com/win/2004/08/events/event\\">\\n    <System>\\n\
      <Provider Guid=\\"{54849625-5478-4994-a5ba-3e3b0328c30d}\\" Name=\\"Microsoft-Windows-Security-Auditing\\"/>\\n\
      <EventID>4634</EventID>\\n      <Version>2</Version>\\n      <Level>0</Level>\\n      <Task>12545</Task>\\n\
      <Opcode>0</Opcode>\\n      <Keywords>0x8020000000000000</Keywords>\\n      <TimeCreated SystemTime=\\"2026-09-21\
T09:15:26.1234567Z\\"/>\\n      <EventRecordID>1002</EventRecordID>\\n      <Channel>Security</Channel>\\n      <Compu\
ter>WS03.corp.example.org</Computer>\\n      <Security/>\\n    </System>\\n    <EventData>\\n      <Data Name=\\"Targe\
tUserName\\">carol</Data>\\n      <Data Name=\\"TargetDomainName\\">CORP</Data>\\n      <Data Name=\\"TargetLogonId\\"\
>0x3e7a2</Data>\\n      <Data Name=\\"LogonType\\">3</Data>\\n    </EventData>\\n  </Event></Events>",
   "readings": [
    {
     "key": "value:id",
     "value": "4634"
    },
    {
     "key": "value:target",
     "value": "carol"
    },
    {
     "key": "value:subject",
     "value": ""
    },
    {
     "key": "table:logonType",
     "value": "Network",
     "input": "3",
     "row": "row:logonType:3"
    },
    {
     "key": "time",
     "value": "2026-09-21T09:15:26.1234567Z"
    }
   ],
   "kind": "logoff",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:15:26.123Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Windows Security</Na\
me>\\n            <Environment>Test</Environment>\\n         </System>\\n         <Generator>Microsoft-Windows-Securit\
y-Auditing</Generator>\\n         <Device>\\n            <Name>WS03.corp.example.org</Name>\\n         </Device>\\n\
         <User>\\n            <Id>carol</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n\
         <TypeId>4634</TypeId>\\n         <Authenticate>\\n            <Action>Logoff</Action>\\n            <User>\\n\
               <Id>carol</Id>\\n            </User>\\n         </Authenticate>\\n      </EventDetail>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:15:26.123Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Windows Security",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Test",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Microsoft-Windows-Security-Auditing",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/Name",
     "value": "WS03.corp.example.org",
     "slot": "slot:*:EventSource/Device/Name"
    },
    {
     "path": "EventSource/User/Id",
     "value": "carol",
     "slot": "slot:logoff:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "4634",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Authenticate/Action",
     "value": "Logoff",
     "slot": "slot:logoff:EventDetail/Authenticate/Action"
    },
    {
     "path": "EventDetail/Authenticate/User/Id",
     "value": "carol",
     "slot": "slot:logoff:EventDetail/Authenticate/User/Id"
    }
   ],
   "explained": true,
   "changed": []
  },
  {
   "number": 1,
   "fields": [
    {
     "name": "System/Provider/@Guid",
     "value": "{54849625-5478-4994-a5ba-3e3b0328c30d}"
    },
    {
     "name": "System/Provider/@Name",
     "value": "Microsoft-Windows-Security-Auditing"
    },
    {
     "name": "System/EventID",
     "value": "4624"
    },
    {
     "name": "System/Version",
     "value": "2"
    },
    {
     "name": "System/Level",
     "value": "0"
    },
    {
     "name": "System/Task",
     "value": "12544"
    },
    {
     "name": "System/Opcode",
     "value": "0"
    },
    {
     "name": "System/Keywords",
     "value": "0x8020000000000000"
    },
    {
     "name": "System/TimeCreated/@SystemTime",
     "value": "2026-09-21T09:15:00.1234567Z"
    },
    {
     "name": "System/EventRecordID",
     "value": "1000"
    },
    {
     "name": "System/Channel",
     "value": "Security"
    },
    {
     "name": "System/Computer",
     "value": "WS01.corp.example.org"
    },
    {
     "name": "System/Security",
     "value": ""
    },
    {
     "name": "EventData/Data[@Name='SubjectUserName']",
     "value": "WS01$"
    },
    {
     "name": "EventData/Data[@Name='TargetUserName']",
     "value": "alice"
    },
    {
     "name": "EventData/Data[@Name='TargetDomainName']",
     "value": "CORP"
    },
    {
     "name": "EventData/Data[@Name='TargetLogonId']",
     "value": "0x3e7a0"
    },
    {
     "name": "EventData/Data[@Name='LogonType']",
     "value": "UNSEEN_CODE"
    },
    {
     "name": "EventData/Data[@Name='WorkstationName']",
     "value": "WS01"
    },
    {
     "name": "EventData/Data[@Name='IpAddress']",
     "value": "10.0.1.20"
    },
    {
     "name": "EventData/Data[@Name='IpPort']",
     "value": "49152"
    },
    {
     "name": "EventData/Data[@Name='LogonProcessName']",
     "value": "User32"
    },
    {
     "name": "EventData/Data[@Name='AuthenticationPackageName']",
     "value": "Negotiate"
    }
   ],
   "parsed": "<Events><Event xmlns=\\"http://schemas.microsoft.com/win/2004/08/events/event\\">\\n    <System>\\n\
      <Provider Guid=\\"{54849625-5478-4994-a5ba-3e3b0328c30d}\\" Name=\\"Microsoft-Windows-Security-Auditing\\"/>\\n\
      <EventID>4624</EventID>\\n      <Version>2</Version>\\n      <Level>0</Level>\\n      <Task>12544</Task>\\n\
      <Opcode>0</Opcode>\\n      <Keywords>0x8020000000000000</Keywords>\\n      <TimeCreated SystemTime=\\"2026-09-21\
T09:15:00.1234567Z\\"/>\\n      <EventRecordID>1000</EventRecordID>\\n      <Channel>Security</Channel>\\n      <Compu\
ter>WS01.corp.example.org</Computer>\\n      <Security/>\\n    </System>\\n    <EventData>\\n      <Data Name=\\"Subje\
ctUserName\\">WS01$</Data>\\n      <Data Name=\\"TargetUserName\\">alice</Data>\\n      <Data Name=\\"TargetDomainName\
\\">CORP</Data>\\n      <Data Name=\\"TargetLogonId\\">0x3e7a0</Data>\\n      <Data Name=\\"LogonType\\">UNSEEN_CODE</\
Data>\\n      <Data Name=\\"WorkstationName\\">WS01</Data>\\n      <Data Name=\\"IpAddress\\">10.0.1.20</Data>\\n\
      <Data Name=\\"IpPort\\">49152</Data>\\n      <Data Name=\\"LogonProcessName\\">User32</Data>\\n      <Data Name=\
\\"AuthenticationPackageName\\">Negotiate</Data>\\n    </EventData>\\n  </Event></Events>",
   "readings": [
    {
     "key": "value:id",
     "value": "4624"
    },
    {
     "key": "value:target",
     "value": "alice"
    },
    {
     "key": "value:subject",
     "value": "WS01$"
    },
    {
     "key": "table:logonType",
     "input": "UNSEEN_CODE"
    },
    {
     "key": "time",
     "value": "2026-09-21T09:15:00.1234567Z"
    }
   ],
   "kind": "logon",
   "outcome": "HELD",
   "reason": "table logonType has no row for \\"UNSEEN_CODE\\"",
   "output": "<Unexpected xmlns=\\"learningflow:skips\\" reason=\\"table logonType has no row for &quot;UNSEEN_CODE&qu\
ot;\\"/>",
   "leaves": [],
   "explained": true,
   "suggestion": "logonType: not in the sample",
   "changed": [
    "EventData/Data[@Name='LogonType']"
   ]
  },
  {
   "number": 1,
   "fields": [
    {
     "name": "System/Provider/@Guid",
     "value": "{54849625-5478-4994-a5ba-3e3b0328c30d}"
    },
    {
     "name": "System/Provider/@Name",
     "value": "Microsoft-Windows-Security-Auditing"
    },
    {
     "name": "System/EventID",
     "value": "UNSEEN_CODE"
    },
    {
     "name": "System/Version",
     "value": "2"
    },
    {
     "name": "System/Level",
     "value": "0"
    },
    {
     "name": "System/Task",
     "value": "12544"
    },
    {
     "name": "System/Opcode",
     "value": "0"
    },
    {
     "name": "System/Keywords",
     "value": "0x8020000000000000"
    },
    {
     "name": "System/TimeCreated/@SystemTime",
     "value": "2026-09-21T09:15:00.1234567Z"
    },
    {
     "name": "System/EventRecordID",
     "value": "1000"
    },
    {
     "name": "System/Channel",
     "value": "Security"
    },
    {
     "name": "System/Computer",
     "value": "WS01.corp.example.org"
    },
    {
     "name": "System/Security",
     "value": ""
    },
    {
     "name": "EventData/Data[@Name='SubjectUserName']",
     "value": "WS01$"
    },
    {
     "name": "EventData/Data[@Name='TargetUserName']",
     "value": "alice"
    },
    {
     "name": "EventData/Data[@Name='TargetDomainName']",
     "value": "CORP"
    },
    {
     "name": "EventData/Data[@Name='TargetLogonId']",
     "value": "0x3e7a0"
    },
    {
     "name": "EventData/Data[@Name='LogonType']",
     "value": "2"
    },
    {
     "name": "EventData/Data[@Name='WorkstationName']",
     "value": "WS01"
    },
    {
     "name": "EventData/Data[@Name='IpAddress']",
     "value": "10.0.1.20"
    },
    {
     "name": "EventData/Data[@Name='IpPort']",
     "value": "49152"
    },
    {
     "name": "EventData/Data[@Name='LogonProcessName']",
     "value": "User32"
    },
    {
     "name": "EventData/Data[@Name='AuthenticationPackageName']",
     "value": "Negotiate"
    }
   ],
   "parsed": "<Events><Event xmlns=\\"http://schemas.microsoft.com/win/2004/08/events/event\\">\\n    <System>\\n\
      <Provider Guid=\\"{54849625-5478-4994-a5ba-3e3b0328c30d}\\" Name=\\"Microsoft-Windows-Security-Auditing\\"/>\\n\
      <EventID>UNSEEN_CODE</EventID>\\n      <Version>2</Version>\\n      <Level>0</Level>\\n      <Task>12544</Task>\
\\n      <Opcode>0</Opcode>\\n      <Keywords>0x8020000000000000</Keywords>\\n      <TimeCreated SystemTime=\\"2026-09\
-21T09:15:00.1234567Z\\"/>\\n      <EventRecordID>1000</EventRecordID>\\n      <Channel>Security</Channel>\\n      <Co\
mputer>WS01.corp.example.org</Computer>\\n      <Security/>\\n    </System>\\n    <EventData>\\n      <Data Name=\\"Su\
bjectUserName\\">WS01$</Data>\\n      <Data Name=\\"TargetUserName\\">alice</Data>\\n      <Data Name=\\"TargetDomainN\
ame\\">CORP</Data>\\n      <Data Name=\\"TargetLogonId\\">0x3e7a0</Data>\\n      <Data Name=\\"LogonType\\">2</Data>\\\
n      <Data Name=\\"WorkstationName\\">WS01</Data>\\n      <Data Name=\\"IpAddress\\">10.0.1.20</Data>\\n      <Data\
 Name=\\"IpPort\\">49152</Data>\\n      <Data Name=\\"LogonProcessName\\">User32</Data>\\n      <Data Name=\\"Authenti\
cationPackageName\\">Negotiate</Data>\\n    </EventData>\\n  </Event></Events>",
   "readings": [
    {
     "key": "value:id",
     "value": "UNSEEN_CODE"
    },
    {
     "key": "value:target",
     "value": "alice"
    },
    {
     "key": "value:subject",
     "value": "WS01$"
    },
    {
     "key": "table:logonType",
     "value": "Interactive",
     "input": "2",
     "row": "row:logonType:2"
    },
    {
     "key": "time",
     "value": "2026-09-21T09:15:00.1234567Z"
    }
   ],
   "outcome": "HELD",
   "reason": "no kind matches the record",
   "output": "<Unexpected xmlns=\\"learningflow:skips\\" reason=\\"no kind matches the record\\"/>",
   "leaves": [],
   "explained": true,
   "suggestion": "kind: none matches",
   "changed": [
    "System/EventID"
   ]
  }
 ],
 "total": 15,
 "uses": {
  "kind:logon": 5,
  "row:logonType:2": 5,
  "kind:process": 5,
  "kind:logoff": 5
 }
}""";

    /// The reply to `POST /learningFlowSupervisor/v1/attempts/7/mapping/try` for the fixed-width log's first record
    /// with its result changed to `MAYBE`, a code the granted table has no row for: held for relearning.
    static final String TRIED_MAYBE = """
{
 "record": {
  "number": 1,
  "fields": [
   {
    "name": "time",
    "value": "20260921091500"
   },
   {
    "name": "user",
    "value": "ALICE"
   },
   {
    "name": "terminal",
    "value": "TSO01"
   },
   {
    "name": "action",
    "value": "LOGON"
   },
   {
    "name": "result",
    "value": "MAYBE"
   },
   {
    "name": "reason",
    "value": "PASSWORD OK"
   }
  ],
  "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091500\\"/><data name=\\"us\
er\\" value=\\"ALICE\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"LOGON\\"/><data\
 name=\\"result\\" value=\\"MAYBE\\"/><data name=\\"reason\\" value=\\"PASSWORD OK\\"/></record></records>",
  "readings": [
   {
    "key": "value:time",
    "value": "20260921091500"
   },
   {
    "key": "value:user",
    "value": "ALICE"
   },
   {
    "key": "value:terminal",
    "value": "TSO01"
   },
   {
    "key": "value:action",
    "value": "LOGON"
   },
   {
    "key": "value:result",
    "value": "MAYBE"
   },
   {
    "key": "value:reason",
    "value": "PASSWORD OK"
   },
   {
    "key": "table:authAction",
    "value": "Logon",
    "input": "LOGON",
    "row": "row:authAction:LOGON"
   },
   {
    "key": "table:granted",
    "input": "MAYBE"
   },
   {
    "key": "time",
    "value": "20260921091500"
   }
  ],
  "kind": "session",
  "outcome": "HELD",
  "reason": "table granted has no row for \\"MAYBE\\"",
  "output": "<Unexpected xmlns=\\"learningflow:skips\\" reason=\\"table granted has no row for &quot;MAYBE&quot;\\"/>",
  "leaves": [],
  "explained": true,
  "changed": [
   "result"
  ]
 }
}""";

    /// The fixed-width log's mapping, run by a stylesheet changed by hand since it was compiled: its environment is
    /// "Staging" where the mapping says "Production", so the events aren't explained by the mapping.
    static final String EDITED_BY_HAND = """
{
 "view": {
  "inputKind": "RECORDS",
  "inputNamespace": "records:2",
  "record": "record",
  "values": [
   {
    "name": "time",
    "expression": "data[@name='time']/@value"
   },
   {
    "name": "user",
    "expression": "normalize-space(data[@name='user']/@value)"
   },
   {
    "name": "terminal",
    "expression": "normalize-space(data[@name='terminal']/@value)"
   },
   {
    "name": "action",
    "expression": "upper-case(normalize-space(data[@name='action']/@value))"
   },
   {
    "name": "result",
    "expression": "upper-case(normalize-space(data[@name='result']/@value))"
   },
   {
    "name": "reason",
    "expression": "normalize-space(data[@name='reason']/@value)"
   }
  ],
  "tables": [
   {
    "name": "authAction",
    "from": "$action",
    "match": "EQUALS",
    "rows": [
     {
      "code": "LOGON",
      "meaning": "Logon"
     },
     {
      "code": "LOGOFF",
      "meaning": "Logoff"
     }
    ]
   },
   {
    "name": "granted",
    "from": "$result",
    "match": "EQUALS",
    "rows": [
     {
      "code": "GRANTED",
      "meaning": "true"
     },
     {
      "code": "DENIED",
      "meaning": "false"
     }
    ]
   }
  ],
  "time": {
   "from": "$time"
  },
  "event": [
   {
    "path": "EventDetail/Authenticate/Outcome/Description",
    "expression": "$reason"
   },
   {
    "path": "EventSource/System/Name",
    "expression": "stroom:meta('System')"
   },
   {
    "path": "EventSource/System/Environment",
    "expression": "'Production'"
   },
   {
    "path": "EventSource/Generator",
    "expression": "'Fixed width security log'"
   },
   {
    "path": "EventSource/Device/HostName",
    "expression": "$terminal"
   },
   {
    "path": "EventSource/User/Id",
    "expression": "$user"
   },
   {
    "path": "EventDetail/TypeId",
    "expression": "concat($action, '_', $result)"
   },
   {
    "path": "EventDetail/Authenticate/Action",
    "expression": "$authAction"
   },
   {
    "path": "EventDetail/Authenticate/User/Id",
    "expression": "$user"
   },
   {
    "path": "EventDetail/Authenticate/Outcome/Success",
    "expression": "$granted"
   }
  ],
  "kinds": [
   {
    "name": "heartbeat",
    "when": "$action = 'PING'",
    "skip": "Heartbeats are not events",
    "event": []
   },
   {
    "name": "session",
    "when": "true()",
    "event": [
     {
      "path": "EventDetail/Authenticate/Outcome/Reason",
      "expression": "'Other'"
     }
    ]
   }
  ],
  "json": "{\\n  \\"input\\": \\"records:2\\",\\n  \\"record\\": \\"record\\",\\n  \\"values\\": {\\n    \\"time\\":\
 \\"data[@name='time']/@value\\",\\n    \\"user\\": \\"normalize-space(data[@name='user']/@value)\\",\\n    \\"termina\
l\\": \\"normalize-space(data[@name='terminal']/@value)\\",\\n    \\"action\\": \\"upper-case(normalize-space(data[@na\
me='action']/@value))\\",\\n    \\"result\\": \\"upper-case(normalize-space(data[@name='result']/@value))\\",\\n    \\\
"reason\\": \\"normalize-space(data[@name='reason']/@value)\\"\\n  },\\n  \\"tables\\": {\\n    \\"authAction\\": {\\n\
      \\"from\\": \\"$action\\",\\n      \\"rows\\": { \\"LOGON\\": \\"Logon\\", \\"LOGOFF\\": \\"Logoff\\" }\\n    },\
\\n    \\"granted\\": {\\n      \\"from\\": \\"$result\\",\\n      \\"rows\\": { \\"GRANTED\\": \\"true\\", \\"DENIED\
\\": \\"false\\" }\\n    }\\n  },\\n  \\"time\\": { \\"from\\": \\"$time\\" },\\n  \\"event\\": {\\n    \\"EventDetail\
/Authenticate/Outcome/Description\\": \\"$reason\\",\\n    \\"EventSource/System/Name\\": \\"stroom:meta('System')\\",\
\\n    \\"EventSource/System/Environment\\": \\"'Production'\\",\\n    \\"EventSource/Generator\\": \\"'Fixed width se\
curity log'\\",\\n    \\"EventSource/Device/HostName\\": \\"$terminal\\",\\n    \\"EventSource/User/Id\\": \\"$user\\"\
,\\n    \\"EventDetail/TypeId\\": \\"concat($action, '_', $result)\\",\\n    \\"EventDetail/Authenticate/Action\\": \\\
"$authAction\\",\\n    \\"EventDetail/Authenticate/User/Id\\": \\"$user\\",\\n    \\"EventDetail/Authenticate/Outcome/\
Success\\": \\"$granted\\"\\n  }\\n,\\n  \\"kinds\\": [\\n    { \\"name\\": \\"heartbeat\\", \\"when\\": \\"$action =\
 'PING'\\", \\"skip\\": \\"Heartbeats are not events\\" },\\n    { \\"name\\": \\"session\\", \\"when\\": \\"true()\\"\
, \\"event\\": { \\"EventDetail/Authenticate/Outcome/Reason\\": \\"'Other'\\" } }\\n  ]\\n}\\n",
  "editedByHand": true,
  "jsonKeys": [
   "",
   "",
   "",
   "",
   "value:time",
   "value:user",
   "value:terminal",
   "value:action",
   "value:result",
   "value:reason",
   "",
   "",
   "table:authAction",
   "table:authAction",
   "table:authAction",
   "table:authAction",
   "table:granted",
   "table:granted",
   "table:granted",
   "table:granted",
   "",
   "time",
   "",
   "slot:*:EventDetail/Authenticate/Outcome/Description",
   "slot:*:EventSource/System/Name",
   "slot:*:EventSource/System/Environment",
   "slot:*:EventSource/Generator",
   "slot:*:EventSource/Device/HostName",
   "slot:*:EventSource/User/Id",
   "slot:*:EventDetail/TypeId",
   "slot:*:EventDetail/Authenticate/Action",
   "slot:*:EventDetail/Authenticate/User/Id",
   "slot:*:EventDetail/Authenticate/Outcome/Success",
   "",
   "",
   "",
   "kind:heartbeat",
   "kind:session",
   "",
   "",
   ""
  ]
 },
 "edges": [
  {
   "from": "value:action",
   "to": "table:authAction"
  },
  {
   "from": "value:result",
   "to": "table:granted"
  },
  {
   "from": "value:time",
   "to": "time"
  },
  {
   "from": "value:action",
   "to": "kind:heartbeat"
  },
  {
   "from": "value:reason",
   "to": "slot:*:EventDetail/Authenticate/Outcome/Description"
  },
  {
   "from": "value:terminal",
   "to": "slot:*:EventSource/Device/HostName"
  },
  {
   "from": "value:user",
   "to": "slot:*:EventSource/User/Id"
  },
  {
   "from": "value:action",
   "to": "slot:*:EventDetail/TypeId"
  },
  {
   "from": "value:result",
   "to": "slot:*:EventDetail/TypeId"
  },
  {
   "from": "table:authAction",
   "to": "row:authAction:LOGON"
  },
  {
   "from": "row:authAction:LOGON",
   "to": "slot:*:EventDetail/Authenticate/Action"
  },
  {
   "from": "table:authAction",
   "to": "row:authAction:LOGOFF"
  },
  {
   "from": "row:authAction:LOGOFF",
   "to": "slot:*:EventDetail/Authenticate/Action"
  },
  {
   "from": "value:user",
   "to": "slot:*:EventDetail/Authenticate/User/Id"
  },
  {
   "from": "table:granted",
   "to": "row:granted:GRANTED"
  },
  {
   "from": "row:granted:GRANTED",
   "to": "slot:*:EventDetail/Authenticate/Outcome/Success"
  },
  {
   "from": "table:granted",
   "to": "row:granted:DENIED"
  },
  {
   "from": "row:granted:DENIED",
   "to": "slot:*:EventDetail/Authenticate/Outcome/Success"
  },
  {
   "from": "kind:session",
   "to": "slot:session:EventDetail/Authenticate/Outcome/Reason"
  },
  {
   "from": "field:time",
   "to": "value:time"
  },
  {
   "from": "field:user",
   "to": "value:user"
  },
  {
   "from": "field:terminal",
   "to": "value:terminal"
  },
  {
   "from": "field:action",
   "to": "value:action"
  },
  {
   "from": "field:result",
   "to": "value:result"
  },
  {
   "from": "field:reason",
   "to": "value:reason"
  }
 ],
 "records": [
  {
   "number": 1,
   "raw": "20260921091500 ALICE TSO01 LOGON GRANTED PASSWORD OK",
   "fields": [
    {
     "name": "time",
     "value": "20260921091500",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "ALICE",
     "start": 15,
     "end": 20
    },
    {
     "name": "terminal",
     "value": "TSO01",
     "start": 21,
     "end": 26
    },
    {
     "name": "action",
     "value": "LOGON",
     "start": 27,
     "end": 32
    },
    {
     "name": "result",
     "value": "GRANTED",
     "start": 33,
     "end": 40
    },
    {
     "name": "reason",
     "value": "PASSWORD OK",
     "start": 41,
     "end": 52
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091500\\"/><data name=\\"u\
ser\\" value=\\"ALICE\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"LOGON\\"/><dat\
a name=\\"result\\" value=\\"GRANTED\\"/><data name=\\"reason\\" value=\\"PASSWORD OK\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921091500"
    },
    {
     "key": "value:user",
     "value": "ALICE"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "LOGON"
    },
    {
     "key": "value:result",
     "value": "GRANTED"
    },
    {
     "key": "value:reason",
     "value": "PASSWORD OK"
    },
    {
     "key": "table:authAction",
     "value": "Logon",
     "input": "LOGON",
     "row": "row:authAction:LOGON"
    },
    {
     "key": "table:granted",
     "value": "true",
     "input": "GRANTED",
     "row": "row:granted:GRANTED"
    },
    {
     "key": "time",
     "value": "20260921091500"
    }
   ],
   "kind": "session",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:15:00.000Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Mainframe</Name>\\n\
            <Environment>Staging</Environment>\\n         </System>\\n         <Generator>Fixed width security log</Ge\
nerator>\\n         <Device>\\n            <HostName>TSO01</HostName>\\n         </Device>\\n         <User>\\n\
            <Id>ALICE</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n         <TypeId>LOGON_GR\
ANTED</TypeId>\\n         <Authenticate>\\n            <Action>Logon</Action>\\n            <User>\\n               <I\
d>ALICE</Id>\\n            </User>\\n            <Outcome>\\n               <Success>true</Success>\\n               <\
Description>PASSWORD OK</Description>\\n               <Reason>Other</Reason>\\n            </Outcome>\\n         </Au\
thenticate>\\n      </EventDetail>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:15:00.000Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Mainframe",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Staging",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Fixed width security log",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/HostName",
     "value": "TSO01",
     "slot": "slot:*:EventSource/Device/HostName"
    },
    {
     "path": "EventSource/User/Id",
     "value": "ALICE",
     "slot": "slot:*:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "LOGON_GRANTED",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Authenticate/Action",
     "value": "Logon",
     "slot": "slot:*:EventDetail/Authenticate/Action"
    },
    {
     "path": "EventDetail/Authenticate/User/Id",
     "value": "ALICE",
     "slot": "slot:*:EventDetail/Authenticate/User/Id"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Success",
     "value": "true",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Success"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Description",
     "value": "PASSWORD OK",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Description"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Reason",
     "value": "Other",
     "slot": "slot:session:EventDetail/Authenticate/Outcome/Reason"
    }
   ],
   "explained": false,
   "changed": []
  },
  {
   "number": 2,
   "raw": "20260921091618 CAROL CICS1 LOGON DENIED BAD PASSWORD",
   "fields": [
    {
     "name": "time",
     "value": "20260921091618",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "CAROL",
     "start": 15,
     "end": 20
    },
    {
     "name": "terminal",
     "value": "CICS1",
     "start": 21,
     "end": 26
    },
    {
     "name": "action",
     "value": "LOGON",
     "start": 27,
     "end": 32
    },
    {
     "name": "result",
     "value": "DENIED",
     "start": 33,
     "end": 39
    },
    {
     "name": "reason",
     "value": "BAD PASSWORD",
     "start": 40,
     "end": 52
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091618\\"/><data name=\\"u\
ser\\" value=\\"CAROL\\"/><data name=\\"terminal\\" value=\\"CICS1\\"/><data name=\\"action\\" value=\\"LOGON\\"/><dat\
a name=\\"result\\" value=\\"DENIED\\"/><data name=\\"reason\\" value=\\"BAD PASSWORD\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921091618"
    },
    {
     "key": "value:user",
     "value": "CAROL"
    },
    {
     "key": "value:terminal",
     "value": "CICS1"
    },
    {
     "key": "value:action",
     "value": "LOGON"
    },
    {
     "key": "value:result",
     "value": "DENIED"
    },
    {
     "key": "value:reason",
     "value": "BAD PASSWORD"
    },
    {
     "key": "table:authAction",
     "value": "Logon",
     "input": "LOGON",
     "row": "row:authAction:LOGON"
    },
    {
     "key": "table:granted",
     "value": "false",
     "input": "DENIED",
     "row": "row:granted:DENIED"
    },
    {
     "key": "time",
     "value": "20260921091618"
    }
   ],
   "kind": "session",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:16:18.000Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Mainframe</Name>\\n\
            <Environment>Staging</Environment>\\n         </System>\\n         <Generator>Fixed width security log</Ge\
nerator>\\n         <Device>\\n            <HostName>CICS1</HostName>\\n         </Device>\\n         <User>\\n\
            <Id>CAROL</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n         <TypeId>LOGON_DE\
NIED</TypeId>\\n         <Authenticate>\\n            <Action>Logon</Action>\\n            <User>\\n               <Id\
>CAROL</Id>\\n            </User>\\n            <Outcome>\\n               <Success>false</Success>\\n               <\
Description>BAD PASSWORD</Description>\\n               <Reason>Other</Reason>\\n            </Outcome>\\n         </A\
uthenticate>\\n      </EventDetail>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:16:18.000Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Mainframe",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Staging",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Fixed width security log",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/HostName",
     "value": "CICS1",
     "slot": "slot:*:EventSource/Device/HostName"
    },
    {
     "path": "EventSource/User/Id",
     "value": "CAROL",
     "slot": "slot:*:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "LOGON_DENIED",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Authenticate/Action",
     "value": "Logon",
     "slot": "slot:*:EventDetail/Authenticate/Action"
    },
    {
     "path": "EventDetail/Authenticate/User/Id",
     "value": "CAROL",
     "slot": "slot:*:EventDetail/Authenticate/User/Id"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Success",
     "value": "false",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Success"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Description",
     "value": "BAD PASSWORD",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Description"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Reason",
     "value": "Other",
     "slot": "slot:session:EventDetail/Authenticate/Outcome/Reason"
    }
   ],
   "explained": false,
   "changed": []
  },
  {
   "number": 3,
   "raw": "20260921091744 ERIN TSO01 LOGOFF GRANTED NORMAL END",
   "fields": [
    {
     "name": "time",
     "value": "20260921091744",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "ERIN",
     "start": 15,
     "end": 19
    },
    {
     "name": "terminal",
     "value": "TSO01",
     "start": 20,
     "end": 25
    },
    {
     "name": "action",
     "value": "LOGOFF",
     "start": 26,
     "end": 32
    },
    {
     "name": "result",
     "value": "GRANTED",
     "start": 33,
     "end": 40
    },
    {
     "name": "reason",
     "value": "NORMAL END",
     "start": 41,
     "end": 51
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921091744\\"/><data name=\\"u\
ser\\" value=\\"ERIN\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"LOGOFF\\"/><dat\
a name=\\"result\\" value=\\"GRANTED\\"/><data name=\\"reason\\" value=\\"NORMAL END\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921091744"
    },
    {
     "key": "value:user",
     "value": "ERIN"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "LOGOFF"
    },
    {
     "key": "value:result",
     "value": "GRANTED"
    },
    {
     "key": "value:reason",
     "value": "NORMAL END"
    },
    {
     "key": "table:authAction",
     "value": "Logoff",
     "input": "LOGOFF",
     "row": "row:authAction:LOGOFF"
    },
    {
     "key": "table:granted",
     "value": "true",
     "input": "GRANTED",
     "row": "row:granted:GRANTED"
    },
    {
     "key": "time",
     "value": "20260921091744"
    }
   ],
   "kind": "session",
   "outcome": "EVENT",
   "output": "<Event xmlns=\\"event-logging:3\\">\\n      <EventTime>\\n         <TimeCreated>2026-09-21T09:17:44.000Z\
</TimeCreated>\\n      </EventTime>\\n      <EventSource>\\n         <System>\\n            <Name>Mainframe</Name>\\n\
            <Environment>Staging</Environment>\\n         </System>\\n         <Generator>Fixed width security log</Ge\
nerator>\\n         <Device>\\n            <HostName>TSO01</HostName>\\n         </Device>\\n         <User>\\n\
            <Id>ERIN</Id>\\n         </User>\\n      </EventSource>\\n      <EventDetail>\\n         <TypeId>LOGOFF_GR\
ANTED</TypeId>\\n         <Authenticate>\\n            <Action>Logoff</Action>\\n            <User>\\n               <\
Id>ERIN</Id>\\n            </User>\\n            <Outcome>\\n               <Success>true</Success>\\n               <\
Description>NORMAL END</Description>\\n               <Reason>Other</Reason>\\n            </Outcome>\\n         </Aut\
henticate>\\n      </EventDetail>\\n   </Event>",
   "leaves": [
    {
     "path": "EventTime/TimeCreated",
     "value": "2026-09-21T09:17:44.000Z",
     "slot": "time"
    },
    {
     "path": "EventSource/System/Name",
     "value": "Mainframe",
     "slot": "slot:*:EventSource/System/Name"
    },
    {
     "path": "EventSource/System/Environment",
     "value": "Staging",
     "slot": "slot:*:EventSource/System/Environment"
    },
    {
     "path": "EventSource/Generator",
     "value": "Fixed width security log",
     "slot": "slot:*:EventSource/Generator"
    },
    {
     "path": "EventSource/Device/HostName",
     "value": "TSO01",
     "slot": "slot:*:EventSource/Device/HostName"
    },
    {
     "path": "EventSource/User/Id",
     "value": "ERIN",
     "slot": "slot:*:EventSource/User/Id"
    },
    {
     "path": "EventDetail/TypeId",
     "value": "LOGOFF_GRANTED",
     "slot": "slot:*:EventDetail/TypeId"
    },
    {
     "path": "EventDetail/Authenticate/Action",
     "value": "Logoff",
     "slot": "slot:*:EventDetail/Authenticate/Action"
    },
    {
     "path": "EventDetail/Authenticate/User/Id",
     "value": "ERIN",
     "slot": "slot:*:EventDetail/Authenticate/User/Id"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Success",
     "value": "true",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Success"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Description",
     "value": "NORMAL END",
     "slot": "slot:*:EventDetail/Authenticate/Outcome/Description"
    },
    {
     "path": "EventDetail/Authenticate/Outcome/Reason",
     "value": "Other",
     "slot": "slot:session:EventDetail/Authenticate/Outcome/Reason"
    }
   ],
   "explained": false,
   "changed": []
  },
  {
   "number": 4,
   "raw": "20260921092000 HEIDI TSO01 LOGON MAYBE ?",
   "fields": [
    {
     "name": "time",
     "value": "20260921092000",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "HEIDI",
     "start": 15,
     "end": 20
    },
    {
     "name": "terminal",
     "value": "TSO01",
     "start": 21,
     "end": 26
    },
    {
     "name": "action",
     "value": "LOGON",
     "start": 27,
     "end": 32
    },
    {
     "name": "result",
     "value": "MAYBE",
     "start": 33,
     "end": 38
    },
    {
     "name": "reason",
     "value": "?",
     "start": 39,
     "end": 40
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921092000\\"/><data name=\\"u\
ser\\" value=\\"HEIDI\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"LOGON\\"/><dat\
a name=\\"result\\" value=\\"MAYBE\\"/><data name=\\"reason\\" value=\\"?\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921092000"
    },
    {
     "key": "value:user",
     "value": "HEIDI"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "LOGON"
    },
    {
     "key": "value:result",
     "value": "MAYBE"
    },
    {
     "key": "value:reason",
     "value": "?"
    },
    {
     "key": "table:authAction",
     "value": "Logon",
     "input": "LOGON",
     "row": "row:authAction:LOGON"
    },
    {
     "key": "table:granted",
     "input": "MAYBE"
    },
    {
     "key": "time",
     "value": "20260921092000"
    }
   ],
   "kind": "session",
   "outcome": "HELD",
   "reason": "table granted has no row for \\"MAYBE\\"",
   "output": "<Unexpected xmlns=\\"learningflow:skips\\" reason=\\"table granted has no row for &quot;MAYBE&quot;\\"/>\
",
   "leaves": [],
   "explained": true,
   "changed": []
  },
  {
   "number": 5,
   "raw": "20260921092100 SYSTEM TSO01 PING GRANTED -",
   "fields": [
    {
     "name": "time",
     "value": "20260921092100",
     "start": 0,
     "end": 14
    },
    {
     "name": "user",
     "value": "SYSTEM",
     "start": 15,
     "end": 21
    },
    {
     "name": "terminal",
     "value": "TSO01",
     "start": 22,
     "end": 27
    },
    {
     "name": "action",
     "value": "PING",
     "start": 28,
     "end": 32
    },
    {
     "name": "result",
     "value": "GRANTED",
     "start": 33,
     "end": 40
    },
    {
     "name": "reason",
     "value": "-",
     "start": 41,
     "end": 42
    }
   ],
   "parsed": "<records xmlns=\\"records:2\\"><record><data name=\\"time\\" value=\\"20260921092100\\"/><data name=\\"u\
ser\\" value=\\"SYSTEM\\"/><data name=\\"terminal\\" value=\\"TSO01\\"/><data name=\\"action\\" value=\\"PING\\"/><dat\
a name=\\"result\\" value=\\"GRANTED\\"/><data name=\\"reason\\" value=\\"-\\"/></record></records>",
   "readings": [
    {
     "key": "value:time",
     "value": "20260921092100"
    },
    {
     "key": "value:user",
     "value": "SYSTEM"
    },
    {
     "key": "value:terminal",
     "value": "TSO01"
    },
    {
     "key": "value:action",
     "value": "PING"
    },
    {
     "key": "value:result",
     "value": "GRANTED"
    },
    {
     "key": "value:reason",
     "value": "-"
    },
    {
     "key": "table:authAction",
     "input": "PING"
    },
    {
     "key": "table:granted",
     "value": "true",
     "input": "GRANTED",
     "row": "row:granted:GRANTED"
    },
    {
     "key": "time",
     "value": "20260921092100"
    }
   ],
   "kind": "heartbeat",
   "outcome": "SKIPPED",
   "reason": "kind heartbeat: Heartbeats are not events",
   "output": "<Skipped xmlns=\\"learningflow:skips\\" reason=\\"kind heartbeat: Heartbeats are not events\\"/>",
   "leaves": [],
   "explained": true,
   "changed": []
  }
 ],
 "total": 5,
 "uses": {
  "kind:session": 4,
  "row:authAction:LOGON": 3,
  "row:granted:GRANTED": 2,
  "row:granted:DENIED": 1,
  "row:authAction:LOGOFF": 1,
  "kind:heartbeat": 1
 }
}""";

    /// The reply to someone who may not view data.
    static final String NO_DATA = """
            {"refusal": "The mapping's preview quotes the stream's own text, so it is shown only to someone who \
            may view data."}""";

    /// The reply for a translation learned as a stylesheet rather than as a mapping.
    static final String LEARNED_AS_XSLT = """
            {"refusal": "This translation was learned as a stylesheet rather than as a mapping, so it has no \
            mapping to show. Its stylesheet can be opened instead."}""";

    private MappingFixtures() {
        // Static utility
    }
}
