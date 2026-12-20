# MusicFlow · 20.12.2026

- Телефон [0.8.7](https://github.com/smoc1983-web/MusicFlow-/releases/tag/v0.8.7) (807), TV [0.8.5](https://github.com/smoc1983-web/MusicFlow-/releases/tag/v0.8.5-tv) (805).
- Ветка `ci/economy` проверяет правила запуска CI. Изменения плеера остались в отдельном рабочем дереве.
- Общие файлы проверяются на обеих платформах. Упаковка телефона разрешена только новой версии в main. При повторе публикации используется проверенный артефакт.
- Локально без APK — `bash scripts/ci/verify.sh && python3 scripts/ci/workflow_matrix.py` (PyYAML).
- [Последний релизный прогон до изменений](https://github.com/smoc1983-web/MusicFlow-/actions/runs/50580926719). Новый CI и проверка на ARM ещё не запускались.
