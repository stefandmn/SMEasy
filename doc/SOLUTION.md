# SMEasy Architecture and Design

**[SMEasy](https://github.com/stefandmn/SMEasy)** is a Java library, an Integration Runtime
and a smooth CLI that gives one programming model for Service Management platforms like
**ServiceNow**, **BMC Helix** and **BMC Remedy** - becoming a vendor-neutral integration 
layer, exposing a complete set of processes to manipulate operational data. 

**SMEasy** could run as a standalone container, in Spring or Camel applications, and also as a 
Karaf bundle, deployed in Apache Karaf runtime instances.

> **Plenty of ready-to-use samples** for ServiceNow, Helix and Remedy are included 
> in the OOTB distribution: data checks, data exports, data imports, bulk updates, daily flows 
> and data migrations (within the same platform or between different platforms - Helix2Snow, 
> Snow2Helix - for different entities like incidents, people, CMDB).
> For more details, check [`doc/SAMPLES.md`](doc/SAMPLES.md) and `conf/jobs/samples/` files 
> from your local distribution.

Current release is 1.3.3.

## Origins

**SMEasy** grew out of **[AREasy](https://github.com/stefandmn/AREasy)**, a runtime and API for BMC Remedy AR System. 
SMEasy reimplemented the entire container logic, simplifying the set of commands (keeping 
only the most productive ones), and makeing it vendor-neutral API with:
- REST adapters for the cloud platforms;
- the AR Java API kept as one adapter among others;
- OSGi / Karaf as an optional runtime.

## Principles

- **Vendor-neutral API.** Application code uses `org.smeasy.core.api.*`; platform details 
  stay in adapters.
- **Standalone first.** `SMEasy.connect(config)` works in any Java application. OSGi is 
  optional and lives in one module only.
- **Few dependencies.** Core and adapters need the JDK, Jackson and the SLF4J API. 
  The logging backend is chosen by the application.
- **Native details are kept.** Raw values are kept as read and converted lazily. 
  Errors carry the native code and message of the platform.

## Layers

```mermaid
flowchart TB
    subgraph consumers["Consumers"]
        direction LR
        app["Java applications<br/>plain Java, Spring, Quarkus, Camel"]
        karaf["Apache Karaf bundles<br/>Blueprint, DS, OSGi services"]
        cli["Operators<br/>Karaf console, smeasy / smeasy.run / smeasy.exe, job files"]
    end

    subgraph optional["Optional runtime modules"]
        direction LR
        osgi["smeasy-osgi<br/>Config Admin -> Connector services"]
        shell["smeasy-shell<br/>actions, flows, import / export"]
    end

    subgraph core["smeasy-core"]
        direction LR
        api["API<br/>Connector, CoreItem, ItemQuery, Criteria, ItemType"]
        spi["SPI<br/>ConnectorProvider, AuthProvider, TokenStore, SecretResolver"]
        http["HTTP layer<br/>transport, retry, TLS, proxy, Basic / OAuth2"]
    end

    subgraph adapters["Adapters"]
        direction LR
        snow["smeasy-snow<br/>type snow"]
        helix["smeasy-helix<br/>type helix"]
        remedy["smeasy-remedy<br/>type remedy"]
    end

    subgraph platforms["Platforms"]
        direction LR
        sn["ServiceNow<br/>Table / Attachment REST API"]
        hx["BMC Helix ITSM<br/>AR REST API, Helix SSO"]
        ar["Remedy / AR System<br/>AR Java API (RPC)"]
    end

    app --> api
    karaf --> osgi
    cli --> shell
    osgi --> api
    shell --> api
    api --- spi
    spi --- http
    snow --> http
    helix --> http
    remedy --> spi
    snow --> sn
    helix --> hx
    remedy --> ar
```

- **Applications** use the core API directly. Bundles in Karaf get the connectors as OSGi 
  services from `smeasy-osgi`, and operators work through `smeasy-shell`.
- **Adapters** implement the API behind the SPI; the core finds them by connector type. 
  The REST adapters (`snow`,`helix`) share the HTTP layer of the core. `remedy` talks to 
  the AR server through the BMC AR Java API.
- **The Core** depends on no adapter and no OSGi package. The same jars work on a plain 
  class path and as OSGi bundles.

## Modules

| Jar | Packages | Role |
|---|---|---|
| `smeasy-boot` | `org.smeasy.boot.*` | Bootloader for standalone conatiner (cloned from AREasy) |
| `smeasy-core` | `org.smeasy.core.*` | API, SPI, HTTP transport, authentication, JSON |
| `smeasy-snow` | `org.smeasy.snow[.impl]` | ServiceNow adapter, connector type `snow` |
| `smeasy-helix` | `org.smeasy.helix[.impl]` | BMC Helix / AR System over the AR REST API, type `helix` |
| `smeasy-remedy` | `org.smeasy.remedy[.impl]` | Remedy / AR System over the AR Java API (on-premise), type `remedy` |
| `smeasy-osgi` | `org.smeasy.osgi` | optional: connectors as OSGi services from Config Admin |
| `smeasy-shell` | `org.smeasy.shell[.*]` | optional: data commands (Karaf console, command line, job files) |

```
smeasy-core    <- JDK, Jackson, SLF4J API
smeasy-snow    <- smeasy-core
smeasy-helix   <- smeasy-core
smeasy-remedy  <- smeasy-core, BMC AR Java API (included for testing and demo only; applications use their own)
smeasy-osgi    <- smeasy-core, OSGi framework and Config Admin API
smeasy-shell   <- smeasy-core; optional: Karaf shell API, Apache Commons JEXL, Apache POI
```

Every jar is an OSGi bundle. The core exports all its packages, an adapter exports only 
`org.smeasy.<type>`, and the `impl` packages are never exported. The core never depends 
on an adapter.

## Core API

### Connector

`Connector` is the entry point to one platform instance. It is thread-safe, 
created once from a `ConnectorConfig`, and closed when no longer needed.

| Operation | Semantics |
|---|---|
| `newItem(type)` | new item with all attributes of the type, empty (loads and caches the metadata) |
| `describe(type)` | `ItemType`: attributes, types, sizes, mandatory / read-only flags, options |
| `read(type, id)` / `read(query, id)` | one item, `null` if it does not exist |
| `search(query)` | `ItemPage`: one page, optional total |
| `stream(query)` | all matches, pages fetched lazily |
| `count(query)` | number of matches |
| `create(item)` | writes the values, returns the item as stored (id and system fields filled in); never retried |
| `update(item)` | writes only the modified attributes |
| `save(item)` | `create` or `update`, by the presence of an id |
| `merge(item, keys...)` | update the item matching the key attributes, else create it |
| `updateIf(item, condition)` | update only if the item still matches a condition |
| `delete(type, id)` / `delete(item)` | removes the item |
| `info()` | `SMEasy.ServerInfo`: product, version, build, database, native details |

Finding nothing is not an error: `read` returns `null`, `search` an empty page. 
Misusing the API throws `IllegalStateException`.

### CoreItem

`CoreItem` is a record of a table (ServiceNow) or a form (AR System):
- **Name:** the item type, i.e. the table or form name.
- **System fields:** typed members `id`, `createdOn`, `createdBy`, `modifiedOn`, 
  `modifiedBy`, `version` (ServiceNow) and `actualType`. `exists()` is true only 
  when the id came from the server; `setId()` only sets a lookup key.
- **Attributes:** values by name. Each attribute keeps the raw value as read, 
  an optional display value and a `modified` flag set by the public setter. 
  Values loaded from the server do not set the flag, so `update` writes
  only what the application changed. Typed getters (`getInstant`, `getDecimal`, 
  `getLong`, `getCurrency`, ...) convert on demand.
- **Attachments:** `AttachmentAttribute`s, kept apart from the attributes. 
  `addAttachment(file, content)` and `removeAttachment(...)`, with the content read lazily.
- **Keys (optional):**
  - `getDisplayKey()` is the human readable key (`INC0010001`);
  - `getLinkedKeys()` are identifiers used to link items, for example AR `instance` 
    (field 179) and `record` (field 379).

  The keys point to ordinary attributes. They are read with `ItemQuery.withKeys()`, 
  or for every item when the connector configures them (`keys.display`, `keys.linked`). 
  Each adapter finds the fields from the metadata (the ServiceNow dictionary display 
  field; AR field ids), so no configuration per table is needed.
- **Thin operations.** The item also offers short forms that prepare a query and delegate 
  to the connector: `create`, `read`, `readFirst`, `update`, `save`, `merge`, `delete`, 
  `search` and `count`, each taking a `Connector`.

Two ways to create an item: `connector.newItem(type)` (validates the type, pre-populates 
the attributes) and `CoreItem.of(type)` (no metadata, no network).

### Queries

- **`ItemQuery`:** fluent and mutable. It holds the type, the criteria or a native query 
  (encoded query, AR qualification), the selected attributes (default: all), the sorts, 
  the offset and limit (default 100, with a maximum per connector), plus `withTotal()`,
  `withDisplayValues()`, `withAttachments()` and `withKeys()`.
- **`Criteria`:** `eq`, `neq`, `in`, `like`, `startsWith`, `gt`, `ge`, `lt`, `le`, 
  `between`, `isEmpty`, `isNotEmpty`, `and`, `or`, `not`. 
  Each adapter translates them into its native query language.
- **`Criteria.parse(text)`:** the same criteria written as text, in a pseudo-SQL 
  close to an AR qualification, so one expression works on every platform:
  `'active' = true AND ('priority' = 1 OR 'priority' = 2) AND '$createdOn' > "2026-01-01 00:00:00"`.
- **`SysAttr`:** reserved names for the system fields in criteria and sorts: 
  `$id`, `$createdOn`, `$createdBy`, `$modifiedOn`, `$modifiedBy`.
- **Sorting** always ends with the id as tie-breaker, so paging is stable.

### Metadata

- **`ItemType`:** name, label, hierarchy (ServiceNow table inheritance) and 
  attribute definitions.
- **`AttributeDefinition`:** name, label, `AttributeType`, native type, size, mandatory, 
  read-only, reference target and options (`EnumSpec`).
- **`AttributeType` values:** `TEXT`, `INTEGER`, `DECIMAL`, `BOOLEAN`, `DATE`, `TIME`, 
  `DATETIME`, `DURATION`, `REFERENCE`, `LIST`, `CURRENCY`, `JOURNAL`, `ATTACHMENT`, 
  `UNKNOWN`.

### Configuration

`ConnectorConfig` (a record with a builder) is read from a properties file, a map or an OSGi 
dictionary through `ConfigMapper`. Values can reference secrets: `${env:NAME}`, `${sys:NAME}`.

| Keys | Meaning |
|---|---|
| `type`, `name`, `url` | adapter, instance name, base URL (`arsys://server:port` for `remedy`) |
| `auth.type` | `basic`, `oauth_client_credentials`, `oauth_password`, or `none` (no `Authorization` header: public endpoints only) |
| `username`, `password`, `client.id`, `client.secret`, `token.url`, `scope` | credentials |
| `timeout.seconds`, `page.size`, `page.max` | call timeout, default and maximum page size |
| `retry.max.attempts`, `retry.initial.backoff.ms`, `retry.multiplier` | retry of safe calls (1 disables it) |
| `tls.truststore`, `tls.truststore.password`, `tls.protocols`, `tls.certificates` | TLS (`tls.certificates`: PEM trusted besides the trust store or the JVM authorities) |
| `proxy.type`, `proxy.host`, `proxy.port`, `proxy.username`, `proxy.password` | proxy |
| `keys.display`, `keys.display.<type>`, `keys.linked` | item keys |
| other keys | adapter settings (e.g. `language` for ServiceNow, `auth.string` for AR) |

Templates for the three adapters (and the database source `smeasy-jdbc.properties`) are in `res/conf` (source repo) and `conf/templates` (distro).

### Errors

Every exception is unchecked and derives from `SMEasyException`. 
Each one carries `ErrorDetails`: connector type and  name, operation, item type, 
HTTP status, and the native code, message and detail.

| Category | Exceptions |
|---|---|
| Not found | `ItemNotFoundException`, `ItemTypeNotFoundException` |
| Rejected | `ValidationException` (field errors: mandatory, policy, ...), `ConflictException`, `AccessDeniedException`, `AuthenticationException`, `NotSupportedException`, `ConversionException` |
| Transient | `ConnectivityException`, `ConnectorTimeoutException`, `RateLimitException`, `ServerException` (some) |
| Other | `PartialFailureException` (item written, attachment failed), `ConnectorConfigException` |

A call is retried only if the error is retryable and the operation is safe to repeat. 
A create is never retried.

## HTTP layer

`org.smeasy.core.http` holds the shared HTTP layer of the REST adapters:
- **`HttpConnector`:** base class of the REST adapters. It holds the transport, the error mapping and
  `invoke(InvokeRequest)` for platform APIs that are not covered by the item operations.
- **`HttpTransport`:** built on `java.net.http`. It adds timeouts, retry with backoff, TLS and proxy, and maps errors
  through an `HttpErrorMapper`.
- **Authentication** (`auth` package):
  - Basic;
  - OAuth2 client credentials and password grant, with a token cache 
    (`TokenStore`, which can be shared) and renewal on 401;
  - Bearer tokens from any `TokenProvider`.

Extension points are in `org.smeasy.core.spi`: `ConnectorProvider` 
(found with `ServiceLoader`), `AuthProvider`, `TokenProvider`, `TokenStore`, 
`SecretResolver`, `ItemTypeLoader` and `QueryTranslator`.

## Adapters

| | ServiceNow (`snow`) | BMC Helix (`helix`) | Remedy (`remedy`) |
|---|---|---|---|
| API | Table and Attachment REST APIs | AR REST API (`/api/arsys/v1`) | AR Java API (RPC) |
| Authentication | Basic, OAuth2 | AR-JWT (user / password), OAuth 2.0 (Helix SSO) | AR user / password |
| Item type / id | table / `sys_id` | form / Request ID (field 1) | form / Request ID (field 1) |
| Metadata | `sys_db_object`, `sys_dictionary`, `sys_choice` | `/api/arsys/v1.0/fields/{form}` | `getListFieldObjects` |
| Count, total | `X-Total-Count` | paging through the ids | match count of the server |
| Attachments | Attachment API | attachment fields | attachment fields |
| Server information | system properties, `xmlstats.do` | AR configuration form | `getServerInfo` |
| Status | verified on a developer instance | written from the public documentation | tested against the AR Java API classes |

- **`helix` and `remedy`** give the same items for the same form, so an application can move 
  between the REST and the RPC access.
- **`merge` and `updateIf`** are not atomic on these platforms: a search, then a write, 
  then a check.
- **BMC jars for `remedy`:** the AR Java API is proprietary BMC software. It is in
  `libs/remedy` and in the distribution **for testing and demonstration purposes only**, 
  not as a release distribution of BMC software; applications use the jars of their own 
  licensed AR System installation.

## OSGi and Karaf

`smeasy-osgi` adds OSGi support with a classic `BundleActivator`, without Declarative Services:
- **Adapter discovery:** an extender tracks the adapter bundles and reads their `ConnectorProvider` registration.
- **One factory per connector type:** a `ManagedServiceFactory` with PID `org.smeasy.<type>`.
- **Connectors from configuration:** each Config Admin configuration 
  (Karaf: `etc/org.smeasy.<type>-<name>.cfg`) becomes a `Connector` service 
  with the properties `name`, `type` and `smeasy.pid`. It is replaced when the
  configuration changes and closed when the configuration is deleted.

The build produces `conf/karaf/features.xml` and `conf/karaf/smeasy-<version>.kar` 
in the distribution. The kar holds the SMEasy and Jackson bundles, so no Maven 
repository is needed. Install it with `kar:install`, then 
`feature:install smeasy-snow` (or `smeasy-helix`, `smeasy-remedy`, `smeasy-shell`). 
The steps are in [INSTALL.md](INSTALL.md).

## Shell

`smeasy-shell` runs data commands on any connector: `list`, `info`, `describe`, `read`, 
`search`, `count`, `data` (create / update / delete / merge / validate, cursor, 
migration between instances), `import` (files, URLs, connector APIs, databases), 
`export`, `attachment`, `run` (job files), `flow` (several steps sharing their results) 
and `help`.

The same actions run in three ways:
- from the Karaf console (`smeasy:<action>`);
- from the command line (`bin/smeasy`, `bin/smeasy.run` on Linux / macOS, `bin/smeasy.exe` 
  on Windows);
- from Java (`new Shell().run(...)`).

Conditions and transformations use Apache Commons JEXL and Excel file transformations 
use Apache POI libraries. See [SHELL.md](SHELL.md).

### Data Import

`import` shell command loads data into a connector (for example ServiceNow) in three steps: 
it **reads** rows from a source, **maps** each row to the attributes of the target, 
and **writes** it with `data` shell command. Only the first step depends on
the **source**, the mapping and the write are the same for all.

```mermaid
flowchart LR
    file["File<br/>csv, xlsx, xml, json"] --> rows
    url["URL<br/>https://..."] --> rows
    api["Connector API<br/>pdi:/api/now/table/..."] --> rows
    db["Database (JDBC)<br/>Oracle, SQL Server,<br/>PostgreSQL, MySQL"] --> rows
    kafka["Kafka topics<br/>GoldenGate events, JSON"] --> rows
    rows["rows<br/>${F.column}"] --> map["mapping<br/>-D attr=${F.col}<br/>-match key"]
    map --> data["data<br/>create / update /<br/>merge / delete"]
    data --> sn[("ServiceNow,<br/>Helix, Remedy")]
    data -. "position saved<br/>(database: conf/state,<br/>Kafka: group offsets)" .-> state[("position")]
```

| Source | How it is given | What it is for |
|---|---|---|
| File | `-file users.xlsx` | lists and exports: csv, tsv, txt, xml, json, xls, xlsx |
| URL | `-file https://host/rooms.xml` | files published by a web server |
| Connector API | `-file pdi:/api/now/table/...` | data of an instance, with the connector's authentication |
| Database | `-source oradb -sql "SELECT ..."` | live data: Oracle GoldenGate targets, IBM DataStage staging tables, any JDBC database |
| Kafka | `-source gg-users` | live change events: Oracle GoldenGate for Big Data (Kafka handler, JSON), any JSON messages |
| Another connector | `data -source test` | migration between two instances, record to record |

A database source is a file in `conf/`, like a connector file (`conf/oradb.properties`, 
where `type = jdbc`, URL and account for connectivity); the drivers included in the 
distributions are Oracle, SQL Server, PostgreSQL and MySQL, and are kept in `libs/jdbc`. 

With `-state`, the import remembers the last row it processed, so the next run reads 
only the new rows; with `-watch` it keeps running and reads the new rows every few seconds. 
In Karaf the database sources are the `DataSource` services of the container (pax-jdbc), 
named like the data source.

A Kafka source is a file in `conf/` too (`conf/gg-users.properties`, where `type = kafka`, 
the brokers, the consumer group and the topic); the Kafka client is in `libs/optional`. 
Each message is a row: for GoldenGate the columns of the changed row plus the operation 
(`$op`: I, U, D). The consumer group keeps the position, so each run reads only
the new messages, and several processes of the same group share the partitions.

Few examples:

```sh
# 1. an Excel file: users by login
smeasy import -file users.xlsx -header -call data -config pdi -item sys_user -op merge -match user_name -D 'user_name=${F.login}' -D 'email=${F.mail}'

# 2. a database table, once
smeasy import -source oradb -table HR.DEPARTMENTS -call data -config pdi -item cmn_department -op merge -match id -D 'id=${F.DEPT_CODE}' -D 'name=${F.DEPT_NAME}'

# 3. live: the changes written by GoldenGate, every 60 seconds; a delete in the source deletes the record
smeasy import -source oradb -sql "SELECT * FROM HR.CDC_USERS WHERE SEQ > :seq ORDER BY SEQ" -state users -state.column SEQ -state.start 0 -watch 60 -call data -config pdi -item sys_user -op '${= F.OP_TYPE == "D" ? "delete" : "merge"}' -match user_name -match.cache -D 'user_name=${F.LOGIN}' -D 'email=${F.EMAIL}'

# 4. live from Kafka: the GoldenGate events of the users, every 30 seconds
smeasy import -source gg-users -watch 30 -call data -config pdi -item sys_user -op '${= F.$op == "D" ? "delete" : "merge"}' -match user_name -match.cache -D 'user_name=${F.LOGIN}' -D 'email=${F.EMAIL}'
```

The position/cursor is saved after each batch of rows, only once they are written; 
after a failure or a stop the last batch is read again, and `merge` on a key makes 
that harmless (nothing is created twice). 
For large volumes, `-match.cache` reads the target records once and unchanged values 
are never sent. All the options and more examples are in [SHELL.md](SHELL.md), 
"Sources of `import`".


### Packages

`package` works with the packages of configuration changes of a platform: it lists them 
and exports one to an XML file, to keep, review, compare or move it with the tools 
of the platform. SMEasy does not import packages.

| Platform | Package | Export |
|---|---|---|
| ServiceNow | update set | the XML of "Export to XML": a remote update set and its `sys_update_xml` records, read with the Table API |
| AR System (`remedy`) | packing list | one AR XML definition file: the objects of the packing list and the packing list itself (AR Java API) |
| BMC Helix | - | not available yet (to verify on a Helix server) |

A connector offers it by implementing `org.smeasy.core.spi.PackageSupport` (`packages(filter)`,
`exportPackage(name, out)`) besides `Connector`; the shell action only calls this interface.

```sh
smeasy package list -config pdi

smeasy package export "My changes" -config pdi -file mychanges.xml
```

## Mapping and Scripting

A mapping says which value from source corresponds to each attribute fom the target. 
In SMEasy it is possible with the options of `data` (on the command line or in a job file).

For computed valued, in [AREasy](https://github.com/stefandmn/AREasy) was used **Apache Velocity** - a template language 
engine, where the attributes were exported into a Velocity context and a template
(`$var`, `#if ... #end`) produced the text to write. **SMEasy** replaced it 
**Apache JEXL** - a lightweight Java library that lets applications to run dynamic 
evaluation of expressions and scripts at runtime, so the process was simplified 
as it is described below:

| Need | AREasy | SMEasy |
|---|---|---|
| copy a value | Velocity template `$login` | placeholder `${F.login}` (no engine, built in) |
| compute a value | Velocity directives (`#if`, `#set`) | **Apache Commons JEXL 3** expression `${= ...}` |
| condition | Velocity / Java code | JEXL condition `-when` |
| change the record | Velocity transformation | JEXL script `-transform` |

So JEXL is an **expression** language, not a text template. A value keeps its type 
(a date stays a date, a number stays a number), conditions return a boolean, 
and a script can change the record before it is written. 

This library is used by `ShellScripts` internal class processor, providing 
placeholders `${= ...}` in the data context, conditions `-when` and transformations `-transform`.

### How a value is resolved

```mermaid
flowchart LR
    row["source row / record<br/>F, S"] --> tpl{"-D attr=..."}
    tgt["target record found<br/>by -match: T"] --> tpl
    tpl -- "${F.login}" --> copy["value copied as is"]
    tpl -- "${= expression}" --> jexl["JEXL evaluates it"]
    tpl -- "text ${F.a} text" --> join["texts joined"]
    copy --> R["record to write: R"]
    jexl --> R
    join --> R
    R --> tr["-transform script<br/>(optional)"] --> write["create / update /<br/>merge / delete"]
```

Variables:

| Variable | Content |
|---|---|
| `F` | the current row of `import`: `${F.LOGIN}` (column name), `${A}` (letter), `${1}` (number) |
| `S` | the source record of `data` (cursor or migration): `${S.number}`, `${S.$id}` |
| `T` | the target record found by `-match`: `${T.email}` (empty when it does not exist yet) |
| `R` | the record about to be written, in `-transform` scripts |
| step names | in a flow, the results of the previous steps: `${caller.first.$id}` |

Records also expose `$id`, `$createdOn`, `$modifiedOn`, `$display` (display key) and 
`$linked` (linked keys).

Forms of a value:

| Form | Result | Example |
|---|---|---|
| plain text | the text | `-D state=2` |
| one placeholder | the value, with its type | `-D email=${F.EMAIL}` |
| text with placeholders | one text | `-D 'short_description=Printer ${F.ROOM} down'` |
| `${= expression}` | the result of the JEXL expression | `-D "active=\${= F.STATUS == 'A'}"` |
| `NULL` or empty | no value (clears the attribute) | `-D manager=NULL` |

Functions available in expressions (namespace `smeasy`):
- `smeasy:lookup(connector, item, query, attribute)`: an attribute of the first record 
  found, e.g. the id of a reference (`'$id'`);
- `smeasy:count(connector, item, query)`: the number of matches.

### Examples

```sh
# copy and compute
-D 'user_name=${F.LOGIN}'                                     # copy
-D 'name=${F.FIRST_NAME} ${F.LAST_NAME}'                      # join texts
-D "active=\${= F.STATUS == 'A'}"                             # condition -> true / false
-D "priority=\${= F.SEVERITY == 'HIGH' ? '1' : (F.SEVERITY == 'MEDIUM' ? '2' : '3')}"   # choice value

# a reference: business value -> id of the record in the target
-D "department=\${= smeasy:lookup('pdi', 'cmn_department', 'id=' + F.DEPT_CODE, '\$id')}"

# keep the current value when the source has none
-D "phone=\${= F.PHONE != null ? F.PHONE : T.phone}"

# operation from the row, and a condition on the row
-op '${= F.OP_TYPE == "D" ? "delete" : "merge"}' -when "F.COUNTRY == 'RO'"

# a script on the record to write
-transform "if (R.get('state') == '7') { R.set('close_code', 'Solved (Permanently)'); R.set('close_notes', 'Closed by migration'); }"
```

The same mapping as a job file, where no shell quoting is needed:

```properties
action        = import
source        = oradb
table         = HR.EMPLOYEES
call          = data
config        = pdi
item          = sys_user
op            = merge
match         = user_name
D.user_name   = ${F.LOGIN}
D.name        = ${F.FIRST_NAME} ${F.LAST_NAME}
D.active      = ${= F.STATUS == 'A'}
D.department  = ${= smeasy:lookup('pdi', 'cmn_department', 'id=' + F.DEPT_CODE, '$id')}
when          = F.COUNTRY == 'RO'
```

_Notes_:
- Choice fields take the internal value (`1`, not `Critical`); `describe <item>` lists them.
- Each `smeasy:lookup` is one request per row; shape the keys in the source query when possible.
- In the Karaf console put templates in single quotes, so that the console does not expand `${...}`.
- On the command line, put templates in single quotes, or escape `$` inside double quotes 
  (`\${= ...}`), so that the shell does not expand them; job files need no quoting.
- Scripts are written by the operator and are not sandboxed: they may call Java classes. 
  Do not run job files from untrusted sources.
