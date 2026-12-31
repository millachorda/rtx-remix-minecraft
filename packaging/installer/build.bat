@echo off
rem Builds RTX-Remix-Installer.jar: Java 8 bytecode, no libraries. Needs a JDK in JAVA_HOME.
setlocal
set OUT=%~dp0build
"%JAVA_HOME%\bin\javac" --release 8 -Xlint:all,-options,-serial -Werror -encoding UTF-8 -d "%OUT%" "%~dp0src\rtxinstaller\Tr.java" "%~dp0src\rtxinstaller\Json.java" "%~dp0src\rtxinstaller\JarParts.java" "%~dp0src\rtxinstaller\Core.java" "%~dp0src\rtxinstaller\Conflicts.java" "%~dp0src\rtxinstaller\Materials.java" "%~dp0src\rtxinstaller\Scene.java" "%~dp0src\rtxinstaller\Ui.java" "%~dp0src\rtxinstaller\Main.java" || exit /b 1
"%JAVA_HOME%\bin\jar" --create --file "%~dp0RTX-Remix-Installer.jar" --main-class rtxinstaller.Main -C "%OUT%" . || exit /b 1
