JDBC drivers of the SMEasy data sources (import -source <name>, files of conf/ with type = jdbc)

Delivered drivers (unmodified, each under its own license, see THIRD-PARTY.txt):
  Oracle      ojdbc11-*.jar               Oracle Free Use Terms (ojdbc11-LICENSE.txt)   GoldenGate targets, staging
  SQL Server  mssql-jdbc-*.jre11.jar      MIT
  PostgreSQL  postgresql-*.jar            BSD 2-Clause
  MySQL       mysql-connector-j-*.jar     GPL 2.0 with the Universal FOSS Exception

Other databases: put their driver jar here, e.g. IBM DB2 (jcc-*.jar, IBM DataStage staging on DB2; not delivered,
IBM license: download it from IBM). Remove the drivers you do not need.
They are found by every launcher (bin/smeasy, bin/smeasy.run, bin/smeasy.exe, smeasy-cli.jar). Another folder can be
given with the key driver.path of the source file. Template: conf/templates/smeasy-jdbc.properties.
