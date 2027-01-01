#!/bin/bash

# Сборка БД Древо
# Использование:
#   ./make.sh patch   — создать патч к существующей mainBase
#   ./make.sh full    — пересоздать mainBase и patchBase
#   ./make.sh         — интерактивный выбор режима
# 1-го числа каждого месяца patch собирает GitHub Actions (.github/workflows/build-database.yml).

set -eo pipefail

MODE=${1:-""}
ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
DB_DIR="$ROOT_DIR/DB"
# Databases are named after their build date, so a day gets one build.
BUILD_ID=$(date "+%y%m%d")

for KIND in main patch; do
    if [ -f "$DB_DIR/$KIND.$BUILD_ID.ru.drevoinfo.obb" ]; then
        echo "Ошибка: сегодня уже собрана $KIND.$BUILD_ID.ru.drevoinfo.obb."
        echo "Чтобы пересобрать, удалите из DB/ файлы *.$BUILD_ID.ru.drevoinfo.obb и строку */$BUILD_ID из build-history.txt."
        exit 1
    fi
done
# The log is committed, so it also knows the builds made on other machines.
if BUILT=$(grep "^[0-9]*/$BUILD_ID	" "$ROOT_DIR/build-history.txt" 2>/dev/null); then
    echo "Ошибка: сегодня уже была сборка, она записана в build-history.txt:"
    echo "$BUILT"
    exit 1
fi

# --- Скачивание данных ---
echo "Скачивание данных..."
cd "$DB_DIR"
./download.sh
cd "$ROOT_DIR"

# --- Определяем режим ---
if [ -z "$MODE" ]; then
    echo "Выберите режим сборки:"
    echo "  1) patch — патч к существующей main (по умолчанию)"
    echo "  2) full  — пересоздать main и patch"
    read -p "Режим [1]: " CHOICE
    case "$CHOICE" in
        2|full)  MODE="full" ;;
        *)       MODE="patch" ;;
    esac
fi

if [ "$MODE" != "patch" ] && [ "$MODE" != "full" ]; then
    echo "Ошибка: неизвестный режим '$MODE'. Используйте 'patch' или 'full'."
    exit 1
fi

# --- Pick the databases ---
PATCH_VERSION=$BUILD_ID
echo ""
if [ "$MODE" = "patch" ]; then
    ./fetch-main.sh
    MAIN_VERSION=$(ls "$DB_DIR"/main.*.ru.drevoinfo.obb | sed 's/.*main\.\([0-9]*\)\..*/\1/' | sort -n | tail -1)
    echo "=== Режим: PATCH ==="
    echo "Будет создан:      patch.${PATCH_VERSION}.ru.drevoinfo.obb (патч к main.${MAIN_VERSION})"
else
    MAIN_VERSION=$BUILD_ID
    echo "=== Режим: FULL ==="
    echo "Будут созданы:     main.${MAIN_VERSION}.ru.drevoinfo.obb"
    echo "                   patch.${PATCH_VERSION}.ru.drevoinfo.obb"
fi

echo ""
read -p "Продолжить? [Y/n] " CONFIRM
case "$CONFIRM" in
    [nN]) echo "Отменено."; exit 0 ;;
esac

# --- Build the generator ---
echo ""
echo "Building the generator..."
cd "$ROOT_DIR"
# Gradle would swallow the answer to publish.sh when the answers are piped in.
./gradlew --quiet installDist < /dev/null

# --- Run ---
echo "Запуск сборки..."
OUTPUT=$(build/install/drevo-db/bin/drevo-db "$MODE" "$MAIN_VERSION" "$PATCH_VERSION" 2>&1 | tee /dev/stderr)

# --- Запись результата в build-history.txt ---
STATS_LINE=$(echo "$OUTPUT" | grep "^Count:")
if [ -n "$STATS_LINE" ]; then
    # Размер patch-файла в мегабайтах (округлённый)
    PATCH_FILE="$DB_DIR/patch.${PATCH_VERSION}.ru.drevoinfo.obb"
    if [ -f "$PATCH_FILE" ]; then
        SIZE_BYTES=$(stat -f%z "$PATCH_FILE" 2>/dev/null || stat -c%s "$PATCH_FILE" 2>/dev/null)
        SIZE_MB=$(( (SIZE_BYTES + 524288) / 1048576 ))
    else
        SIZE_MB="?"
    fi

    TODAY=$(date "+%-d.%m.%Y")
    echo "${MAIN_VERSION}/${PATCH_VERSION}	${TODAY} - ${STATS_LINE} - ${SIZE_MB}" >> "$ROOT_DIR/build-history.txt"
    echo ""
    echo "Записано в build-history.txt:"
    tail -1 "$ROOT_DIR/build-history.txt"
fi

# --- Publish ---
./publish.sh
