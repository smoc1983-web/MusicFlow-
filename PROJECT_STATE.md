# MusicFlow · 20.12.2026

- Основные версии — [телефон 0.8.7](https://github.com/smoc1983-web/MusicFlow-/releases/tag/v0.8.7) и [TV 0.8.5](https://github.com/smoc1983-web/MusicFlow-/releases/tag/v0.8.5-tv). Публикаций нет.
- Телефон 0.8.8 (808), TV 0.8.6 (806) · improve/musicflow-0.8.8 · [CI ec5ba7b](https://github.com/smoc1983-web/MusicFlow-/actions/runs/50645337903) прошёл, по 342 JVM-теста. Скомпилированы служебные модули для release и debug.
- Выпуск остановлен. Нужен [изолированный ARM-стенд](docs/ARM_LAB_RU.md) с прежними APK и постоянными ключами. Статус LAB_CONFIGURED=false. Обновление, пульт и запуск не проверены. Автопродолжение отключено.
- Локальная проверка после правок — `bash scripts/ci/verify.sh && python3 scripts/ci/workflow_matrix.py`.
