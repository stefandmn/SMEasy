@echo off
rem Copyright (c) 2026-2027 SMEasy Runtime - GNU Lesser General Public License 2.1 or later
rem
rem SMEasy shell on the command line:  smeasy [-config <dir|file> ...] <action> [arguments] [options]
rem Connector files: %USERPROFILE%\.config\smeasy\*.properties (default). BMC jars for the remedy adapter: libs\remedy.
rem Environment: JAVA_HOME (Java 17+), SMEASY_OPTS (JVM options)

setlocal
set "HOME_DIR=%~dp0.."
if defined JAVA_HOME (set "JAVA=%JAVA_HOME%\bin\java") else (set "JAVA=java")

"%JAVA%" -Dorg.slf4j.simpleLogger.defaultLogLevel=warn "-Dsmeasy.home=%HOME_DIR%" %SMEASY_OPTS% -cp "%HOME_DIR%\libs\*;%HOME_DIR%\libs\optional\*;%HOME_DIR%\libs\remedy\*" org.smeasy.shell.SMEasyShell %*
endlocal
