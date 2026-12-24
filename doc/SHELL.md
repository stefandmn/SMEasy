# SMEasy Runtime Shell

Data commands have been designed to run over any implemented connector (`snow`, `helix`, 
`remedy`), and to be able to be executed in the Karaf console or in the command line 
(in the standalone runtime), or using predefined job files.

The commands provides a simplified view but more robust and divers implementation of the 
data actions from [AREasy](https://github.com/stefandmn/AREasy) (`formdata`, `filewrapper`, `dataexport`, `dataimport`), 
using all SMEasy connectors and all available data sources.

## Running

| Where | How | Connectors |
|---|---|---|
| Command line | `bin/smeasy <action> ... [-config <conn>]` (or `bin\smeasy.cmd`), `bin/smeasy.run` (Linux, macOS), `bin\smeasy.exe` (Windows), `java -jar bin/smeasy-boot.jar` | the connector files (`type` key) of `conf/` (else `~/.config/smeasy`), named after the file: `-config pdi` = `conf/pdi.properties`; without `-config`, `conf/default.properties` |
| Karaf | `feature:install smeasy-shell`, then `smeasy:<action> ...` | `Connector` services of `smeasy-osgi` (`etc/org.smeasy.<type>-<name>.cfg`), by `name`; database sources: `DataSource` services (pax-jdbc), by name |
| Java API | `new Shell().run(context, "data", ShellOptions.parse(...))` | any `Function<String, Connector>` |

On the command line every launcher starts `bin/smeasy-boot.jar`, which loads all the jars of 
`libs/` and its sub-folders (`optional`, `jdbc`, `remedy`, ...): a library is used when it 
is there. `SMEASY_OPTS` passes JVM options; `-Dsmeasy.boot.verbose=true` shows the jars loaded. 
Exit code 0 done, 1 error, 2 wrong usage.

In Karaf, put templates in single quotes so that the console does not expand them: 
`-D 'note=${S.number}'`. Excel files are not available in Karaf (Apache POI is not an 
OSGi bundle).

## Syntax

`<action> [arguments] [-key value | -flag] ...`: the action comes first, then arguments and 
options in any order. Flags (`-details`, `-total`, `-header`, `-force`, ...) take no value. 
`-D attr=value` (values to write) and`-Q attr=value` (criteria) are repeatable; options of 
a nested action carry the prefix `call.` (`-call.op create`, `-call.D parent=${S.$id}`). 
`help`, `help <action>` and `<action> -help` print the syntax and examples of every
option.

**Progress of a long command:** `-progress` prints a line every `-chunk` records 
(100 by default), as the loop indicator of [AREasy](https://github.com/stefandmn/AREasy): 
records read and processed, the outcomes, the errors, the time and the rate. It works with 
`data`, `import`, `export` and `flow` (a line per step, and the steps report
their own progress); `-progress.every <n>` sets another interval. The lines also go 
to the log (INFO), so there is no need of the debug level for a long migration.

```
smeasy data -config ar-dst -source ar-src -item "HPD:Help Desk" -match InstanceId -op merge -chunk 200 -progress

data HPD:Help Desk: 200 read, 199 processed (120 created, 79 updated), 1 error(s), 1m05s, 184/min
data HPD:Help Desk: 400 read, 398 processed (241 created, 157 updated), 2 error(s), 2m11s, 183/min
```

**Log levels of one command:** `-loglevel` changes the logs for this command only, over 
`conf/logging.properties` (command line) or the Karaf logging. A level for all of SMEasy, 
or parts and levels (a part is a package under `org.smeasy`, as in `logging.properties`):

```sh
smeasy count incident -config pdi -loglevel debug
smeasy search incident -config pdi -Q active=true -loglevel snow=debug,core.http=trace
karaf@root()> smeasy:count incident -config pdi -loglevel debug
```

In Karaf the level is set like `log:set` for the time of the command and put back after it;
meanwhile it applies to the whole Karaf (other sessions, other applications using SMEasy). 
In a job file `loglevel` is not applied: give it to `run` (`smeasy run migrate -loglevel debug`).

**Connector:** every action takes its connector with `-config <conn>` (job and flow files: 
the key `config`).
- **Command line:** `<conn>` names a connector file: `-config pdi` = `conf/pdi.properties` of 
  the distribution (the connector `pdi`), or a path: `-config /etc/smeasy/pdi.properties`. 
  The connectors are the files of `conf/` with a `type` key, named after the file (`list` 
  shows them); the templates are in `conf/templates/`.
- **Karaf:** `<conn>` is the `name` of a `Connector` service.
- **Left out:** the default connector, `default` (`conf/default.properties`), else the only 
  one known: `info`, `search incident -Q active=true`.
- The connector is never a positional argument: `count pdi incident` fails ("Too many 
  arguments"), write `count incident -config pdi`. A wrong name fails too (`-config pdl`: 
  unknown connector `pdl`).

**Which records:** `search`, `count`, `export` and `data` select the records in three ways:

| Option | What it is | Example |
|---|---|---|
| `-Q attr=value` | simple equalities, all must hold (repeatable) | `-Q active=true -Q priority=1` |
| `-where "<criteria>"` | criteria in pseudo-SQL, the same on every platform | `-where "'active' = true AND ('priority' = 1 OR 'priority' = 2)"` |
| `-q "<query>"` | the native query of the platform, as it is | `-q "active=true^priorityIN1,2"` (ServiceNow) |

`-Q` and `-where` can be given together (all must hold); `-q` is used alone.

The `-where` syntax, close to an AR qualification:
- **fields** in single quotes (`'Short Description'`), or without quotes when there is no space
  (`priority`); the system fields are the same on every platform: `'$id'`, `'$createdOn'`, 
  `'$createdBy'`, `'$modifiedOn'`,`'$modifiedBy'`;
- **values** in double quotes (`"Resolved"`), numbers, `true`, `false`, `NULL`; dates as
  `"2026-01-01 00:00:00"`; inside a value a double quote is `""` or `\"`, a backslash `\\`;
- **operators** `=  !=  <  <=  >  >=`, `LIKE "%text%"` (contains; `"text%"` starts with), 
  `IN (1, 2)`, `BETWEEN a AND b`, `IS NULL`, `IS NOT NULL`, and `NOT LIKE`, `NOT IN`;
- **logic** `AND`, `OR`, `NOT` and parentheses; AND before OR, as in SQL. Keywords in any case.

The same expression on the three platforms; only the fields and values are those of each one:

```sh
smeasy count incident -config pdi -where "'active' = true AND ('priority' = 1 OR 'priority' = 2) AND '\$createdOn' > \"2026-01-01 00:00:00\""

smeasy count "HPD:Help Desk" -config itsm -where "'Status' < \"Resolved\" AND ('Priority' = \"Critical\" OR 'Priority' = \"High\") AND '\$createdOn' > \"2026-01-01 00:00:00\""
```

In a job file no escaping is needed: 
`where = 'Status' < "Resolved" AND 'Priority' IN ("Critical", "High")`.
Add `-loglevel debug` to see the native query it gives. In `import` from a database, 
`-where` is the SQL condition of `-table` (see Sources of `import`).

Every action below except `list`, `run` and `flow` takes `-config <conn>` (the connector).

| Action | Purpose |
|---|---|
| `list` | known connectors and data sources |
| `version` | version of SMEasy (and build time), Java, system, SMEasy home, Karaf, connector types; also `smeasy -version` |
| `info [-details]` | product, version, build, database of the instance (ServiceNow: system properties and `xmlstats.do`; AR System: server information) |
| `describe <item>` | attributes of an item type |
| `read <item> <id>` | one item (`-select`, `-attachments`) |
| `search <item>` | page of items as a table (`-q`/`-Q`, `-select`, `-sort a,-b`, `-limit`, `-offset`, `-total`) |
| `count <item>` | number of matches |
| `data -item -op ...` | create / update / delete / merge (migrate) / validate, cursor (`-call`), migration (`-source`) |
| `import -file \| -source -call ...` | nested action per row of a file, URL, connector API (csv / tsv / txt / xml / json / xls / xlsx), database or Kafka topic (`-source`) |
| `export <item> -file` | matches to csv / tsv / json / xlsx |
| `attachment <item> <id>` | list, `-get <name> -file`, `-add <path>`, `-remove <name>` |
| `package list\|export ...` | packages of configuration changes: ServiceNow update sets, AR System packing lists (below) |
| `run <job.properties> ...` | job files (below) |
| `flow -steps a,b ...` | several actions in sequence, each step using the results of the previous ones (below) |

## Sources of data `import`

`import` reads rows from a source and runs a nested action for every row (usually `data`, 
which writes the row into a connector). The row is the variable `F`. Six kinds of sources:

| Source | Option | Configuration | Typical use |
|---|---|---|---|
| Local file | `-file users.csv` | none | Excel or CSV lists, exports of other tools |
| URL | `-file https://host/x.json` | none (anonymous GET) | files published by a web server |
| Connector API | `-file pdi:/api/now/table/...` | the connector (`conf/pdi.properties`) | data of a ServiceNow / AR instance through its REST API |
| Database | `-source oradb -sql "..."` | a source file `conf/oradb.properties` (`type = jdbc`) and the driver jar in `libs/jdbc` | Oracle GoldenGate targets, IBM DataStage staging tables, any JDBC database, read live |
| Kafka | `-source gg-users` | a source file `conf/gg-users.properties` (`type = kafka`) | change events of Oracle GoldenGate for Big Data, any JSON messages, read live |
| Another connector | `data -source test` (not `import`) | the connector (`conf/test.properties`) | migration between instances, record to record |

Every row of every source gives the same variables: `${F.Name}` (column by name), 
`${A}` / `${1}` (column by letter or number). The options of the nested action are the same 
whatever the source: `-call data -config pdi -item ... -op merge -match ... -D attr=${F.col}`. 
So a mapping written for a CSV file works unchanged on a database.

Options of every source:

| Option | Meaning |
|---|---|
| `-call <action>` | nested action per row (required); its options unprefixed or as `call.<option>` |
| `-when <jexl>` | condition on the row, e.g. `F.STATUS == 'A'` |
| `-limit <n>` | rows to process |
| `-force` | continue after an error (the error is printed, the row counted as failed) |
| `-sleep <ms>` | pause between rows |
| `-batch <n>` | rows between two saves of the position (database with `-state`, Kafka; default 500) |
| `-watch <s>` | read the source again every s seconds until stopped (Ctrl-C, SIGTERM); a summary per cycle with rows |

### Files, URLs and connector APIs (`-file`)

| Option | Meaning |
|---|---|
| `-file <location>` | a local file (`users.csv`, `~/data/a.xlsx`), a URL (`https://...`), or `<conn>:/path?query` |
| `-type <type>` | `csv`, `txt`, `tsv`, `xml`, `json`, `xls`, `xlsx`; default: extension of the name, else content type of the response |
| `-header` | the first row holds the column names (`${F.Name}`); XML and JSON always have names |
| `-separator <c>` | separator of text files (`,` for csv / txt, tab for tsv; `-separator ';'`, `-separator tab`) |
| `-charset <name>` | charset of text files (default UTF-8; a byte order mark is ignored) |
| `-sheet <name\|n>` | Excel sheet (default the first) |
| `-path <a.b>` | JSON: dotted path of the record array |
| `-skip <n>` | skip the first n data rows |

- **URL:** an anonymous GET that follows redirects (60 s timeout). For a protected API 
  use a connector API instead.
- **Connector API:** the GET is made through the connector, with its authentication, 
  TLS and retry; any HTTP connector (`snow`, `helix`). The response is read as JSON.

Formats:
- **CSV / TXT / TSV** (RFC 4180): quoted fields may hold separators, line breaks and doubled 
  quotes; read and write.
- **Excel** `xls`, `xlsx` (Apache POI, `libs/optional`; not in Karaf): cell texts as Excel 
  shows them; empty rows are ignored.
- **XML** (read): every child element of the root is a row; its attributes and the texts 
  of its child elements are the columns (`<row id="1"><name>Printer</name></row>` 
  gives `${F.id}`, `${F.name}`). The first row gives the header. DTDs and external entities 
  are not processed.
- **JSON** (read and write):
  - **Which array:** the records are the elements of an array, either the document itself, 
    the array at `-path a.b`, or else the first array of the root object (`result` of the 
    ServiceNow Table API, `entries` of the AR REST API).
  - **Nested values:** nested objects become dotted columns (`${F.assigned_to.value}`,
    `${F.values.Short Description}`), and arrays stay as JSON text.
  - **Header:** all the names, in order of appearance. The document is read in memory.

```sh
# CSV with a header, separator ';'
smeasy import -file users.csv -header -separator ';' -call data -config pdi -item sys_user -op merge -match user_name -D 'user_name=${F.login}' -D 'email=${F.mail}' -force -errorsout users-errors.txt

# Excel, second sheet, columns by letter, only the rows with a value in column C
smeasy import -file assets.xlsx -sheet 2 -skip 1 -when "F.C != ''" -call data -config pdi -item alm_hardware -op merge -match serial_number -D 'serial_number=${C}' -D 'display_name=${A}'

# XML published by a web server
smeasy import -file https://inventory.dhwsys005.internal/export/rooms.xml -call data -config pdi -item cmn_location -op merge -match name -D 'name=${F.name}' -D 'street=${F.address}'

# JSON of another API of the same instance: the open incidents, a task for each
smeasy import -file 'pdi:/api/now/table/incident?sysparm_query=active%3Dtrue&sysparm_fields=sys_id,number' -call data -config pdi -item incident_task -op create -D 'incident=${F.sys_id}' -D 'short_description=Check ${F.number}'
```

### Databases (`-source`, type `jdbc`)

Rows are read live from the database by a query: no export, no intermediate file. Use it for 
the tables replicated by Oracle GoldenGate, the staging tables written by IBM DataStage, 
or any table reachable over JDBC.

**1. Define the source.** A file in `conf/`, like a connector; the name is the file name. 
Template: `conf/templates/smeasy-jdbc.properties`.

```properties
# conf/oradb.properties  (chmod 600)
type       = jdbc
url        = jdbc:oracle:thin:@//dbhost:1521/HRPROD
username   = ${env:ORADB_USER}
password   = ${env:ORADB_PASSWORD}
# optional
fetch.size = 1000
timezone   = Europe/Bucharest
```

| Key | Meaning |
|---|---|
| `type` | `jdbc` (required) |
| `url` | JDBC URL: Oracle `jdbc:oracle:thin:@//<host>:1521/<service>`, SQL Server `jdbc:sqlserver://<host>:1433;databaseName=<db>`, PostgreSQL `jdbc:postgresql://<host>:5432/<db>`, MySQL `jdbc:mysql://<host>:3306/<db>`, DB2 `jdbc:db2://<host>:50000/<db>` |
| `username`, `password` | account; use a read-only account and `${env:...}` / `${sys:...}` references |
| `fetch.size` | rows per round trip (default 1000) |
| `timeout` | query timeout in seconds (default none) |
| `read.only` | open the connection read-only (default `true`) |
| `timezone` | zone of the dates stored without zone (default the zone of the JVM) |
| `driver.path` | folder of the driver jars (default `libs/jdbc` of the distribution) |
| `driver` | driver class, only for old drivers that do not register themselves |
| `state.path` | folder of the states (default `conf/state`) |
| `property.<key>` | a property given to the driver |

**2. The driver.** `libs/jdbc` of the distribution holds the drivers of Oracle (`ojdbc11`), 
SQL Server (`mssql-jdbc`), PostgreSQL and MySQL (`mysql-connector-j`), each under its own 
license (`THIRD-PARTY.txt`). For another database copy its driver jar there (e.g. IBM DB2 
`jcc-*.jar`, not delivered because of its license). `list` shows the sources with their type.

**3. Read.**

| Option | Meaning |
|---|---|
| `-source <name>` | the source: a name of `conf/`, or the path of a source file |
| `-sql <query>` | the query; named parameters `:name` are bound, never concatenated |
| `-table <t>` `-where <cond>` | short form: `SELECT * FROM t WHERE cond` |
| `-state <job>` | keep the position between runs in `conf/state/<job>.properties` (or a file path) |
| `-state.column <c>` | the column giving the position; bound as `:c` (case does not matter) |
| `-state.start <v>` | position of the first run, e.g. `0` or `1970-01-01 00:00:00` |
| `-window <n>` | run the query again from the last position every n rows, so that no cursor stays open for hours |

- **Columns:** `${F.<label>}`, with the labels the database gives (Oracle: upper case, 
  unless quoted aliases). Shape the data in the query: aliases, `LOWER(...)`, `CASE`, joins.
- **Values:** texts for the connector. Timestamps are converted to UTC as `yyyy-MM-dd HH:mm:ss` 
  (the internal format of ServiceNow), dates are `yyyy-MM-dd`, numbers have no exponent or 
  trailing zeros, booleans are `true` / `false`, binary values are Base64, `NULL` is no value. 
  The "zero dates" of MySQL / MariaDB (`0000-00-00 00:00:00`) are no  value.
- **Time zone:** `timezone` of the source applies to all its timestamps without zone. 
  Columns already stored in UTC (e.g. `post_date_gmt` of WordPress) need a source with 
  `timezone = UTC`: define a second source file on the same database, or convert in the query.
- **Parameters:** `:name` is the position of `-state.column`, else a variable of the shell, 
  e.g. of a flow (the options of the flow, `<step>.set.<var>`): `WHERE DEPT = :dept` 
  with `dept = IT` in the flow file.
- **Position:** the value of the state column of the last processed row is saved after every
  `-batch` rows and at the end, in a properties file written atomically. The next run binds 
  it, so it reads only what came after. Delivery is at-least-once: after a failure the rows 
  of the last batch are read again, and `-op merge` on a key makes that harmless. 
  Without `-force`, an error stops the import before the position of the failed batch is saved.
- **Windows:** with `-window`, the query must select the rows after the position, ordered by it:
  `WHERE SEQ > :seq ORDER BY SEQ`. A window that does not move the position is an error.
- **Live (`-watch <s>`):** the import runs again every s seconds and reads only what came after
  the position, until it is stopped. Ctrl-C or SIGTERM (a scheduler, `systemd`, `kill`) 
  stops it cleanly: the rows since the last saved position are read again at the next start. 
  Run it as a service of the operating system, one process per job.
- **Operation from the row:** `-op` is a template: 
  `-op '${= F.OP_TYPE == "D" ? "delete" : "merge"}'` deletes the target record of a delete 
  in the source, `skip` ignores a row.
- **Volume:** `-match.cache` reads the target records once, so each row costs at most one 
  request (none when  nothing changed: unchanged values are not sent).

Reading modes:

| Mode | Query | Deletes in the source |
|---|---|---|
| snapshot | `-table HR.EMPLOYEES` with `-op merge` | not seen |
| delta on a date | `WHERE LAST_UPDATE > :last_update ORDER BY LAST_UPDATE`, `-state.column LAST_UPDATE` | only with a soft-delete flag |
| change table | `WHERE SEQ > :seq ORDER BY SEQ`, a column `OP_TYPE` (I / U / D) | yes |

A change table is the best contract for live loads: Oracle GoldenGate fills it with Replicat in
`INSERTALLRECORDS` mode (one row per operation, with the operation type, the commit time and a
sequence), IBM DataStage writes staging rows with a batch number.

```sh
# snapshot of a table
smeasy import -source oradb -table HR.DEPARTMENTS -call data -config pdi -item cmn_department -op merge -match id -D 'id=${F.DEPT_CODE}' -D 'name=${F.DEPT_NAME}'

# delta: the rows changed since the last run
smeasy import -source oradb -sql "SELECT * FROM HR.EMPLOYEES WHERE LAST_UPDATE > :last_update ORDER BY LAST_UPDATE" -state employees -state.column LAST_UPDATE -state.start "1970-01-01 00:00:00" -call data -config pdi -item sys_user -op merge -match user_name -D 'user_name=${F.LOGIN}' -D 'email=${F.EMAIL}'

# change table of GoldenGate, in windows of 5000 rows; a delete in the source deactivates the user
smeasy import -source oradb -sql "SELECT * FROM HR.CDC_EMPLOYEES WHERE SEQ > :seq ORDER BY SEQ" -state users -state.column SEQ -state.start 0 -window 5000 -batch 500 -call data -config pdi -item sys_user -op merge -match user_name -match.cache -D 'user_name=${F.EMP_LOGIN}' -D 'email=${F.EMAIL}' -D "active=\${= F.OP_TYPE != 'D'}" -force -errorsout users-errors.txt

# live: every 60 seconds, the operation taken from the change table (a delete in the source deletes the CI)
smeasy import -source oradb -sql "SELECT * FROM CMDB.CDC_SERVERS WHERE SEQ > :seq ORDER BY SEQ" -state servers -state.column SEQ -state.start 0 -watch 60 -call data -config pdi -item cmdb_ci_server -op '${= F.OP_TYPE == "D" ? "delete" : "merge"}' -match name -match.cache -D 'name=${F.HOSTNAME}' -D 'ip_address=${F.IP}' -force -errorsout servers-errors.txt
```

The same import as a job file (`run users-sync.properties`), with references resolved to ids:

```properties
action            = import
source            = oradb
sql               = SELECT SEQ, OP_TYPE, EMP_LOGIN, FIRST_NAME, LAST_NAME, LOWER(EMAIL) AS EMAIL, DEPT_CODE, MANAGER_LOGIN, STATUS \
                      FROM HR.CDC_EMPLOYEES WHERE SEQ > :seq ORDER BY SEQ
state             = users
state.column      = SEQ
state.start       = 0
window            = 5000
watch             = 60
call              = data
config            = pdi
item              = sys_user
op                = merge
match             = user_name
match.cache       = true
D.user_name       = ${F.EMP_LOGIN}
D.first_name      = ${F.FIRST_NAME}
D.last_name       = ${F.LAST_NAME}
D.email           = ${F.EMAIL}
D.active          = ${= F.OP_TYPE != 'D' && F.STATUS == 'A'}
D.department      = ${= smeasy:lookup('pdi', 'cmn_department', 'id=' + F.DEPT_CODE, '$id')}
D.manager         = ${= F.MANAGER_LOGIN == null ? null : smeasy:lookup('pdi', 'sys_user', 'user_name=' + F.MANAGER_LOGIN, '$id')}
force             = true
errorsout         = users-errors.txt
```

Notes:
- With `-file`, `-source` is not read by `import`: it goes to the nested `data` (its source
  connector).
- Every `smeasy:lookup` is one request per row; for large loads, shape the keys in the query 
  when possible.
- **Karaf:** the database sources are the `DataSource` services of Karaf (pax-jdbc, 
  `etc/org.ops4j.datasource-<name>.cfg`), by their name: `smeasy:import -source hr ...`; 
  the states go to `data/smeasy/state`. See INSTALL.md, 4.4.

### Kafka topics (`-source`, type `kafka`)

The messages of Kafka topics, read live: typically the change events that Oracle GoldenGate 
for Big Data writes with its Kafka handler (JSON format), or any JSON messages. Each message 
is one row.

**1. Define the source.** A file in `conf/`, like a connector; the name is the file name. 
Template:`conf/templates/smeasy-kafka.properties`. 
The Kafka client is delivered in `libs/optional`.

```properties
# conf/gg-users.properties  (chmod 600)
type              = kafka
bootstrap.servers = broker1:9092,broker2:9092
group.id          = smeasy-users
topic             = gg.HR.USERS
format            = goldengate
# security, passed as they are to the Kafka client
security.protocol = SASL_SSL
sasl.mechanism    = SCRAM-SHA-512
sasl.jaas.config  = org.apache.kafka.common.security.scram.ScramLoginModule required username="${env:KAFKA_USER}" password="${env:KAFKA_PASSWORD}";
```

| Key | Meaning |
|---|---|
| `type` | `kafka` (required) |
| `bootstrap.servers` | brokers (required) |
| `group.id` | consumer group (required): it keeps the position; one group per import job |
| `topic` | one or several topics, separated by commas (`-topic` overrides it) |
| `format` | `goldengate` (default), `json` or `text` (below) |
| `idle.timeout` | seconds without a new message after which a read ends (default 5) |
| `start.timeout` | seconds to join the group and get partitions (default 60); then an error says what to check |
| `auto.offset.reset` | where a new group starts: `earliest` (default) or `latest` |
| any other key | given to the Kafka consumer as it is: `security.protocol`, `sasl.*`, `ssl.*`, `max.poll.records`, ... |

**2. The columns of a row:**

| Format | Columns |
|---|---|
| `goldengate` | the columns of `after` (of `before` for a delete), plus `$op` (`I`, `U`, `D`, `T`), `$table`, `$ts` (operation time), `$pos` |
| `json` | the fields of the message, nested objects with dotted names (`${F.user.login}`), arrays as JSON text |
| `text` | `$value`, the message as it is |
| always | `$topic`, `$partition`, `$offset`, `$key`, `$timestamp` (UTC) |

A message that is not valid JSON gives `$value` (its text) and `$error`; skip it with 
`-when "F.$error == null"` or let `data` fail on it with `-force -errorsout`. 
The header is the union of the names seen so far, so messages may have different columns; 
a column a message does not have is empty.

**3. Read.** `import -source <name>` reads the messages that are new for the consumer group, 
until no message arrives for `idle.timeout`; with `-watch <s>` it starts again every s seconds,
until stopped.

- **Position:** the offsets of the consumer group, committed after every `-batch` rows
  and at the end, never automatically. Delivery is at-least-once: after a failure or 
  a stop the messages since the last commit are read again, and `-op merge` on a key 
  makes that harmless.
- **Order and scale:** Kafka keeps the order within a partition; GoldenGate puts the 
  changes of one row (same key) in the same partition, so they arrive in order. 
  To share the load, run the same job in several processes with the same `group.id`: 
  Kafka gives each one a part of the partitions.
- **Updates of GoldenGate:** configure GoldenGate to write the full row in `after` 
  (all the columns, not only the changed ones), otherwise a missing column clears 
  the attribute it is mapped to. Or keep the current value:
  `-D "phone=\${= F.PHONE != null ? F.PHONE : T.phone}"`.
- **Compression:** gzip, lz4 and snappy are supported; for zstd add `zstd-jni-*.jar` 
  to `libs/optional`.
- **Avro** (with a schema registry) is not supported; use the JSON format of the 
  GoldenGate Kafka handler.

```sh
# the changes of the users, once: what is new for the group smeasy-users
smeasy import -source gg-users -call data -config pdi -item sys_user -op '${= F.$op == "D" ? "delete" : "merge"}' -match user_name -match.cache -D 'user_name=${F.LOGIN}' -D 'email=${F.EMAIL}' -force -errorsout users-errors.txt

# live: every 30 seconds; a delete in the source deactivates the user instead of deleting it
smeasy import -source gg-users -watch 30 -call data -config pdi -item sys_user -op merge -match user_name -match.cache  -D 'user_name=${F.LOGIN}' -D 'email=${F.EMAIL}' -D 'active=${= F.$op != "D"}' -force -errorsout users-errors.txt

# several tables in one topic: one row per message, routed with -when
smeasy import -source gg-hr -topic gg.HR.ALL -when 'F.$table == "HR.DEPARTMENTS"' -call data -config pdi  -item cmn_department -op merge -match id -D 'id=${F.DEPT_CODE}' -D 'name=${F.DEPT_NAME}'
```

As a job file (`run users-live.properties`):

```properties
action        = import
source        = gg-users
watch         = 30
call          = data
config        = pdi
item          = sys_user
op            = ${= F.$op == 'D' ? 'delete' : 'merge'}
match         = user_name
match.cache   = true
D.user_name   = ${F.LOGIN}
D.email       = ${F.EMAIL}
force         = true
errorsout     = users-errors.txt
```

Kafka sources run on the command line; in Karaf they are not available yet.

### Another connector (`data -source`)

Not an `import`: `data` reads the records of a source connector and writes them into the 
target connector, record to record, with the same `-D`, `-match` and `-op` options. 
See [`data` in detail](#data-in-detail).

```sh
smeasy data -config prod -item incident -source test -Q active=true -match correlation_id \
       -op merge -keys correlation_id -D 'correlation_id=${S.$id}' -force
```

### A new format

A new file format implements `org.smeasy.shell.sources.SourceFormat`, usually with a reader 
extending `AbstractReader`, which already handles the header, empty rows, `-skip` and 
`-limit`. Register it with `Sources.register(format)`, or list it in `META-INF/services/org.smeasy.shell.sources.SourceFormat` of a jar on the
command line class path. A reader with a position implements `SourceReader.commit()`, 
called after each batch.

## Variables and templates

Values of options are templates:

| Template | Value |
|---|---|
| `${S.attr}`, `${S.$id}` | source record of `data` (current cursor record) |
| `${T.attr}` | target record found by `-match` / `-match.q` (or the source record itself on the same connector and item) |
| `${A}`, `${1}`, `${F.Name}` | column of the current `import` row: letter, number, header name (`-header`) |
| `${= expression}` | JEXL expression, e.g. `${= S.priority == '1' ? 'urgent' : 'normal'}` |
| `NULL`, empty | no value (clears the attribute) |

A template made of one placeholder keeps the type of the value (a date stays a date). 
Records also expose `$createdOn`, `$createdBy`, `$modifiedOn`, `$modifiedBy`, `$display` 
(display key) and `$linked` (linked keys: `${S.$linked.instance}`). Names with spaces work: `${S.Short Description}` (JEXL: `S['Short Description']`).

**JEXL** (Apache Commons JEXL 3, `libs/optional`) is used by `${= ...}`, `-when` 
(condition on `S`, `T`, `F`) and `-transform` (script on the record to write `R`, e.g. 
`R.set('state', '2')`). Functions:
`smeasy:lookup(conn, item, query, attr)` (first match of a native query; `$id` for the id) 
and `smeasy:count(conn, item, query)`. Scripts are written by the operator and are not 
sandboxed.

**Named lookups** (as the `@[...]` lookups of [AREasy](https://github.com/stefandmn/AREasy)) 
in `data`: a lookup reads the first record of a native query once and keeps it as a variable, 
so that several of its fields are used with one search only. It runs once per call of `data` 
(per row of an `import`), or per source record when its query uses `S.`; a lookup may use the lookups defined before it.

| Option | Meaning |
|---|---|
| `-lookup.<key>.item <item>` | item type (form, table) to search |
| `-lookup.<key>.q <query>` | native query (templates and markers allowed) |
| `-lookup.<key>.config <conn>` | connector, by default the one of `-config` |
| `-lookup.<key>.select a,b` | fields to read (default: all) |
| `-lookup.<key>.cache` | the same query is searched once per command (many rows with the same values) |
| `-lookup.cache.size <n>` | results kept by `.cache`, shared by all the lookups of the command; when full, the least recently used one is dropped (default 1000) |
| `-lookup.<key>.required` | error when nothing is found (default: the values are empty) |
| (order) | a lookup may use the values of another one (`-lookup.tgt.q "name=${src.name}"`, `.when "src.name != null"`): it runs after it, for every record when the other one does; e.g. the name of a group read on the source, then the group of that name on the target |
| `-lookup.<key>.when <jexl>` | condition; when false there is no search and the values are empty, e.g. `S['Login_ID'] != null` |

The fields of the record are read by name or by field id: `${pct.$id}`, `${pct.179}`, 
`${pct.Product Name}`, in `-Q`, `-D`, `-match`, `-when` and `-transform` (`pct.179`).

**Markers** (as in AREasy), so that quotes need no escaping in `-q`, `-where`, `-match.q` and 
the lookup queries: `|field|` gives `'field'` and `||value||` gives `"value"` (a double quote 
of the value is doubled). Write `OR`, not `||`, for an OR.

```
smeasy import -file ProductCatalog.xls -header -config czrem4vr -call data -item "PCT:Product Catalog" -op update -lookup.pct.item "PCT:Product Catalog" -lookup.pct.cache -lookup.pct.q "|200000003| = ||${A}|| AND |200000004| = ||${B}|| AND |200000005| = ||${C}|| AND |7| = 1" -Q "1000000097=${pct.$id}" -D "300724400=${pct.179}"
```

## `data` in detail

1. **Source records** (`S`): none (one operation from the `-D` values), `-id`, or the matches 
   of `-q` / `-Q`; from the target connector or from `-source <conn>` (`-source.item`), read 
   in chunks (`-chunk`, default 100) by ascending id, so that updated records do not shift 
   the next chunks (native queries: ids first, then one read per record); `-limit`, `-select`,
   `-identifiedonly`.
2. **Target record** (`T`): the source record itself (same connector and item), or the one 
   found by `-match a,b` (values from `S`, or from `-D` without source) or `-match.q <query>`; 
   more than one match is an error unless `-firstmatch`. With `-match.cache`, the target 
   records are read once per command (per cycle of `import -watch`), with the attributes 
   of `-match`, of `-D` and of `-match.select a,b`, and found in memory: one request per 
   changed record instead of a search per record. The cache follows the records the command 
   creates, updates and deletes; changes made by others during the run are not seen (use it 
   for loads, not when other processes write the same records at the same time).
3. **Record to write** (`R`): `T`, or a new item; with another source connector/item the 
   source values are copied (writable attributes of the target only; `-nocopy` to disable; 
   `-DD "Assigned Group,1000000217"` leaves out some attributes, names or field ids, still 
   readable as `S.attr`, a `-D` of them wins, as in AREasy; a new record also keeps the 
   creator, creation time, modifier and modification time of the source, written by a 
   Remedy merge (fields 2, 3, 5, 6, as in AREasy); `-DD $createdOn` (or `3`; `$createdBy`, 
   `$modifiedOn`, `$modifiedBy`) leaves one out; `-attachments` copies the 
   attachments too, in the attachment field of the same name when the target has it, else 
   in a free one; a file already there with the same name and size is not sent again;
   `-attachments.map "Attachment 1=z2AF Work Log01,..."` puts the attachment of a
   source field in another target field, names or field ids, e.g. between two different 
   forms; Remedy and Helix only: ServiceNow has no attachment fields, a file with the same 
   name and size there is not added again); then the `-D`values and the `-transform` script.
   `-when` false skips the record.
4. **Operation**: `create` (skipped when `R` exists, unless `-updateifexists`), `update` 
   (only changed values: a `-D` value equal to the current one is not sent, a record without 
   changes is not written; `-createifnotexist`, with `-qvalues` the new record also gets the
   values of `-Q attr=value`, so they are not repeated in `-D`), `delete`, `skip` (nothing),
   `merge`/`migrate` (update `R` if it exists, else `connector.merge` on `-keys`, else create; 
   on Remedy the merge on `-keys` is one `mergeEntry` call, the server decides update or create, 
   with `-merge.type dupmerge|dupoverwrite|duperror|dupnewid` and 
   `-merge.options norequired,nopattern,noworkflow`, `-merge.multimatch nothing|first|all` for 
   several entries matching the keys; by default the `merge.*` settings of the connector file;
   `-keys $id` is the classic AR merge on the Request ID: the record keeps the Request ID of the
   source, or the one given with `-D $id=<id>` (also `-D 1=<id>` with `-keys 1`), so a record
   can be pushed with a Request ID of your choice; `-D $id` is refused with any other
   operation or keys, and never changes the id of an existing record),
   `validate` (prints `on`/`off` per source record, `-display on|off|all`, `-select` columns).
   Or `-call <action>`: a nested action per source record (cursor), which inherits 
   the options `data` does not use (`-config`, `-item`, `-force`) and gets its own `call.*` 
   options. `-op` is a template, so the operation can come from the record or the row: 
   `-op '${= F.OP_TYPE == "D" ? "delete" : "merge"}'`.
5. **Execution**: `-force` continues after errors; `-report` prints, `-dataout` / `-errorsout` 
   write a line per processed / failed record; `-sleep <ms>`; Ctrl-C in Karaf interrupts. 
   A summary ends every top-level run: `data: 120 record(s) read, 118 processed, 2 error(s), 4.512s`.

## Examples

```sh
# update by criteria, with a template from the source record
smeasy data -config pdi -item incident -op update -Q active=true -Q priority=5 -D urgency=3 -D "work_notes=Bulk change of ${S.number}" -report

# migrate between two instances: match on correlation_id, copy the values, merge
smeasy data -config prod -item incident -source test -Q active=true -match correlation_id -op merge -keys correlation_id -D 'correlation_id=${S.$id}' -force -errorsout errors.txt

# cursor: one child task per open incident
smeasy data -config pdi -item incident -Q active=true -call data -call.item incident_task -call.op create -call.D 'incident=${S.$id}' -call.D 'short_description=Check ${S.number}'

# import from Excel: users by login, with a lookup of the department id
smeasy import -file users.xlsx -header -call data -config pdi -item sys_user -op merge -match user_name -D 'user_name=${F.login}' -D 'email=${F.mail}' -D "department=\${= smeasy:lookup('pdi', 'cmn_department', 'name=' + F.dept, '\$id')}"

# export
smeasy export incident -config pdi -file open.xlsx -Q active=true -select number,short_description,priority
```

## Packages

`package` lists and exports the packages of configuration changes of a platform, as XML files to 
keep, review, compare or move with the tools of the corresponding platform. The first argument is
the operation.

| Platform | A package is | The export is |
|---|---|---|
| ServiceNow (`snow`) | an update set | the XML file of the platform, as "Export to XML" of the update set gives: a remote update set and its `sys_update_xml` records (the XML of every change) |
| AR System (`remedy`) | a packing list | one AR XML definition file with the definitions of the objects of the packing list (forms, active links, filters, escalations, menus, images, guides, applications, ...) and the packing list itself |
| BMC Helix (`helix`) | not available | - |

```sh
# the packages, all or those whose name contains a text
smeasy package list -config pdi
smeasy package list ATF -config pdi

# export one: by name (a name used twice is an error that lists the ids) or by id
smeasy package export "My changes" -config pdi -file mychanges.xml
smeasy package export 43f02403476413105ff744c0806d43d9 -config pdi -file raptor.xml
smeasy package export "SMEasy Changes" -config itsm -file smeasy-changes.xml

# ServiceNow: a scoped application as one update set ("Publish to Update Set")
smeasy package export x_acme_app -config pdi -file x_acme_app-1.1.0.xml -previous x_acme_app-1.0.0.xml
```

- **`list [<text>]`:** name, state, application and id (ServiceNow); the names (AR System).
- **`export <name|id> [-file <file>]`:** the default file is `<name>.xml` in the working 
  directory. The file is written completely or not at all. The summary gives the number 
  of objects exported.
- **ServiceNow:** the update set is read with the Table API (`sys_update_set`, 
  `sys_update_xml`), so the account needs to read these tables (admin). The file has 
  a new remote update set (state `loaded`, `remote_sys_id` = the exported update set) 
  and the records with new ids, linked to it only: it can be loaded on any instance with 
  "Import Update Set from XML", also on the one it comes from, without changing the original 
  update set. Child update sets of a batch are not included: export each one.
- **ServiceNow application:** a name that is no update set but the scope or sys_id of a 
  scoped application exports the application as one update set, as "Publish to Update Set" 
  of Studio gives it: one record per object, the current version the instance keeps of it 
  (`sys_update_version`). With `-previous <file>`, the update set of the previous release, 
  the objects of that release deleted since are exported as deletions; other deletions 
  (objects created and deleted during the development) are left out. Nothing is written on 
  the instance. The platform does not always refresh the version of an object: compare the 
  file with the source control of the application before a release.
- **AR System:** the export runs on the server (AR Java API, the `remedy` connector); 
  the file opens in Developer Studio (import of definitions).
- **No import:** SMEasy does not load packages into an instance. On ServiceNow the platform 
  does not allow it through its REST APIs; load the file with the tools of the platform 
  (Retrieved Update Sets > Import Update Set from XML, Developer Studio).
- In a job file: `action = package`, `operation = list|export`, `name = <name|id>`, `file = <file>`.

## Job files

A job file is a properties file (UTF-8) with `action` and the options of the action without 
the dash; pairs as `D.attr` / `Q.attr`, nested options as `call.op`; `description` is shown 
by the list. Options given to `run` override the file.

Jobs live in the **job folder**, next to the connectors, and are called by name, 
the same way everywhere:

| | Job folder | Run | List |
|---|---|---|---|
| Command line | `conf/jobs/` of the distribution | `smeasy run check` | `smeasy run` |
| Karaf | `<karaf>/etc/jobs/` | `smeasy:run check` | `smeasy:run` |

- **Name:** `run check` reads `check.properties` of the job folder (as with `-config pdi` 
  and `conf/pdi.properties`). A value with a folder is a path: 
  `run /opt/jobs/migrate.properties`; a relative path is relative to the current folder 
  on the command line and to `<karaf>` in Karaf.
- **One folder for both:** the system property `smeasy.jobs` sets the job folder 
  (command line: in `SMEASY_OPTS`, Karaf: in `etc/system.properties`), e.g. 
  `smeasy.jobs = /opt/smeasy/conf/jobs` in Karaf runs the jobs of the distribution. 
  The same file works in both, because connectors and sources have the same names.
- The distribution comes with `conf/jobs/check.properties`, a job that only reads 
  (the known connectors and the server information): `smeasy run check -config pdi`, 
  and with sample jobs for every connector type in `conf/jobs/samples/` (check, export, 
  import, bulk update, flow, migration), described in [SAMPLES.md](SAMPLES.md).

```sh
smeasy run                                    # the jobs of conf/jobs, with their action and description
smeasy run migrate -limit 10                  # conf/jobs/migrate.properties; -limit overrides the file
smeasy run /opt/jobs/migrate.properties       # a file elsewhere
```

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

**Several jobs in one file:** the key `jobs` lists them; the keys without a job prefix are 
shared by all the jobs, `<job>.<key>` belongs to one job and overrides a shared key 
(no dot in a job name, and not an option prefix as `D`, `Q`, `call`, `lookup`). 
`run file` runs all the jobs in the order of `jobs`; `run file:a,b` or `run file:*-2021`
runs those given by names or patterns (`*`, `?`). The list shows every job as `file:job`.

```properties
# conf/jobs/incident-worklog.properties
jobs             = upto-2020, 2021, delta
action           = data
config           = helixtest
source           = remedy
item             = HPD:WorkLog
op               = merge
keys             = $id
upto-2020.where  = |6| < ||01/01/2021 12:00:00 AM||
2021.where       = |6| >= ||01/01/2021 12:00:00 AM|| AND |6| < ||01/01/2022 12:00:00 AM||
delta.where      = |6| >= ||12/01/2026 12:00:00 AM||
```

```sh
smeasy run incident-worklog                   # upto-2020, 2021, delta
smeasy run incident-worklog:2021 -limit 10    # one job
```

**One after the other or at the same time:** the jobs of a file run one after the other 
(a failure stops the rest); with `-parallel` (or `parallel = true` in the file) they run 
at the same time, `-parallel.max <n>` at most n at a time, and a failed job does not stop 
the others (the failures are listed at the end). `-parallel false` on the command line 
turns it off for a file that sets it. It works for every connector type; a Remedy / 
Helix AR connector uses one AR session, so give it `sessions = <n>` (one per parallel job), 
else its calls wait for each other.

Every line of a job on the console starts with `[file:job]`, and the job ends with a 
line of its counters; in the log the thread is the job (`2026-12-05 13:27:33 
[incident-2021:helpdesk] INFO ...`, with `org.slf4j.simpleLogger.showThreadName = true`, 
the default of `conf/logging.properties`).

```sh
smeasy run incident-2021 -parallel            # helpdesk, worklog, associations at the same time
```

## Flows

A `flow` runs several actions one after the other, usually from a job file started with `run`. 
Every step names its action and options with the step name as prefix:
- **`<step>.when`:** a JEXL condition; the step is skipped when it is false.
- **`<step>.onerror`:** `stop` (default) or `continue` after a failure.
- **`<step>.set.<var>`:** a template evaluated before the step into a variable.

Options without a dot, including those given to `run`, are variables of all steps.

Every line of a step starts with `[step]`, between a line of start (`Step 2/3 prb: search`) 
and a line of end (`Step prb done: 3 read, 0 processed, 0 error(s), 1s`); a skipped step says 
so. In a job, the job comes first: `[fl] [prb] ...`. The table of the steps closes the flow.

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

Templates follow dotted paths: `${caller.first.$id}`, `${latest.items.0.number}`, 
`${server.version}`.

A first flow that only reads, safe to try on any instance: it shows the server, 
counts the active incidents, finds the latest one if there is any, and reads it by 
the id found in the previous step.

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

