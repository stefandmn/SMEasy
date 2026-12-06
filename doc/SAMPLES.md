# SMEasy Samples

Here are described all ready to use samples of the shell, for all implemented connectors: 
`snow` (ServiceNow), `remedy` (AR API) and `helix` (AR REST API). Each sample is defined 
as a job file in `conf/jobs/samples/`, and the same works written as command lines, 
check the explanations at the top of each file. Remember, the manual of the commands is `SHELL.md`.

## Before you start

- **Connectors.** The samples use connectors that do not exist in OOTB distribution: 
  `MySnow`, `MyRemedy`, `MyHelix`,  and for the migrations `SnowSrc`/`SnowDst`,
  `HelixSrc`/`HelixDst`, `RemedyHelixSrc`/`RemedyHelixDst`. Before to run your tests
  creates such connectors in `conf/<name>.properties` with these names (check the templates: 
  `conf/smeasy-<type>.properties`), or use your own and already defined connections,
  specifying them in the command line with `-config <name>` for a job of one action, and 
  `-conn <name>` for a flow.
- **Running.** If you want to run the commands from SMEasy environment by keeping the jobs 
  in the same location where they are OOTB, you have to specify the relative path: 
  `smeasy run conf/jobs/samples/check/snow-check.properties`.
  To fully adapt them, copy the files into `conf/jobs` and run them by name: 
  `smeasy run snow-check`.
- **Apply options on the command line** overriding those of the job file: e.g. `-limit 10` 
  to try on a few records, `-op validate` to see which records exist on the target without 
  writing anything, etc..
- **Quotes.** On Windows (`cmd`) write the command as shown. On Linux and MacOS put 
  templates in single quotes, else the shell replaces `${...}` before SMEasy sees it:
  `-D 'number=${F.Number}'`.
- **Dates.** format in ServiceNow is `yyyy-MM-dd HH:mm:ss` (UTC). In Remedy or Helix 
  the date format is typically `MM/dd/yyyy hh:mm:ss AM/PM` - driven by the server format; 
  you can check it with `smeasy search "HPD:Help Desk" -config MyRemedy -select 6 -limit 3`.
- Files that are written by the samples - e.g. `exports/` or `logs/` are created along with 
  the specified folder in the current job folder (created when missing).

| Folder | Sample | What it does |
|---|---|---|
| `check/` | `<type>-check` | reads only: runtime, server, open incidents, fields of the incident form |
| `export/` | `<type>-export-open-incidents` | open incidents to a CSV file |
| `import/` | `<type>-import-incident-updates` | urgency and assignment group of incidents from a CSV file |
| `bulk/` | `<type>-bulk-close-resolved` | close the incidents resolved before a date, a count first |
| `flow/` | `<type>-daily-changes` | incidents changed since a date: a count, an export when something changed |
| `migration/` | `remedy-`, `helix-`, `snow2snow-incidentmigration` | incidents with their child records, one platform to the same |
| `migration/` | `remedy2snow-people` | people of Remedy to users of ServiceNow |
| `migration/` | `helix2snow-incidents`, `snow2helix-incidents` | incidents, their CIs and notes from one platform to the other |
| `migration/` | `helix2snow-computersystems`, `snow2helix-servers` | CMDB: computer systems / servers and their relationships |

## Check connectors

Reads only: the version of SMEasy, the server, the number of open incidents and the fields of 
the incident form. The first thing to run with a new connector.

```
smeasy run conf/jobs/samples/check/snow-check.properties -conn MySnow
smeasy run conf/jobs/samples/check/remedy-check.properties -conn MyRemedy
smeasy run conf/jobs/samples/check/helix-check.properties -conn MyHelix
```

The same, one command at the time:

```
smeasy version
smeasy info -config MySnow
smeasy count incident -config MySnow -where "'active' = true"
smeasy describe incident -config MySnow

smeasy count "HPD:Help Desk" -config MyRemedy -where "'Status' < \"Resolved\""
smeasy describe "HPD:Help Desk" -config MyRemedy
```

## Export data into a file

The open incidents to `exports/<type>-open-incidents.csv`, the last changed first. 
Another extension of the file gives another format: `.xlsx`, `.json`, `.tsv`.

```
smeasy export incident -config MySnow -file exports/snow-open-incidents.csv \
    -where "'active' = true" \
    -select "number,short_description,priority,state,assignment_group,$modifiedOn" \
    -sort "-sys_updated_on" -progress

smeasy export "HPD:Help Desk" -config MyRemedy -file exports/remedy-open-incidents.csv \
    -where "'Status' < \"Resolved\"" \
    -select "Incident Number,Description,Priority,Status,Assigned Group,$modifiedOn" \
    -sort "-Last Modified Date" -progress
```

`$modifiedOn`, `$createdOn`, `$createdBy`, ... are the system fields, the same name on every platform.

## Import data from a file

Updates incidents listed in a CSV file (`Number,Group,Urgency`): the urgency and the 
assignment group, found by its name. The incidents are found by their number 
(`-match`); a number not found is reported and skipped. On Remedy and Helix the 
company and organization of the group are written too. 
Sample files: `conf/jobs/samples/import/`.

```
#(which ones exist)
smeasy run conf/jobs/samples/import/snow-import-incident-updates.properties -op validate     

#(the update)
smeasy run conf/jobs/samples/import/snow-import-incident-updates.properties                  

smeasy run conf/jobs/samples/import/remedy-import-incident-updates.properties -file my-updates.csv
```

The same command (ServiceNow):

```
smeasy import -file conf/jobs/samples/import/incident-updates-snow.csv -header -call data \
        -config MySnow -item incident -op update -match number -D "number=${F.Number}" \
        -D "urgency=${F.Urgency}" -lookup.grp.item sys_user_group \
        -lookup.grp.q "name=${F.Group}" -lookup.grp.required \
        -D "assignment_group=${grp.$id}" -force -report
```

A group is required in every row: an empty value would clear the group of the incident.

## Bulk updates

Closes the incidents resolved before a date. A flow of two steps: a count, 
then the update only when there is something to close. `-close.op validate` 
shows them without writing; `-before` gives another date.

```
smeasy run conf/jobs/samples/bulk/snow-bulk-close-resolved.properties -before "2026-11-01 00:00:00" -close.op validate
smeasy run conf/jobs/samples/bulk/snow-bulk-close-resolved.properties -before "2026-11-01 00:00:00"
smeasy run conf/jobs/samples/bulk/remedy-bulk-close-resolved.properties -before "11/01/2026 12:00:00 AM"
```

The same, one command at the time:

```
smeasy count incident -config MySnow -where "'state' = 6 AND 'resolved_at' < \"2026-11-01 00:00:00\""
smeasy data -config MySnow -item incident -where "'state' = 6 AND 'resolved_at' < \"2026-11-01 00:00:00\"" -op update -D state=7 -force -progress
```

Your server may need more values to close an incident (close code, status reason): 
add them as `close.D.<field>`.

## Daily flow

The incidents changed since a date: a count, the export only when something changed, 
then the open incidents.
The result of a step is a variable of the next ones (`changed.count`, `changed.status`). 
A scheduler (cron, Windows Task Scheduler) runs it every day with the date of the day before.

```
smeasy run conf/jobs/samples/flow/snow-daily-changes.properties -since "2026-12-01 00:00:00"
smeasy run conf/jobs/samples/flow/helix-daily-changes.properties -since "12/01/2026 12:00:00 AM"
```

Each line of a step starts with `[step]`, and the flow ends with a table of the steps.

## Migration

One file, several jobs (`jobs = ...`) running at the same time (`parallel = true`): 
the main form and its child records. `-parallel false` runs them one after the other, 
`-limit 10` tries a few records first.

| Sample | From, to | Key | Notes |
|---|---|---|---|
| `remedy2remedy-incidentmigration` | Remedy or Helix, over the AR API | Request ID, kept | merge `dupmerge` with `noworkflow,nopattern,norequired`; `sessions = 5` in the connectors |
| `helix2helix-incidentmigration` | Helix over REST | business keys | over REST the Request ID is new and the filters run |
| `snow2snow-incidentmigration` | ServiceNow | sys_id, kept | users, groups and CIs looked up by name on the target |
| `remedy2snow-people` | Remedy `CTM:People` to ServiceNow `sys_user` | user_name | fields mapped one by one (`-nocopy`) |
| `helix2snow-incidents` | Helix `HPD:Help Desk`, `HPD:Associations`, `HPD:WorkLog` to ServiceNow `incident`, `task_ci` | Incident Number in `correlation_id` | missing CIs created as `cmdb_ci`; work log as work notes (internal) and comments (public); jobs one after the other |
| `snow2helix-incidents` | ServiceNow `incident`, `task_ci`, `sys_journal_field` to Helix | number in `Vendor Ticket Number` | created through `HPD:IncidentInterface_Create`, then `HPD:Help Desk` updated (status, resolution, attachments); missing servers created as `BMC_ComputerSystem`; CIs to `HPD:Associations`; notes to `HPD:WorkLog` |
| `helix2snow-computersystems` | Helix `BMC_ComputerSystem`, `BMC_BaseRelationship` to ServiceNow `cmdb_ci_server`, `cmdb_rel_ci` | ReconciliationIdentity in `correlation_id` | dataset `BMC.ASSET`; relationships between CIs migrated |
| `snow2helix-servers` | ServiceNow `cmdb_ci_server`, `cmdb_rel_ci` to Helix `BMC_ComputerSystem`, `BMC_Dependency`, `BMC_HostedSystemComponents` | Name and DatasetId | an import dataset and a reconciliation job in production |

```
smeasy run conf/jobs/samples/migration/remedy2remedy-incidentmigration.properties -limit 10
smeasy run conf/jobs/samples/migration/remedy2remedy-incidentmigration.properties:helpdesk
smeasy run conf/jobs/samples/migration/snow2snow-incidentmigration.properties -parallel false
```

The ids that differ on the target (groups, people, CIs) come from lookups:

```
helpdesk.lookup.grp.item = CTM:Support Group
helpdesk.lookup.grp.q    = |Company| = ||${S.Assigned Support Company}|| AND |Support Group Name| = ||${S.Assigned Group}||
helpdesk.lookup.grp.when = S['Assigned Group'] != null && S['Assigned Group'] != ''
helpdesk.D.Assigned\ Group\ ID = ${grp.$id}
```

- `.when` on the source record: no search when the field is empty; the id is then empty, 
  as in the source.
- A lookup may use another one: on ServiceNow the name of a group is read on the source 
  (`sgrp`), then the group of that name on the target (`grp`: `name=${sgrp.name}`).
- `identifiedonly = true`: nothing is written when the source has no record (e.g. 
  a delta run without changes).
- Errors per job: `logs/<file>-<job>-errors.txt`; progress every `chunk` records on 
  the console and in the log.

### Between ServiceNow and Helix

The two platforms do not share ids or values, so every value is mapped (`nocopy`, 
then one `D.` per field):

| Helix `HPD:Help Desk` | ServiceNow `incident` | How |
|---|---|---|
| Incident Number | correlation_id (Helix to ServiceNow); `number` goes to Vendor Ticket Number (ServiceNow to Helix) | the key: a record migrated again is found and updated |
| Description, Detailed Decription | short_description, description | as they are |
| Impact `1-Extensive/Widespread` .. `4-Minor/Localized` | impact 1 High, 2 Medium, 3 Low | a map: `${= {'1-Extensive/Widespread': 1, ...}[S.Impact]}` |
| Urgency `1-Critical` .. `4-Low` | urgency 1, 2, 3 | a map |
| Status New, Assigned, In Progress, Pending, Resolved, Closed, Cancelled | state 1, 2, 2, 3, 6, 7, 8 | a map |
| Reported Source | contact_type | a map, `?: 'Other'` when there is no match |
| Assigned Group (company, organization, name) | assignment_group | lookup by the name of the group |
| Assignee Login ID / customer | assigned_to / caller_id | lookup by login, and by e-mail for the customer |
| Reported Date, Last Resolved Date | opened_at, resolved_at | the date as it is (`${= S['Reported Date']}`), written in the format of the target |
| Resolution | close_notes | as it is |
| HPD:WorkLog (Internal / Public) | work notes / comments | one job each, the incident found by correlation_id |

A map is a JEXL expression: `{key: value, ...}[S.field]`, `?: 'default'` when 
the key is not in the map.

The values read from ServiceNow are texts (`'1'`, `'2'`); those of Helix are the labels 
of the selections (to verify on your server: else use their numbers as keys). 
Notes are added at every run: run a period once for them.

The date of a migration by period goes in `where` (`'6' >= "12/01/2026 12:00:00 AM"`); 
one file per period keeps the runs short and lets a failed period run again alone.

### CMDB between ServiceNow and Helix

This sample is described in the context of tickets migration (incident,change, problem that
validates related CIs). Nevertheless you can build similar jobs or commands only to migrate
the CMDB CIs between two systems, running a class by class mapping.
In the samples' context consider to migrate the CMDB CIs before the tickets. The incident 
samples check their CIs anyway: a CI missing on the target 
is created with what is known (name, serial number, class), and the link is written 
only when the incident and the CI are both there.

| Helix `BMC.CORE:BMC_ComputerSystem` | ServiceNow `cmdb_ci_server` | How |
|---|---|---|
| ReconciliationIdentity | correlation_id | the key (Helix to ServiceNow); the other way, Name and DatasetId |
| Name, ShortDescription | name, short_description | as they are |
| SerialNumber, AssetID, HostName, Domain, Model | serial_number, asset_tag, host_name, dns_domain, model_number | as they are |
| isVirtual `Yes` / `No` | virtual true / false | an expression |
| AssetLifecycleStatus Ordered, Deployed, In Repair, In Inventory, End of Life, ... | install_status 2, 1, 3, 6, 7, ... | a map |
| ManufacturerName, Company | manufacturer, company (`core_company`) | lookup by the name |
| Site | location (`cmn_location`) | lookup by the name |
| Category / Type / Item | (class of the table) | `Hardware` / `Processing Unit` / `Server` for a server |

Relationships:

| Helix | ServiceNow `cmdb_rel_ci` |
|---|---|
| `BMC_Dependency` (Source provides, Destination depends) | `Depends on::Used by`, `Runs on::Runs`: parent = Destination, child = Source |
| `BMC_HostedSystemComponents` (Source hosts Destination) | `Hosted on::Hosts`: parent = Destination, child = Source |

The two CIs of a relationship are found on the target by their key 
(correlation_id, or Name in BMC.ASSET); a relationship whose CIs are not both 
there is skipped, so run it again after more CIs are migrated.

Things to know before a real CMDB migration:

- **Helix.** Write to an import dataset (e.g. `BMC.IMPORT.SMEASY`) and let a reconciliation 
  job identify and merge the CIs into `BMC.ASSET`, as for any other data source; writing 
  to `BMC.ASSET` directly (the samples) is fine for a test but not commanded from best 
  practice perspective. Also some dependencies must be considered before to start running 
- the CIs migration, like Company, Manufacturer and Categorization must exist in Helix before.
- **ServiceNow.** The samples write to the CMDB tables, the key being correlation_id. 
  When discovery or another source also writes CIs, check the identification rules (IRE) 
  so that the same server is not created twice (from both sources).
- **Other parts of a server.** Operating system, processors, memory, IP addresses are 
  CIs of their own in Helix (`BMC_OperatingSystem`, `BMC_Processor`, `BMC_IPEndpoint`, ...) 
  and fields of the server in ServiceNow (os, cpu_count, ram, ip_address). 
  Read them with a lookup on the relationship and the related CI, e.g. the operating
  system of a computer system:
  `lookup.os.item = BMC.CORE:BMC_OperatingSystem`,
  `lookup.os.q = |Name| = ||${S.Name}|| AND |DatasetId| = ||BMC.ASSET||` (or through
  `BMC_HostedSystemComponents`), `D.os = ${os.Name}`.
- **Other classes.** The same pattern for any class: one job per class pair 
  (e.g. `BMC_Application` to `cmdb_ci_appl`, `BMC_IPEndpoint` to `cmdb_ci_ip_address`), 
  then the relationships.

