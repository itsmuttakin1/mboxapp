#!/bin/sh
# M BOX Gradle wrapper bootstrap.
# The standard wrapper jar is stored base64-encoded in
# gradle/wrapper/gradle-wrapper.jar.b64 (so it can live in this repo as text);
# this script decodes it on first use, then runs the real wrapper.
set -e
APP_HOME=$(cd "$(dirname "$0")" && pwd)
JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
if [ ! -f "$JAR" ] && [ -f "$APP_HOME/gradle/wrapper/gradle-wrapper.jar.b64" ]; then
    if command -v base64 >/dev/null 2>&1; then
        base64 -d "$APP_HOME/gradle/wrapper/gradle-wrapper.jar.b64" > "$JAR" 2>/dev/null || \
        base64 -D -i "$APP_HOME/gradle/wrapper/gradle-wrapper.jar.b64" -o "$JAR"
    elif command -v python3 >/dev/null 2>&1; then
        python3 -c "import base64,sys; open(sys.argv[2],'wb').write(base64.b64decode(open(sys.argv[1]).read()))" \
            "$APP_HOME/gradle/wrapper/gradle-wrapper.jar.b64" "$JAR"
    fi
fi
if [ -f "$JAR" ]; then
    JAVACMD="${JAVA_HOME:+$JAVA_HOME/bin/}java"
    exec "$JAVACMD" -classpath "$JAR" org.gradle.wrapper.GradleWrapperMain "$@"
fi
echo "gradle-wrapper.jar not found and could not be decoded." >&2
echo "Install Gradle 9.5.0 or decode gradle/wrapper/gradle-wrapper.jar.b64 manually." >&2
exit 1
