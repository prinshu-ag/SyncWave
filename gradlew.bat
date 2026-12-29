@echo off
setlocal
cd /d "%~dp0"
if not defined ANDROID_HOME if exist "%LOCALAPPDATA%\Android\Sdk\platforms\android-35\android.jar" set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
if not defined ANDROID_HOME if exist ".tools\sdk\platforms\android-35\android.jar" set "ANDROID_HOME=%CD%\.tools\sdk"
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
if not defined GRADLE_USER_HOME set "GRADLE_USER_HOME=%CD%\.tools\gradle-home"
if not defined ANDROID_USER_HOME set "ANDROID_USER_HOME=%CD%\.tools\android-home"
powershell.exe -NoProfile -File "%CD%\bootstrap.ps1"
if errorlevel 1 exit /b 1
set "JAVA_EXE=java.exe"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -classpath "%CD%\gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
exit /b %ERRORLEVEL%
