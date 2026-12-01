# SMEasy: installation and deployment

The distribution is the starting point for every way of using SMEasy.

```
smeasy/
├── bin/                smeasy, smeasy.cmd               command line launchers (use libs/)
│                       smeasy.run                       Linux / macOS executable, one file
│                       smeasy.exe                       Windows console executable, one file
├── conf/               default.properties               default connector of the command line
│                       smeasy-snow.properties, ...      connector templates
│   └── karaf/          features.xml, smeasy-<v>.kar     Karaf delivery
├── libs/               smeasy-*.jar, jackson-*, slf4j-api
│   └── optional/       JEXL, Apache POI, slf4j-simple, log4j-to-slf4j (shell only)
├── smeasy-cli.jar      the command line in one jar (java -jar)
├── docs/               INSTALL.pdf, SHELL.pdf, SOLUTION.pdf, api/ (javadoc)
├── LICENSE.txt, THIRD-PARTY.txt, README.md, changelog.txt
```

Requirements:
- Java 17 or later.
- For Karaf: Apache Karaf 4.4.x. The features were verified/tested on Karaf 4.4.6.
- For the `remedy` adapter: the AR Java API of BMC (`arapi*.jar`) and log4j 1.2, which are not part of SMEasy,
  you need to add them by yourself from your AR distribution.

## 1. Connector configuration

Every connector is described by a properties file with the same keys everywhere: as a standalone file, in Karaf, or
in Java. Start from a template in `conf/`:

```properties
type      = snow
name      = snow-pid-brasil
url       = https://<instance>.service-now.com
auth.type = basic
username  = ${env:SMEASY_SNOW_USER}
password  = ${env:SMEASY_SNOW_PASSWORD}
```

- **Secrets:** do not write them in clear text. Use `${env:NAME}` (environment variable) or `${sys:NAME}`
  (system property); they are resolved when the configuration is loaded.
- **Access rights:** keep standalone files readable only by their owner (`chmod 600`), outside any source repository.
- **Settings:** the templates list the optional ones: timeouts, retry, TLS, proxy, item keys and adapter settings.

| Adapter | `type` | `url` | Authentication |
|---|---|---|---|
| ServiceNow | `snow` | `https://<instance>.service-now.com` | `basic`, `oauth_client_credentials`, `oauth_password` |
| BMC Helix (AR REST) | `helix` | `https://<server>:8443` | `basic` (AR-JWT login) or OAuth 2.0 with `token.url = https://<sso>/rsso/oauth2/token` |
| Remedy (AR Java API) | `remedy` | `arsys://<server>:<port>` | `basic` |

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

**Connector files:** each connector is one properties file (section 1). The simplest way is to name the file as
the connector of the command: `smeasy info demo` reads `conf/demo.properties` (a path works too). Without a
connector, the command uses `conf/default.properties`. `-config` loads several files at once (for flows using
several connectors); it may stand anywhere on the line and can be repeated.

| Command line | Files read |
|---|---|
| no `-config` | `conf/default.properties` of the distribution; if it does not exist, every `*.properties` file of `~/.config/smeasy/` (Windows: `%USERPROFILE%\.config\smeasy\`) |
| `-config pdi` (a name, no path) | `conf/pdi` or `conf/pdi.properties` of the distribution; else `pdi` in the current folder |
| `-config /etc/smeasy/pdi.properties` | that file |
| `-config /etc/smeasy` | every `*.properties` file of that folder |

- **Which files:** files without a `type` key are ignored. This is why the delivered `conf/default.properties`, with
  all its keys commented out, defines no connector until you fill it in.
- **Connector name:** the `name` key of the file, else the file name without `.properties` (`default` for
  `default.properties`).
- **Distribution folder:** the launchers of `bin/` pass it to Java (`-Dsmeasy.home`). `smeasy-cli.jar` uses the folder
  it is in. A `smeasy.run` copied elsewhere (for example to `/usr/local/bin`) uses the `conf/` folder one level above
  it, and without one `~/.config/smeasy/`.

For example, `conf/servicenow-dev.properties`:

```properties
type      = snow
name      = pdi
url       = https://<instance>.service-now.com
username  = ${env:SMEASY_SNOW_USER}
password  = ${env:SMEASY_SNOW_PASSWORD}
```

defines the connector `pdi` (without the `name` key it would be `servicenow-dev`):
`smeasy -config servicenow-dev info pdi`. Filled in as `conf/default.properties`, the same connector needs no
`-config` and, being the only one, no connector name either: `smeasy info`. `smeasy list` shows the connectors found.

**Run**, with the launcher or with the single jar:
```sh
bin/smeasy list
bin/smeasy -config /etc/smeasy info pdi
java -jar smeasy-cli.jar -config ~/.config/smeasy search pdi incident -Q active=true
```

On Linux and macOS, `bin/smeasy.run` is the same command in one executable file. It is a shell script followed by
`smeasy-cli.jar`, so it can be copied alone, for example to `/usr/local/bin/smeasy`:

```sh
bin/smeasy.run -config ~/.config/smeasy info pdi
```

It looks for Java 17 or later in `JAVA_HOME`, then in a `jre` folder next to it (or one level up), then on the
`PATH`.

On Windows, `bin\smeasy.exe` takes the same arguments:

```bat
bin\smeasy.exe -config %USERPROFILE%\.config\smeasy info pdi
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
  - with `bin/smeasy`: copy the BMC jars to `libs/remedy/`;
  - with `smeasy-cli.jar`: put them next to the jar as `remedy/arapi.jar` and `remedy/log4j.jar`. A jar built
    locally with the BMC jars in `libs/remedy` already contains them, for testing purposes only. Such a jar must not
    be published: see the `Notice` line of its manifest.
- **Exit codes:** 0 done, 1 error, 2 wrong usage, so the commands can run in scripts and schedulers.

The commands are described in [SHELL.md](SHELL.md).

## 4. Apache Karaf

### 4.1 Install the features

Copy `conf/karaf/smeasy-<version>.kar` to the Karaf host and install it from the Karaf console:

```
karaf@root()> kar:install file:/opt/smeasy/conf/karaf/smeasy-1.0.2.kar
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
| `smeasy-remedy` | Remedy adapter (AR Java API); needs the BMC jar, see 4.4 |
| `smeasy-shell` | shell commands `smeasy:*` and JEXL; Excel files are not available in Karaf |

SLF4J and Config Admin come from Karaf (pax-logging, Felix Config Admin).

Alternatively, without the kar: add `conf/karaf/features.xml` as a feature repository
(`feature:repo-add file:/opt/smeasy/conf/karaf/features.xml`) and make the bundles available in a Maven repository known
to Karaf.

### 4.2 Configure the connectors

Create one file per connector in `etc/`, named `org.smeasy.<type>-<name>.cfg`, with the keys of section 1:

```
etc/org.smeasy.snow-pdi.cfg
etc/org.smeasy.helix-itsm.cfg
```

- **Detection:** Karaf picks the files up at once. Each one becomes an OSGi service `org.smeasy.core.api.Connector`
  with the properties `name`, `type` and `smeasy.pid`.
- **Changes:** editing a file replaces the connector, and deleting it closes the connector. No restart is needed.
- **Type:** the `type` key may be left out, because it is given by the file name. If it is given, it must match.
- **Secrets:** use `${env:NAME}` references, set in the environment of the Karaf process (for example in
  `bin/setenv`).

Check:
```
karaf@root()> service:list org.smeasy.core.api.Connector
karaf@root()> smeasy:list                      (with smeasy-shell)
karaf@root()> smeasy:info pdi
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

### 4.4 Remedy in Karaf

The AR Java API is not delivered with SMEasy. Copy the BMC jar into the Karaf system repository, under the
version expected by the feature (9.1.0 by default):

```
<karaf>/system/com/bmc/arsys/arapi/9.1.0/arapi-9.1.0.jar
```

Then run `feature:install smeasy-remedy`. The feature wraps the jar as a bundle exporting `com.bmc.arsys.api`. The
log4j 1.2 API it needs comes from pax-logging.

### 4.5 Logging

SMEasy logs through SLF4J under `org.smeasy`:

```
karaf@root()> log:set DEBUG org.smeasy
karaf@root()> log:tail
```

### 4.6 Upgrade and removal

```
karaf@root()> feature:uninstall smeasy-shell smeasy-snow
karaf@root()> kar:uninstall smeasy-1.0.2
karaf@root()> kar:install file:/opt/smeasy/conf/karaf/smeasy-1.0.3.kar
```

The `etc/org.smeasy.*.cfg` files are kept. The connectors are created again when the adapter features are
installed.

## 5. Troubleshooting

| Symptom | Cause and remedy |
|---|---|
| `No connector provider available for type 'x'` | the adapter jar is not on the class path / its feature is not installed |
| no `Connector` service in Karaf | file name not `org.smeasy.<type>-<name>.cfg`, `type` different from the file name, or an error in the Karaf log |
| `Unknown connector 'x'` (shell) | the connector name is the `name` key, else the file name; check with `smeasy list` |
| `needs the AR Java API of BMC` | BMC jars missing (see sections 3 and 4.4) |
| `Expressions need Apache JEXL` | `libs/optional` not on the class path (command line) or `smeasy-shell` not installed (Karaf) |
| `Excel files need Apache POI` | `libs/optional` not on the class path; in Karaf use csv, xml or json |
| `${...}` empty in the Karaf console | the console expands `${...}`; put templates in single quotes: `-D 'note=${S.number}'` |
| HTTP 401 / `AuthenticationException` | credentials, or for ServiceNow Basic the role `snc_basic_auth_api_access` on recent releases |
