# SMEasy

**SMEasy** is a vendor-neutral Java library for Service Management platforms, one single API 
(`Connector`, `CoreItem`,`ItemQuery`) works on **ServiceNow**, **BMC Helix** and also for 
**Remedy / AR System**. It runs standalone, in Spring or Camel applications, and it is special 
designed to run over Apache Karaf (OSGi). In addition, the project exposes a shell component 
which is able to run data commands on any connector, from the Karaf console or from the command line 
using the standalone distribution.


> **Plenty of ready-to-use samples** for ServiceNow, Helix and Remedy are included
> in the OOTB distribution: data checks, data exports, data imports, bulk updates, daily flows
> and data migrations (within the same platform or between different platforms - Helix2Snow,
> Snow2Helix - for different entities like incidents, people, CMDB).
> For more details, check [`doc/SAMPLES.md`](doc/SAMPLES.md) and `conf/jobs/samples/` files.


**SMEasy** grew out of **[AREasy](https://github.com/stefandmn/AREasy)** - a runtime and API for 
BMC Remedy AR System, and extends its ideas to the cloud Service Management platforms 
(ServiceNow and BMC Helix) with a vendor-neutral API, replacing AREasy builtin container 
with an OSGi model, but also keeping also the standalone and compact runtime for standalone 
and simple integrations, to be able to run/initiate easy and in a simple manner tasks thats 
needs to be reflected to the operational data layer (only) in target service management system.

Version: 1.3.3 · Java 17 · Runtime dependencies: Jackson and the SLF4J API only.

## Modules

| Jar | Content |
|-----------------|---|
| `smeasy-boot` | bootloader to dynamically load the jars from `libs/` |
| `smeasy-core` | public API (`org.smeasy.core.api.*`), SPI, HTTP transport (retry, TLS, proxy, Basic and OAuth 2.0), JSON |
| `smeasy-snow` | ServiceNow adapter (Table and Attachment APIs), connector type `snow` |
| `smeasy-helix` | BMC Helix / AR System adapter over the AR REST API (AR-JWT or OAuth 2.0 with Helix SSO), type `helix` |
| `smeasy-remedy` | Remedy / AR System adapter over the AR Java API (on-premise), type `remedy`; needs the BMC jars |
| `smeasy-osgi` | optional: connectors as OSGi services from Config Admin (`etc/org.smeasy.<type>-<name>.cfg`) |
| `smeasy-shell` | optional: data commands (`smeasy:*` in Karaf, `bin/smeasy` on the command line, job files) |

Every jar is also an OSGi bundle.

## Quick start about API

```java
ConnectorConfig config = ConnectorConfig.builder()
        .name("pdi").type("snow").url("https://<instance>.service-now.com")
        .auth(AuthConfig.basic(user, password))
        .build();

try (Connector connector = SMEasy.connect(config))       // the adapter is found by its type (ServiceLoader)
{
    CoreItem incident = connector.newItem("incident")
            .set("short_description", "Printer down")
            .set("urgency", 2);
    connector.create(incident);                           // id and system fields are filled in

    ItemPage<CoreItem> open = connector.search(ItemQuery.of("incident")
            .where(Criteria.eq("active", true))
            .select("number", "short_description")
            .orderByDesc("sys_created_on")
            .limit(20));

    SMEasy.ServerInfo info = connector.info();            // product, version, build, database
}
```

The same code works with `type("helix")` (item = form name, attribute = field name) 
and `type("remedy")`.

A connector can also be read from a properties file (secrets as `${env:NAME}` / `${sys:NAME}`):

```java
Connector connector = SMEasy.connect(ConfigMapper.fromProperties(Path.of("demo-pdi.properties")));
```

Configuration templates of the connectors and of the database sources are in [`res/conf`](res/conf) (`conf/templates/` in the distribution).


## Karaf Deployment

```
kar:install file:/path/to/smeasy-1.2.0.kar
feature:install smeasy-snow smeasy-shell  
```
Additionally, you can include optional packages `smeasy-helix`, `smeasy-remedy`

Then add one `etc/org.smeasy.<type>-<name>.cfg` per connector. Each connector is registered as an 
OSGi service `org.smeasy.core.api.Connector` with the property `name`. The kar and the features 
file are in `conf/karaf/` of the distribution (source: `res/karaf/features.xml`).


## Shell Usage

Every command takes its connector with `-config` (e.g. `-config pdi` which is 
`conf/pdi.properties`) of the distribution (the connector `pdi`), 
`-config /etc/smeasy/pdi.properties` a file elsewhere; 
without `-config` is the default configuration file which is `conf/default.properties`. 
After the action, arguments and options come in any order.

```sh
bin/smeasy list
bin/smeasy info                                       # conf/default.properties
bin/smeasy info -config pdi -details
bin/smeasy search incident -config pdi -Q active=true -select number,short_description
bin/smeasy data -config pdi -item incident -op update -Q priority=5 -D urgency=3 -report
bin/smeasy import -file users.xlsx -header -call data -config pdi -item sys_user -op merge -match user_name -D 'user_name=${F.login}'
bin/smeasy export incident -config pdi -file open.csv -Q active=true
bin/smeasy package export "My changes" -config pdi -file mychanges.xml   # update set / packing list to XML
bin/smeasy import -source oradb -sql "SELECT * FROM HR.CDC_USERS WHERE SEQ > :seq ORDER BY SEQ" -state users -state.column SEQ -state.start 0 -call data -config pdi -item sys_user -op merge -match user_name -D 'user_name=${F.LOGIN}'
```

`import` reads files (csv, tsv, xml, json, xls, xlsx), URLs, connector APIs and 
databases (`-source`, a `conf/<name>.properties` with `type = jdbc`; drivers 
of Oracle, SQL Server, PostgreSQL and MySQL in `libs/jdbc`) and Kafka topics 
(`type = kafka`, e.g. GoldenGate change events), live and with a saved position.

All the launchers start the same small bootstrap, `bin/smeasy-boot.jar`. It loads every jar 
it finds in `libs/` and its sub-folders, so a library is used just by being there: add a 
JDBC driver in `libs/jdbc` and it works.

```sh
bin/smeasy info -config pdi                                   # Linux, macOS (bin\smeasy.cmd on Windows)
bin/smeasy.run info                                           # Linux, macOS, one executable file
bin\smeasy.exe info -config C:\smeasy\pdi.properties          # Windows; a connector file given by path
java -jar bin/smeasy-boot.jar list                            # any OS
```

See [`doc/INSTALL.md`](doc/INSTALL.md), section 3, for the connector files.

> **Disclaimer:** the BMC AR Java API (in `libs/remedy`) is
> proprietary software of BMC, included **for testing and demonstration purposes only**. This is not a release
> distribution of BMC software and it is not covered by the SMEasy license; for any other use, take the jars of your
> own licensed AR System installation.

All shell commands run in also Karaf as `smeasy:<action>`. See [`doc/SHELL.md`](doc/SHELL.md).

## Build Configuration

Build process is driven by Apache Ant, from the project root, see below the main targets:

```sh
ant 0.Clean 6.0.Dist     # jars, command line, docs, distribution in .out/dist/smeasy + .out/smeasy-<version>.zip
ant 3.0.Bin              # jars only (one target per jar: 2.1.Core-JAR ... 2.6.Shell-JAR)
ant 3.1.Bin-Boot         # bin/smeasy-boot.jar (bootstrap), bin/smeasy.exe (Windows, Launch4j), bin/smeasy.run (Linux / macOS)
ant 5.0.Docs             # javadoc (5.1.Docs-Javadoc) and docs/INSTALL.pdf, SHELL.pdf, SAMPLES.pdf, SOLUTION.pdf (5.2.Docs-Man)
ant 7.0.Deploy           # local deployment in deployment.path (build.properties): the jars (built), plus the CLI binaries
                         # and the docs when built before (e.g. ant 3.1.Bin-Boot 5.0.Docs 7.0.Deploy)
```

Just to have smooth build, there is an optional file `build.properties` 
(should be only local in root folder but not in git), and it should contain 2 parameters: 
   - `chrome.path` = browser printing the PDF manuals, and
   - `deployment.path` = folder of `7.0.Deploy` - where your local distribution is going 
      to be tested and deployed.

### Used Libraries and Dependencies:
- `libs` holds the runtime libraries (Jackson, SLF4J API).
- `libs/osgi` holds the OSGi and Karaf APIs used to compile `smeasy-osgi` and the Karaf 
   commands of `smeasy-shell` (provided by Karaf at runtime, not distributed).
- `libs/optional` holds the optional shell libraries: Apache Commons JEXL, Apache POI, 
   the Kafka client (with lz4 and snappy), slf4j-simple.
- `libs/tools` holds the build tools: JUnit, bnd, Felix, Ant-Contrib, Launch4j, 
   commonmark and Mermaid (PDF manuals), H2 (database of the tests).
- `libs/jdbc` holds the JDBC drivers of the database sources of `import -source` 
   (Oracle, SQL Server, PostgreSQL, MySQL; each under its own license, 
   see `THIRD-PARTY.txt`), distributed in `libs/jdbc`.
- `libs/remedy` holds the BMC AR Java API and log4j 1.2, for testing and demo purposes 
   only (see the disclaimer in [`libs/remedy/README.txt`](libs/remedy/README.txt)); distributed in 
   `libs/remedy`. Without them, `smeasy-remedy` is skipped.


## Documentation

- [`doc/SOLUTION.md`](doc/SOLUTION.md): architecture and design, the API, the adapters, OSGi / Karaf
- [`doc/INSTALL.md`](doc/INSTALL.md): installation, command line, deployment in Apache Karaf
- [`doc/SHELL.md`](doc/SHELL.md): shell commands, job files and flows
- [`doc/SAMPLES.md`](doc/SAMPLES.md): sample jobs and command lines (`conf/jobs/samples`)

- [`changelog.txt`](changelog.txt)

## License

GNU Lesser General Public License, version 2.1 or (at your option) any later version; 
see [`LICENSE.txt`](LICENSE.txt).
Third-party libraries of the distribution and their licenses: [`THIRD-PARTY.txt`](THIRD-PARTY.txt).
