# SMEasy Installation and Deployment

The distribution is the starting point for every way of using SMEasy.

```
smeasy/
├── bin/             smeasy, smeasy.cmd            command line launchers
│                    smeasy.run                    Linux / macOS executable
│                    smeasy.exe                    Windows console executable
│                    smeasy-boot.jar               bootloader: loads the jars of libs/
├── conf/            default.properties            default connector of the cmd line
│                    logging.properties            logging of the stanalone container
│   ├── templates/   smeasy-snow.properties, ...   connector templates, jdbc/kafka src
│   ├── jobs/        check.properties, ...         job config files
│   ├── state/       <job>.properties              position of the db import (opt.)
│   └── karaf/       features.xml, smeasy-<v>.kar  Karaf delivery
├── libs/            smeasy-*.jar, jackson-*, slf4j-api
│   ├── optional/    JEXL, Apache POI, Kafka, slf4j-simple, log4j-to-slf4j (shell only)
│   └── jdbc/        JDBC drivers of the data sources: Oracle, MSSQL, Pg, MySQL (etc)
├── docs/            INSTALL.pdf, SHELL.pdf, SAMPLES.pdf, SOLUTION.pdf, api/ (javadoc)
├── LICENSE.txt, THIRD-PARTY.txt, README.md, changelog.txt
```

Requirements:
- Java 17 or later.
- For Karaf: Apache Karaf 4.4.x with Java 17 or later (Karaf: `JAVA_HOME`, or `bin/setenv`). 
  The features were verified and fully tested on Karaf 4.4.6; the database sources on Karaf 4.4.13.
- For the `remedy` adapter: the AR Java API of BMC (`arapi*.jar`) and log4j 1.2. 
  The distribution includes them in `libs/remedy` **for testing and demonstration 
  purposes only** (proprietary BMC software, not a release distribution, not covered 
  by the SMEasy license); for any other use, replace them with the jars of your own
  licensed AR System installation.

## 1. Connector configuration

Every connector is described by a properties file with the same keys everywhere: as a standalone file, 
in Karaf, or in Java. Start from a template in `conf/templates/` (`smeasy-snow.properties`, 
`smeasy-helix.properties`, `smeasy-remedy.properties`):

```properties
type      = snow
url       = https://<instance>.service-now.com
auth.type = basic
username  = ${env:SMEASY_SNOW_USER} 
password  = ${env:SMEASY_SNOW_PASSWORD}
```

- **Where:** on the command line, in the `conf/` folder of the distribution (section 3); in Karaf, in the `etc/`
  folder of Karaf, as a `.cfg` file (section 4.2); in Java, wherever the application reads it from (section 2).
- **Name:** on the command line and in Karaf the connector is named after its file (`pdi.properties` and
  `org.smeasy.snow-pdi.cfg` = `pdi`); in Java (`ConfigMapper`) add a `name` key.
- **Secrets:** it is recomanded to not write them in clear text. Use `${env:NAME}` (environment variable) or `${sys:NAME}`
  (system property); they are resolved when the configuration is loaded. Otherwise you can specify the clear values but
  try toi secure the file to the operating system level
- **Access rights:** keep standalone files readable only by their owner (`chmod 600`), outside any source repository.
- **Settings:** the templates list the optional ones: timeouts, retry, TLS, proxy, item keys and adapter settings.

| Adapter | `type` | `url` | Authentication |
|---|---|---|---|
| ServiceNow | `snow` | `https://<instance>.service-now.com` | `basic`, or OAuth2 with `oauth_client_credentials`, `oauth_password` |
| BMC Helix (AR REST) | `helix` | `https://<instance>.onbmc.com` | `basic` (AR-JWT login) or OAuth2 with `token.url = https://<sso>/rsso/oauth2/token` |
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
- **Distribution folder:** the launchers find it by themselves (also through a symbolic link) and pass it to Java
  (`-Dsmeasy.home`); `conf/` and `libs/` are read from there.

For example, `conf/pdi.properties`:

```properties
type      = snow
url       = https://<instance>.service-now.com
username  = ${env:SMEASY_SNOW_USER}
password  = ${env:SMEASY_SNOW_PASSWORD}
```

defines the connector `pdi`: `smeasy info -config pdi`. Saved as `conf/default.properties`, the same connector is
used by the commands without `-config`: `smeasy info`.

**Run** it with any launcher; they all start the same bootstrap, `bin/smeasy-boot.jar`:
```sh
bin/smeasy list
bin/smeasy info -config pdi
java -jar bin/smeasy-boot.jar search incident -config pdi -Q active=true
```

The bootstrap loads every jar of `libs/` and its sub-folders. Nothing to configure: drop a jar in `libs/` (a JDBC
driver in `libs/jdbc`, `zstd-jni` in `libs/optional`, ...) and it is used. Run with
`SMEASY_OPTS=-Dsmeasy.boot.verbose=true` to see what was loaded. Extra folders or jars can be added in
`conf/boot.properties` (`boot.classpath.location.0 = /opt/plugins`, `.1`, ...).

On Linux and macOS, `bin/smeasy.run` is the same command as one executable file (a shell script followed by the
bootstrap). It needs the distribution next to it, so link it rather than copy it, for example to
`/usr/local/bin/smeasy`:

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
  certificate, or use `smeasy.cmd`.

- **Java:** the launchers use `JAVA_HOME` when it is set, else the `java` command.
- **JVM options:** pass them in `SMEASY_OPTS`.
- **Logging:** the logs of the command line go to `logs/smeasy.log` of the SMEasy folder, at level `info`, so the
  console shows only the results of the commands (and the errors). Change it in `conf/logging.properties`: the level,
  a level for one part, the log file (`System.err` sends the logs to the console).

  ```properties
  # conf/logging.properties
  org.slf4j.simpleLogger.defaultLogLevel = info
  org.slf4j.simpleLogger.logFile         = logs/smeasy.log        # in the SMEasy folder
  ```

  For one command only, add `-loglevel` (SHELL.md, Syntax); it wins over the file:

  ```sh
  bin/smeasy count incident -config pdi -loglevel debug
  bin/smeasy count incident -config pdi -loglevel snow=debug,core.http=trace
  ```

  | Level | What you see |
  |---|---|
  | `info` | connectors opened and closed, every command with its result (records, errors, time), jobs, `-watch` cycles, packages exported |
  | `debug` | each operation: read, search, count, create, update, merge, delete, describe; every HTTP call with its full URL (query decoded), status and time, and the error it gave; tables and forms loaded, attachments, AR-JWT and AR logins, OAuth tokens obtained or renewed, connector and source files found, positions saved |
  | `trace` | the HTTP requests and responses in full: headers and bodies (cut at 4000 characters, binary files by their size); the nested actions too, e.g. the `data` run for every row of an import |

  Too much? Set the level for one part only, e.g. `org.slf4j.simpleLogger.log.org.smeasy.core.http = trace` for the
  HTTP calls.

  Passwords, client secrets and tokens are never written, at any level.
- **Remedy:**
  - the BMC jars are in `libs/remedy/`, for testing and demo purposes only;
  - to use your own: replace the jars of `libs/remedy/`.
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
karaf@root()> kar:install file:/opt/smeasy/conf/karaf/smeasy-1.2.0.kar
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
| `smeasy-remedy` | Remedy adapter (AR Java API); needs the BMC jar, see 4.6 |
| `smeasy-shell` | shell commands `smeasy:*` and JEXL; Excel files are not available in Karaf |

SLF4J and Config Admin come from Karaf (pax-logging, Felix Config Admin).

Alternatively, without the kar: add `conf/karaf/features.xml` as a feature repository
(`feature:repo-add file:/opt/smeasy/conf/karaf/features.xml`) and make the bundles available in a Maven repository known
to Karaf.

### 4.2 Configure the connectors

Karaf does not read the `conf/` folder of the SMEasy distribution. Its connectors are configuration files in the
`etc/` folder of Karaf (`<karaf>/etc`), the folder Karaf watches for its own configuration (Config Admin). The
bundles only read them; nothing is inside the bundles.

**The file name.** One file per connector, named exactly `org.smeasy.<type>-<name>.cfg`:

```
<karaf>/etc/org.smeasy.snow-pdi.cfg
            └──────┬──────┘ └┬┘ └┬┘
                 type      name  extension
```

| Part | Meaning |
|---|---|
| `org.smeasy.<type>` | the adapter that creates the connector: `org.smeasy.snow`, `org.smeasy.helix` or `org.smeasy.remedy` |
| `-` | the separator between the type and the name: it must be a **dash** |
| `<name>` | the name of the connector, used by `smeasy:* -config <name>` and by the bundles (`(name=pdi)`) |
| `.cfg` | the extension Karaf reads (`.properties` files are ignored in `etc/`) |

Karaf (Felix FileInstall) cuts the file name at the **first dash**: before it, the configuration factory of the
adapter; after it, the instance. So the name may contain more dashes or dots (`org.smeasy.snow-pdi-test.cfg` is
the connector `pdi-test`), but the type and the name must be separated by a dash.

| File | Connector |
|---|---|
| `org.smeasy.snow-pdi.cfg` | `pdi` (ServiceNow) |
| `org.smeasy.snow-prod.cfg` | `prod` (ServiceNow) |
| `org.smeasy.helix-itsm.cfg` | `itsm` (Helix) |
| `org.smeasy.remedy-onprem.cfg` | `onprem` (Remedy) |
| `org.smeasy.snow.pdi.cfg` | **none**: without the dash it is not a connector configuration; it is ignored without an error |
| `org.smeasy.snow-pdi.properties` | **none**: Karaf reads only `.cfg` (and `.config`) files |
| `org.smeasy.servicenow-pdi.cfg` | **none**: the type is `snow` |
| `pdi.cfg` | **none**: the prefix `org.smeasy.<type>-` is missing |

**The content** is the same `key = value` format as a connector file of the command line (section 1): copy the
file or a template and rename it, nothing else changes.

```sh
# from a connector file of the command line
cp /opt/smeasy/conf/pdi.properties <karaf>/etc/org.smeasy.snow-pdi.cfg
# or from a template, then fill it in
cp /opt/smeasy/conf/templates/smeasy-snow.properties <karaf>/etc/org.smeasy.snow-pdi.cfg
```

```properties
# <karaf>/etc/org.smeasy.snow-pdi.cfg: the connector pdi
url       = https://<instance>.service-now.com
auth.type = basic
username  = ${env:SMEASY_PDI_USER}
password  = ${env:SMEASY_PDI_PASSWORD}
```

- **Name:** taken from the file name, as on the command line (`conf/pdi.properties` and
  `etc/org.smeasy.snow-pdi.cfg` are both the connector `pdi`). A `name` key, if given, overrides it.
- **Commands:** `smeasy:info -config pdi`, never `-config snow-pdi`: the type is not part of the name.
- **Type:** the `type` key may be left out, because the file name gives it. If it is given, it must match
  (`type = helix` in `org.smeasy.snow-x.cfg` is an error in the Karaf log).
- **Several connectors:** one file each, with different names; a name must be unique in the Karaf instance.
- **Detection:** Karaf picks the files up at once. Each one becomes an OSGi service `org.smeasy.core.api.Connector`
  with the properties `name`, `type` and `smeasy.pid`.
- **Changes:** editing a file replaces the connector, and deleting it closes the connector. No restart is needed.
- **Secrets:** use `${env:NAME}` references, with the variables set in the environment of the Karaf process (for
  example `export SMEASY_PDI_PASSWORD=...` in `bin/setenv`), one variable per connector. Otherwise keep the values
  in the file and restrict the access to `etc/`.
- **Default connector:** `smeasy:*` commands without `-config` use the connector named `default`
  (`etc/org.smeasy.snow-default.cfg`), or else the only one.

Check:
```
karaf@root()> smeasy:list                      (with smeasy-shell: the connectors and the data sources)
karaf@root()> smeasy:info -config pdi
karaf@root()> service:list org.smeasy.core.api.Connector
karaf@root()> config:list "(service.factoryPid=org.smeasy.snow)"
```

A file that gives no connector: check its name against the table above, then the Karaf log (`log:display`), which
reports a wrong type, a missing key or a connection setting that cannot be used.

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
   `bundle:install wrap:file:/opt/smeasy/libs/jdbc/ojdbc11-<version>.jar`). For MySQL and MariaDB servers with the
   MySQL driver there is no `pax-jdbc-mysql` feature: install the driver of the distribution as a bundle
   (`bundle:install -s file:/opt/smeasy/libs/jdbc/mysql-connector-j-<version>.jar`) and give its class in the data
   source (`osgi.jdbc.driver.class = com.mysql.cj.jdbc.Driver`); the MariaDB driver has its feature
   (`pax-jdbc-mariadb`, class `org.mariadb.jdbc.Driver`).
2. Create the data source: a file `etc/org.ops4j.datasource-<name>.cfg`, or the `jdbc:ds-create` command:
   ```properties
   # etc/org.ops4j.datasource-hr.cfg
   dataSourceName         = hr
   osgi.jdbc.driver.class = org.postgresql.Driver
   url                    = jdbc:postgresql://dbhost:5432/hr
   user                   = smeasy_reader
   password               = ${env:HR_DB_PASSWORD}
   pool                   = dbcp2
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
- **Check** the data source with `jdbc:ds-list` (status `OK`) before using it as a source.
- The connection is opened read-only and given back to the pool as it was taken.

### 4.5 Job files in Karaf

Job and flow files are the same properties files as on the command line ([SHELL.md](SHELL.md), "Job files" and
"Flows"). In Karaf they live in `<karaf>/etc/jobs/`, as they live in `conf/jobs/` of the distribution, and are
called by name in the same way:

| | Job folder | Run | List |
|---|---|---|---|
| Command line | `conf/jobs/` | `smeasy run check` | `smeasy run` |
| Karaf | `<karaf>/etc/jobs/` | `smeasy:run check` | `smeasy:run` |

```
karaf@root()> smeasy:run                                   (the jobs of etc/jobs)
karaf@root()> smeasy:run check -config pdi                 (etc/jobs/check.properties; options override the file)
karaf@root()> smeasy:run /opt/jobs/users-sync.properties   (a file elsewhere)
```

- **Not Karaf configurations:** Karaf reads only the `.cfg` files of `etc/`, so the `.properties` files of
  `etc/jobs/` are left to SMEasy. Start from `conf/jobs/check.properties` of the distribution (it only reads).
- **One folder for both:** set `smeasy.jobs = /opt/smeasy/conf/jobs` in `<karaf>/etc/system.properties` to run the
  jobs of the distribution from Karaf; connectors and sources have the same names in both (`config = pdi`,
  `source = hr`).
- **Paths:** a relative path (`-file`, `-errorsout`, a job given by path) is relative to `<karaf>`, whatever the
  folder Karaf was started from.
- **Templates:** no quoting is needed in a file (`D.note = ${S.number}`), unlike on the console.
- **From outside the console** (scripts, cron), send the command to a running Karaf with its client in batch mode:
  ```sh
  echo "smeasy:run users-sync" | <karaf>/bin/client -u <user> -p <password> -b
  ```
  The user is one of `etc/users.properties` (none is active by default in Karaf 4.4).
- **Scheduling:** Karaf runs a job when you call it; a long `import -watch` keeps the console session busy. For
  regular or permanent runs use the command line (cron, systemd) or the application that embeds SMEasy (Pontis,
  Camel).

### 4.6 Remedy in Karaf

The AR Java API is not delivered with SMEasy. Copy the BMC jar into the Karaf system repository, under the
version expected by the feature (9.1.0 by default):

```
<karaf>/system/com/bmc/arsys/arapi/9.1.0/arapi-9.1.0.jar
```

Then run `feature:install smeasy-remedy`. The feature wraps the jar as a bundle exporting `com.bmc.arsys.api`. The
log4j 1.2 API it needs comes from pax-logging.

### 4.7 Logging

SMEasy writes its logs in the Karaf log (`data/log/karaf.log`), under `org.smeasy`. By default you see the
important events: connectors registered or removed, a wrong `.cfg` file and why, the commands with their result.
For the details of every operation, switch to DEBUG:

```
karaf@root()> log:set DEBUG org.smeasy
karaf@root()> log:tail
karaf@root()> log:set INFO org.smeasy            (back to normal)
```

For one command only, add `-loglevel`: the level is set for the time of the command and put back after it (the
Karaf configuration is left as it was):

```
karaf@root()> smeasy:count incident -config pdi -loglevel debug
```

To keep the level after a restart, put it in `<karaf>/etc/org.ops4j.pax.logging.cfg`:

```properties
log4j2.logger.smeasy.name  = org.smeasy
log4j2.logger.smeasy.level = DEBUG
```

`conf/logging.properties` of the distribution is for the command line only; in Karaf the Karaf logging is used.
See the command line, section 3, for what each level shows.

### 4.8 Upgrade and removal

```
karaf@root()> feature:uninstall smeasy-shell smeasy-snow
karaf@root()> kar:uninstall smeasy-1.1.0
karaf@root()> kar:install file:/opt/smeasy/conf/karaf/smeasy-1.2.0.kar
```

The `etc/org.smeasy.*.cfg` files are kept. The connectors are created again when the adapter features are
installed.

## 5. Troubleshooting

| Symptom | Cause and remedy |
|---|---|
| `No connector provider available for type 'x'` | the adapter jar is not on the class path / its feature is not installed |
| no `Connector` service in Karaf | file name not exactly `org.smeasy.<type>-<name>.cfg` (a dot instead of the dash, `.properties` instead of `.cfg`, a wrong type), `type` different from the file name, or an error in the Karaf log (4.2) |
| `Unknown connector 'snow-pdi'` in Karaf | the name is only the part after the dash: `-config pdi` |
| `Unknown connector 'x'` (shell) | the connector name is the file name (`x` = `conf/x.properties`); check with `smeasy list` |
| `needs the AR Java API of BMC` | BMC jars missing (see sections 3 and 4.6) |
| `Expressions need Apache JEXL` | `libs/optional` not on the class path (command line) or `smeasy-shell` not installed (Karaf) |
| `Excel files need Apache POI` | `libs/optional` not on the class path; in Karaf use csv, xml or json |
| `${...}` empty in the Karaf console | the console expands `${...}`; put templates in single quotes: `-D 'note=${S.number}'` |
| HTTP 401 / `AuthenticationException` | credentials, or for ServiceNow Basic the role `snc_basic_auth_api_access` on recent releases |
