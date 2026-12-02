# SMEasy Installation and Deployment

The distribution is the starting point for every way of using SMEasy.

```
smeasy/
├── bin/                smeasy, smeasy.cmd               command line launchers (use libs/)
│                       smeasy.run                       Linux / macOS executable, one file
│                       smeasy.exe                       Windows console executable, one file
├── conf/               default.properties               default connector of the command line
│   ├── templates/      smeasy-snow.properties, ...      connector templates, smeasy-jdbc / smeasy-kafka.properties (data sources)
│   ├── state/          <job>.properties                 positions of the database imports (created when used)
│   └── karaf/          features.xml, smeasy-<v>.kar     Karaf delivery
├── libs/               smeasy-*.jar, jackson-*, slf4j-api
│   ├── optional/       JEXL, Apache POI, Kafka client, slf4j-simple, log4j-to-slf4j (shell only)
│   └── jdbc/           JDBC drivers of the data sources: Oracle, SQL Server, PostgreSQL, MySQL (add others)
├── smeasy-cli.jar      the command line in one jar (java -jar)
├── docs/               INSTALL.pdf, SHELL.pdf, SOLUTION.pdf, api/ (javadoc)
├── LICENSE.txt, THIRD-PARTY.txt, README.md, changelog.txt
```

Requirements:
- Java 17 or later.
- For Karaf: Apache Karaf 4.4.x. The features were verified and fully tested on Karaf 4.4.6.
- For the `remedy` adapter: the AR Java API of BMC (`arapi*.jar`) and log4j 1.2. The distribution includes them in
  `libs/remedy` **for testing and demonstration purposes only** (proprietary BMC software, not a release
  distribution, not covered by the SMEasy license); for any other use, replace them with the jars of your own
  licensed AR System installation.

## 1. Connector configuration

Every connector is described by a properties file with the same keys everywhere: as a standalone file, in Karaf, or
in Java. Start from a template in `conf/templates/` (`smeasy-snow.properties`, `smeasy-helix.properties`,
`smeasy-remedy.properties`):

```properties
type      = snow
url       = https://<instance>.service-now.com
auth.type = basic
username  = ${env:SMEASY_SNOW_USER} 
password  = ${env:SMEASY_SNOW_PASSWORD}
```

- **Where:** on the command line, in the `conf/` folder of the distribution (section 3); in Karaf, in the `etc/`
  folder of Karaf, as a `.cfg` file (section 4.2); in Java, wherever the application reads it from (section 2).
- **Name:** on the command line the connector is named after its file (`pdi.properties` = `pdi`). In Java
  (`ConfigMapper`) and Karaf add a `name` key; the command line ignores it.
- **Secrets:** it ois recomanded to not write them in clear text. Use `${env:NAME}` (environment variable) or `${sys:NAME}`
  (system property); they are resolved when the configuration is loaded. Otherwise you can specify the clear values but
  try toi secure the file to the operating system level
- **Access rights:** keep standalone files readable only by their owner (`chmod 600`), outside any source repository.
- **Settings:** the templates list the optional ones: timeouts, retry, TLS, proxy, item keys and adapter settings.

| Adapter | `type` | `url` | Authentication |
|---|---|---|---|
| ServiceNow | `snow` | `https://<instance>.service-now.com` | `basic`, or OAuth 2.0 with `oauth_client_credentials`, `oauth_password` |
| BMC Helix (AR REST) | `helix` | `https://<instance>.onbmc.com` | `basic` (AR-JWT login) or OAuth 2.0 with `token.url = https://<sso>/rsso/oauth2/token` |
| Remedy (AR Java API) | `remedy` | `arsys://<server>:<port>` | `classic` |

## 2. As a library in a Java application

1. Put on the class path:
   - `libs/smeasy-core.jar`, Jackson and the SLF4J API;
   - the adapter jars you need (`smeasy-snow.jar`, `smeasy-helix.jar`, `smeasy-remedy.jar`);
   - for `remedy`, the BMC jars;
   - an SLF4J backend of your choice (Logback, Log4j 2, `slf4j-simple`).
2. Connect:
   ```java
   try (Connector connector = SMEasy.connect(ConfigMapper.fromProperties(Path.of("pdi.properties"))))
   {
       CoreItem incident = connector.read("incident", id);
   }
   ```
   The adapter is found by its `type` (`ServiceLoader`). A connector is thread-safe: create it once, share it and
   close it at the end.

## 3. Command line

**Install:** unpack the distribution, for example in `/opt/smeasy` or `C:\Programs\SMEasy`.

**Command in the PATH:** so that `smeasy` runs from any folder, add the `bin` folder of the distribution to the
`PATH`, or link the launcher into a folder that is already in it. The launchers find the distribution by
themselves (also through a symbolic link), so `conf/` and `libs/` stay where they are.

| System | Add `bin` to the PATH | Or a link |
|---|---|---|
| macOS (zsh) | `echo 'export PATH="/opt/smeasy/bin:$PATH"' >> ~/.zshrc`, then open a new terminal | `sudo ln -s /opt/smeasy/bin/smeasy.run /usr/local/bin/smeasy` |
| Linux (bash) | `echo 'export PATH="/opt/smeasy/bin:$PATH"' >> ~/.bashrc`, then open a new terminal; for all users, the same line in `/etc/profile.d/smeasy.sh` | `sudo ln -s /opt/smeasy/bin/smeasy.run /usr/local/bin/smeasy` |
| Windows | Settings > System > About > Advanced system settings > Environment Variables > `Path` > New: `C:\Programs\SMEasy\bin`; then open a new console | - |

On Windows the same can be done in PowerShell, for the current user:

```powershell
[Environment]::SetEnvironmentVariable("Path", [Environment]::GetEnvironmentVariable("Path", "User") + ";C:\Programs\SMEasy\bin", "User")
```

(Avoid `setx PATH ...`: it cuts the value at 1024 characters.) Then, in a new terminal or console:

```sh
smeasy help
smeasy list
```

- **Which launcher:** on Linux and macOS the link points to the executable `bin/smeasy.run` (one file, it also finds
  a `jre` folder of the distribution) and is named `smeasy`. With `bin` in the `PATH`, `smeasy` is the script
  `bin/smeasy` (it uses `libs/`) and `smeasy.run` the executable; both give the same commands. On Windows, `smeasy`
  starts `bin\smeasy.exe` (an `.exe` comes before `.cmd` in `PATHEXT`); `smeasy.cmd` works the same.
- **Java:** check it with `java -version` (17 or later), or set `JAVA_HOME`.

**Connector files:** each connector is one properties file (section 1) in `conf/` of the distribution, named
after the file: `conf/pdi.properties` is the connector `pdi`. A command chooses it with `-config`:

| Command line | Connector used |
|---|---|
| `smeasy info` | `conf/default.properties`; without it, the only connector of `conf/` |
| `smeasy info -config pdi` | `conf/pdi.properties` |
| `smeasy info -config /etc/smeasy/pdi.properties` | that file, wherever it is |

- **Which files:** the `*.properties` files of `conf/` with a `type` key; `smeasy list` shows them. The delivered
  `conf/default.properties` has all its keys commented out, so it defines no connector until you fill it in. The
  templates are in `conf/templates/`.
- **Name:** the file name without `.properties`; a `name` key is ignored on the command line.
- **Order:** only the action comes first; `-config`, the other options and the arguments follow in any order
  (`smeasy -config pdi info` is accepted too).
- **Distribution folder:** the launchers of `bin/` pass it to Java (`-Dsmeasy.home`). `smeasy-cli.jar` uses the folder
  it is in. A `smeasy.run` copied elsewhere (for example to `/usr/local/bin`) uses the `conf/` folder one level above
  it, and without one `~/.config/smeasy/`; a symbolic link to a launcher uses the distribution it links to.

For example, `conf/pdi.properties`:

```properties
type      = snow
url       = https://<instance>.service-now.com
username  = ${env:SMEASY_SNOW_USER}
password  = ${env:SMEASY_SNOW_PASSWORD}
```

defines the connector `pdi`: `smeasy info -config pdi`. Saved as `conf/default.properties`, the same connector is
used by the commands without `-config`: `smeasy info`.

**Run**, with the launcher or with the single jar:
```sh
bin/smeasy list
bin/smeasy info -config pdi
java -jar smeasy-cli.jar search incident -config pdi -Q active=true
```

On Linux and macOS, `bin/smeasy.run` is the same command in one executable file. It is a shell script followed by
`smeasy-cli.jar`, so it can be copied alone (it then uses the `conf/` folder one level above it, else
`~/.config/smeasy`), or linked, for example to `/usr/local/bin/smeasy` (it then uses the distribution it links to):

```sh
bin/smeasy.run info -config pdi
```

It looks for Java 17 or later in `JAVA_HOME`, then in a `jre` folder next to it (or one level up), then on the
`PATH`.

On Windows, `bin\smeasy.exe` takes the same arguments:

```bat
bin\smeasy.exe info -config pdi
```

- **Java:** the exe looks for Java 17 or later in `JAVA_HOME`, then in a `jre` folder next to the exe or one
  level up, then on the `PATH`.
- **Not a service:** it is a console program for scripts and the Task Scheduler.
- **Antivirus:** the exe is not signed, so some antivirus products may flag it. Sign it with your organisation's
  certificate, or use `smeasy.cmd` / `smeasy-cli.jar`.

- **Java:** the launchers use `JAVA_HOME` when it is set, else the `java` command.
- **JVM options:** pass them in `SMEASY_OPTS`, for example `-Dorg.slf4j.simpleLogger.defaultLogLevel=debug` for
  debug logging.
- **Remedy:**
  - the BMC jars are in `libs/remedy/` (used by `bin/smeasy`) and inside `smeasy-cli.jar`, `smeasy.exe` and
    `smeasy.run`, for testing and demo purposes only (see the `Notice` line of the jar manifest);
  - to use your own: replace the jars of `libs/remedy/`; for a `smeasy-cli.jar` without them, put them next to the
    jar as `remedy/arapi.jar` and `remedy/log4j.jar`.
- **Exit codes:** 0 done, 1 error, 2 wrong usage, so the commands can run in scripts and schedulers.

**Data sources (databases):** `import -source <name>` reads rows directly from a database, e.g. the tables of
Oracle GoldenGate or the staging tables of IBM DataStage. A source is a file of `conf/` like a connector, with
`type = jdbc` (template `conf/templates/smeasy-jdbc.properties`). The drivers of Oracle, SQL Server, PostgreSQL
and MySQL are in `libs/jdbc/`; the driver of another database (e.g. IBM DB2) goes there too. `smeasy list` shows the connectors and the sources. Usage and examples: `SHELL.md`, "Sources of
`import`".

```properties
# conf/oradb.properties  (chmod 600): the source oradb
type     = jdbc
url      = jdbc:oracle:thin:@//dbhost:1521/HRPROD
username = ${env:ORADB_USER}
password = ${env:ORADB_PASSWORD}
```

**Data sources (Kafka):** `import -source <name>` reads the messages of Kafka topics, e.g. the change events of
Oracle GoldenGate for Big Data. The source file has `type = kafka` (template `conf/templates/smeasy-kafka.properties`);
the Kafka client is in `libs/optional/`.

```properties
# conf/gg-users.properties  (chmod 600): the source gg-users
type              = kafka
bootstrap.servers = broker1:9092,broker2:9092
group.id          = smeasy-users
topic             = gg.HR.USERS
```

The commands are described in [SHELL.md](SHELL.md).

## 4. Apache Karaf

### 4.1 Install the features

Copy `conf/karaf/smeasy-<version>.kar` to the Karaf host and install it from the Karaf console:

```
karaf@root()> kar:install file:/opt/smeasy/conf/karaf/smeasy-1.1.0.kar
karaf@root()> feature:list | grep smeasy
```

The kar contains the SMEasy and Jackson bundles, so the installation needs no Maven repository or internet access.
It does not start any feature. Install the features you need:

```
karaf@root()> feature:install smeasy-snow
karaf@root()> feature:install smeasy-helix smeasy-shell
```

| Feature | Content |
|---|---|
| `smeasy-core` | core API and Jackson |
| `smeasy-osgi` | connectors created from configuration files (included by the adapters) |
| `smeasy-snow` | ServiceNow adapter |
| `smeasy-helix` | BMC Helix adapter (AR REST API) |
| `smeasy-remedy` | Remedy adapter (AR Java API); needs the BMC jar, see 4.5 |
| `smeasy-shell` | shell commands `smeasy:*` and JEXL; Excel files are not available in Karaf |

SLF4J and Config Admin come from Karaf (pax-logging, Felix Config Admin).

Alternatively, without the kar: add `conf/karaf/features.xml` as a feature repository
(`feature:repo-add file:/opt/smeasy/conf/karaf/features.xml`) and make the bundles available in a Maven repository known
to Karaf.

### 4.2 Configure the connectors

Karaf has no `conf/` folder: the connectors are defined in the `etc/` folder of Karaf (`<karaf>/etc`), the folder
Karaf watches for its own configuration (Config Admin). They are not inside the bundles: the bundles only read them.

One file per connector, named `org.smeasy.<type>-<name>.cfg`:

| Part | Meaning |
|---|---|
| `org.smeasy.<type>` | the adapter that creates the connector: `org.smeasy.snow`, `org.smeasy.helix` or `org.smeasy.remedy` |
| `-<name>` | any text that tells the files apart; use the connector name |
| `.cfg` | the Karaf configuration extension; the content is the same `key = value` format as a `.properties` file |

The content is the template of section 1, with the `name` key filled in (required in Karaf; it is the name used by
`smeasy:* -config <name>` and by the bundles). For example, a ServiceNow connector `pdi`:

```sh
cp /opt/smeasy/conf/templates/smeasy-snow.properties <karaf>/etc/org.smeasy.snow-pdi.cfg
```

```properties
# <karaf>/etc/org.smeasy.snow-pdi.cfg
name      = pdi
url       = https://<instance>.service-now.com
auth.type = basic
username  = ${env:SMEASY_SNOW_USER}
password  = ${env:SMEASY_SNOW_PASSWORD}
```

A second connector is a second file, e.g. `etc/org.smeasy.helix-itsm.cfg` with `name = itsm`.

- **Detection:** Karaf picks the files up at once. Each one becomes an OSGi service `org.smeasy.core.api.Connector`
  with the properties `name`, `type` and `smeasy.pid`.
- **Changes:** editing a file replaces the connector, and deleting it closes the connector. No restart is needed.
- **Type:** the `type` key may be left out, because it is given by the file name. If it is given, it must match.
- **Secrets:** use `${env:NAME}` references, set in the environment of the Karaf process (for example in
  `bin/setenv`).
- **Default connector:** `smeasy:*` commands without `-config` use the connector named `default`, or else the only
  one.

Check:
```
karaf@root()> service:list org.smeasy.core.api.Connector
karaf@root()> smeasy:list                      (with smeasy-shell)
karaf@root()> smeasy:info -config pdi
```

### 4.3 Use the connectors from your bundles

The connectors are ordinary OSGi services, selected by name:

```java
Collection<ServiceReference<Connector>> refs = context.getServiceReferences(Connector.class, "(name=pdi)");
Connector pdi = context.getService(refs.iterator().next());
```

With Blueprint:
```xml
<reference id="pdi" interface="org.smeasy.core.api.Connector" filter="(name=pdi)"/>
```

With Declarative Services:
```java
@Reference(target = "(name=pdi)") Connector pdi;
```

Do not close a connector obtained as a service: its lifecycle follows the configuration file.

### 4.4 Database sources in Karaf

`smeasy:import -source <name>` reads a database through a `DataSource` service of Karaf (pax-jdbc), so the
connection pool, the driver and the credentials are managed by Karaf. The name of the source is the name of the
data source.

1. Install the JDBC features and the driver of the database, for example PostgreSQL:
   ```
   karaf@root()> feature:install jdbc pax-jdbc-config pax-jdbc-pool-dbcp2 pax-jdbc-postgresql
   ```
   For Oracle, install the `pax-jdbc-oracle` feature and the Oracle driver as a bundle (e.g.
   `bundle:install wrap:file:/opt/smeasy/libs/jdbc/ojdbc11-<version>.jar`).
2. Create the data source: a file `etc/org.ops4j.datasource-<name>.cfg`, or the `jdbc:ds-create` command:
   ```properties
   # etc/org.ops4j.datasource-hr.cfg
   dataSourceName       = hr
   osgi.jdbc.driver.name = PostgreSQL JDBC Driver
   url                  = jdbc:postgresql://dbhost:5432/hr
   user                 = smeasy_reader
   password             = ${env:HR_DB_PASSWORD}
   pool                 = dbcp2
   ```
3. Check and use it:
   ```
   karaf@root()> jdbc:ds-list
   karaf@root()> smeasy:list                       (connectors and sources)
   karaf@root()> smeasy:import -source hr -table HR.DEPARTMENTS -call data -config pdi -item cmn_department -op merge -match id -D 'id=${F.DEPT_CODE}' -D 'name=${F.DEPT_NAME}'
   ```

- **Names:** a `DataSource` service is a source when it has a `dataSourceName` (pax-jdbc) or an
  `osgi.jndi.service.name` property.
- **States** of `-state <job>` are kept in `data/smeasy/state/<job>.properties` of Karaf.
- **Settings** of the command line source files (`fetch.size`, `timezone`, ...) are not available in Karaf: the
  defaults apply (fetch size 1000, the zone of the JVM); the pool settings belong to the data source.
- **Kafka sources** are not available in Karaf yet (command line only).
- The connection is opened read-only and given back to the pool as it was taken.

### 4.5 Remedy in Karaf

The AR Java API is not delivered with SMEasy. Copy the BMC jar into the Karaf system repository, under the
version expected by the feature (9.1.0 by default):

```
<karaf>/system/com/bmc/arsys/arapi/9.1.0/arapi-9.1.0.jar
```

Then run `feature:install smeasy-remedy`. The feature wraps the jar as a bundle exporting `com.bmc.arsys.api`. The
log4j 1.2 API it needs comes from pax-logging.

### 4.6 Logging

SMEasy logs through SLF4J under `org.smeasy`:

```
karaf@root()> log:set DEBUG org.smeasy
karaf@root()> log:tail
```

### 4.7 Upgrade and removal

```
karaf@root()> feature:uninstall smeasy-shell smeasy-snow
karaf@root()> kar:uninstall smeasy-1.0.3
karaf@root()> kar:install file:/opt/smeasy/conf/karaf/smeasy-1.1.0.kar
```

The `etc/org.smeasy.*.cfg` files are kept. The connectors are created again when the adapter features are
installed.

## 5. Troubleshooting

| Symptom | Cause and remedy |
|---|---|
| `No connector provider available for type 'x'` | the adapter jar is not on the class path / its feature is not installed |
| no `Connector` service in Karaf | file name not `org.smeasy.<type>-<name>.cfg`, `type` different from the file name, or an error in the Karaf log |
| `Unknown connector 'x'` (shell) | the connector name is the file name (`x` = `conf/x.properties`); check with `smeasy list` |
| `needs the AR Java API of BMC` | BMC jars missing (see sections 3 and 4.5) |
| `Expressions need Apache JEXL` | `libs/optional` not on the class path (command line) or `smeasy-shell` not installed (Karaf) |
| `Excel files need Apache POI` | `libs/optional` not on the class path; in Karaf use csv, xml or json |
| `${...}` empty in the Karaf console | the console expands `${...}`; put templates in single quotes: `-D 'note=${S.number}'` |
| HTTP 401 / `AuthenticationException` | credentials, or for ServiceNow Basic the role `snc_basic_auth_api_access` on recent releases |
