# Forest Mystery

Технический внешний пакет с одним NPC и залом 20 × 4 × 20. Улика открывает записку, записка открывает бой, после боя нужно вернуться к смотрителю. Сценарий использует существующие блоки, модели и механику Witcher's Bestiary. Файлы NBT содержат оригинальную простую площадку проекта.

Скопируйте папку целиком. В `manifest.json` замените ID и название, в `quests/forest_mystery.json` — сюжет, теги, точки и вознаграждения. В `npcs/caretaker.json` назначьте профиль NPC и свяжите его с новым ID квеста. Замените содержимое `structures/` на результат конвертации своей постройки. Русские строки из `lang/ru_ru.json` упаковываются отдельно как клиентский набор ресурсов.

```powershell
python tools/quest-content/validate_pack.py --input examples/quest-packs/forest-mystery
python tools/quest-content/build_pack.py --input examples/quest-packs/forest-mystery --output build/forest-mystery.zip --client-output build/forest-mystery-lang.zip
```

Порядок установки и подтверждения площадки описан в [руководстве](../../../docs/quest-engine/QUEST_PACK_INSTALLATION.md).
