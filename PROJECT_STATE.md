# MusicFlow · 20.12.2026

- В основном канале телефон [0.8.7](https://github.com/smoc1983-web/MusicFlow-/releases/tag/v0.8.7) (807), TV [0.8.5](https://github.com/smoc1983-web/MusicFlow-/releases/tag/v0.8.5-tv) (805).
- Ветка `improve/musicflow-0.8.8`, телефон 0.8.8 (808), код `95d98c1`. Клип, буфер, закладки, пульт, поездки и карточки. Сверить CI для последнего push по журналу Nova.
- [Предыдущий CI](https://github.com/smoc1983-web/MusicFlow-/actions/runs/50608911809) прошёл на обеих платформах, по 332 JVM-теста. До выпуска остаётся проверка одного подписанного APK на ARM поверх 0.8.7 с сохранением данных, режимов плеера и обновлятора.
- Локально без APK — `bash scripts/ci/verify.sh && python3 scripts/ci/workflow_matrix.py` (PyYAML).
