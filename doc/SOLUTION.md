# SMEasy solution: architecture and design

SMEasy (Service Management Easy) is a Java library that gives one programming model for Service Management
platforms: **ServiceNow**, **BMC Helix ITSM** and **Remedy / AR System**. 

Current release is 1.0.3.

## Origins

SMEasy grew out of **[AREasy](https://github.com/stefandmn/AREasy)**, a runtime and API for BMC Remedy AR System. Several ideas carry over:
SMEasy is not a port. It starts again from a vendor-neutral API with:
- REST adapters for the cloud platforms;
- the AR Java API kept as one adapter among others;
- OSGi / Karaf as an optional runtime.

## Principles

- **Vendor-neutral API.** Application code uses `org.smeasy.core.api.*`; platform details stay in adapters.
- **Standalone first.** `SMEasy.connect(config)` works in any Java application. OSGi is optional and lives in one
  module only.
- **Few dependencies.** Core and adapters need the JDK, Jackson and the SLF4J API. The logging backend is chosen by
  the application.
- **Plain, readable code.** Java 17 with Java 8 style syntax, fluent mutable queries, records only for simple values,
  Javadoc on every public type and member.
- **Native details are kept.** Raw values are kept as read and converted lazily. Errors carry the native code and
  message of the platform.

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
        http["HTTP layer<br/>transport, retry, TLS, proxy, Basic / OAuth 2.0"]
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

- **Applications** use the core API directly. Bundles in Karaf get the connectors as OSGi services from
  `smeasy-osgi`, and operators work through `smeasy-shell`.
- **Adapters** implement the API behind the SPI; the core finds them by connector type. The REST adapters (`snow`,
  `helix`) share the HTTP layer of the core. `remedy` talks to the AR server through the BMC AR Java API.
- **The core** depends on no adapter and no OSGi package. The same jars work on a plain class path and as OSGi
  bundles.

In text form:

```
 Java applications             Karaf bundles                 operators (console, command line, job files)
        |                            |                                    |
        |                       smeasy-osgi                          smeasy-shell
        +----------------------------+------------------------------------+
                                     |
             smeasy-core:  API  |  SPI  |  HTTP layer (transport, retry, TLS, OAuth)
                                     |
           +-------------------------+-------------------------+
           |                         |                         |
      smeasy-snow               smeasy-helix              smeasy-remedy
           |                         |                         |
    ServiceNow REST          Helix AR REST / SSO        AR System (AR Java API)
```

## Modules

| Jar | Packages | Role |
|---|---|---|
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
smeasy-remedy  <- smeasy-core, BMC AR Java API (provided by the application, never redistributed)
smeasy-osgi    <- smeasy-core, OSGi framework and Config Admin API
smeasy-shell   <- smeasy-core; optional: Karaf shell API, Apache Commons JEXL, Apache POI
```

Every jar is an OSGi bundle. The core exports all its packages, an adapter exports only `org.smeasy.<type>`, and the
`impl` packages are never exported. The core never depends on an adapter.

## Core API

### Connector

`Connector` is the entry point to one platform instance. It is thread-safe, created once from a `ConnectorConfig`,
and closed when no longer needed.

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

Finding nothing is not an error: `read` returns `null`, `search` an empty page. Misusing the API throws
`IllegalStateException`.

### CoreItem

`CoreItem` is a record of a table (ServiceNow) or a form (AR System):
- **Name:** the item type, i.e. the table or form name.
- **System fields:** typed members `id`, `createdOn`, `createdBy`, `modifiedOn`, `modifiedBy`, `version`
  (ServiceNow) and `actualType`. `exists()` is true only when the id came from the server; `setId()` only sets a
  lookup key.
- **Attributes:** values by name. Each attribute keeps the raw value as read, an optional display value and a
  `modified` flag set by the public setter. Values loaded from the server do not set the flag, so `update` writes
  only what the application changed. Typed getters (`getInstant`, `getDecimal`, `getLong`, `getCurrency`, ...)
  convert on demand.
- **Attachments:** `AttachmentAttribute`s, kept apart from the attributes. `addAttachment(file, content)` and
  `removeAttachment(...)`, with the content read lazily.
- **Keys (optional):**
  - `getDisplayKey()` is the human readable key (`INC0010001`);
  - `getLinkedKeys()` are identifiers used to link items, for example AR `instance` (field 179) and `record`
    (field 379).

  The keys point to ordinary attributes. They are read with `ItemQuery.withKeys()`, or for every item when the
  connector configures them (`keys.display`, `keys.linked`). Each adapter finds the fields from the metadata (the
  ServiceNow dictionary display field; AR field ids), so no configuration per table is needed.
- **Thin operations.** The item also offers short forms that prepare a query and delegate to the connector: `create`,
  `read`, `readFirst`, `update`, `save`, `merge`, `delete`, `search` and `count`, each taking a `Connector`.

Two ways to create an item: `connector.newItem(type)` (validates the type, pre-populates the attributes) and
`CoreItem.of(type)` (no metadata, no network).

### Queries

- **`ItemQuery`:** fluent and mutable. It holds the type, the criteria or a native query (encoded query, AR
  qualification), the selected attributes (default: all), the sorts, the offset and limit (default 100, with a
  maximum per connector), plus `withTotal()`, `withDisplayValues()`, `withAttachments()` and `withKeys()`.
- **`Criteria`:** `eq`, `neq`, `in`, `like`, `startsWith`, `gt`, `ge`, `lt`, `le`, `between`, `isEmpty`,
  `isNotEmpty`, `and`, `or`, `not`. Each adapter translates them into its native query language.
- **`SysAttr`:** reserved names for the system fields in criteria and sorts: `$id`, `$createdOn`, `$createdBy`,
  `$modifiedOn`, `$modifiedBy`.
- **Sorting** always ends with the id as tie-breaker, so paging is stable.

### Metadata

- **`ItemType`:** name, label, hierarchy (ServiceNow table inheritance) and attribute definitions.
- **`AttributeDefinition`:** name, label, `AttributeType`, native type, size, mandatory, read-only, reference
  target and options (`EnumSpec`).
- **`AttributeType` values:** `TEXT`, `INTEGER`, `DECIMAL`, `BOOLEAN`, `DATE`, `TIME`, `DATETIME`, `DURATION`,
  `REFERENCE`, `LIST`, `CURRENCY`, `JOURNAL`, `ATTACHMENT`, `UNKNOWN`.

### Configuration

`ConnectorConfig` (a record with a builder) is read from a properties file, a map or an OSGi dictionary through
`ConfigMapper`. Values can reference secrets: `${env:NAME}`, `${sys:NAME}`.

| Keys | Meaning |
|---|---|
| `type`, `name`, `url` | adapter, instance name, base URL (`arsys://server:port` for `remedy`) |
| `auth.type` | `basic`, `oauth_client_credentials`, `oauth_password` |
| `username`, `password`, `client.id`, `client.secret`, `token.url`, `scope` | credentials |
| `timeout.seconds`, `page.size`, `page.max` | call timeout, default and maximum page size |
| `retry.max.attempts`, `retry.initial.backoff.ms`, `retry.multiplier` | retry of safe calls (1 disables it) |
| `tls.truststore`, `tls.truststore.password`, `tls.protocols` | TLS |
| `proxy.type`, `proxy.host`, `proxy.port`, `proxy.username`, `proxy.password` | proxy |
| `keys.display`, `keys.display.<type>`, `keys.linked` | item keys |
| other keys | adapter settings (e.g. `language` for ServiceNow, `auth.string` for AR) |

Templates for the three adapters are in `res/config`.

### Errors

Every exception is unchecked and derives from `SMEasyException`. Each one carries `ErrorDetails`: connector type and
name, operation, item type, HTTP status, and the native code, message and detail.

| Category | Exceptions |
|---|---|
| Not found | `ItemNotFoundException`, `ItemTypeNotFoundException` |
| Rejected | `ValidationException` (field errors: mandatory, policy, ...), `ConflictException`, `AccessDeniedException`, `AuthenticationException`, `NotSupportedException`, `ConversionException` |
| Transient | `ConnectivityException`, `ConnectorTimeoutException`, `RateLimitException`, `ServerException` (some) |
| Other | `PartialFailureException` (item written, attachment failed), `ConnectorConfigException` |

A call is retried only if the error is retryable and the operation is safe to repeat. A create is never retried.

## HTTP layer

`org.smeasy.core.http` holds the shared HTTP layer of the REST adapters:
- **`HttpConnector`:** base class of the REST adapters. It holds the transport, the error mapping and
  `invoke(InvokeRequest)` for platform APIs that are not covered by the item operations.
- **`HttpTransport`:** built on `java.net.http`. It adds timeouts, retry with backoff, TLS and proxy, and maps errors
  through an `HttpErrorMapper`.
- **Authentication** (`auth` package):
  - Basic;
  - OAuth 2.0 client credentials and password grant, with a token cache (`TokenStore`, which can be shared) and
    renewal on 401;
  - Bearer tokens from any `TokenProvider`.

Extension points are in `org.smeasy.core.spi`: `ConnectorProvider` (found with `ServiceLoader`), `AuthProvider`,
`TokenProvider`, `TokenStore`, `SecretResolver`, `ItemTypeLoader` and `QueryTranslator`.

## Adapters

| | ServiceNow (`snow`) | BMC Helix (`helix`) | Remedy (`remedy`) |
|---|---|---|---|
| API | Table and Attachment REST APIs | AR REST API (`/api/arsys/v1`) | AR Java API (RPC) |
| Authentication | Basic, OAuth 2.0 | AR-JWT (user / password), OAuth 2.0 (Helix SSO) | AR user / password |
| Item type / id | table / `sys_id` | form / Request ID (field 1) | form / Request ID (field 1) |
| Metadata | `sys_db_object`, `sys_dictionary`, `sys_choice` | `/api/arsys/v1.0/fields/{form}` | `getListFieldObjects` |
| Count, total | `X-Total-Count` | paging through the ids | match count of the server |
| Attachments | Attachment API | attachment fields | attachment fields |
| Server information | system properties, `xmlstats.do` | AR configuration form | `getServerInfo` |
| Status | verified on a developer instance | written from the public documentation | tested against the AR Java API classes |

- **`helix` and `remedy`** give the same items for the same form, so an application can move between the REST and
  the RPC access.
- **`merge` and `updateIf`** are not atomic on these platforms: a search, then a write, then a check.
- **BMC jars for `remedy`:** the AR Java API is proprietary and is not part of SMEasy. The build compiles
  `smeasy-remedy` only when the jars are in `libs/remedy`; applications provide them at run time.

## OSGi and Karaf

`smeasy-osgi` adds OSGi support with a classic `BundleActivator`, without Declarative Services:
- **Adapter discovery:** an extender tracks the adapter bundles and reads their `ConnectorProvider` registration.
- **One factory per connector type:** a `ManagedServiceFactory` with PID `org.smeasy.<type>`.
- **Connectors from configuration:** each Config Admin configuration (Karaf: `etc/org.smeasy.<type>-<name>.cfg`)
  becomes a `Connector` service with the properties `name`, `type` and `smeasy.pid`. It is replaced when the
  configuration changes and closed when the configuration is deleted.

The build produces `conf/karaf/features.xml` and `conf/karaf/smeasy-<version>.kar` in the distribution. The kar holds the SMEasy and Jackson bundles,
so no Maven repository is needed. Install it with `kar:install`, then `feature:install smeasy-snow` (or
`smeasy-helix`, `smeasy-remedy`, `smeasy-shell`). The steps are in [INSTALL.md](INSTALL.md).

## Shell

`smeasy-shell` runs data commands on any connector: `list`, `info`, `describe`, `read`, `search`, `count`,
`data` (create / update / delete / merge / validate, cursor, migration between instances), `import` (files, URLs,
connector APIs), `export`, `attachment`, `run` (job files), `flow` (several steps sharing their results) and `help`.

The same actions run in three ways:
- from the Karaf console (`smeasy:<action>`);
- from the command line (`bin/smeasy`, `java -jar smeasy-cli.jar`, `bin/smeasy.run` on Linux / macOS, `bin/smeasy.exe` on
  Windows);
- from Java (`new Shell().run(...)`).

Conditions and transformations use Apache Commons JEXL; Excel files use Apache POI. See [SHELL.md](SHELL.md).

## Build and distribution

The build uses Apache Ant (`build.xml`) and needs no Maven.

| Target | Result |
|---|---|
| `3.0.Bin` | all module jars (one target per jar: `2.1.Core-JAR` ... `2.6.Shell-JAR`), OSGi manifests by bnd |
| `3.1.Bin-CLI` | the command line in one file: `smeasy-cli.jar`, `bin/smeasy.exe` (Windows console executable, Launch4j, built on any OS) and `bin/smeasy.run` (Linux and macOS, shell script + jar) |
| `4.0.Test` | unit tests (JUnit 5), including an embedded Felix framework |
| `4.2.Test-Contract` | contract suite on a live instance (`-Dcontract.config=<file>`) |
| `5.0.Docs` | javadoc (`5.1.Docs-Javadoc`) and the manuals `docs/INSTALL.pdf`, `SHELL.pdf`, `SOLUTION.pdf` from `doc/*.md` (`5.2.Docs-Man`: commonmark and Mermaid, printed by a headless Chrome / Chromium; PDFs skipped without it) |
| `6.0.Dist` | distribution in `.out/dist/smeasy` and the archive `.out/smeasy-<version>.zip` |
| `7.0.Deploy` | local deployment of the command line in `deployment.path` of `build.properties` (builds only) |

Library folders:

| Folder | Content |
|---|---|
| `libs` | runtime libraries |
| `libs/optional` | shell libraries |
| `libs/osgi` | compile-only OSGi and Karaf APIs |
| `libs/tools` | build and test tools |
| `libs/remedy` | BMC jars, never committed or distributed |

Licenses of the distributed libraries are listed in `THIRD-PARTY.txt`.
