@echo off
rem M BOX Gradle wrapper bootstrap (see gradlew for details)
set APP_HOME=%~dp0
set JAR=%APP_HOME%gradle\wrapper\gradle-wrapper.jar
if not exist "%JAR%" (
  powershell -NoProfile -Command "[IO.File]::WriteAllBytes('%JAR%', [Convert]::FromBase64String((Get-Content -Raw '%APP_HOME%gradle\wrapper\gradle-wrapper.jar.b64')))"
)
java -classpath "%JAR%" org.gradle.wrapper.GradleWrapperMain %*
