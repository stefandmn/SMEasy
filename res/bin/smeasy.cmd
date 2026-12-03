@echo off
rem Copyright (c) 2026-2027 SMEasy Runtime - GNU Lesser General Public License 2.1 or later
rem
rem SMEasy shell on the command line:  smeasy <action> [arguments] [-config <conn>] [options]
rem Connector and source files: conf\ of the distribution. BMC jars for the remedy adapter: libs\remedy.
rem Environment: JAVA_HOME (Java 17+), SMEASY_OPTS (JVM options)

setlocal
set "HOME_DIR=%~dp0.."
if defined JAVA_HOME (set "JAVA=%JAVA_HOME%\bin\java") else (set "JAVA=java")

rem bin\smeasy-boot.jar loads all the jars of libs\ and its sub-folders, then starts the shell
"%JAVA%" "-Dsmeasy.home=%HOME_DIR%" %SMEASY_OPTS% -jar "%HOME_DIR%\bin\smeasy-boot.jar" %*
endlocal
