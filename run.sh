#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")"

task_java=""
if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
    task_java="${JAVA_HOME}/bin/java"
elif command -v java >/dev/null 2>&1; then
    task_java="$(command -v java)"
else
    for task_candidate in "$HOME"/.vscode-server/extensions/redhat.java-*/jre/*/bin/java; do
        if [[ -x "$task_candidate" ]]; then
            task_java="$task_candidate"
        fi
    done
fi

if [[ -z "$task_java" ]]; then
    printf '%s\n' 'Не найдена Java. Установите JDK 11 или выше либо укажите JAVA_HOME.' >&2
    exit 1
fi

if [[ ! -f target/finance-manager-1.0.0.jar ]]; then
    printf '%s\n' 'Сначала соберите проект: mvn clean verify' >&2
    exit 1
fi

exec "$task_java" -Dfile.encoding=UTF-8 -jar target/finance-manager-1.0.0.jar "$@"
