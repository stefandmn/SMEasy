AR Java API of BMC (smeasy-remedy)

Included: arapi91_build004.jar and log4j-1.2.16.jar (from AREasy), in the repository and in the distribution
(libs/remedy, and inside smeasy-cli.jar / smeasy.exe / smeasy.run).

DISCLAIMER
The BMC AR Java API (arapi*.jar) is proprietary software of BMC Software, Inc.; log4j 1.2 is under the Apache
License 2.0. Both are included for testing and demonstration purposes only: this is not a release distribution of
BMC software, and they are not covered by the SMEasy license. For any other use, take the jars of your own licensed
AR System installation (same version line) and replace these:
  arapi<version>.jar     (e.g. arapi91_build004.jar)
  log4j-1.2.*.jar        (needed by the AR Java API at run time)

The build can also take them from another directory: ant -Dremedy.api.dir=<directory> ...
Without these jars the build skips smeasy-remedy.
