# MusicFlow · 20.12.2026

- Основные версии — [телефон 0.8.7](https://github.com/smoc1983-web/MusicFlow-/releases/tag/v0.8.7) и [TV 0.8.5](https://github.com/smoc1983-web/MusicFlow-/releases/tag/v0.8.5-tv). Публикаций нет.
- Ветка `improve/musicflow-0.8.8`. [CI 2b28e04](https://github.com/smoc1983-web/MusicFlow-/actions/runs/50638452889) зелёный, по 342 JVM-теста. [AudioBook 03dc5b6](https://github.com/smoc1983-web/AudioBook/actions/runs/50637263599) зелёный. Не повторять без изменений.
- Клип, буфер, закладки, пульт, поездки и карточки. Решения и приёмка в конце DEVELOPMENT_JOURNAL.md, раздел «Очередь улучшений Nova». Нужны устройства для запуска и обновления. Без выпуска из main этап ARM недоступен. Не трогать main и подписи.
- Локальная проверка после правок — `bash scripts/ci/verify.sh && python3 scripts/ci/workflow_matrix.py`.
