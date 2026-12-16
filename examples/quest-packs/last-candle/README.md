# Пока не погаснет последняя свеча

Персональное расследование для Witcher's Bestiary QP‑01 на Minecraft Fabric 1.21.1. Пакет содержит сценарий и профиль Велимира. Для установки дома нужен отдельный локальный архив, который готовится из нативного NBT QP‑00. Реплики и документы сохранены на русском языке.

Сборка из корня проекта:

```powershell
python tools/quest-content/validate_pack.py --input examples/quest-packs/last-candle
python tools/quest-content/build_pack.py --input examples/quest-packs/last-candle --output build/qp01/witchersbestiary-last-candle.zip
```
