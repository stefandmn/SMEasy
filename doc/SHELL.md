# SMEasy Shell (`smeasy-shell`)

Data commands on any connector (`snow`, `helix`, `remedy`). The same actions run from the Karaf console, from the
command line (no Karaf) and from job files. The logic is plain Java on top of `Connector` (`org.smeasy.shell`);
Karaf and the command line are thin wrappers.

The commands continue the data actions of [AREasy](https://github.com/stefandmn/AREasy) (`formdata`, `filewrapper`, `dataexport`) on every SMEasy connector.

## Running

| Where | How | Connectors |
|---|---|---|
| One jar | `java -jar smeasy-cli.jar <action> ... [-config <conn>]` | as the command line; `remedy` needs `remedy/arapi.jar` and `remedy/log4j.jar` next to the jar |
| One file | `bin/smeasy.run ...` (Linux, macOS), `bin\smeasy.exe ...` (Windows) | as the command line; `smeasy-cli.jar` inside |
| Command line | `bin/smeasy <action> ... [-config <conn>]` (or `bin\smeasy.cmd`) | the connector files (`type` key) of `conf/` (else `~/.config/smeasy`), named after the file: `-config pdi` = `conf/pdi.properties`; without `-config`, `conf/default.properties` |
| Karaf | `feature:install smeasy-shell`, then `smeasy:<action> ...` | `Connector` services of `smeasy-osgi` (`etc/org.smeasy.<type>-<name>.cfg`), by `name` |
| Java | `new Shell().run(context, "data", ShellOptions.parse(...))` | any `Function<String, Connector>` |

Command line class path: `libs/*`, `libs/optional/*` (JEXL, Apache POI, slf4j-simple, log4j-to-slf4j) and `libs/remedy/*` (BMC
jars, if the `remedy` adapter is used). `SMEASY_OPTS` passes JVM options. Exit code 0 done, 1 error, 2 wrong usage.

In Karaf, put templates in single quotes so that the console does not expand them: `-D 'note=${S.number}'`.
Excel files are not available in Karaf (Apache POI is not an OSGi bundle).

## Syntax

`<action> [arguments] [-key value | -flag] ...`: the action comes first, then arguments and options in any order.
Flags (`-details`, `-total`, `-header`, `-force`, ...) take no value. `-D attr=value` (values to write) and
`-Q attr=value` (criteria) are repeatable; options of a nested action carry the prefix `call.` (`-call.op create`,
`-call.D parent=${S.$id}`). `help`, `help <action>` and `<action> -help` print the syntax and examples of every
option.

**Connector:** every action takes its connector with `-config <conn>` (job and flow files: the key `config`).
- **Command line:** `<conn>` names a connector file: `-config pdi` = `conf/pdi.properties` of the distribution (the
  connector `pdi`), or a path: `-config /etc/smeasy/pdi.properties`. The connectors are the files of `conf/` with a
  `type` key, named after the file (`list` shows them); the templates are in `conf/templates/`.
- **Karaf:** `<conn>` is the `name` of a `Connector` service.
- **Left out:** the default connector, `default` (`conf/default.properties`), else the only one known: `info`,
  `search incident -Q active=true`.
- The connector is never a positional argument: `count pdi incident` fails ("Too many arguments"), write
  `count incident -config pdi`. A wrong name fails too (`-config pdl`: unknown connector `pdl`).

Every action below except `list`, `run` and `flow` takes `-config <conn>` (the connector).

| Action | Purpose |
|---|---|
| `list` | known connectors |
| `info [-details]` | product, version, build, database of the instance (ServiceNow: system properties and `xmlstats.do`; AR System: server information) |
| `describe <item>` | attributes of an item type |
| `read <item> <id>` | one item (`-select`, `-attachments`) |
| `search <item>` | page of items as a table (`-q`/`-Q`, `-select`, `-sort a,-b`, `-limit`, `-offset`, `-total`) |
| `count <item>` | number of matches |
| `data -item -op ...` | create / update / delete / merge (migrate) / validate, cursor (`-call`), migration (`-source`) |
| `import -file -call ...` | nested action per row of a file, URL or connector API (csv / tsv / txt / xml / json / xls / xlsx) |
| `export <item> -file` | matches to csv / tsv / json / xlsx |
| `attachment <item> <id>` | list, `-get <name> -file`, `-add <path>`, `-remove <name>` |
| `run <job.properties> ...` | job files (below) |
| `flow -steps a,b ...` | several actions in sequence, each step using the results of the previous ones (below) |

## Sources and formats

`import -file` reads from:
- a local file: `-file users.csv`;
- a URL: `-file https://host/export/assets.xml`, an anonymous GET that follows redirects;
- an API of a connector: `-file pdi:/api/now/table/incident?sysparm_query=active%3Dtrue`. The GET is made through
  the connector, so it uses the connector's authentication, TLS and retry. Any HTTP connector works (`snow`, `helix`).

Formats: `csv`, `txt`, `tsv` (read and write), `xml` (read), `json` (read and write), `xls` (read), `xlsx` (read
and write). The type comes from `-type`, else from the extension of the name, else from the content type of the
response (`-file pdi:/api/now/table/incident` is read as JSON).

How JSON is read:
- **Which array:** the records are the elements of an array, either the document itself, the array at
  `-path a.b`, or else the first array of the root object (`result` of the ServiceNow Table API, `entries` of the
  AR REST API).
- **Nested values:** nested objects become dotted columns (`${F.assigned_to.value}`, `${F.values.Short Description}`),
  and arrays stay as JSON text.
- **Header:** all the names, in order of appearance. The document is read in memory.

A new format implements `org.smeasy.shell.sources.SourceFormat`, usually with a reader extending
`AbstractReader`, which already handles the header, empty rows, `-skip` and `-limit`. Register it with
`Sources.register(format)`, or list it in `META-INF/services/org.smeasy.shell.sources.SourceFormat` of a jar on the
command line class path.

## Variables and templates

Values of options are templates:

| Template | Value |
|---|---|
| `${S.attr}`, `${S.$id}` | source record of `data` (current cursor record) |
| `${T.attr}` | target record found by `-match` / `-match.q` (or the source record itself on the same connector and item) |
| `${A}`, `${1}`, `${F.Name}` | column of the current `import` row: letter, number, header name (`-header`) |
| `${= expression}` | JEXL expression, e.g. `${= S.priority == '1' ? 'urgent' : 'normal'}` |
| `NULL`, empty | no value (clears the attribute) |

A template made of one placeholder keeps the type of the value (a date stays a date). Records also expose
`$createdOn`, `$createdBy`, `$modifiedOn`, `$modifiedBy`, `$display` (display key) and `$linked` (linked keys:
`${S.$linked.instance}`). Names with spaces work: `${S.Short Description}`
(JEXL: `S['Short Description']`).

**JEXL** (Apache Commons JEXL 3, `libs/optional`) is used by `${= ...}`, `-when` (condition on `S`, `T`, `F`) and
`-transform` (script on the record to write `R`, e.g. `R.set('state', '2')`). Functions:
`smeasy:lookup(conn, item, query, attr)` (first match of a native query; `$id` for the id) and
`smeasy:count(conn, item, query)`. Scripts are written by the operator and are not sandboxed.

## `data` in detail

1. **Source records** (`S`): none (one operation from the `-D` values), `-id`, or the matches of `-q` / `-Q`; from
   the target connector or from `-source <conn>` (`-source.item`), read in chunks (`-chunk`, default 100) by
   ascending id, so that updated records do not shift the next chunks (native queries: ids first, then one read per
   record); `-limit`, `-select`, `-identifiedonly`.
2. **Target record** (`T`): the source record itself (same connector and item), or the one found by
   `-match a,b` (values from `S`, or from `-D` without source) or `-match.q <query>`; more than one match is an
   error unless `-firstmatch`.
3. **Record to write** (`R`): `T`, or a new item; with another source connector/item the source values are copied
   (writable attributes of the target only; `-nocopy` to disable); then the `-D` values and the `-transform` script.
   `-when` false skips the record.
4. **Operation**: `create` (skipped when `R` exists, unless `-updateifexists`), `update` (only changed values;
   `-createifnotexist`), `delete`, `merge`/`migrate` (update `R` if it exists, else `connector.merge` on `-keys`, else
   create), `validate` (prints `on`/`off` per source record, `-display on|off|all`, `-select` columns). Or `-call <action>`:
   a nested action per source record (cursor), which inherits the options `data` does not use (`-config`, `-item`,
   `-force`) and gets its own `call.*` options.
5. **Execution**: `-force` continues after errors; `-report` prints, `-dataout` / `-errorsout` write a line per
   processed / failed record; `-sleep <ms>`; Ctrl-C in Karaf interrupts. A summary ends every top-level run:
   `data: 120 record(s) read, 118 processed, 2 error(s), 4.512s`.

## Examples

```sh
# update by criteria, with a template from the source record
smeasy data -config pdi -item incident -op update -Q active=true -Q priority=5 -D urgency=3 \
            -D "work_notes=Bulk change of ${S.number}" -report

# migrate between two instances: match on correlation_id, copy the values, merge
smeasy data -config prod -item incident -source test -Q active=true -match correlation_id \
            -op merge -keys correlation_id -D 'correlation_id=${S.$id}' -force -errorsout errors.txt

# cursor: one child task per open incident
smeasy data -config pdi -item incident -Q active=true -call data -call.item incident_task -call.op create \
            -call.D 'incident=${S.$id}' -call.D 'short_description=Check ${S.number}'

# import from Excel: users by login, with a lookup of the department id
smeasy import -file users.xlsx -header -call data -config pdi -item sys_user -op merge -match user_name \
            -D 'user_name=${F.login}' -D 'email=${F.mail}' \
            -D "department=\${= smeasy:lookup('pdi', 'cmn_department', 'name=' + F.dept, '\$id')}"

# export
smeasy export incident -config pdi -file open.xlsx -Q active=true -select number,short_description,priority
```

## Job files

`run job.properties [-option value ...]`: a properties file (UTF-8) with `action` and the options without the
dash; pairs as `D.attr` / `Q.attr`, nested options as `call.op`. Options given to `run` override the file.

```properties
action           = data
config           = prod
item             = incident
source           = test
Q.active         = true
match            = correlation_id
op               = merge
keys             = correlation_id
D.correlation_id = ${S.$id}
force            = true
```

## Flows

A `flow` runs several actions one after the other, usually from a job file started with `run`. Every step names
its action and options with the step name as prefix:
- **`<step>.when`:** a JEXL condition; the step is skipped when it is false.
- **`<step>.onerror`:** `stop` (default) or `continue` after a failure.
- **`<step>.set.<var>`:** a template evaluated before the step into a variable.

Options without a dot, including those given to `run`, are variables of all steps.

After a step, the variable `<step>` holds:
- `status` (`done`, `skipped`, `failed`) and `error`;
- the counters `records`, `processed` and `errors`;
- the outputs of the action:

| Action | Outputs |
|---|---|
| `search` | `count`, `total`, `items`, `first` |
| `count` | `count` |
| `read` | `found`, `item` |
| `data`, and `import` with `data` | `ids`, `last` |
| `describe` | `attributes`, `label` |
| `info` | `product`, `version`, `build`, `database`, `databaseVersion`, `details` |
| `export` | `file` |

Templates follow dotted paths: `${caller.first.$id}`, `${latest.items.0.number}`, `${server.version}`.

A first flow that only reads, safe to try on any instance: it shows the server, counts the active incidents, finds
the latest one if there is any, and reads it by the id found in the previous step.

```properties
# check.properties: run check.properties
action           = flow
steps            = server, open, latest, detail
server.action    = info
server.config    = pdi
open.action      = count
open.config      = pdi
open.item        = incident
open.Q.active    = true
latest.action    = search
latest.when      = open.count > 0
latest.config    = pdi
latest.item      = incident
latest.Q.active  = true
latest.select    = number,short_description
latest.sort      = -sys_created_on
latest.limit     = 1
detail.action    = read
detail.config    = pdi
detail.item      = incident
detail.id        = ${latest.first.$id}
detail.select    = number,priority,state
```

```
Step   | Action | Status | Records | Processed | Errors
-------+--------+--------+---------+-----------+-------
server | info   | done   | 0       | 0         | 0
open   | count  | done   | 40      | 0         | 0
latest | search | done   | 1       | 0         | 0
detail | read   | done   | 1       | 0         | 0
```

Creating a ticket for a user found by email:

```properties
# new-ticket.properties: run new-ticket.properties -email ana@example.com
action             = flow
steps              = caller, ticket
caller.action      = search
caller.config      = pdi
caller.item        = sys_user
caller.Q.email     = ${email}
caller.limit       = 1
ticket.action      = data
ticket.when        = caller.count == 1
ticket.set.title   = Access request for ${caller.first.name}
ticket.config      = pdi
ticket.item        = incident
ticket.op          = create
ticket.D.caller_id = ${caller.first.$id}
ticket.D.short_description = ${title}
```

```properties
# migration with a check before and a report after
action           = flow
steps            = check, migrate, report
check.action     = count
check.config     = test
check.item       = incident
check.Q.active   = true
migrate.action   = data
migrate.when     = check.count > 0 && check.count < 5000
migrate.config   = prod
migrate.item     = incident
migrate.source   = test
migrate.Q.active = true
migrate.match    = correlation_id
migrate.op       = merge
migrate.D.correlation_id = ${S.$id}
migrate.force    = true
report.action    = export
report.when      = migrate.errors > 0
report.config    = prod
report.item      = incident
report.file      = migrated.csv
report.q         = correlation_idISNOTEMPTY
```

A summary closes the flow:

```
Step    | Action | Status  | Records | Processed | Errors
--------+--------+---------+---------+-----------+-------
check   | count  | done    | 40      | 0         | 0
migrate | data   | done    | 40      | 40        | 0
report  | export | skipped |         |           |
```

