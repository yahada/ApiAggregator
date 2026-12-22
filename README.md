# API Aggregator

Spring Boot-приложение, которое параллельно опрашивает три открытых REST API, приводит полученные данные к единой модели и сохраняет их в JSON- или CSV-файл. Управление и чтение результатов доступны через REST API.

## Используемые технологии
* **Java 21** и **Spring Boot** (REST API)
* **Gradle** (система сборки)
* **Jackson** (библиотека для парсинга и работы с JSON)
* **Apache Commons CSV** (работа с CSV-файлами)
* **SLF4J** (логирование)
* **Lombok** (сокращение шаблонного кода)
* **Java NIO** (работа с файловой системой: `Files`, `Path`)

## Выбранные API

В соответствии с требованиями задания, каждое API принимает query-параметры, возвращает JSON с более чем 5 полями, содержащими вложенные объекты или массивы, и данные которых изменяются со временем.

### 1. USGS Earthquake Hazards (Землетрясения)
**URL:** `https://earthquake.usgs.gov/fdsnws/event/1/query`

Возвращает данные о землетрясениях в формате GeoJSON (вложенные объекты `geometry`, `properties` с массивами координат).

**Доступные параметры:**

| Параметр | Описание |
|----------|----------|
| `starttime` | Начальная дата/время (ISO8601, например `2026-11-01` или `2026-11-01T00:00:00`) |
| `endtime` | Конечная дата/время (ISO8601) |
| `updatedafter` | Фильтр по времени последнего обновления записи (ISO8601) |
| `minmagnitude` | Минимальная магнитуда (например `4.5`) |
| `maxmagnitude` | Максимальная магнитуда |
| `minlatitude` | Минимальная широта (bounding box) |
| `maxlatitude` | Максимальная широта (bounding box) |
| `minlongitude` | Минимальная долгота (bounding box) |
| `maxlongitude` | Максимальная долгота (bounding box) |
| `latitude` | Широта центра круга (radius search) |
| `longitude` | Долгота центра круга (radius search) |
| `maxradiuskm` | Радиус поиска в км от заданной точки |
| `mindepth` | Минимальная глубина в км |
| `maxdepth` | Максимальная глубина в км |
| `orderby` | Сортировка: `time`, `time-asc`, `magnitude` и др. |
| `limit` | Максимальное количество результатов (по умолчанию 20000) |
| `eventtype` | Тип события: `earthquake`, `quarry blast` и др. |
| `format` | Формат ответа: `geojson` (обязательно, иначе XML/QuakeML) |

**Параметры по умолчанию в реализации:** `limit=5`, `orderby=time`, `format=geojson` (добавляется автоматически).

---

### 2. Hacker News Algolia (Новости)
**URL:** `https://hn.algolia.com/api/v1/search`

Возвращает результаты поиска по статьям Hacker News (массив `hits` с вложенными объектами авторов и метаданными).

**Доступные параметры:**

| Параметр | Описание |
|----------|----------|
| `query` | Полнотекстовый поиск по заголовкам, URL и тексту |
| `tags` | Фильтр по типу контента: `story`, `comment`, `poll`, `show_hn`, `ask_hn`, `job`, `front_page`; также `author_USERNAME`, `story_ID` |
| `numericFilters` | Числовые фильтры: `created_at_i` (временная метка), `points`, `num_comments`. Например `points>100` |
| `page` | Номер страницы (начиная с 0) |
| `hitsPerPage` | Количество результатов на странице (максимум 1000) |

**Параметры по умолчанию в конфигурации:** `query=java`, `hitsPerPage=10`.

---

### 3. Kitsu Anime (Аниме)
**URL:** `https://kitsu.io/api/edge/anime`

Возвращает каталог аниме в формате JSON API (вложенные объекты `data`, `attributes`, `relationships` с массивами).

**Доступные параметры:**

| Параметр | Описание |
|----------|----------|
| `filter[text]` | Текстовый поиск аниме по названию |
| `filter[season]` | Сезон: `winter`, `spring`, `summer`, `fall` |
| `filter[seasonYear]` | Год сезона |
| `filter[status]` | Статус: `current`, `finished`, `tba`, `unreleased`, `upcoming` |
| `filter[subtype]` | Тип: `TV`, `movie`, `OVA`, `ONA`, `special`, `music` |
| `filter[categories]` | Категории/жанры |
| `sort` | Сортировка по атрибуту; префикс `-` — по убыванию (например `-averageRating`) |
| `page[limit]` | Количество результатов (максимум 20) |
| `page[offset]` | Смещение (пагинация) |

**Параметры по умолчанию в реализации:** `page[limit]=5`.

## Единая модель данных

Все источники приводятся к единой записи `DataRecord`:

| Поле | Тип | Описание |
|------|-----|----------|
| `source` | `String` | Идентификатор источника (`usgs`, `hackernews`, `kitsu`) |
| `entityId` | `String` | Уникальный идентификатор записи в источнике |
| `timestamp` | `Instant` | Время события; `Instant.EPOCH` если недоступно |
| `metrics` | `Map<String, Object>` | Произвольные метрики (магнитуда, рейтинг, заголовок и т.д.) |

## Сборка и тестирование

```bash
./gradlew clean build
```

HTML-отчёт JaCoCo находится в `build/reports/jacoco/test/html/index.html`.

## Запуск

```bash
./gradlew bootRun
```

Настройки по умолчанию находятся в `src/main/resources/application.yml`: `polling.n` — число одновременно выполняемых задач, `polling.t` — интервал в секундах, `format`, `file`, `mode` и наборы параметров источников. Приложение пишет ход опроса в `logs/aggregator.log` с временем до миллисекунд.

## REST API

Все поля тела `POST /polling/start` необязательны. Пропущенные значения берутся из `application.yml`; переданный набор параметров конкретного источника заменяет только его настройки по умолчанию.

| Метод и путь | Назначение |
|---|---|
| `POST /polling/start` | Запустить опрос. Тело может содержать `n`, `t`, `format`, `file`, `mode`, `sources`. |
| `POST /polling/stop` | Остановить опрос и дождаться завершения активных задач. |
| `GET /polling/status` | Получить состояние опроса, `n`, `t` и активные источники. |
| `GET /polling/data` | Прочитать все сохранённые записи. |
| `GET /polling/data?source=usgs` | Прочитать записи выбранного источника. |

Пример запуска с переопределением параметров одного источника:

```json
{
  "n": 2,
  "t": 30,
  "mode": "new",
  "sources": {
    "usgs": [
      { "minmagnitude": "5", "limit": "10" },
      { "minmagnitude": "6", "limit": "10" }
    ]
  }
}
```

Неверные параметры возвращают `400`, повторный запуск уже работающего опроса — `409`.