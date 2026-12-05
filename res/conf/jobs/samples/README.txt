SMEasy sample jobs
==================

Job files to copy into conf/jobs and adapt (connectors, items, fields, dates). They use connectors that do not
exist: MySnow, MyRemedy, MyHelix, SnowSrc/SnowDst, HelixSrc/HelixDst, RemedyHelixSrc/RemedyHelixDst. Create
conf/<name>.properties with these names, or give yours: -config <name> (jobs of one action), -conn <name> (flows).

Run a sample by its path, from the SMEasy folder:   smeasy run conf/jobs/samples/check/snow-check.properties -conn pdi
Every file starts with the same work written as command lines. More in docs/SAMPLES.pdf.

check/       <type>-check                        reads only: runtime, server, open incidents, fields of the incident form
export/      <type>-export-open-incidents        open incidents to a CSV file (exports/)
import/      <type>-import-incident-updates      urgency and assignment group of incidents from a CSV file (sample files here)
bulk/        <type>-bulk-close-resolved          close the incidents resolved before a date (a count first)
flow/        <type>-daily-changes                incidents changed since a date: count, export when something changed
migration/   remedy2remedy-incidentmigration     Remedy -> Helix over the AR API, Request IDs kept (4 forms, parallel)
             helix2helix-incidentmigration       Helix -> Helix over REST, merged on business keys
             snow2snow-incidentmigration         ServiceNow -> ServiceNow, sys_ids kept, references looked up by name
             remedy2snow-people                  CTM:People of Remedy -> sys_user of ServiceNow (fields mapped one by one)
             helix2snow-incidents                Helix incidents, related CIs, work log -> ServiceNow incidents, task_ci, notes
             snow2helix-incidents                ServiceNow incidents, affected CIs, notes -> Helix (interface form, associations)
             helix2snow-computersystems          CMDB: BMC_ComputerSystem -> cmdb_ci_server, then the relationships
             snow2helix-servers                  CMDB: cmdb_ci_server -> BMC_ComputerSystem, then the relationships

<type>: snow (ServiceNow), remedy (AR API), helix (AR REST API).
