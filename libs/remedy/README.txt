AR Java API of BMC (needed only to build and test smeasy-remedy)

Present here: arapi91_build004.jar and log4j-1.2.16.jar (copied from AREasy, 2026-12-01); ignored by .gitignore.

Copy here, from an AR System server or client installation of the same version line:
  arapi<version>.jar     (e.g. arapi91_build004.jar)
  log4j-1.2.*.jar        (needed by the AR Java API at run time)

or point the build to another directory: ant -Dremedy.api.dir=<directory> ...
Without these jars the full build skips smeasy-remedy.
