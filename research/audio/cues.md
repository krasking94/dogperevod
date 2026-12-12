# Записи для девяти команд

Для каждой кнопки выбран непрерывный фрагмент настоящего лая без слышимой речи. Название кнопки обозначает действие, которое владелец планирует разучить с собакой. В исходных материалах значение лая и состояние животных не установлены.

Фрагменты взяты из [ESC-10, Karol J. Piczak](https://doi.org/10.1145/2733373.2806390), поднабора под [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). В [каталоге автора ESC](https://github.com/karolpiczak/ESC-50/blob/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/LICENSE) все девять оригиналов Freesound отмечены [CC0](https://creativecommons.org/publicdomain/zero/1.0/). Номера в таблице ведут на страницы оригиналов. Время отсчитывается от начала соответствующего пятисекундного WAV в ESC-10.

| Кнопка | Ресурс | WAV в ESC-10 | Интервал, с | Автор и номер Freesound |
|---|---|---|---|---|
| Голос | `cue_voice` | `1-100032-A-0.wav` | 2,13–2,73 | [nfrae · 100032](https://freesound.org/people/nfrae/sounds/100032/) |
| Ко мне | `cue_come` | `4-191687-A-0.wav` | 0,22–1,27 | [UnderlinedDesigns · 191687](https://freesound.org/people/UnderlinedDesigns/sounds/191687/) |
| Место | `cue_place` | `5-231762-A-0.wav` | 0,00–0,98 | [davidmenke · 231762](https://freesound.org/people/davidmenke/sounds/231762/) |
| Сидеть | `cue_sit` | `2-118072-A-0.wav` | 0,31–0,91 | [ipears1 · 118072](https://freesound.org/people/ipears1/sounds/118072/) |
| Лежать | `cue_down` | `2-122104-A-0.wav` | 0,12–1,82 | [rickyjezz · 122104](https://freesound.org/people/rickyjezz/sounds/122104/) |
| Стоять | `cue_stand` | `3-155312-A-0.wav` | 0,00–1,55 | [Jace · 155312](https://freesound.org/people/Jace/sounds/155312/) |
| Рядом | `cue_heel` | `4-184575-A-0.wav` | 0,30–1,56 | [magnus589 · 184575](https://freesound.org/people/magnus589/sounds/184575/) |
| Дай лапу | `cue_paw` | `1-32318-A-0.wav` | 0,07–0,57 | [Bobby Beck · 32318](https://freesound.org/people/Bobby%20Beck/sounds/32318/) |
| Апорт | `cue_fetch` | `4-199261-A-0.wav` | 0,00–1,73 | [felix.blume · 199261](https://freesound.org/people/felix.blume/sounds/199261/) |

[Скрипт](../cues.py) сверяет SHA-256 и отметку CC0 у оригинала по [локальному каталогу](clips.csv), приводит сигнал к 16 кГц, вырезает интервал и вычитает среднее. На концах применено плавное изменение уровня за 20 мс. Пик ограничен 11 000, среднеквадратический уровень до округления — 2 400. Итоговый формат — моно PCM16 little-endian. Первые три ресурса совпадают побайтно с версией 0.1.0.

Для повторной подготовки из корня проекта после [загрузки записей](README.md) выполните `python -B research/cues.py`. Обычная сборка Android использует готовые [ресурсы](../../app/src/main/res/raw).
