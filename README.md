# SMEasy

SMEasy is a vendor-neutral Java library for Service Management platforms. One API (`Connector`, `CoreItem`,
`ItemQuery`) works on **ServiceNow**, **BMC Helix ITSM** and **Remedy / AR System**. It runs standalone, in Spring or Camel applications, and inside Apache Karaf (OSGi). A shell runs data commands on any connector, from the Karaf console or from the command line.

SMEasy grew out of **[AREasy](https://github.com/stefandmn/AREasy)** - a runtime and API for BMC Remedy AR System, and extends its ideas 
to the cloud Service Management platforms (ServiceNow and BMC Helix) with a vendor-neutral API, replacing 
the builtin container with an OSGi model, but also keeping also the standalone and compact runtime, 
to be able to run/initiate easy and in a simple manner tasks thats needs to be reflected to the operational
data layer in target service management system.

Version: 1.0.2 · Java 17 · Runtime dependencies: Jackson and the SLF4J API only.

## Modules

| Jar | Content |
|---|---|
| `smeasy-core` | public API (`org.smeasy.core.api.*`), SPI, HTTP transport (retry, TLS, proxy, Basic and OAuth 2.0), JSON |
| `smeasy-snow` | ServiceNow adapter (Table and Attachment APIs), connector type `snow` |
| `smeasy-helix` | BMC Helix / AR System adapter over the AR REST API (AR-JWT or OAuth 2.0 with Helix SSO), type `helix` |
| `smeasy-remedy` | Remedy / AR System adapter over the AR Java API (on-premise), type `remedy`; needs the BMC jars |
| `smeasy-osgi` | optional: connectors as OSGi services from Config Admin (`etc/org.smeasy.<type>-<name>.cfg`) |
| `smeasy-shell` | optional: data commands (`smeasy:*` in Karaf, `bin/smeasy` on the command line, job files) |

Every jar is also an OSGi bundle.

## Quick start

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

The same code works with `type("helix")` (item = form name, attribute = field name) and `type("remedy")`.

A connector can also be read from a properties file (secrets as `${env:NAME}` / `${sys:NAME}`):

```java
Connector connector = SMEasy.connect(ConfigMapper.fromProperties(Path.of("demo-pdi.properties")));
```

Configuration templates for the three connectors are in [`res/config`](res/config).

## Karaf

```
kar:install file:/path/to/smeasy-1.0.2.kar
feature:install smeasy-snow smeasy-shell              (smeasy-helix, smeasy-remedy)
```

Then add one `etc/org.smeasy.<type>-<name>.cfg` per connector. Each connector is registered as an OSGi service
`org.smeasy.core.api.Connector` with the property `name`. The features file is `res/karaf/features.xml`.

## Shell

```sh
bin/smeasy list
bin/smeasy info pdi -details
bin/smeasy search pdi incident -Q active=true -select number,short_description
bin/smeasy data -conn pdi -item incident -op update -Q priority=5 -D urgency=3 -report
bin/smeasy import -file users.xlsx -header -call data -conn pdi -item sys_user -op merge -match user_name -D 'user_name=${F.login}'
bin/smeasy export pdi incident -file open.csv -Q active=true
```

The same commands run in Karaf as `smeasy:<action>`. See [`doc/SHELL.md`](doc/SHELL.md).

The shell is also available as a single jar, with no class path to set up:

```sh
java -jar smeasy-cli.jar -config pdi info pdi                    (conf/pdi.properties)
bin/smeasy.run info pdi                                         (Linux, macOS; conf/default.properties)
bin\smeasy.exe -config C:\smeasy\pdi.properties info pdi        (Windows)
```

The jar holds the SMEasy jars and the libraries, including JEXL and Apache POI. The BMC AR Java API 
for `remedy` is included only in local builds that have it in `libs/remedy`, for testing purposes: 
such a jar must not be published, because the BMC jars are proprietary. Otherwise put them next to 
the jar as `remedy/arapi.jar` and `remedy/log4j.jar`.

## Build

Apache Ant, from the project root:

```sh
ant 0.Clean 6.0.Dist     # jars, command line, docs, distribution in .out/dist/smeasy + .out/smeasy-<version>.zip
ant 3.0.Bin              # jars only (one target per jar: 2.1.Core-JAR ... 2.6.Shell-JAR)
ant 3.1.Bin-CLI          # smeasy-cli.jar, bin/smeasy.exe (Windows, Launch4j), bin/smeasy.run (Linux / macOS)
ant 4.0.Test             # unit tests
ant 4.2.Test-Contract -Dcontract.config=<private connector file>   # contract suite on a live instance
ant 5.0.Docs             # javadoc (5.1.Docs-Javadoc) and docs/INSTALL.pdf, SHELL.pdf, SOLUTION.pdf (5.2.Docs-Man)
ant 7.0.Deploy           # local deployment of the command line in deployment.path (build.properties)
```

Libraries:
- `libs` holds the runtime libraries (Jackson, SLF4J API).
- `libs/optional` holds the optional shell libraries: Apache Commons JEXL, Apache POI, slf4j-simple.
- `libs/tools` holds the build tools: JUnit, bnd, Felix, Ant-Contrib, Launch4j, commonmark and Mermaid (PDF manuals).
- `libs/remedy` receives the BMC AR Java API jars, which are not part of the project (see
  [`libs/remedy/README.txt`](libs/remedy/README.txt)). Without them, `smeasy-remedy` is skipped.

## Status

| Adapter | Verification |
|---|---|
| `snow` | verified on a ServiceNow developer instance (contract suite 21/21, shell writes, server information) |
| `helix` | written from the public AR REST documentation; to verify on a server |
| `remedy` | unit-tested against the AR Java API classes; to verify on a server |

## Documentation

- [`doc/SOLUTION.md`](doc/SOLUTION.md): architecture and design, the API, the adapters, OSGi / Karaf, build
- [`doc/INSTALL.md`](doc/INSTALL.md): installation, command line, deployment in Apache Karaf
- [`doc/SHELL.md`](doc/SHELL.md): shell commands, job files and flows

The distribution also has them as PDF in `docs/`.
- [`changelog.txt`](changelog.txt)

## License

GNU Lesser General Public License, version 2.1 or (at your option) any later version; see [`LICENSE.txt`](LICENSE.txt).
Third-party libraries of the distribution and their licenses: [`THIRD-PARTY.txt`](THIRD-PARTY.txt).
